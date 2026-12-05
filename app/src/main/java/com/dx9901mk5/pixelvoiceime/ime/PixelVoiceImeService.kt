package com.dx9901mk5.pixelvoiceime.ime

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.text.InputType
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.dx9901mk5.pixelvoiceime.PixelVoiceApp
import com.dx9901mk5.pixelvoiceime.ai.AudioCompressor
import com.dx9901mk5.pixelvoiceime.ai.GeminiResult
import com.dx9901mk5.pixelvoiceime.ai.LocalTextPolisher
import com.dx9901mk5.pixelvoiceime.ai.LocalTranslator
import com.dx9901mk5.pixelvoiceime.ai.WavEncoder
import com.dx9901mk5.pixelvoiceime.asr.AndroidSpeechEngine
import com.dx9901mk5.pixelvoiceime.asr.LocalAudioCaptureEngine
import com.dx9901mk5.pixelvoiceime.asr.LocalStreamingAsrEngine
import com.dx9901mk5.pixelvoiceime.asr.VoiceSessionState
import com.dx9901mk5.pixelvoiceime.data.PolishMode
import com.dx9901mk5.pixelvoiceime.models.PackDownloadState
import com.dx9901mk5.pixelvoiceime.models.VoiceLanguageCatalog
import com.dx9901mk5.pixelvoiceime.ui.ProvideUiLanguage
import com.dx9901mk5.pixelvoiceime.ui.SettingsActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * PixelVoice IME Service:
 * 1. Automatically starts listening & voice activity detection upon switching into this IME.
 * 2. Streams partial text, then polishes with Gemini (auto-fix typos + auto-punctuation) and commits back.
 * 3. Remembers the previous IME and switches straight back when finished.
 */
class PixelVoiceImeService : InputMethodService() {

    private val imeLifecycleOwner = ImeLifecycleOwner()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var app: PixelVoiceApp
    private lateinit var speechEngine: AndroidSpeechEngine
    private val audioCaptureEngine = LocalAudioCaptureEngine()

    private val sessionState = MutableStateFlow<VoiceSessionState>(VoiceSessionState.Idle)
    private val systemNavBarOverlapDp = MutableStateFlow(0)
    private var inputComposeView: ComposeView? = null
    private var activePolishJob: Job? = null
    private var autoReturnJob: Job? = null
    private var livePreviewJob: Job? = null
    private var warmupJob: Job? = null
    private var clauseChainJob: Job? = null
    private var sessionOpenJob: Job? = null
    private var returnSwitchJob: Job? = null
    @Volatile
    private var activeStreamingSession: LocalStreamingAsrEngine.StreamingSession? = null
    private val streamedCloudClauses = mutableListOf<String>()
    private var usingAudioCaptureEngine: Boolean = false
    private var usingLocalSherpa: Boolean = false
    private var usingCustomOpenAi: Boolean = false
    private var usingGeminiAudio: Boolean = false
    private var lastCommittedLength: Int = 0
    private var lastRawTranscript: String = ""
    private var lastCommittedPrefix: String = ""
    private var lastCommittedOutput: String = ""
    private var lastCommitTimestampMs: Long = 0L

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                stopAllListening()
                cancelPendingJobs()
                if (app.prefs.config.value.autoReturnToPreviousIme) {
                    val delayMs = app.prefs.config.value.autoReturnDelayMs.coerceAtLeast(300L)
                    autoReturnJob = serviceScope.launch {
                        delay(delayMs)
                        returnToPreviousInputMethod()
                    }
                } else {
                    sessionState.value = VoiceSessionState.Idle
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        app = application as PixelVoiceApp
        speechEngine = AndroidSpeechEngine(this)
        imeLifecycleOwner.onCreate()
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenOffReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(screenOffReceiver, filter)
        }
    }

    override fun onCreateInputView(): View {
        window?.window?.decorView?.let { decor ->
            decor.setViewTreeLifecycleOwner(imeLifecycleOwner)
            decor.setViewTreeViewModelStoreOwner(imeLifecycleOwner)
            decor.setViewTreeSavedStateRegistryOwner(imeLifecycleOwner)
        }

        val composeView = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
                updateSystemNavBarOverlap(view, insets)
                insets
            }
            addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
                updateSystemNavBarOverlap(view, null)
            }
            setContent {
                val state by sessionState.collectAsState()
                val config by app.prefs.config.collectAsState()
                val packStates by app.modelManager.packStates.collectAsState()
                val hasApiKey by app.apiKeyStore.hasApiKey.collectAsState()
                val navBarOverlapDp by systemNavBarOverlapDp.collectAsState()

                val activeLang = VoiceLanguageCatalog.findByTag(config.activeLanguageTag)
                val xasrInstalled = packStates[VoiceLanguageCatalog.PACK_STREAMING_XASR_ZH_EN] is PackDownloadState.Installed
                val offlineReady = packStates[activeLang.packId] is PackDownloadState.Installed ||
                    (activeLang.packId == VoiceLanguageCatalog.PACK_STREAMING_XASR_ZH_EN &&
                        packStates[VoiceLanguageCatalog.PACK_SENSEVOICE_CJK] is PackDownloadState.Installed)
                val needsStreamingPackUpgrade =
                    activeLang.packId == VoiceLanguageCatalog.PACK_STREAMING_XASR_ZH_EN && !xasrInstalled

                ProvideUiLanguage(uiLanguage = config.uiLanguage) {
                    ImeKeyboardPanel(
                        state = state,
                        activeLanguage = activeLang,
                        isOfflinePackReady = offlineReady,
                        needsStreamingPackUpgrade = needsStreamingPackUpgrade,
                        isGeminiReady = hasApiKey && config.geminiPolishEnabled,
                        targetTranslationCode = config.targetTranslationLang,
                        themeMode = config.appThemeMode,
                        previousImeLabel = config.previousImeLabel,
                        bottomLiftDp = config.imeBottomLiftDp,
                        systemNavBarDp = navBarOverlapDp,
                        onCycleLanguage = ::cycleActiveLanguage,
                        onCycleTranslation = ::cycleTargetTranslation,
                        onCycleBottomLift = ::cycleImeBottomLift,
                        onOpenSettings = ::openSettingsActivity,
                        onOpenOfflineLanguages = ::openOfflineLanguagesSettings,
                        onMicPrimaryAction = ::handleMicButtonClick,
                        onSwitchToPreviousIme = ::returnToPreviousInputMethod,
                        onUndoAiPolish = ::undoLastAiPolish,
                        onBackspace = ::performBackspace,
                        onEnter = ::performEnterOrAction,
                        onOpenPermissionSetup = ::openSettingsActivity
                    )
                }
            }
        }
        inputComposeView = composeView
        return composeView
    }

    private fun updateSystemNavBarOverlap(view: View, dispatchedInsets: WindowInsetsCompat?) {
        val dispatchedNavBottom = dispatchedInsets?.getInsets(
            WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.displayCutout()
        )?.bottom ?: 0

        val overlapPx = if (dispatchedNavBottom > 0) {
            dispatchedNavBottom
        } else {
            val rootInsets = ViewCompat.getRootWindowInsets(view)
            val rootNavBottom = rootInsets?.getInsetsIgnoringVisibility(
                WindowInsetsCompat.Type.navigationBars()
            )?.bottom ?: 0
            val decor = window?.window?.decorView
            if (rootNavBottom > 0 && decor != null && decor.height > 0 && view.height > 0) {
                val screenHeight = resources.displayMetrics.heightPixels
                val decorReachesBottom = Build.VERSION.SDK_INT >= 35 || decor.height >= screenHeight - (rootNavBottom / 2)
                if (decorReachesBottom) {
                    val decorLoc = IntArray(2)
                    val viewLoc = IntArray(2)
                    decor.getLocationInWindow(decorLoc)
                    view.getLocationInWindow(viewLoc)
                    val viewBottomInDecor = (viewLoc[1] - decorLoc[1]) + view.height
                    val gapBelowView = (decor.height - viewBottomInDecor).coerceAtLeast(0)
                    (rootNavBottom - gapBelowView).coerceAtLeast(0)
                } else {
                    0
                }
            } else if (Build.VERSION.SDK_INT >= 35 && rootNavBottom > 0) {
                rootNavBottom
            } else {
                0
            }
        }

        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val overlapDp = kotlin.math.ceil(overlapPx / density).toInt().coerceIn(0, 96)
        if (systemNavBarOverlapDp.value != overlapDp) {
            systemNavBarOverlapDp.value = overlapDp
        }
    }

    private fun cycleImeBottomLift() {
        val presets = listOf(0, 16, 32, 52)
        val cur = app.prefs.config.value.imeBottomLiftDp
        val next = presets.firstOrNull { it > cur } ?: presets.first()
        app.prefs.update { it.copy(imeBottomLiftDp = next) }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        imeLifecycleOwner.onStart()
        inputComposeView?.let { ViewCompat.requestApplyInsets(it) }
        FloatingMicService.ensureStarted(this)
        FloatingMicService.notifyImeVisibility(this, true)
        cancelPendingJobs()
        detectAndRememberOtherIme()

        if (isPasswordField(info)) {
            sessionState.value = VoiceSessionState.PasswordProtected
            return
        }

        if (!hasRecordAudioPermission()) {
            sessionState.value = VoiceSessionState.PermissionRequired
            return
        }

        val cfg = app.prefs.config.value
        val activeLangTag = cfg.activeLanguageTag
        val needLocalLlm = cfg.localLlmEnabled &&
            app.entitlementManager.hasProAccess() &&
            !(cfg.geminiPolishEnabled && app.apiKeyStore.hasApiKey.value) &&
            app.localLlmPolisher.isModelDownloaded() &&
            !app.localLlmPolisher.isBlockedByCrashGuard()

        serviceScope.launch {
            if (app.localStreamingAsrEngine.isReadyForLanguage(activeLangTag)) {
                runCatching { app.localStreamingAsrEngine.preload() }
            } else if (app.localSherpaAsrEngine.isReadyForLanguage(activeLangTag)) {
                runCatching { app.localSherpaAsrEngine.preload(activeLangTag) }
            }
            if (needLocalLlm) {
                runCatching { app.localLlmPolisher.preloadIfReady() }
            }
        }

        if (app.prefs.config.value.autoListenOnStart) {
            startListeningSession()
        } else {
            sessionState.value = VoiceSessionState.Idle
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        checkPendingUserCorrection()
        super.onFinishInputView(finishingInput)
        stopAllListening()
        cancelPendingJobs()
        currentInputConnection?.finishComposingText()
        FloatingMicService.notifyImeVisibility(this, false)
        imeLifecycleOwner.onStop()
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(screenOffReceiver) }
        stopAllListening()
        cancelPendingJobs()
        serviceScope.cancel()
        inputComposeView = null
        imeLifecycleOwner.onDestroy()
        super.onDestroy()
    }

    private fun handleMicButtonClick() {
        cancelAutoReturn()
        when (sessionState.value) {
            is VoiceSessionState.Listening -> {
                // User manually signals end-of-speech -> finish and polish immediately
                if (usingAudioCaptureEngine) {
                    audioCaptureEngine.requestFinish()
                } else {
                    speechEngine.finishListening()
                }
            }

            is VoiceSessionState.PermissionRequired -> openSettingsActivity()
            is VoiceSessionState.PasswordProtected -> returnToPreviousInputMethod()
            else -> {
                if (!hasRecordAudioPermission()) {
                    sessionState.value = VoiceSessionState.PermissionRequired
                } else {
                    startListeningSession()
                }
            }
        }
    }

    private fun startListeningSession() {
        returnSwitchJob?.cancel()
        returnSwitchJob = null
        stopAllListening()
        cancelPendingJobs()
        lastCommittedLength = 0
        lastRawTranscript = ""

        val config = app.prefs.config.value
        val activeLang = VoiceLanguageCatalog.findByTag(config.activeLanguageTag)
        val offlineReady = app.modelManager.isLanguageOfflineReady(activeLang.bcp47)
        val streamingXasrReady = app.localStreamingAsrEngine.isReadyForLanguage(activeLang.bcp47)
        val sherpaReady = app.localSherpaAsrEngine.isReadyForLanguage(activeLang.bcp47)
        val hasAnyLocalAsrReady = streamingXasrReady || sherpaReady
        val hasApiKey = app.apiKeyStore.hasApiKey.value

        val useCustomOpenAiMode = config.geminiPolishEnabled && config.polishMode == PolishMode.OPENAI_COMPATIBLE
        val useGeminiAudioMode = config.geminiPolishEnabled &&
            hasApiKey &&
            (config.polishMode == PolishMode.AUDIO_MULTIMODAL || (!hasAnyLocalAsrReady && !speechEngine.isAvailable()))
        // Voiceprint lock captures raw PCM, so only enter PCM path when a PCM-capable transcriber is ready;
        // otherwise seamlessly use online SpeechRecognizer so users without offline packs or Gemini keys can still dictate.
        val canTranscribeCapturedPcm = useCustomOpenAiMode || hasAnyLocalAsrReady || (config.geminiPolishEnabled && hasApiKey)
        val voiceprintLockActive = config.voiceprintLockEnabled &&
            app.entitlementManager.hasProAccess() &&
            app.voiceprintManager.isEnrolled() &&
            app.voiceprintManager.isModelReady() &&
            canTranscribeCapturedPcm
        // When X-ASR 160ms streaming model is installed, prioritize it for instant ~160ms word-by-word
        // live typing across all modes (pure offline, Gemini Fast-Text, Gemini Audio, OpenAI/Groq, Qwen2.5).
        // Otherwise prefer Android's SpeechRecognizer (upgraded to Android 12+ OnDeviceSpeechRecognizer),
        // falling back to local SenseVoice/Whisper if on a broken CN OEM recognizer.
        val useStreamingXasrMode = streamingXasrReady
        val preferSystemSpeechAsr = !useStreamingXasrMode &&
            speechEngine.isAvailable() &&
            !voiceprintLockActive &&
            !(sherpaReady && speechEngine.isSystemRecognizerNonGoogleOemOnly())
        val useSherpaLocalMode = !useCustomOpenAiMode &&
            !useGeminiAudioMode &&
            !useStreamingXasrMode &&
            sherpaReady &&
            !preferSystemSpeechAsr
        val shouldUseAudioCapture = useCustomOpenAiMode ||
            useGeminiAudioMode ||
            useStreamingXasrMode ||
            useSherpaLocalMode ||
            voiceprintLockActive

        if (!shouldUseAudioCapture && !speechEngine.isAvailable()) {
            sessionState.value = VoiceSessionState.Error(
                "此裝置未偵測到系統語音服務，請至「離線語系」下載 160ms 真串流語音包或改用雲端/自架端點"
            )
            return
        }

        usingAudioCaptureEngine = shouldUseAudioCapture
        usingLocalSherpa = useSherpaLocalMode
        usingCustomOpenAi = useCustomOpenAiMode
        usingGeminiAudio = useGeminiAudioMode

        if (shouldUseAudioCapture) {
            streamedCloudClauses.clear()
            if (useCustomOpenAiMode) {
                warmupJob?.cancel()
                warmupJob = serviceScope.launch {
                    app.openAiClient.warmupConnection(config.customAsrEndpoint)
                }
            }

            if (useStreamingXasrMode) {
                sessionState.value = VoiceSessionState.Listening(
                    partialText = "",
                    amplitude = 0.08f,
                    speechDetected = false,
                    engineLabel = if (app.localStreamingAsrEngine.isLoaded()) "160ms 極速串流" else "載入 160ms 引擎…"
                )
                sessionOpenJob?.cancel()
                sessionOpenJob = serviceScope.launch {
                    val opened = app.localStreamingAsrEngine.openSession()
                    if (!usingAudioCaptureEngine) {
                        opened?.cancelAndRelease()
                        return@launch
                    }
                    if (opened == null &&
                        !useCustomOpenAiMode &&
                        !useGeminiAudioMode &&
                        !sherpaReady &&
                        !voiceprintLockActive &&
                        speechEngine.isAvailable()
                    ) {
                        usingAudioCaptureEngine = false
                        startSystemSpeechRecognizer(config, activeLang, offlineReady, sherpaReady)
                        return@launch
                    }
                    beginAudioCaptureSession(
                        config = config,
                        hasApiKey = hasApiKey,
                        useCustomOpenAiMode = useCustomOpenAiMode,
                        useGeminiAudioMode = useGeminiAudioMode,
                        useSherpaLocalMode = useSherpaLocalMode,
                        sherpaReady = sherpaReady,
                        voiceprintLockActive = voiceprintLockActive,
                        streamingSession = opened
                    )
                }
            } else {
                beginAudioCaptureSession(
                    config = config,
                    hasApiKey = hasApiKey,
                    useCustomOpenAiMode = useCustomOpenAiMode,
                    useGeminiAudioMode = useGeminiAudioMode,
                    useSherpaLocalMode = useSherpaLocalMode,
                    sherpaReady = sherpaReady,
                    voiceprintLockActive = voiceprintLockActive,
                    streamingSession = null
                )
            }
        } else {
            startSystemSpeechRecognizer(config, activeLang, offlineReady, sherpaReady)
        }
    }

    private fun beginAudioCaptureSession(
        config: com.dx9901mk5.pixelvoiceime.data.VoiceImeConfig,
        hasApiKey: Boolean,
        useCustomOpenAiMode: Boolean,
        useGeminiAudioMode: Boolean,
        useSherpaLocalMode: Boolean,
        sherpaReady: Boolean,
        voiceprintLockActive: Boolean,
        streamingSession: LocalStreamingAsrEngine.StreamingSession?
    ) {
        activeStreamingSession?.cancelAndRelease()
        activeStreamingSession = streamingSession

        val hasLiveStreamingSession = streamingSession != null
        val useLocalSherpaLivePreview =
            !hasLiveStreamingSession && config.liveStreamingPreviewEnabled && sherpaReady && !voiceprintLockActive
        val useCloudClauseStreaming =
            !hasLiveStreamingSession && config.liveStreamingPreviewEnabled && useCustomOpenAiMode && !sherpaReady && !voiceprintLockActive

        val engineLabel = when {
            useCustomOpenAiMode && hasLiveStreamingSession && config.customAsrEndpoint.contains("groq", ignoreCase = true) ->
                "160ms 串流 + Groq"
            useCustomOpenAiMode && hasLiveStreamingSession && config.customAsrEndpoint.contains("openai.com", ignoreCase = true) ->
                "160ms 串流 + OpenAI"
            useCustomOpenAiMode && hasLiveStreamingSession -> "160ms 串流 + AI"
            useGeminiAudioMode && hasLiveStreamingSession -> "160ms 串流 + Gemini"
            hasLiveStreamingSession && config.geminiPolishEnabled && hasApiKey -> "160ms 串流 + Gemini"
            hasLiveStreamingSession -> "160ms 極速串流"
            useCustomOpenAiMode && config.customAsrEndpoint.contains("groq", ignoreCase = true) ->
                "Groq 極速"
            useCustomOpenAiMode && config.customAsrEndpoint.contains("openai.com", ignoreCase = true) ->
                "OpenAI 語音"
            useCustomOpenAiMode -> "OpenAI 相容端點"
            useSherpaLocalMode -> "本地極速 (Sherpa)"
            else -> "Audio + Gemini"
        }
        sessionState.value = VoiceSessionState.Listening(
            partialText = "",
            amplitude = 0.1f,
            speechDetected = false,
            engineLabel = engineLabel
        )
        audioCaptureEngine.start(
            scope = serviceScope,
            silenceTimeoutMs = config.silenceTimeoutMs,
            noSpeechTimeoutMs = config.noSpeechTimeoutMs,
            noiseFilterMode = config.noiseFilterMode,
            hardwareNoiseReduction = config.hardwareNoiseReduction,
            enableLiveSnapshots = useLocalSherpaLivePreview,
            enableClauseStreaming = useCloudClauseStreaming,
            callbacks = object : LocalAudioCaptureEngine.Callbacks {
                override fun onAmplitude(normalized: Float, speechDetected: Boolean) {
                    val cur = sessionState.value
                    if (cur is VoiceSessionState.Listening) {
                        sessionState.value = cur.copy(
                            amplitude = normalized,
                            speechDetected = cur.speechDetected || speechDetected
                        )
                    }
                }

                override fun onAudioFrame(pcmBytes: ByteArray, length: Int): Boolean {
                    val session = activeStreamingSession ?: return false
                    val updated = session.feedPcm16(pcmBytes, length) ?: return false
                    if (updated.isBlank()) return false
                    if (!voiceprintLockActive && config.liveStreamingPreviewEnabled) {
                        val formatted = formatLivePreviewText(updated, config)
                        if (formatted.isNotBlank()) {
                            serviceScope.launch {
                                val cur = sessionState.value
                                if (cur is VoiceSessionState.Listening) {
                                    sessionState.value = cur.copy(
                                        partialText = formatted,
                                        speechDetected = true
                                    )
                                    currentInputConnection?.setComposingText(formatted, 1)
                                }
                            }
                        }
                    }
                    return true
                }

                override fun onLiveSnapshot(pcmBytes: ByteArray) {
                    if (!useLocalSherpaLivePreview) return
                    if (livePreviewJob?.isActive == true) return
                    livePreviewJob = serviceScope.launch {
                        val rawPreview = app.localSherpaAsrEngine.transcribeLivePreview(
                            pcmBytes = pcmBytes,
                            bcp47 = config.activeLanguageTag
                        ) ?: return@launch
                        val formatted = formatLivePreviewText(rawPreview, config)
                        if (formatted.isNotBlank()) {
                            val cur = sessionState.value
                            if (cur is VoiceSessionState.Listening) {
                                sessionState.value = cur.copy(
                                    partialText = formatted,
                                    speechDetected = true
                                )
                                currentInputConnection?.setComposingText(formatted, 1)
                            }
                        }
                    }
                }

                override fun onClauseChunk(pcmBytes: ByteArray) {
                    if (!useCloudClauseStreaming) return
                    val prevJob = clauseChainJob
                    clauseChainJob = serviceScope.launch {
                        prevJob?.join()
                        val encoded = withContext(Dispatchers.IO) {
                            AudioCompressor.compressPcm16(this@PixelVoiceImeService, pcmBytes)
                        }
                        val priorContext = streamedCloudClauses.joinToString("")
                        val whisperPrompt = app.customDictionaryStore.buildWhisperPrompt()
                        val res = app.openAiClient.transcribeAudio(
                            audio = encoded,
                            endpoint = config.customAsrEndpoint,
                            model = config.customAsrModel,
                            apiKey = config.customAsrApiKey,
                            languageTag = config.activeLanguageTag,
                            promptHint = whisperPrompt,
                            contextBeforeCursor = priorContext
                        )
                        if (res is GeminiResult.Success) {
                            val chunkText = formatLivePreviewText(res.data.trim(), config)
                            if (chunkText.isNotBlank()) {
                                streamedCloudClauses.add(chunkText)
                                val joined = joinStreamedClauses(streamedCloudClauses, config.activeLanguageTag)
                                val cur = sessionState.value
                                if (cur is VoiceSessionState.Listening) {
                                    sessionState.value = cur.copy(
                                        partialText = joined,
                                        speechDetected = true
                                    )
                                    currentInputConnection?.setComposingText(joined, 1)
                                }
                            }
                        }
                    }
                }

                override fun onCaptured(pcmBytes: ByteArray) {
                    livePreviewJob?.cancel()
                    livePreviewJob = null
                    val sessionToFinish = activeStreamingSession
                    activeStreamingSession = null
                    activePolishJob = serviceScope.launch {
                        val streamedFinalText = if (sessionToFinish != null) {
                            withContext(Dispatchers.IO) { sessionToFinish.finishAndRelease() }.trim()
                        } else {
                            ""
                        }
                        if (voiceprintLockActive) {
                            sessionState.value = VoiceSessionState.Polishing(
                                rawText = "",
                                statusText = "正在比對個人聲紋…"
                            )
                            val check = app.voiceprintManager.verifySpeaker(
                                pcmBytes = pcmBytes,
                                threshold = config.voiceprintThreshold
                            )
                            if (!check.matched) {
                                val pct = (check.similarity * 100f).toInt().coerceIn(0, 100)
                                handleNoSpeechAutoReturn("非本人聲音已過濾（相似度 $pct%）")
                                return@launch
                            }
                        }
                        dispatchCapturedAudio(pcmBytes, streamedFinalText)
                    }
                }

                override fun onNoSpeechTimeout() {
                    livePreviewJob?.cancel()
                    livePreviewJob = null
                    activeStreamingSession?.cancelAndRelease()
                    activeStreamingSession = null
                    currentInputConnection?.setComposingText("", 1)
                    Log.w("DxVoiceDiag", "LocalAudioCapture onNoSpeechTimeout (lang=${config.activeLanguageTag}, noise=${config.noiseFilterMode}, hwNr=${config.hardwareNoiseReduction})")
                    handleNoSpeechAutoReturn("未偵測到語音")
                }

                override fun onError(message: String) {
                    livePreviewJob?.cancel()
                    livePreviewJob = null
                    activeStreamingSession?.cancelAndRelease()
                    activeStreamingSession = null
                    currentInputConnection?.finishComposingText()
                    Log.e("DxVoiceDiag", "LocalAudioCapture onError: $message")
                    sessionState.value = VoiceSessionState.Error(message)
                }
            }
        )
    }

    private fun startSystemSpeechRecognizer(
        config: com.dx9901mk5.pixelvoiceime.data.VoiceImeConfig,
        activeLang: com.dx9901mk5.pixelvoiceime.models.VoiceLanguageItem,
        offlineReady: Boolean,
        sherpaReady: Boolean
    ) {
        sessionState.value = VoiceSessionState.Listening(
            partialText = "",
            amplitude = 0.1f,
            speechDetected = false,
            engineLabel = if (offlineReady) "Offline ASR" else "System ASR"
        )
        // 手動詞彙作為裝置端辨識提示；沿用「詞庫作為辨識依據」開關
        val dict = app.customDictionaryStore.state.value
        speechEngine.onDeviceBiasingStrings = if (dict.useAsHintsEnabled) dict.customWords else emptyList()
        speechEngine.start(
            languageTag = activeLang.bcp47,
            preferOffline = false,
            silenceTimeoutMs = config.silenceTimeoutMs,
            noiseFilterMode = config.noiseFilterMode,
            callbacks = object : AndroidSpeechEngine.Callbacks {
                override fun onReady() = Unit

                override fun onAmplitude(normalized: Float) {
                    val cur = sessionState.value
                    if (cur is VoiceSessionState.Listening) {
                        sessionState.value = cur.copy(amplitude = normalized)
                    }
                }

                override fun onPartial(text: String) {
                    val liveText = if (
                        !activeLang.bcp47.startsWith("zh-CN", ignoreCase = true) &&
                        (activeLang.bcp47.startsWith("zh", ignoreCase = true) ||
                            activeLang.bcp47.startsWith("yue", ignoreCase = true))
                    ) {
                        app.customDictionaryStore.applyReplacements(
                            LocalTextPolisher.toTraditionalTaiwan(
                                text,
                                applyTaiwanTypoFix = config.localTaiwanTypoFixEnabled
                            )
                        )
                    } else {
                        app.customDictionaryStore.applyReplacements(text)
                    }
                    val cur = sessionState.value
                    if (cur is VoiceSessionState.Listening) {
                        sessionState.value = cur.copy(
                            partialText = liveText,
                            speechDetected = true
                        )
                    }
                    currentInputConnection?.setComposingText(liveText, 1)
                }

                override fun onFinal(text: String) {
                    if (text.isBlank()) {
                        // 全部內容都已分段定稿，沒有剩餘文字
                        currentInputConnection?.finishComposingText()
                    }
                    processTranscript(text)
                }

                override fun onSegmentFinal(text: String): Boolean = commitSpeechSegment(text)

                override fun onError(code: Int, message: String) {
                    val boundSvc = speechEngine.lastBoundServiceComponent
                    Log.w("DxVoiceDiag", "AndroidSpeechEngine onError code=$code (svc=$boundSvc, lang=${activeLang.bcp47}, sherpaReady=$sherpaReady)")
                    val isOemSvc = speechEngine.isUsingNonGoogleOemService()
                    val shouldFallbackToSherpa =
                        code == android.speech.SpeechRecognizer.ERROR_NETWORK ||
                            code == android.speech.SpeechRecognizer.ERROR_NETWORK_TIMEOUT ||
                            code == android.speech.SpeechRecognizer.ERROR_SERVER ||
                            code == android.speech.SpeechRecognizer.ERROR_CLIENT ||
                            code == android.speech.SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                            (isOemSvc && (code == android.speech.SpeechRecognizer.ERROR_NO_MATCH ||
                                code == android.speech.SpeechRecognizer.ERROR_AUDIO)) ||
                            code == 11 ||
                            code == 12 ||
                            code == 13
                    if (shouldFallbackToSherpa && sherpaReady) {
                        currentInputConnection?.setComposingText("", 1)
                        startSherpaOfflineFallback(config)
                        return
                    }
                    currentInputConnection?.finishComposingText()
                    if (code == android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                        code == android.speech.SpeechRecognizer.ERROR_NO_MATCH
                    ) {
                        handleNoSpeechAutoReturn(message)
                    } else {
                        sessionState.value = VoiceSessionState.Error(message)
                    }
                }
            }
        )
    }

    private fun dispatchCapturedAudio(
        pcmBytes: ByteArray,
        streamedFinalText: String = ""
    ) {
        val activeLangTag = app.prefs.config.value.activeLanguageTag
        when {
            usingCustomOpenAi -> processCapturedAudioWithCustomEndpoint(
                pcmBytes = pcmBytes,
                streamedFallbackText = streamedFinalText
            )
            usingGeminiAudio -> processCapturedAudio(
                pcmBytes = pcmBytes,
                streamedFallbackText = streamedFinalText
            )
            streamedFinalText.isNotBlank() -> processTranscript(streamedFinalText)
            usingLocalSherpa || app.localSherpaAsrEngine.isReadyForLanguage(activeLangTag) ->
                processCapturedAudioWithSherpa(pcmBytes)
            else -> processCapturedAudio(
                pcmBytes = pcmBytes,
                streamedFallbackText = streamedFinalText
            )
        }
    }

    private fun startSherpaOfflineFallback(config: com.dx9901mk5.pixelvoiceime.data.VoiceImeConfig) {
        usingAudioCaptureEngine = true
        usingLocalSherpa = true
        usingCustomOpenAi = false
        usingGeminiAudio = false
        sessionState.value = VoiceSessionState.Listening(
            partialText = "",
            amplitude = 0.1f,
            speechDetected = false,
            engineLabel = "離線備援 (Sherpa)"
        )
        audioCaptureEngine.start(
            scope = serviceScope,
            silenceTimeoutMs = config.silenceTimeoutMs,
            noSpeechTimeoutMs = config.noSpeechTimeoutMs,
            noiseFilterMode = config.noiseFilterMode,
            hardwareNoiseReduction = config.hardwareNoiseReduction,
            callbacks = object : LocalAudioCaptureEngine.Callbacks {
                override fun onAmplitude(normalized: Float, speechDetected: Boolean) {
                    val cur = sessionState.value
                    if (cur is VoiceSessionState.Listening) {
                        sessionState.value = cur.copy(
                            amplitude = normalized,
                            speechDetected = cur.speechDetected || speechDetected
                        )
                    }
                }

                override fun onCaptured(pcmBytes: ByteArray) {
                    processCapturedAudioWithSherpa(pcmBytes)
                }

                override fun onNoSpeechTimeout() {
                    handleNoSpeechAutoReturn("未偵測到語音")
                }

                override fun onError(message: String) {
                    sessionState.value = VoiceSessionState.Error(message)
                }
            }
        )
    }

    private fun handleNoSpeechAutoReturn(reason: String) {
        val config = app.prefs.config.value
        if (config.autoReturnToPreviousIme) {
            val waitMs = config.autoReturnDelayMs.coerceAtLeast(600L)
            sessionState.value = VoiceSessionState.Error("$reason，即將自動切回原輸入法…")
            cancelAutoReturn()
            autoReturnJob = serviceScope.launch {
                delay(waitMs)
                returnToPreviousInputMethod()
            }
        } else {
            sessionState.value = VoiceSessionState.Idle
        }
    }

    private fun processTranscript(rawText: String) {
        val cleanRaw = rawText.trim()
        if (cleanRaw.isBlank()) {
            sessionState.value = VoiceSessionState.Idle
            return
        }

        val config = app.prefs.config.value
        val hasApiKey = app.apiKeyStore.hasApiKey.value

        // 先出字、後補標點：AI 修潤要花時間時，先把辨識文字送出，修潤完成再替換（翻譯模式除外）
        val canQuickCommit = config.targetTranslationLang.isBlank()
        // 目標語言設為「線上潤稿」（如泰語）時，即使沒開 Gemini 潤稿也自動改走線上模型
        val forceOnline = LocalTranslator.prefersOnlinePolish(config.targetTranslationLang, config.onlinePolishOverrides)

        activePolishJob = serviceScope.launch {
            if (customLlmReady(config)) {
                val quickCustom = if (canQuickCommit) quickCommitRaw(cleanRaw) else null
                val customOut = polishWithCustomLlm(cleanRaw, config)
                if (customOut != null) {
                    commitAndMaybeReturn(
                        rawText = cleanRaw,
                        finalText = customOut,
                        wasAiPolished = true,
                        quickCommit = quickCustom
                    )
                    return@launch
                }
                // 自訂端點失敗：沿用下方 Gemini／本機流程（已送出的原文保留，之後會被取代）
                if (quickCustom != null) {
                    val finalFallback = LocalTextPolisher.polish(
                        rawText = cleanRaw,
                        languageTag = config.activeLanguageTag,
                        autoPunctuation = config.autoPunctuation,
                        removeFillers = config.removeFillerWords,
                        applyTaiwanTypoFix = config.localTaiwanTypoFixEnabled,
                        punctuationModel = app.localSherpaAsrEngine.getPunctuationModel(),
                        polisherHelper = app.geminiPolisher
                    )
                    val translated = applyTranslationIfNeeded(finalFallback, config.activeLanguageTag, config.targetTranslationLang, hasApiKey)
                    commitAndMaybeReturn(cleanRaw, translated, false, quickCustom)
                    return@launch
                }
            }
            if ((config.geminiPolishEnabled || forceOnline) && hasApiKey) {
                sessionState.value = VoiceSessionState.Polishing(
                    rawText = cleanRaw,
                    statusText = "Gemini 修正語意與標點中…"
                )
                val beforeCursor = if (config.includeSurroundingContext) {
                    currentInputConnection?.getTextBeforeCursor(80, 0)?.toString().orEmpty()
                } else ""
                val afterCursor = if (config.includeSurroundingContext) {
                    currentInputConnection?.getTextAfterCursor(40, 0)?.toString().orEmpty()
                } else ""
                val quick = if (canQuickCommit) quickCommitRaw(cleanRaw) else null

                val aiTargetName = if (config.targetTranslationLang.isNotBlank()) {
                    LocalTranslator.findTarget(config.targetTranslationLang).fullName
                } else ""
                val result = app.geminiPolisher.polishTranscript(
                    rawText = cleanRaw,
                    languageTag = config.activeLanguageTag,
                    beforeCursor = beforeCursor,
                    afterCursor = afterCursor,
                    autoPunctuation = config.autoPunctuation,
                    removeFillers = config.removeFillerWords,
                    referenceHints = app.customDictionaryStore.buildLlmReferenceHints(relevantTo = cleanRaw),
                    targetLanguageName = aiTargetName
                )
                val polished = when (result) {
                    is GeminiResult.Success -> result.data.ifBlank { cleanRaw }
                    is GeminiResult.Error -> {
                        LocalTextPolisher.polish(
                            rawText = cleanRaw,
                            languageTag = config.activeLanguageTag,
                            autoPunctuation = config.autoPunctuation,
                            removeFillers = config.removeFillerWords,
                            applyTaiwanTypoFix = config.localTaiwanTypoFixEnabled,
                            punctuationModel = app.localSherpaAsrEngine.getPunctuationModel(),
                            polisherHelper = app.geminiPolisher
                        )
                    }
                }
                // Gemini 已在同一次呼叫中翻譯並修潤，不必再翻一次
                val finalText = if (result is GeminiResult.Success && aiTargetName.isNotBlank()) {
                    polished
                } else {
                    applyTranslationIfNeeded(polished, config.activeLanguageTag, config.targetTranslationLang, hasApiKey)
                }
                commitAndMaybeReturn(
                    rawText = cleanRaw,
                    finalText = finalText,
                    wasAiPolished = result is GeminiResult.Success,
                    quickCommit = quick
                )
            } else {
                var quick: QuickCommit? = null
                val useGemma = useLocalGemma(config)
                val localLlmOut = if (config.localLlmEnabled &&
                    app.entitlementManager.hasProAccess() &&
                    (useGemma || app.localLlmPolisher.isModelDownloaded())
                ) {
                    sessionState.value = VoiceSessionState.Polishing(
                        rawText = cleanRaw,
                        statusText = if (useGemma) "本地 Gemma 3n 修潤中…" else "本地 Qwen2.5 0.5B 極速修潤中…"
                    )
                    if (canQuickCommit) quick = quickCommitRaw(cleanRaw)
                    if (useGemma) {
                        app.localGemmaEngine.polish(cleanRaw, config.activeLanguageTag, config.removeFillerWords)
                            .getOrNull()
                    } else app.localLlmPolisher.polish(
                        rawText = cleanRaw,
                        languageTag = config.activeLanguageTag,
                        autoPunctuation = config.autoPunctuation,
                        removeFillers = config.removeFillerWords,
                        polisherHelper = app.geminiPolisher,
                        referenceHints = app.customDictionaryStore.buildLlmReferenceHints(relevantTo = cleanRaw)
                    ).getOrNull()
                } else null

                val polished = localLlmOut ?: LocalTextPolisher.polish(
                    rawText = cleanRaw,
                    languageTag = config.activeLanguageTag,
                    autoPunctuation = config.autoPunctuation,
                    removeFillers = config.removeFillerWords,
                    applyTaiwanTypoFix = config.localTaiwanTypoFixEnabled,
                    punctuationModel = app.localSherpaAsrEngine.getPunctuationModel(),
                    polisherHelper = app.geminiPolisher
                )
                val finalText = applyTranslationIfNeeded(polished, config.activeLanguageTag, config.targetTranslationLang, hasApiKey)
                commitAndMaybeReturn(
                    rawText = cleanRaw,
                    finalText = finalText,
                    wasAiPolished = localLlmOut != null,
                    quickCommit = quick
                )
            }
        }
    }

    private fun processCapturedAudioWithCustomEndpoint(
        pcmBytes: ByteArray,
        streamedFallbackText: String = ""
    ) {
        val config = app.prefs.config.value
        val hasGeminiKey = app.apiKeyStore.hasApiKey.value
        val sherpaFallbackReady = app.localSherpaAsrEngine.isReadyForLanguage(config.activeLanguageTag)
        val cursorContext = if (config.includeSurroundingContext) {
            currentInputConnection?.getTextBeforeCursor(36, 0)?.toString().orEmpty()
        } else {
            ""
        }

        activePolishJob = serviceScope.launch {
            val initialPreview = joinStreamedClauses(streamedCloudClauses, config.activeLanguageTag)
                .ifBlank { formatLivePreviewText(streamedFallbackText, config) }
            sessionState.value = VoiceSessionState.Polishing(
                rawText = initialPreview,
                statusText = if (streamedFallbackText.isNotBlank()) {
                    "OpenAI / Groq 雲端高精度精修中…"
                } else {
                    "正在極速壓縮並送交 OpenAI / Groq 辨識…"
                }
            )

            // Wait for any in-flight progressive clause uploads first
            clauseChainJob?.join()
            clauseChainJob = null

            val priorClauses = streamedCloudClauses.toList()
            streamedCloudClauses.clear()
            val priorJoined = joinStreamedClauses(priorClauses, config.activeLanguageTag)
            val whisperPrompt = app.customDictionaryStore.buildWhisperPrompt()
            val llmHints = app.customDictionaryStore.buildLlmReferenceHints()

            var tailText = ""
            var cloudErrorMsg: String? = null

            if (pcmBytes.size > 3200) {
                val encodedAudio = withContext(Dispatchers.IO) {
                    AudioCompressor.compressPcm16(this@PixelVoiceImeService, pcmBytes)
                }
                val contextHint = priorJoined.ifBlank { cursorContext }
                when (
                    val asrRes = app.openAiClient.transcribeAudio(
                        audio = encodedAudio,
                        endpoint = config.customAsrEndpoint,
                        model = config.customAsrModel,
                        apiKey = config.customAsrApiKey,
                        languageTag = config.activeLanguageTag,
                        promptHint = whisperPrompt,
                        contextBeforeCursor = contextHint,
                        onStreamDelta = { deltaAccum ->
                            val liveCombined = if (priorJoined.isNotBlank()) {
                                joinStreamedClauses(priorClauses + deltaAccum, config.activeLanguageTag)
                            } else {
                                deltaAccum
                            }
                            val formattedLive = formatLivePreviewText(liveCombined, config)
                            serviceScope.launch {
                                if (sessionState.value is VoiceSessionState.Polishing) {
                                    sessionState.value = VoiceSessionState.Polishing(
                                        rawText = formattedLive,
                                        statusText = "OpenAI 即時串流接收中…"
                                    )
                                }
                                currentInputConnection?.setComposingText(formattedLive, 1)
                            }
                        }
                    )
                ) {
                    is GeminiResult.Success -> {
                        tailText = asrRes.data.trim()
                    }
                    is GeminiResult.Error -> {
                        cloudErrorMsg = asrRes.message
                    }
                }
            }

            if (cloudErrorMsg != null) {
                Log.w("DxVoiceDiag", "OpenAiCompatibleClient error: $cloudErrorMsg (priorClauses=${priorClauses.size}, hasStreamedFallback=${streamedFallbackText.isNotBlank()}, sherpaFallback=$sherpaFallbackReady)")
                if (priorJoined.isBlank() && streamedFallbackText.isNotBlank()) {
                    // Instant zero-loss fallback to already-decoded 160ms streaming transcript
                    val localPolished = LocalTextPolisher.polish(
                        rawText = streamedFallbackText,
                        languageTag = config.activeLanguageTag,
                        autoPunctuation = config.autoPunctuation,
                        removeFillers = config.removeFillerWords,
                        applyTaiwanTypoFix = config.localTaiwanTypoFixEnabled,
                        punctuationModel = app.localSherpaAsrEngine.getPunctuationModel(),
                        polisherHelper = app.geminiPolisher
                    )
                    commitAndMaybeReturn(
                        rawText = streamedFallbackText,
                        finalText = localPolished,
                        wasAiPolished = false
                    )
                    return@launch
                } else if (priorJoined.isBlank() && sherpaFallbackReady && pcmBytes.size > 3200) {
                    // Seamless zero-loss fallback: transcribe the exact same captured PCM locally with Sherpa!
                    processCapturedAudioWithSherpa(pcmBytes)
                    return@launch
                } else if (priorJoined.isBlank()) {
                    currentInputConnection?.setComposingText("", 1)
                    sessionState.value = VoiceSessionState.Error("端點辨識失敗：$cloudErrorMsg")
                    return@launch
                }
            }

            val combinedParts = buildList {
                addAll(priorClauses)
                if (tailText.isNotBlank()) add(tailText)
            }
            val rawText = joinStreamedClauses(combinedParts, config.activeLanguageTag).trim()
            if (rawText.isBlank()) {
                currentInputConnection?.setComposingText("", 1)
                sessionState.value = VoiceSessionState.Idle
                return@launch
            }

            val targetName = if (config.targetTranslationLang.isNotBlank()) {
                LocalTranslator.findTarget(config.targetTranslationLang).fullName
            } else ""

            if (config.customLlmEnabled && config.customLlmEndpoint.isNotBlank()) {
                sessionState.value = VoiceSessionState.Polishing(
                    rawText = rawText,
                    statusText = "正在透過自訂 LLM 端點修潤…"
                )
                val llmRes = app.openAiClient.polishOrTranslateText(
                    text = rawText,
                    endpoint = config.customLlmEndpoint,
                    model = config.customLlmModel,
                    apiKey = config.customLlmApiKey,
                    languageTag = config.activeLanguageTag,
                    autoPunctuation = config.autoPunctuation,
                    removeFillers = config.removeFillerWords,
                    targetTranslationName = targetName,
                    referenceHints = llmHints
                )
                if (llmRes is GeminiResult.Success) {
                    val normalized = if (config.targetTranslationLang.isBlank()) {
                        app.geminiPolisher.normalizeClausePunctuation(llmRes.data, config.activeLanguageTag)
                    } else {
                        llmRes.data
                    }
                    commitAndMaybeReturn(
                        rawText = rawText,
                        finalText = normalized.ifBlank { rawText },
                        wasAiPolished = true
                    )
                    return@launch
                }
            }

            val localPolished = LocalTextPolisher.polish(
                rawText = rawText,
                languageTag = config.activeLanguageTag,
                autoPunctuation = config.autoPunctuation,
                removeFillers = config.removeFillerWords,
                applyTaiwanTypoFix = config.localTaiwanTypoFixEnabled,
                punctuationModel = app.localSherpaAsrEngine.getPunctuationModel(),
                polisherHelper = app.geminiPolisher
            )
            val finalText = applyTranslationIfNeeded(
                text = localPolished,
                sourceTag = config.activeLanguageTag,
                targetCode = config.targetTranslationLang,
                hasApiKey = hasGeminiKey
            )
            commitAndMaybeReturn(
                rawText = rawText,
                finalText = finalText,
                wasAiPolished = false
            )
        }
    }

    private fun formatLivePreviewText(
        rawText: String,
        config: com.dx9901mk5.pixelvoiceime.data.VoiceImeConfig
    ): String {
        val converted = if (
            !config.activeLanguageTag.startsWith("zh-CN", ignoreCase = true) &&
            (config.activeLanguageTag.startsWith("zh", ignoreCase = true) ||
                config.activeLanguageTag.startsWith("yue", ignoreCase = true))
        ) {
            LocalTextPolisher.toTraditionalTaiwan(
                rawText,
                applyTaiwanTypoFix = config.localTaiwanTypoFixEnabled
            )
        } else {
            rawText
        }
        return LocalTextPolisher.toHalfWidthAscii(app.customDictionaryStore.applyReplacements(converted)).trim()
    }

    private fun joinStreamedClauses(clauses: List<String>, languageTag: String): String {
        val clean = clauses.map { it.trim() }.filter { it.isNotBlank() }
        if (clean.isEmpty()) return ""
        val isCjk = languageTag.startsWith("zh", ignoreCase = true) ||
            languageTag.startsWith("ja", ignoreCase = true) ||
            languageTag.startsWith("yue", ignoreCase = true)
        if (!isCjk) return clean.joinToString(" ")
        val sb = StringBuilder()
        val endPunct = setOf('，', '。', '？', '！', '、', '；', ',', '.', '?', '!')
        clean.forEachIndexed { idx, part ->
            if (idx > 0 && sb.isNotEmpty() && sb.last() !in endPunct) {
                sb.append('，')
            }
            sb.append(part)
        }
        return sb.toString()
    }

    private fun processCapturedAudioWithSherpa(pcmBytes: ByteArray) {
        val config = app.prefs.config.value
        val hasApiKey = app.apiKeyStore.hasApiKey.value

        activePolishJob = serviceScope.launch {
            sessionState.value = VoiceSessionState.Polishing(
                rawText = "",
                statusText = "本地極速辨識與標點中…"
            )

            val asrResult = app.localSherpaAsrEngine.transcribePcm16(pcmBytes, config.activeLanguageTag)
            if (asrResult.isFailure) {
                sessionState.value = VoiceSessionState.Error(
                    asrResult.exceptionOrNull()?.localizedMessage ?: "本地辨識失敗"
                )
                return@launch
            }

            val rawText = asrResult.getOrNull()?.trim().orEmpty()
            if (rawText.isBlank()) {
                sessionState.value = VoiceSessionState.Idle
                return@launch
            }

            var wasAiPolished = false
            var translatedByAi = false
            val sherpaTargetName = if (config.targetTranslationLang.isNotBlank()) {
                LocalTranslator.findTarget(config.targetTranslationLang).fullName
            } else ""
            val customPolished = polishWithCustomLlm(rawText, config)
            if (customPolished != null) {
                wasAiPolished = true
                translatedByAi = sherpaTargetName.isNotBlank()
            }
            val sherpaForceOnline = LocalTranslator.prefersOnlinePolish(config.targetTranslationLang, config.onlinePolishOverrides)
            var polished = if (customPolished != null) customPolished else if ((config.geminiPolishEnabled || sherpaForceOnline) && hasApiKey) {
                sessionState.value = VoiceSessionState.Polishing(
                    rawText = rawText,
                    statusText = "Gemini 修正語意與標點中…"
                )
                val beforeCursor = if (config.includeSurroundingContext) {
                    currentInputConnection?.getTextBeforeCursor(80, 0)?.toString().orEmpty()
                } else ""
                val afterCursor = if (config.includeSurroundingContext) {
                    currentInputConnection?.getTextAfterCursor(40, 0)?.toString().orEmpty()
                } else ""
                when (
                    val res = app.geminiPolisher.polishTranscript(
                        rawText = rawText,
                        languageTag = config.activeLanguageTag,
                        beforeCursor = beforeCursor,
                        afterCursor = afterCursor,
                        autoPunctuation = config.autoPunctuation,
                        removeFillers = config.removeFillerWords,
                        referenceHints = app.customDictionaryStore.buildLlmReferenceHints(relevantTo = rawText),
                        targetLanguageName = sherpaTargetName
                    )
                ) {
                    is GeminiResult.Success -> {
                        wasAiPolished = true
                        translatedByAi = sherpaTargetName.isNotBlank()
                        res.data.ifBlank { rawText }
                    }
                    is GeminiResult.Error -> null
                }
            } else null

            val sherpaUseGemma = useLocalGemma(config)
            if (polished == null &&
                config.localLlmEnabled &&
                app.entitlementManager.hasProAccess() &&
                (sherpaUseGemma || app.localLlmPolisher.isModelDownloaded())
            ) {
                sessionState.value = VoiceSessionState.Polishing(
                    rawText = rawText,
                    statusText = if (sherpaUseGemma) "本地 Gemma 3n 修潤中…" else "本地 Qwen2.5 0.5B 極速修潤中…"
                )
                val llmRes = if (sherpaUseGemma) {
                    app.localGemmaEngine.polish(rawText, config.activeLanguageTag, config.removeFillerWords)
                } else app.localLlmPolisher.polish(
                    rawText = rawText,
                    languageTag = config.activeLanguageTag,
                    autoPunctuation = config.autoPunctuation,
                    removeFillers = config.removeFillerWords,
                    polisherHelper = app.geminiPolisher,
                    referenceHints = app.customDictionaryStore.buildLlmReferenceHints(relevantTo = rawText)
                )
                if (llmRes.isSuccess) {
                    wasAiPolished = true
                    polished = llmRes.getOrNull()
                }
            }

            if (polished == null) {
                polished = LocalTextPolisher.polish(
                    rawText = rawText,
                    languageTag = config.activeLanguageTag,
                    autoPunctuation = config.autoPunctuation,
                    removeFillers = config.removeFillerWords,
                    applyTaiwanTypoFix = config.localTaiwanTypoFixEnabled,
                    punctuationModel = app.localSherpaAsrEngine.getPunctuationModel(),
                    polisherHelper = app.geminiPolisher
                )
            }

            val finalText = if (translatedByAi) {
                polished
            } else {
                applyTranslationIfNeeded(
                    text = polished,
                    sourceTag = config.activeLanguageTag,
                    targetCode = config.targetTranslationLang,
                    hasApiKey = hasApiKey
                )
            }

            commitAndMaybeReturn(
                rawText = rawText,
                finalText = finalText,
                wasAiPolished = wasAiPolished
            )
        }
    }

    private fun customLlmReady(config: com.dx9901mk5.pixelvoiceime.data.VoiceImeConfig): Boolean =
        config.customLlmEnabled && config.customLlmEndpoint.isNotBlank()

    /** 第三方 API（OpenAI 相容端點）潤稿；有目標語言時同一次呼叫完成翻譯。失敗回傳 null。 */
    private suspend fun polishWithCustomLlm(
        rawText: String,
        config: com.dx9901mk5.pixelvoiceime.data.VoiceImeConfig
    ): String? {
        if (!customLlmReady(config)) return null
        sessionState.value = VoiceSessionState.Polishing(
            rawText = rawText,
            statusText = "正在透過自訂 LLM 端點修潤…"
        )
        val targetName = if (config.targetTranslationLang.isNotBlank()) {
            LocalTranslator.findTarget(config.targetTranslationLang).fullName
        } else ""
        val res = app.openAiClient.polishOrTranslateText(
            text = rawText,
            endpoint = config.customLlmEndpoint,
            model = config.customLlmModel,
            apiKey = config.customLlmApiKey,
            languageTag = config.activeLanguageTag,
            autoPunctuation = config.autoPunctuation,
            removeFillers = config.removeFillerWords,
            targetTranslationName = targetName,
            referenceHints = app.customDictionaryStore.buildLlmReferenceHints(relevantTo = rawText)
        )
        if (res !is GeminiResult.Success) return null
        val out = res.data.ifBlank { return null }
        return if (targetName.isBlank()) {
            app.geminiPolisher.normalizeClausePunctuation(out, config.activeLanguageTag)
        } else out
    }

    /** 使用者選了 Gemma 3n 且模型已匯入。 */
    private fun useLocalGemma(config: com.dx9901mk5.pixelvoiceime.data.VoiceImeConfig): Boolean =
        config.localLlmEngine == "gemma" && app.localGemmaEngine.isReady()

    private suspend fun applyTranslationIfNeeded(
        text: String,
        sourceTag: String,
        targetCode: String,
        hasApiKey: Boolean
    ): String {
        if (targetCode.isBlank() || text.isBlank()) return text
        sessionState.value = VoiceSessionState.Polishing(
            rawText = text,
            statusText = "正在翻譯為 ${LocalTranslator.findTarget(targetCode).fullName}…"
        )
        // 中文互轉只需繁簡轉換，不必動用模型；其餘若選用 Gemma 3n，先用它離線翻譯
        val cfgNow = app.prefs.config.value
        if (useLocalGemma(cfgNow) && cfgNow.localLlmEnabled && app.entitlementManager.hasProAccess() &&
            !(LocalTranslator.isChinese(sourceTag) && LocalTranslator.isChinese(targetCode))
        ) {
            val g = app.localGemmaEngine.translate(text, sourceTag, targetCode)
            val gOut = g.getOrNull()
            if (g.isSuccess && !gOut.isNullOrBlank()) {
                return LocalTranslator.formatForTarget(gOut, LocalTranslator.normalizeCode(targetCode))
            }
        }
        val localRes = LocalTranslator.translateOnDevice(text, sourceTag, targetCode)
        if (localRes.isSuccess) {
            return localRes.getOrNull()?.ifBlank { text } ?: text
        }
        if (hasApiKey) {
            val geminiRes = app.geminiPolisher.translateText(
                text = text,
                targetLanguageName = LocalTranslator.findTarget(targetCode).fullName
            )
            if (geminiRes is GeminiResult.Success) {
                return geminiRes.data.ifBlank { text }
            }
        }
        return text
    }

    private fun processCapturedAudio(
        pcmBytes: ByteArray,
        streamedFallbackText: String = ""
    ) {
        val config = app.prefs.config.value
        if (!app.apiKeyStore.hasApiKey.value) {
            if (streamedFallbackText.isNotBlank()) {
                processTranscript(streamedFallbackText)
                return
            }
            val activeLang = VoiceLanguageCatalog.findByTag(config.activeLanguageTag)
            if (app.localSherpaAsrEngine.isReadyForLanguage(activeLang.bcp47)) {
                processCapturedAudioWithSherpa(pcmBytes)
                return
            }
            if (speechEngine.isAvailable()) {
                sessionState.value = VoiceSessionState.Error("尚未下載離線語言包，請點擊麥克風改用線上語音或點上方下載語言包")
                return
            }
            sessionState.value = VoiceSessionState.Error("尚未下載本地語音包且未設定 Gemini API Key，請點上方「下載語言包」")
            return
        }

        activePolishJob = serviceScope.launch {
            sessionState.value = VoiceSessionState.Polishing(
                rawText = formatLivePreviewText(streamedFallbackText, config),
                statusText = if (streamedFallbackText.isNotBlank()) {
                    "Gemini 音訊高精度精修與標點中…"
                } else {
                    "Gemini 聆聽音訊並自動標點中…"
                }
            )
            val wav = WavEncoder.pcm16ToWav(pcmBytes)
            val beforeCursor = if (config.includeSurroundingContext) {
                currentInputConnection?.getTextBeforeCursor(80, 0)?.toString().orEmpty()
            } else ""

            when (
                val result = app.geminiPolisher.transcribeAndPolishAudio(
                    wavBytes = wav,
                    languageTag = config.activeLanguageTag,
                    beforeCursor = beforeCursor,
                    autoPunctuation = config.autoPunctuation,
                    removeFillers = config.removeFillerWords,
                    referenceHints = app.customDictionaryStore.buildLlmReferenceHints()
                )
            ) {
                is GeminiResult.Success -> {
                    val polished = result.data.trim()
                    if (polished.isBlank()) {
                        sessionState.value = VoiceSessionState.Idle
                    } else {
                        val finalText = applyTranslationIfNeeded(
                            text = polished,
                            sourceTag = config.activeLanguageTag,
                            targetCode = config.targetTranslationLang,
                            hasApiKey = true
                        )
                        commitAndMaybeReturn(
                            rawText = streamedFallbackText.ifBlank { polished },
                            finalText = finalText,
                            wasAiPolished = true
                        )
                    }
                }

                is GeminiResult.Error -> {
                    if (streamedFallbackText.isNotBlank()) {
                        val localPolished = LocalTextPolisher.polish(
                            rawText = streamedFallbackText,
                            languageTag = config.activeLanguageTag,
                            autoPunctuation = config.autoPunctuation,
                            removeFillers = config.removeFillerWords,
                            applyTaiwanTypoFix = config.localTaiwanTypoFixEnabled,
                            punctuationModel = app.localSherpaAsrEngine.getPunctuationModel(),
                            polisherHelper = app.geminiPolisher
                        )
                        commitAndMaybeReturn(
                            rawText = streamedFallbackText,
                            finalText = localPolished,
                            wasAiPolished = false
                        )
                    } else {
                        sessionState.value = VoiceSessionState.Error("Gemini 處理失敗：${result.message}")
                    }
                }
            }
        }
    }

    /**
     * 分段定稿：長句說話中出現停頓、系統辨識回報一段完成時，立刻把這段（繁轉、詞庫、半形）定稿送進輸入框，
     * 之後只需對最後一段做 AI 修潤，整體出字更快。翻譯模式需要完整句子，不分段。
     * @return true 代表已定稿送出
     */
    private fun commitSpeechSegment(segment: String): Boolean {
        val config = app.prefs.config.value
        if (config.targetTranslationLang.isNotBlank()) return false
        val clean = segment.trim().trimEnd('，', '。', '？', '！', ',', '.', '?', '!', '、', ' ')
        if (clean.length < 6) return false
        val ic = currentInputConnection ?: return false
        checkPendingUserCorrection()
        val converted = if (
            !config.activeLanguageTag.startsWith("zh-CN", ignoreCase = true) &&
            (config.activeLanguageTag.startsWith("zh", ignoreCase = true) ||
                config.activeLanguageTag.startsWith("yue", ignoreCase = true))
        ) {
            LocalTextPolisher.toTraditionalTaiwan(clean, applyTaiwanTypoFix = config.localTaiwanTypoFixEnabled)
        } else {
            clean
        }
        val body = LocalTextPolisher.toHalfWidthAscii(app.customDictionaryStore.applyReplacements(converted)).trim()
        if (body.isBlank()) return false
        val isCjk = config.activeLanguageTag.startsWith("zh", ignoreCase = true) ||
            config.activeLanguageTag.startsWith("yue", ignoreCase = true) ||
            config.activeLanguageTag.startsWith("ja", ignoreCase = true)
        // 取代目前的組字文字（含這段的即時預覽）
        ic.commitText(if (isCjk) "$body，" else "$body, ", 1)
        return true
    }

    /** 先送出的原始文字（先出字、後補標點）。 */
    private data class QuickCommit(val text: String, val prefixBefore: String)

    /**
     * 立即把辨識結果（含本機繁體轉換、詞庫替換與句尾標點）送進輸入框，讓文字和 Gboard 一樣快出現；
     * AI 修潤在背景完成後再由 [commitAndMaybeReturn] 安全替換。
     */
    private fun quickCommitRaw(rawText: String): QuickCommit? {
        val ic = currentInputConnection ?: return null
        checkPendingUserCorrection()
        val text = buildOutputText(rawText)
        if (text.isBlank()) return null
        val prefix = ic.getTextBeforeCursor(24, 0)?.toString().orEmpty()
        ic.commitText(text, 1)
        return QuickCommit(text = text, prefixBefore = prefix)
    }

    private fun buildOutputText(finalText: String): String {
        val config = app.prefs.config.value
        val convertedText = if (
            config.targetTranslationLang.isBlank() &&
            !config.activeLanguageTag.startsWith("zh-CN", ignoreCase = true) &&
            (config.activeLanguageTag.startsWith("zh", ignoreCase = true) ||
                config.activeLanguageTag.startsWith("yue", ignoreCase = true))
        ) {
            LocalTextPolisher.toTraditionalTaiwan(finalText, applyTaiwanTypoFix = config.localTaiwanTypoFixEnabled)
        } else {
            finalText
        }
        val replacedText = LocalTextPolisher.toHalfWidthAscii(app.customDictionaryStore.applyReplacements(convertedText))
        return if (config.autoPunctuation) {
            app.geminiPolisher.ensureEndingPunctuation(
                replacedText,
                config.targetTranslationLang.ifBlank { config.activeLanguageTag }
            )
        } else {
            replacedText
        }
    }

    /**
     * 以修潤結果替換先前快速送出的文字；只有游標前仍是剛送出的那段字才替換，
     * 避免使用者已接著打字或移動游標時改到別的內容。
     * @return 輸入框中最後留下的文字
     */
    private fun replaceQuickCommit(quick: QuickCommit, outputText: String): String {
        if (outputText == quick.text) return quick.text
        val ic = currentInputConnection ?: return quick.text
        val before = ic.getTextBeforeCursor(quick.text.length, 0)?.toString()
        val selected = ic.getSelectedText(0)
        if (before != quick.text || !selected.isNullOrEmpty()) {
            Log.i("DxVoiceDiag", "quick commit kept: text around cursor changed before polish finished")
            return quick.text
        }
        ic.beginBatchEdit()
        ic.deleteSurroundingText(quick.text.length, 0)
        ic.commitText(outputText, 1)
        ic.endBatchEdit()
        return outputText
    }

    private fun commitAndMaybeReturn(
        rawText: String,
        finalText: String,
        wasAiPolished: Boolean,
        quickCommit: QuickCommit? = null
    ) {
        if (quickCommit == null) checkPendingUserCorrection()
        val config = app.prefs.config.value
        val convertedText = if (
            config.targetTranslationLang.isBlank() &&
            !config.activeLanguageTag.startsWith("zh-CN", ignoreCase = true) &&
            (config.activeLanguageTag.startsWith("zh", ignoreCase = true) ||
                config.activeLanguageTag.startsWith("yue", ignoreCase = true))
        ) {
            LocalTextPolisher.toTraditionalTaiwan(finalText, applyTaiwanTypoFix = config.localTaiwanTypoFixEnabled)
        } else {
            finalText
        }
        val replacedText = LocalTextPolisher.toHalfWidthAscii(app.customDictionaryStore.applyReplacements(convertedText))
        // Every polish path (Gemini / Qwen / custom LLM / local rules) must end with 。？！ when auto punctuation is on
        val polishedOutput = if (config.autoPunctuation) {
            app.geminiPolisher.ensureEndingPunctuation(
                replacedText,
                config.targetTranslationLang.ifBlank { config.activeLanguageTag }
            )
        } else {
            replacedText
        }

        val outputText = if (quickCommit != null) {
            lastCommittedPrefix = quickCommit.prefixBefore
            replaceQuickCommit(quickCommit, polishedOutput)
        } else {
            lastCommittedPrefix = currentInputConnection?.getTextBeforeCursor(24, 0)?.toString().orEmpty()
            currentInputConnection?.commitText(polishedOutput, 1)
            polishedOutput
        }
        lastCommittedLength = outputText.length
        lastRawTranscript = rawText
        lastCommittedOutput = outputText
        lastCommitTimestampMs = System.currentTimeMillis()
        app.customDictionaryStore.recordCommittedText(outputText)

        val shouldAutoReturn = config.autoReturnToPreviousIme && app.entitlementManager.hasProAccess()
        sessionState.value = VoiceSessionState.Committed(
            rawText = rawText,
            finalText = outputText,
            wasAiPolished = wasAiPolished,
            returningSoon = shouldAutoReturn
        )

        if (shouldAutoReturn) {
            autoReturnJob = serviceScope.launch {
                if (config.autoReturnDelayMs > 0L) {
                    delay(config.autoReturnDelayMs)
                }
                returnToPreviousInputMethod()
            }
        }
    }

    private fun checkPendingUserCorrection() {
        val committed = lastCommittedOutput
        val ts = lastCommitTimestampMs
        if (committed.isBlank() || ts == 0L) return
        if (System.currentTimeMillis() - ts > 45_000L) {
            lastCommittedOutput = ""
            lastCommitTimestampMs = 0L
            return
        }
        val ic = currentInputConnection ?: return
        val beforeNow = ic.getTextBeforeCursor(committed.length + 48, 0)?.toString().orEmpty()
        if (beforeNow.isBlank()) return
        val editedSlice = if (lastCommittedPrefix.isNotEmpty()) {
            val idx = beforeNow.lastIndexOf(lastCommittedPrefix)
            if (idx >= 0) beforeNow.substring(idx + lastCommittedPrefix.length) else return
        } else {
            beforeNow
        }
        app.customDictionaryStore.learnFromUserCorrection(committed, editedSlice)
        lastCommittedOutput = ""
        lastCommitTimestampMs = 0L
    }

    private fun undoLastAiPolish() {
        cancelAutoReturn()
        if (lastCommittedLength > 0 && lastRawTranscript.isNotBlank()) {
            currentInputConnection?.deleteSurroundingText(lastCommittedLength, 0)
            currentInputConnection?.commitText(lastRawTranscript, 1)
            lastCommittedLength = lastRawTranscript.length
            sessionState.value = VoiceSessionState.Committed(
                rawText = lastRawTranscript,
                finalText = lastRawTranscript,
                wasAiPolished = false,
                returningSoon = false
            )
        }
    }

    /**
     * Switches immediately back to the previous input method remembered by DxVoice-IME / Android.
     * Directly targets the remembered external IME ID first so Android never gets trapped cycling
     * between DxVoice-IME's own zh_TW / en_US subtypes (confirmed on vivo Android 17 logs).
     */
    private fun returnToPreviousInputMethod() {
        stopAllListening()
        cancelPendingJobs()
        currentInputConnection?.finishComposingText()

        val targetImeId = resolveTargetPreviousImeId()
        returnSwitchJob?.cancel()
        // Each path is verified against the real active IME before moving on: several OEM ROMs return
        // "success" (or throw nothing) while silently ignoring the request, which used to leave the user
        // stuck on DxVoice-IME or dropped straight into the system picker.
        returnSwitchJob = serviceScope.launch {
            if (!targetImeId.isNullOrBlank()) {
                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                val targetSubtype = runCatching {
                    val info = imm.enabledInputMethodList.firstOrNull { it.id == targetImeId }
                    info?.let { imm.getEnabledInputMethodSubtypeList(it, true).firstOrNull() }
                }.getOrNull()
                val attempts: List<Pair<String, () -> Boolean>> = listOf(
                    "switchInputMethod" to {
                        switchInputMethod(targetImeId)
                        true
                    },
                    // Some ROMs reject the subtype-less call but accept an explicit enabled subtype of the target
                    "switchInputMethodWithSubtype" to {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && targetSubtype != null) {
                            switchInputMethod(targetImeId, targetSubtype)
                            true
                        } else {
                            false
                        }
                    },
                    // Legacy IMM entry point that still routes through the IME window token
                    "immSetInputMethod" to {
                        val token = window?.window?.attributes?.token
                        if (token != null) {
                            @Suppress("DEPRECATION")
                            imm.setInputMethod(token, targetImeId)
                            true
                        } else {
                            false
                        }
                    },
                    "a11y" to { PixelVoiceAccessibilityService.switchToTargetIme(targetImeId) },
                    "secureSettings" to {
                        android.provider.Settings.Secure.putString(
                            contentResolver,
                            android.provider.Settings.Secure.DEFAULT_INPUT_METHOD,
                            targetImeId
                        )
                    }
                )
                for ((name, attempt) in attempts) {
                    val invoked = runCatching { attempt() }.getOrElse { e ->
                        Log.w("DxVoiceDiag", "returnToPreviousInputMethod $name threw ${e.javaClass.simpleName}: ${e.message}")
                        false
                    }
                    if (!invoked) continue
                    if (awaitLeftOwnIme()) {
                        Log.i("DxVoiceDiag", "returnToPreviousInputMethod via $name -> $targetImeId")
                        return@launch
                    }
                    Log.w("DxVoiceDiag", "returnToPreviousInputMethod $name reported success but IME unchanged")
                }
            }

            // Standard Android previous-IME switch (verified so it cannot just cycle our own subtypes)
            val switched = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    switchToPreviousInputMethod()
                } else {
                    @Suppress("DEPRECATION")
                    val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                    val token = window?.window?.attributes?.token
                    if (token != null) imm.switchToLastInputMethod(token) else false
                }
            }.getOrDefault(false)
            if (switched && awaitLeftOwnIme()) {
                Log.i("DxVoiceDiag", "returnToPreviousInputMethod via switchToPreviousInputMethod")
                return@launch
            }

            // Last resort: system picker, with the accessibility service tapping the remembered keyboard for the user
            val armed = !targetImeId.isNullOrBlank() &&
                PixelVoiceAccessibilityService.armAutoSelectTargetIme(
                    targetImeId = targetImeId,
                    targetLabel = resolveImeLabel(targetImeId)
                )
            Log.w("DxVoiceDiag", "returnToPreviousInputMethod fallback to picker (target=$targetImeId, a11yAutoSelect=$armed)")
            if (!armed) {
                // Without the accessibility service nobody can tap the picker for the user; tell them how to fix it
                runCatching {
                    val ctx = com.dx9901mk5.pixelvoiceime.ui.UiLocaleHelper.localizedContext(
                        this@PixelVoiceImeService,
                        app.prefs.config.value.uiLanguage
                    )
                    android.widget.Toast.makeText(
                        this@PixelVoiceImeService,
                        ctx.getString(com.dx9901mk5.pixelvoiceime.R.string.ime_return_need_a11y),
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                }
            }
            runCatching {
                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showInputMethodPicker()
            }
        }
    }

    private suspend fun awaitLeftOwnIme(): Boolean {
        repeat(6) {
            delay(60L)
            if (!PixelVoiceAccessibilityService.isOwnImeCurrentlyActive(this)) return true
        }
        return false
    }

    private fun resolveImeLabel(imeId: String): String {
        return runCatching {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            imm.enabledInputMethodList.firstOrNull { it.id == imeId }
                ?.loadLabel(packageManager)?.toString()
        }.getOrNull().orEmpty().ifBlank { app.prefs.config.value.previousImeLabel }
    }

    private fun isNonKeyboardHelperIme(id: String, pkg: String, label: String = ""): Boolean {
        return PixelVoiceAccessibilityService.isNonKeyboardHelperIme(
            ownPackageName = packageName,
            id = id,
            pkg = pkg,
            label = label
        )
    }

    private fun resolveTargetPreviousImeId(): String? {
        return runCatching {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            val enabled = imm.enabledInputMethodList
            val remembered = app.prefs.config.value.previousImeId
            val rememberedInfo = enabled.firstOrNull { it.id == remembered }
            if (rememberedInfo != null) {
                val rememberedLabel = runCatching {
                    rememberedInfo.loadLabel(packageManager).toString()
                }.getOrDefault("")
                if (!isNonKeyboardHelperIme(rememberedInfo.id, rememberedInfo.packageName, rememberedLabel)) {
                    return@runCatching rememberedInfo.id
                }
            }
            val candidates = enabled.filterNot { info ->
                val lbl = runCatching { info.loadLabel(packageManager).toString() }.getOrDefault("")
                isNonKeyboardHelperIme(info.id, info.packageName, lbl)
            }
            val preferred = candidates.firstOrNull {
                it.packageName == "com.google.android.inputmethod.latin"
            } ?: candidates.firstOrNull()
            if (preferred != null) {
                val lbl = runCatching { preferred.loadLabel(packageManager).toString() }.getOrDefault("")
                app.prefs.rememberPreviousIme(preferred.id, lbl)
                return@runCatching preferred.id
            }
            // The enabled list can still hide other keyboards (package visibility / OEM filtering).
            // Fall back to the remembered ID itself instead of giving up on switching back.
            val rememberedLabel = app.prefs.config.value.previousImeLabel
            if (remembered.isNotBlank() && !isNonKeyboardHelperIme(remembered, remembered.substringBefore('/'), rememberedLabel)) {
                Log.w("DxVoiceDiag", "resolveTargetPreviousImeId: remembered IME not in enabled list (size=${enabled.size}), using it directly")
                return@runCatching remembered
            }
            Log.w("DxVoiceDiag", "resolveTargetPreviousImeId: no target (enabled=${enabled.size}, remembered=${remembered.isNotBlank()})")
            null
        }.getOrNull()
    }

    private fun detectAndRememberOtherIme() {
        try {
            val curId = app.prefs.config.value.previousImeId
            val curLabel = app.prefs.config.value.previousImeLabel
            val needsRepair = curId.isBlank() || isNonKeyboardHelperIme(curId, curId.substringBefore('/'), curLabel)
            if (!needsRepair) return

            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            val enabled = imm.enabledInputMethodList
            val candidates = enabled.filterNot { info ->
                val lbl = runCatching { info.loadLabel(packageManager).toString() }.getOrDefault("")
                isNonKeyboardHelperIme(info.id, info.packageName, lbl)
            }
            val other = candidates.firstOrNull {
                it.packageName == "com.google.android.inputmethod.latin"
            } ?: candidates.firstOrNull()
            if (other != null) {
                val label = runCatching { other.loadLabel(packageManager).toString() }.getOrDefault("")
                app.prefs.rememberPreviousIme(other.id, label)
            }
        } catch (_: Exception) {
        }
    }

    private fun cycleTargetTranslation() {
        val cfg = app.prefs.config.value
        val order = LocalTranslator.cycleOrder(cfg.enabledTranslationTargets)
        val current = LocalTranslator.normalizeCode(cfg.targetTranslationLang)
        val idx = order.indexOf(current).let { if (it < 0) 0 else it }
        val next = order[(idx + 1) % order.size]
        app.prefs.update { it.copy(targetTranslationLang = next) }
    }

    private fun cycleActiveLanguage() {
        val enabled = app.modelManager.enabledLanguages.value.toList()
        if (enabled.size <= 1) return
        val current = app.prefs.config.value.activeLanguageTag
        val idx = enabled.indexOf(current)
        val next = enabled[(idx + 1) % enabled.size]
        app.prefs.update { it.copy(activeLanguageTag = next) }
        if (sessionState.value is VoiceSessionState.Listening) {
            startListeningSession()
        }
    }

    private fun performBackspace() {
        cancelAutoReturn()
        currentInputConnection?.deleteSurroundingText(1, 0)
    }

    private fun performEnterOrAction() {
        cancelAutoReturn()
        val ic = currentInputConnection ?: return
        val actionId = currentInputEditorInfo?.imeOptions?.and(EditorInfo.IME_MASK_ACTION)
            ?: EditorInfo.IME_ACTION_NONE
        if (actionId != EditorInfo.IME_ACTION_NONE && actionId != EditorInfo.IME_ACTION_UNSPECIFIED) {
            ic.performEditorAction(actionId)
        } else {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        }
    }

    private fun openSettingsActivity() {
        stopAllListening()
        cancelPendingJobs()
        val intent = Intent(this, SettingsActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
    }

    private fun openOfflineLanguagesSettings() {
        stopAllListening()
        cancelPendingJobs()
        val intent = Intent(this, SettingsActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(SettingsActivity.EXTRA_INITIAL_TAB, 1)
        }
        startActivity(intent)
    }

    private fun stopAllListening() {
        sessionOpenJob?.cancel()
        sessionOpenJob = null
        usingAudioCaptureEngine = false
        speechEngine.stop()
        audioCaptureEngine.stop()
        activeStreamingSession?.cancelAndRelease()
        activeStreamingSession = null
    }

    private fun cancelAutoReturn() {
        autoReturnJob?.cancel()
        autoReturnJob = null
    }

    private fun cancelPendingJobs() {
        sessionOpenJob?.cancel()
        sessionOpenJob = null
        activePolishJob?.cancel()
        activePolishJob = null
        livePreviewJob?.cancel()
        livePreviewJob = null
        warmupJob?.cancel()
        warmupJob = null
        clauseChainJob?.cancel()
        clauseChainJob = null
        streamedCloudClauses.clear()
        cancelAutoReturn()
    }

    private fun hasRecordAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun isPasswordField(info: EditorInfo?): Boolean {
        val inputType = info?.inputType ?: return false
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        val cls = inputType and InputType.TYPE_MASK_CLASS
        return (cls == InputType.TYPE_CLASS_TEXT && (
            variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            )) || (cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
    }

    override fun dump(
        fd: java.io.FileDescriptor,
        writer: java.io.PrintWriter,
        args: Array<out String>?
    ) {
        super.dump(fd, writer, args)
        runCatching {
            val snapshot = com.dx9901mk5.pixelvoiceime.diag.DiagnosticConfigProvider
                .buildSanitizedSnapshotJson(app)
            snapshot.put("runtimeSessionState", sessionState.value::class.java.simpleName)
            snapshot.put("runtimeUsingAudioCapture", usingAudioCaptureEngine)
            snapshot.put("runtimeUsingLocalSherpa", usingLocalSherpa)
            snapshot.put("runtimeStreamingXasrReady", app.localStreamingAsrEngine.isReadyForLanguage(app.prefs.config.value.activeLanguageTag))
            snapshot.put("runtimeNavBarOverlapDp", systemNavBarOverlapDp.value)
            writer.println("DxVoiceConfigSnapshot:")
            writer.println(snapshot.toString(2))
        }
    }
}
