package com.dx9901mk5.pixelvoiceime.asr

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import com.dx9901mk5.pixelvoiceime.data.NoiseFilterMode

/**
 * Wraps Android's SpeechRecognizer with offline-preference, partial result streaming,
 * and RMS amplitude callbacks for the IME waveform.
 */
class AndroidSpeechEngine(
    private val context: Context
) {
    interface Callbacks {
        fun onReady()
        fun onAmplitude(normalized: Float)
        fun onPartial(text: String)
        fun onFinal(text: String)

        /**
         * 一段話（說話停頓後）辨識完成。回傳 true 代表呼叫端已把這段定稿送進輸入框，
         * 引擎之後不再重複輸出（分段定稿，長句邊說邊定稿）。預設不處理。
         */
        fun onSegmentFinal(text: String): Boolean = false
        fun onError(code: Int, message: String)
    }

    /** 偏好詞（使用者的自定義詞彙）。只交給裝置端辨識器，避免傳到雲端服務。 */
    var onDeviceBiasingStrings: List<String> = emptyList()

    private var recognizer: SpeechRecognizer? = null
    private var lastPartial: String = ""
    private var lastPartialChangeAtMs: Long = 0L
    private val pauseBreakLengths = mutableListOf<Int>()
    private val accumulatedSegments = mutableListOf<String>()
    /** accumulatedSegments 中已被呼叫端分段定稿的前幾段（不再重複輸出）。 */
    private var committedSegmentCount = 0
    private var active: Boolean = false
    private var sessionActive: Boolean = false
    private var manualFinishRequested: Boolean = false
    private var currentCallbacks: Callbacks? = null
    private var finishRunnable: Runnable? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var noiseFilterMode: NoiseFilterMode = NoiseFilterMode.NORMAL
    private var ambientRmsCount: Int = 0
    private var ambientNoiseDb: Float = 0f
    private var peakUtteranceRmsDb: Float = -10f
    private var rmsCallbackReceived: Boolean = false
    private var attemptStartedAtMs: Long = 0L
    private var transientRetryCount: Int = 0
    @Volatile
    var lastBoundServiceComponent: String = "default"
        private set

    fun isAvailable(): Boolean {
        if (SpeechRecognizer.isRecognitionAvailable(context)) return true
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
    }

    /**
     * Returns true when the system default voice_recognition_service is a known CN OEM wakeup/assistant
     * service (e.g. vivo Copilot / XiaoAi / Breeno) AND no Google RecognitionService is installed.
     * In that case the IME should prefer local Sherpa-ONNX instead of fighting a broken OEM recognizer.
     */
    fun isSystemRecognizerNonGoogleOemOnly(): Boolean {
        val defaultService = getSystemDefaultRecognitionService()
        if (!isKnownProblematicOemService(defaultService)) return false
        return findGoogleRecognitionComponent() == null
    }

    /** 系統預設是陸版助理服務，或根本沒有 Google 辨識服務。 */
    fun needsGoogleSpeechSetup(): Boolean =
        isKnownProblematicOemService(getSystemDefaultRecognitionService()) ||
            findGoogleRecognitionComponent() == null

    fun isUsingNonGoogleOemService(): Boolean {
        return isKnownProblematicOemService(lastBoundServiceComponent)
    }

    private fun getSystemDefaultRecognitionService(): String {
        return runCatching {
            Settings.Secure.getString(context.contentResolver, "voice_recognition_service").orEmpty()
        }.getOrDefault("")
    }

    private fun isKnownProblematicOemService(componentOrPkg: String): Boolean {
        if (componentOrPkg.isBlank()) return false
        return PROBLEMATIC_OEM_PREFIXES.any { componentOrPkg.contains(it, ignoreCase = true) }
    }

    private fun findGoogleRecognitionComponent(): ComponentName? {
        return runCatching {
            val intent = Intent(RecognitionService.SERVICE_INTERFACE)
            val services = context.packageManager.queryIntentServices(intent, 0)
            for (preferredPkg in PREFERRED_GOOGLE_RECOGNIZER_PACKAGES) {
                val match = services.firstOrNull {
                    it.serviceInfo?.packageName.equals(preferredPkg, ignoreCase = true)
                }
                if (match?.serviceInfo != null) {
                    return@runCatching ComponentName(match.serviceInfo.packageName, match.serviceInfo.name)
                }
            }
            null
        }.getOrNull()
    }

    fun start(
        languageTag: String,
        preferOffline: Boolean,
        silenceTimeoutMs: Long,
        noiseFilterMode: NoiseFilterMode = NoiseFilterMode.NORMAL,
        callbacks: Callbacks
    ) {
        stop()
        this.noiseFilterMode = noiseFilterMode
        ambientRmsCount = 0
        ambientNoiseDb = 0f
        peakUtteranceRmsDb = -10f
        rmsCallbackReceived = false
        transientRetryCount = 0
        accumulatedSegments.clear()
        committedSegmentCount = 0
        manualFinishRequested = false
        sessionActive = true
        currentCallbacks = callbacks
        val canTryOnDevice = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        startInternal(
            languageTag = languageTag,
            preferOffline = preferOffline,
            silenceTimeoutMs = silenceTimeoutMs,
            forceStandardRecognizer = false,
            allowOnlineFallback = preferOffline || canTryOnDevice || !SpeechRecognizer.isRecognitionAvailable(context),
            callbacks = callbacks
        )
    }

    private fun cancelFinishTimer() {
        finishRunnable?.let { mainHandler.removeCallbacks(it) }
        finishRunnable = null
    }

    private fun destroyRecognizer() {
        try {
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Exception) {
        }
        recognizer = null
    }

    private fun flushAccumulated(callbacks: Callbacks) {
        cancelFinishTimer()
        sessionActive = false
        active = false
        destroyRecognizer()
        val joined = accumulatedSegments.drop(committedSegmentCount).joinToString("，").trim()
        val hadCommitted = committedSegmentCount > 0
        accumulatedSegments.clear()
        committedSegmentCount = 0
        committedSegmentCount = 0
        lastPartial = ""
        pauseBreakLengths.clear()
        if (joined.isNotBlank() || hadCommitted) {
            callbacks.onFinal(joined)
        } else {
            callbacks.onError(SpeechRecognizer.ERROR_NO_MATCH, "沒有辨識到文字")
        }
    }

    private fun startInternal(
        languageTag: String,
        preferOffline: Boolean,
        silenceTimeoutMs: Long,
        forceStandardRecognizer: Boolean,
        allowOnlineFallback: Boolean,
        callbacks: Callbacks
    ) {
        if (!sessionActive) return
        destroyRecognizer()
        if (!isAvailable()) {
            sessionActive = false
            callbacks.onError(SpeechRecognizer.ERROR_CLIENT, "此裝置未安裝系統語音辨識服務")
            return
        }

        lastPartial = ""
        lastPartialChangeAtMs = 0L
        pauseBreakLengths.clear()
        attemptStartedAtMs = System.currentTimeMillis()
        active = true

        val defaultService = getSystemDefaultRecognitionService()
        val isProblematicOem = isKnownProblematicOemService(defaultService)
        val bypassOemGoogleComponent = if (isProblematicOem) {
            findGoogleRecognitionComponent()
        } else {
            null
        }
        // Prefer Android 12+ OnDeviceSpeechRecognizer (same low-latency local streaming engine used by Gboard)
        // whenever available on non-broken OEM setups; falls back automatically to standard recognizer if
        // the device lacks an on-device model for the requested language.
        val useOnDevice = !forceStandardRecognizer &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context) &&
            (!isProblematicOem || bypassOemGoogleComponent == null)

        val sr = if (useOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            lastBoundServiceComponent = "on_device"
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else if (bypassOemGoogleComponent != null) {
            lastBoundServiceComponent = bypassOemGoogleComponent.flattenToShortString()
            Log.i(
                "DxVoiceDiag",
                "Bypassing OEM recognizer ($defaultService) -> binding Google recognizer ($lastBoundServiceComponent)"
            )
            runCatching {
                SpeechRecognizer.createSpeechRecognizer(context, bypassOemGoogleComponent)
            }.getOrElse {
                lastBoundServiceComponent = defaultService.ifBlank { "default" }
                SpeechRecognizer.createSpeechRecognizer(context)
            }
        } else {
            lastBoundServiceComponent = defaultService.ifBlank { "default" }
            SpeechRecognizer.createSpeechRecognizer(context)
        }
        recognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (active) callbacks.onReady()
            }

            override fun onBeginningOfSpeech() {
                if (!active || !sessionActive) return
                cancelFinishTimer()
            }

            override fun onRmsChanged(rmsdB: Float) {
                if (!active) return
                rmsCallbackReceived = true
                // Min-tracking ambient noise floor so immediate user speech cannot inflate baseline
                if (ambientRmsCount < 5 && lastPartial.isBlank()) {
                    ambientNoiseDb = if (ambientRmsCount == 0) {
                        rmsdB.coerceAtMost(2.5f)
                    } else {
                        minOf(ambientNoiseDb, rmsdB).coerceIn(-2f, 2.5f)
                    }
                    ambientRmsCount++
                }
                if (rmsdB > peakUtteranceRmsDb) {
                    peakUtteranceRmsDb = rmsdB
                }
                // rmsdB typically ranges from -2 to 10
                val norm = ((rmsdB + 2f) / 12f).coerceIn(0.05f, 1f)
                callbacks.onAmplitude(norm)
            }

            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() = Unit

            override fun onError(error: Int) {
                if (!active || !sessionActive) return
                active = false
                if (allowOnlineFallback &&
                    (error == 11 || error == 12 || error == 13 ||
                        error == SpeechRecognizer.ERROR_CLIENT ||
                        error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) &&
                    SpeechRecognizer.isRecognitionAvailable(context)
                ) {
                    destroyRecognizer()
                    mainHandler.post {
                        startInternal(
                            languageTag = languageTag,
                            preferOffline = false,
                            silenceTimeoutMs = silenceTimeoutMs,
                            forceStandardRecognizer = true,
                            allowOnlineFallback = false,
                            callbacks = callbacks
                        )
                    }
                    return
                }
                // If we already captured partial speech and hit speech-timeout/no-match, rescue it!
                if (lastPartial.isNotBlank() &&
                    (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                ) {
                    accumulatedSegments.add(applyPauseCommas(lastPartial))
                    lastPartial = ""
                    pauseBreakLengths.clear()
                    flushAccumulated(callbacks)
                    return
                }
                if (accumulatedSegments.isNotEmpty() &&
                    (error == SpeechRecognizer.ERROR_NO_MATCH ||
                        error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                        error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                        error == SpeechRecognizer.ERROR_CLIENT ||
                        error == 10 ||
                        error == 11)
                ) {
                    if (manualFinishRequested || finishRunnable == null) {
                        flushAccumulated(callbacks)
                    } else {
                        destroyRecognizer()
                        val retryDelay = if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == 11) 200L else 80L
                        mainHandler.postDelayed({
                            if (sessionActive && !manualFinishRequested && finishRunnable != null) {
                                startInternal(
                                    languageTag = languageTag,
                                    preferOffline = preferOffline,
                                    silenceTimeoutMs = silenceTimeoutMs,
                                    forceStandardRecognizer = forceStandardRecognizer,
                                    allowOnlineFallback = allowOnlineFallback,
                                    callbacks = callbacks
                                )
                            }
                        }, retryDelay)
                    }
                    return
                }
                if (accumulatedSegments.isNotEmpty()) {
                    flushAccumulated(callbacks)
                    return
                }
                // Auto-retry once on transient mic-handoff / recognizer-busy / rapid spurious timeout right after IME switch
                val elapsedSinceStart = System.currentTimeMillis() - attemptStartedAtMs
                val isTransientStartupErr = (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                    error == SpeechRecognizer.ERROR_CLIENT ||
                    error == SpeechRecognizer.ERROR_AUDIO ||
                    error == 11 ||
                    ((error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) && elapsedSinceStart < 1500L))
                if (isTransientStartupErr && transientRetryCount < 1 && !manualFinishRequested) {
                    transientRetryCount++
                    destroyRecognizer()
                    mainHandler.postDelayed({
                        if (sessionActive && !manualFinishRequested) {
                            startInternal(
                                languageTag = languageTag,
                                preferOffline = false,
                                silenceTimeoutMs = silenceTimeoutMs,
                                forceStandardRecognizer = true,
                                allowOnlineFallback = false,
                                callbacks = callbacks
                            )
                        }
                    }, 260L)
                    return
                }
                sessionActive = false
                cancelFinishTimer()
                val msg = when (error) {
                    SpeechRecognizer.ERROR_AUDIO -> "麥克風收音異常"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "尚未授予麥克風權限"
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "網路連線逾時（請下載離線語音包或檢查網路）"
                    SpeechRecognizer.ERROR_NO_MATCH -> "沒有偵測到清晰語音"
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "等待說話逾時"
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "語音辨識服務忙碌中"
                    11 -> "系統語音服務連線中斷"
                    12, 13 -> "系統語音不支援此離線語系，請連網或檢查系統語音包"
                    else -> "語音辨識錯誤 ($error)"
                }
                callbacks.onError(error, msg)
            }

            override fun onResults(results: Bundle?) {
                if (!active || !sessionActive) return
                active = false
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val best = matches?.firstOrNull()?.trim().orEmpty().ifBlank { lastPartial }
                val passedNearFieldGate = passesNearFieldRmsGate()
                val withPauses = if (passedNearFieldGate) applyPauseCommas(best) else ""
                lastPartial = ""
                pauseBreakLengths.clear()
                peakUtteranceRmsDb = -10f
                if (withPauses.isNotBlank()) {
                    accumulatedSegments.add(withPauses)
                }

                if (manualFinishRequested || silenceTimeoutMs < 2000L) {
                    flushAccumulated(callbacks)
                    return
                }

                if (withPauses.isNotBlank() && callbacks.onSegmentFinal(withPauses)) {
                    committedSegmentCount = accumulatedSegments.size
                } else if (accumulatedSegments.size > committedSegmentCount) {
                    callbacks.onPartial(accumulatedSegments.drop(committedSegmentCount).joinToString("，") + "，")
                }

                cancelFinishTimer()
                // Short continuation window: text is already visible as composing text, so finalize quickly
                // (was 700–1200 ms, which made output feel much slower than Gboard).
                val continuationWindowMs = (silenceTimeoutMs / 4L).coerceIn(350L, 650L)
                val timer = Runnable {
                    if (sessionActive) {
                        flushAccumulated(callbacks)
                    }
                }
                finishRunnable = timer
                mainHandler.postDelayed(timer, continuationWindowMs)

                mainHandler.postDelayed({
                    if (sessionActive && !manualFinishRequested && finishRunnable != null) {
                        startInternal(
                            languageTag = languageTag,
                            preferOffline = preferOffline,
                            silenceTimeoutMs = silenceTimeoutMs,
                            forceStandardRecognizer = forceStandardRecognizer,
                            allowOnlineFallback = allowOnlineFallback,
                            callbacks = callbacks
                        )
                    }
                }, 90L)
            }

            override fun onPartialResults(partialResults: Bundle?) {
                if (!active || !sessionActive) return
                if (!passesNearFieldRmsGate()) return
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val text = matches?.firstOrNull()?.trim().orEmpty()
                if (text.isNotBlank()) {
                    cancelFinishTimer()
                    val now = System.currentTimeMillis()
                    if (lastPartial.length >= MIN_CHARS_BEFORE_PAUSE_COMMA &&
                        text.length > lastPartial.length &&
                        text != lastPartial &&
                        lastPartialChangeAtMs > 0L &&
                        now - lastPartialChangeAtMs >= PAUSE_COMMA_THRESHOLD_MS
                    ) {
                        val lastCh = lastPartial.last()
                        val prevBreak = pauseBreakLengths.lastOrNull() ?: 0
                        if (lastCh !in setOf('，', '。', '？', '！', ',', '.', '?', '!', '；', ';') &&
                            lastPartial.length - prevBreak >= MIN_CHARS_BETWEEN_PAUSE_COMMAS
                        ) {
                            pauseBreakLengths.add(lastPartial.length)
                        }
                    }
                    if (text != lastPartial) {
                        lastPartialChangeAtMs = now
                    }
                    lastPartial = text
                    val pending = accumulatedSegments.drop(committedSegmentCount)
                    val prefix = if (pending.isEmpty()) {
                        ""
                    } else {
                        pending.joinToString("，") + "，"
                    }
                    callbacks.onPartial(prefix + text)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOffline)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                putExtra(
                    RecognizerIntent.EXTRA_ENABLE_FORMATTING,
                    RecognizerIntent.FORMATTING_OPTIMIZE_LATENCY
                )
            }
            if (useOnDevice &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                onDeviceBiasingStrings.isNotEmpty()
            ) {
                putStringArrayListExtra(
                    RecognizerIntent.EXTRA_BIASING_STRINGS,
                    ArrayList(onDeviceBiasingStrings)
                )
            }
            val srSilenceMs = silenceTimeoutMs.coerceIn(1000L, 1800L)
            // No EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS: forcing a 3 s minimum delayed every short phrase.
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                srSilenceMs
            )
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                (srSilenceMs - 300L).coerceAtLeast(800L)
            )
        }
        sr.startListening(intent)
    }

    private fun passesNearFieldRmsGate(): Boolean {
        if (!rmsCallbackReceived) return true
        return when (noiseFilterMode) {
            NoiseFilterMode.NORMAL -> true
            NoiseFilterMode.NOISY -> peakUtteranceRmsDb >= maxOf(ambientNoiseDb + 0.8f, 0.5f)
            NoiseFilterMode.NEAR_FIELD -> peakUtteranceRmsDb >= maxOf(ambientNoiseDb + 1.6f, 1.8f)
        }
    }

    private fun applyPauseCommas(text: String): String {
        if (text.isBlank() || pauseBreakLengths.isEmpty()) return text
        val punctSet = setOf('，', '。', '？', '！', ',', '.', '?', '!', '；', ';', '、')
        val sb = StringBuilder(text)
        var offset = 0
        var lastInsertedIdx = -MIN_CHARS_BETWEEN_PAUSE_COMMAS
        for (rawIdx in pauseBreakLengths.distinct().sorted()) {
            val idx = rawIdx + offset
            if (idx < MIN_CHARS_BEFORE_PAUSE_COMMA || idx > sb.length - 2) continue
            if (idx - lastInsertedIdx < MIN_CHARS_BETWEEN_PAUSE_COMMAS) continue
            val recentWindowStart = (idx - MIN_CHARS_BETWEEN_PAUSE_COMMAS).coerceAtLeast(0)
            if ((recentWindowStart until idx).any { sb[it] in punctSet }) continue
            val prev = sb[idx - 1]
            val next = sb[idx]
            if (prev !in punctSet && next !in punctSet && !prev.isWhitespace()) {
                val isCjkBoundary = prev.code > 127 || next.code > 127
                if (isCjkBoundary) {
                    if (next.isWhitespace()) {
                        sb.setCharAt(idx, '，')
                        lastInsertedIdx = idx
                    } else {
                        sb.insert(idx, '，')
                        lastInsertedIdx = idx
                        offset++
                    }
                }
            }
        }
        return sb.toString()
    }

    fun finishListening() {
        if (!sessionActive) return
        manualFinishRequested = true
        if (active) {
            try {
                recognizer?.stopListening()
            } catch (_: Exception) {
                currentCallbacks?.let { flushAccumulated(it) }
            }
        } else {
            currentCallbacks?.let { flushAccumulated(it) }
        }
    }

    fun stop() {
        sessionActive = false
        active = false
        manualFinishRequested = false
        cancelFinishTimer()
        mainHandler.removeCallbacksAndMessages(null)
        accumulatedSegments.clear()
        committedSegmentCount = 0
        currentCallbacks = null
        destroyRecognizer()
    }

    companion object {
        // Require a genuine >1s human clause pause so normal speech cadence or ASR stream jitter
        // never fragments phrases with premature commas (e.g. "似乎，有，別的問題").
        private const val PAUSE_COMMA_THRESHOLD_MS = 1050L
        private const val MIN_CHARS_BEFORE_PAUSE_COMMA = 3
        private const val MIN_CHARS_BETWEEN_PAUSE_COMMAS = 3
        private val PREFERRED_GOOGLE_RECOGNIZER_PACKAGES = listOf(
            "com.google.android.tts",
            "com.google.android.as",
            "com.google.android.googlequicksearchbox"
        )
        private val PROBLEMATIC_OEM_PREFIXES = listOf(
            "com.vivo.ai.copilot",
            "com.bbk.voice",
            "com.heytap.speechassist",
            "com.coloros.speechassist",
            "com.miui.voiceassist",
            "com.huawei.vassistant",
            "com.hihonor.magicvoice",
            "com.arlosoft.macrodroid"
        )
    }
}
