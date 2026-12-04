package com.dx9901mk5.pixelvoiceime.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class PolishMode {
    FAST_TEXT,
    AUDIO_MULTIMODAL,
    OPENAI_COMPATIBLE
}

enum class AppThemeMode {
    DYNAMIC_PIXEL,
    ORANGE_CHARCOAL
}

enum class AppUiLanguage(val code: String) {
    SYSTEM("system"),
    ZH_TW("zh-TW"),
    ZH_CN("zh-CN"),
    EN("en"),
    JA("ja")
}

enum class NoiseFilterMode {
    NORMAL,
    NOISY,
    NEAR_FIELD
}

data class VoiceImeConfig(
    val autoListenOnStart: Boolean = true,
    val autoReturnToPreviousIme: Boolean = true,
    val autoReturnDelayMs: Long = 2500L,
    val silenceTimeoutMs: Long = 3000L,
    val noSpeechTimeoutMs: Long = 8000L,
    val geminiPolishEnabled: Boolean = true,
    val polishMode: PolishMode = PolishMode.FAST_TEXT,
    val autoPunctuation: Boolean = true,
    val removeFillerWords: Boolean = true,
    val includeSurroundingContext: Boolean = true,
    val localTaiwanTypoFixEnabled: Boolean = true,
    val localLlmEnabled: Boolean = false,
    val activeLanguageTag: String = "zh-TW",
    val targetTranslationLang: String = "",
    val enabledTranslationTargets: String = "zh-TW,zh-CN,en",
    val onlinePolishOverrides: String = "",
    /** 本地修潤／翻譯引擎：qwen（預設）或 gemma，二選一。 */
    val localLlmEngine: String = "qwen",
    val customAsrEndpoint: String = "https://api.groq.com/openai/v1",
    val customAsrModel: String = "whisper-large-v3-turbo",
    val customAsrApiKey: String = "",
    val customLlmEnabled: Boolean = false,
    val customLlmEndpoint: String = "https://api.deepseek.com/v1",
    val customLlmModel: String = "deepseek-chat",
    val customLlmApiKey: String = "",
    val githubRepoUrl: String = DEFAULT_GITHUB_REPO,
    val autoUpdateEnabled: Boolean = true,
    val previousImeId: String = "",
    val previousImeLabel: String = "",
    val appThemeMode: AppThemeMode = AppThemeMode.DYNAMIC_PIXEL,
    val floatingBallEnabled: Boolean = false,
    val floatingBallAlpha: Float = 0.85f,
    val floatingBallOuterX: Int = 40,
    val floatingBallOuterY: Int = 420,
    val floatingBallInnerX: Int = 60,
    val floatingBallInnerY: Int = 520,
    /** 懸浮球原本有開，但因無障礙關閉而被自動關掉；無障礙開回時據此自動開回。 */
    val floatingBallAutoDisabled: Boolean = false,
    /** 使用者勾選「不再自動顯示」懸浮球與無障礙說明。 */
    val floatingA11yNoticeDismissed: Boolean = false,
    /** 陸版手機的 Google 語音引導已看過（不再自動跳出）。 */
    val chinaRomGuideSeen: Boolean = false,
    val backupDeviceName: String = Build.MODEL ?: "DxVoice-IME",
    val backupTreeUri: String = "",
    val uiLanguage: AppUiLanguage = AppUiLanguage.SYSTEM,
    val noiseFilterMode: NoiseFilterMode = NoiseFilterMode.NORMAL,
    val hardwareNoiseReduction: Boolean = true,
    val voiceprintLockEnabled: Boolean = false,
    val voiceprintThreshold: Float = 0.50f,
    val imeBottomLiftDp: Int = 16,
    val liveStreamingPreviewEnabled: Boolean = true,
    val dismissedXasrUpgradePrompt: Boolean = false
) {
    companion object {
        const val DEFAULT_GITHUB_REPO = "https://github.com/dx9901mk5/DxVoice-IME"
        private const val LEGACY_GITHUB_REPO = "https://github.com/dx9901mk5/PixelVoice-IME"
        fun normalizeRepoUrl(raw: String?): String {
            val trimmed = raw?.trim().orEmpty()
            return if (trimmed.isBlank() || trimmed.equals(LEGACY_GITHUB_REPO, ignoreCase = true)) {
                DEFAULT_GITHUB_REPO
            } else {
                trimmed
            }
        }
    }
}

class VoiceImePrefs(context: Context) {

    private val ownPackageName: String = context.applicationContext.packageName
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(load())
    val config: StateFlow<VoiceImeConfig> = _config.asStateFlow()

    init {
        resetModelSettingsOnceForV3435()
    }

    /**
     * v3.4.35 第一次啟動：模型類功能（雲端／本地修潤、翻譯、聲紋鎖）一律關閉並回到預設值，
     * 保留自動標點。API Key、端點網址、詞庫與已下載的語音包不受影響。
     */
    private fun resetModelSettingsOnceForV3435() {
        if (prefs.getBoolean(KEY_RESET_MODELS_3435, false)) return
        val defaults = VoiceImeConfig()
        update {
            it.copy(
                geminiPolishEnabled = false,
                polishMode = defaults.polishMode,
                localLlmEnabled = false,
                customLlmEnabled = false,
                targetTranslationLang = "",
                autoPunctuation = true,
                removeFillerWords = defaults.removeFillerWords,
                includeSurroundingContext = defaults.includeSurroundingContext,
                localTaiwanTypoFixEnabled = defaults.localTaiwanTypoFixEnabled,
                liveStreamingPreviewEnabled = defaults.liveStreamingPreviewEnabled,
                voiceprintLockEnabled = false,
                voiceprintThreshold = defaults.voiceprintThreshold
            )
        }
        prefs.edit().putBoolean(KEY_RESET_MODELS_3435, true).apply()
    }

    private fun load(): VoiceImeConfig {
        val modeName = prefs.getString(KEY_POLISH_MODE, PolishMode.FAST_TEXT.name)
        val polishMode = runCatching { PolishMode.valueOf(modeName ?: "") }
            .getOrDefault(PolishMode.FAST_TEXT)
        val themeName = prefs.getString(KEY_THEME_MODE, AppThemeMode.DYNAMIC_PIXEL.name)
        val themeMode = runCatching { AppThemeMode.valueOf(themeName ?: "") }
            .getOrDefault(AppThemeMode.DYNAMIC_PIXEL)
        val uiLangName = prefs.getString(KEY_UI_LANGUAGE, AppUiLanguage.SYSTEM.name)
        val uiLanguage = runCatching { AppUiLanguage.valueOf(uiLangName ?: "") }
            .getOrDefault(AppUiLanguage.SYSTEM)
        val noiseModeName = prefs.getString(KEY_NOISE_FILTER_MODE, NoiseFilterMode.NORMAL.name)
        val noiseFilterMode = runCatching { NoiseFilterMode.valueOf(noiseModeName ?: "") }
            .getOrDefault(NoiseFilterMode.NORMAL)
        val rawSilence = prefs.getLong(KEY_SILENCE_TIMEOUT, 3000L)
        val silenceTimeoutMs = if (rawSilence < 2500L) 3000L else rawSilence
        val rawDelay = prefs.getLong(KEY_AUTO_RETURN_DELAY, 2500L)
        val migratedDelay = if (rawDelay < 1800L) {
            prefs.edit()
                .putLong(KEY_AUTO_RETURN_DELAY, 2500L)
                .putBoolean(KEY_MIGRATED_DELAY_2500, true)
                .apply()
            2500L
        } else {
            rawDelay
        }
        val rawPrevImeId = prefs.getString(KEY_PREV_IME_ID, "") ?: ""
        val rawPrevImeLabel = prefs.getString(KEY_PREV_IME_LABEL, "") ?: ""
        val sanitizedPrevIme = if (rawPrevImeId.isNotBlank() &&
            com.dx9901mk5.pixelvoiceime.ime.PixelVoiceAccessibilityService.isNonKeyboardHelperIme(
                ownPackageName = ownPackageName,
                id = rawPrevImeId,
                label = rawPrevImeLabel
            )
        ) {
            // Self-heal legacy persisted Autofill / Voice helper IME IDs from <= v3.4.27
            prefs.edit()
                .putString(KEY_PREV_IME_ID, "")
                .putString(KEY_PREV_IME_LABEL, "")
                .apply()
            "" to ""
        } else {
            rawPrevImeId to rawPrevImeLabel
        }
        return VoiceImeConfig(
            autoListenOnStart = prefs.getBoolean(KEY_AUTO_LISTEN, true),
            autoReturnToPreviousIme = prefs.getBoolean(KEY_AUTO_RETURN, true),
            autoReturnDelayMs = migratedDelay,
            silenceTimeoutMs = silenceTimeoutMs,
            noSpeechTimeoutMs = prefs.getLong(KEY_NO_SPEECH_TIMEOUT, 8000L).coerceAtLeast(8000L),
            geminiPolishEnabled = prefs.getBoolean(KEY_GEMINI_POLISH, true),
            polishMode = polishMode,
            autoPunctuation = prefs.getBoolean(KEY_AUTO_PUNCTUATION, true),
            removeFillerWords = prefs.getBoolean(KEY_REMOVE_FILLERS, true),
            includeSurroundingContext = prefs.getBoolean(KEY_INCLUDE_CONTEXT, true),
            localTaiwanTypoFixEnabled = prefs.getBoolean(KEY_LOCAL_TYPO_FIX, true),
            localLlmEnabled = prefs.getBoolean(KEY_LOCAL_LLM_ENABLED, false),
            activeLanguageTag = prefs.getString(KEY_ACTIVE_LANG, "zh-TW") ?: "zh-TW",
            targetTranslationLang = prefs.getString(KEY_TARGET_TRANSLATION, "") ?: "",
            enabledTranslationTargets = prefs.getString(KEY_TRANSLATION_TARGETS, "zh-TW,zh-CN,en") ?: "zh-TW,zh-CN,en",
            onlinePolishOverrides = prefs.getString(KEY_ONLINE_POLISH_OVERRIDES, "") ?: "",
            localLlmEngine = prefs.getString(KEY_LOCAL_LLM_ENGINE, "qwen") ?: "qwen",
            customAsrEndpoint = prefs.getString(KEY_CUSTOM_ASR_ENDPOINT, "https://api.groq.com/openai/v1")
                ?.ifBlank { "https://api.groq.com/openai/v1" } ?: "https://api.groq.com/openai/v1",
            customAsrModel = prefs.getString(KEY_CUSTOM_ASR_MODEL, "whisper-large-v3-turbo")
                ?.ifBlank { "whisper-large-v3-turbo" } ?: "whisper-large-v3-turbo",
            customAsrApiKey = prefs.getString(KEY_CUSTOM_ASR_KEY, "") ?: "",
            customLlmEnabled = prefs.getBoolean(KEY_CUSTOM_LLM_ENABLED, false),
            customLlmEndpoint = prefs.getString(KEY_CUSTOM_LLM_ENDPOINT, "https://api.deepseek.com/v1")
                ?.ifBlank { "https://api.deepseek.com/v1" } ?: "https://api.deepseek.com/v1",
            customLlmModel = prefs.getString(KEY_CUSTOM_LLM_MODEL, "deepseek-chat")
                ?.ifBlank { "deepseek-chat" } ?: "deepseek-chat",
            customLlmApiKey = prefs.getString(KEY_CUSTOM_LLM_KEY, "") ?: "",
            githubRepoUrl = VoiceImeConfig.normalizeRepoUrl(prefs.getString(KEY_GITHUB_REPO, VoiceImeConfig.DEFAULT_GITHUB_REPO)),
            autoUpdateEnabled = prefs.getBoolean(KEY_AUTO_UPDATE, true),
            previousImeId = sanitizedPrevIme.first,
            previousImeLabel = sanitizedPrevIme.second,
            appThemeMode = themeMode,
            floatingBallEnabled = prefs.getBoolean(KEY_FLOATING_BALL_ENABLED, false),
            floatingBallAlpha = prefs.getFloat(KEY_FLOATING_BALL_ALPHA, 0.85f).coerceIn(0.25f, 1.0f),
            floatingBallOuterX = prefs.getInt(KEY_FLOATING_OUTER_X, 40),
            floatingBallOuterY = prefs.getInt(KEY_FLOATING_OUTER_Y, 420),
            floatingBallInnerX = prefs.getInt(KEY_FLOATING_INNER_X, 60),
            floatingBallInnerY = prefs.getInt(KEY_FLOATING_INNER_Y, 520),
            floatingBallAutoDisabled = prefs.getBoolean(KEY_FLOATING_AUTO_DISABLED, false),
            floatingA11yNoticeDismissed = prefs.getBoolean(KEY_FLOATING_A11Y_NOTICE_DISMISSED, false),
            chinaRomGuideSeen = prefs.getBoolean(KEY_CHINA_ROM_GUIDE_SEEN, false),
            backupDeviceName = prefs.getString(KEY_BACKUP_DEVICE_NAME, Build.MODEL ?: "DxVoice-IME")
                ?.ifBlank { Build.MODEL ?: "DxVoice-IME" } ?: "DxVoice-IME",
            backupTreeUri = prefs.getString(KEY_BACKUP_TREE_URI, "") ?: "",
            uiLanguage = uiLanguage,
            noiseFilterMode = noiseFilterMode,
            hardwareNoiseReduction = prefs.getBoolean(KEY_HARDWARE_NR, true),
            voiceprintLockEnabled = prefs.getBoolean(KEY_VOICEPRINT_LOCK, false),
            voiceprintThreshold = prefs.getFloat(KEY_VOICEPRINT_THRESHOLD, 0.50f).coerceIn(0.35f, 0.75f),
            imeBottomLiftDp = prefs.getInt(KEY_IME_BOTTOM_LIFT_DP, 16).coerceIn(0, 80),
            liveStreamingPreviewEnabled = prefs.getBoolean(KEY_LIVE_STREAMING_PREVIEW, true),
            dismissedXasrUpgradePrompt = prefs.getBoolean(KEY_DISMISSED_XASR_UPGRADE_PROMPT, false)
        )
    }

    fun update(transform: (VoiceImeConfig) -> VoiceImeConfig) {
        val updated = transform(_config.value)
        prefs.edit()
            .putBoolean(KEY_AUTO_LISTEN, updated.autoListenOnStart)
            .putBoolean(KEY_AUTO_RETURN, updated.autoReturnToPreviousIme)
            .putLong(KEY_AUTO_RETURN_DELAY, updated.autoReturnDelayMs)
            .putLong(KEY_SILENCE_TIMEOUT, updated.silenceTimeoutMs)
            .putLong(KEY_NO_SPEECH_TIMEOUT, updated.noSpeechTimeoutMs)
            .putBoolean(KEY_GEMINI_POLISH, updated.geminiPolishEnabled)
            .putString(KEY_POLISH_MODE, updated.polishMode.name)
            .putBoolean(KEY_AUTO_PUNCTUATION, updated.autoPunctuation)
            .putBoolean(KEY_REMOVE_FILLERS, updated.removeFillerWords)
            .putBoolean(KEY_INCLUDE_CONTEXT, updated.includeSurroundingContext)
            .putBoolean(KEY_LOCAL_TYPO_FIX, updated.localTaiwanTypoFixEnabled)
            .putBoolean(KEY_LOCAL_LLM_ENABLED, updated.localLlmEnabled)
            .putString(KEY_ACTIVE_LANG, updated.activeLanguageTag)
            .putString(KEY_TARGET_TRANSLATION, updated.targetTranslationLang)
            .putString(KEY_TRANSLATION_TARGETS, updated.enabledTranslationTargets)
            .putString(KEY_ONLINE_POLISH_OVERRIDES, updated.onlinePolishOverrides)
            .putString(KEY_LOCAL_LLM_ENGINE, updated.localLlmEngine)
            .putString(KEY_CUSTOM_ASR_ENDPOINT, updated.customAsrEndpoint)
            .putString(KEY_CUSTOM_ASR_MODEL, updated.customAsrModel)
            .putString(KEY_CUSTOM_ASR_KEY, updated.customAsrApiKey)
            .putBoolean(KEY_CUSTOM_LLM_ENABLED, updated.customLlmEnabled)
            .putString(KEY_CUSTOM_LLM_ENDPOINT, updated.customLlmEndpoint)
            .putString(KEY_CUSTOM_LLM_MODEL, updated.customLlmModel)
            .putString(KEY_CUSTOM_LLM_KEY, updated.customLlmApiKey)
            .putString(KEY_GITHUB_REPO, updated.githubRepoUrl)
            .putBoolean(KEY_AUTO_UPDATE, updated.autoUpdateEnabled)
            .putString(KEY_PREV_IME_ID, updated.previousImeId)
            .putString(KEY_PREV_IME_LABEL, updated.previousImeLabel)
            .putString(KEY_THEME_MODE, updated.appThemeMode.name)
            .putBoolean(KEY_FLOATING_BALL_ENABLED, updated.floatingBallEnabled)
            .putFloat(KEY_FLOATING_BALL_ALPHA, updated.floatingBallAlpha)
            .putInt(KEY_FLOATING_OUTER_X, updated.floatingBallOuterX)
            .putInt(KEY_FLOATING_OUTER_Y, updated.floatingBallOuterY)
            .putInt(KEY_FLOATING_INNER_X, updated.floatingBallInnerX)
            .putInt(KEY_FLOATING_INNER_Y, updated.floatingBallInnerY)
            .putBoolean(KEY_FLOATING_AUTO_DISABLED, updated.floatingBallAutoDisabled)
            .putBoolean(KEY_FLOATING_A11Y_NOTICE_DISMISSED, updated.floatingA11yNoticeDismissed)
            .putBoolean(KEY_CHINA_ROM_GUIDE_SEEN, updated.chinaRomGuideSeen)
            .putString(KEY_BACKUP_DEVICE_NAME, updated.backupDeviceName)
            .putString(KEY_BACKUP_TREE_URI, updated.backupTreeUri)
            .putString(KEY_UI_LANGUAGE, updated.uiLanguage.name)
            .putString(KEY_NOISE_FILTER_MODE, updated.noiseFilterMode.name)
            .putBoolean(KEY_HARDWARE_NR, updated.hardwareNoiseReduction)
            .putBoolean(KEY_VOICEPRINT_LOCK, updated.voiceprintLockEnabled)
            .putFloat(KEY_VOICEPRINT_THRESHOLD, updated.voiceprintThreshold)
            .putInt(KEY_IME_BOTTOM_LIFT_DP, updated.imeBottomLiftDp.coerceIn(0, 80))
            .putBoolean(KEY_LIVE_STREAMING_PREVIEW, updated.liveStreamingPreviewEnabled)
            .putBoolean(KEY_DISMISSED_XASR_UPGRADE_PROMPT, updated.dismissedXasrUpgradePrompt)
            .apply()
        _config.value = updated
    }

    fun rememberPreviousIme(id: String, label: String) {
        if (id.isBlank()) return
        if (com.dx9901mk5.pixelvoiceime.ime.PixelVoiceAccessibilityService.isNonKeyboardHelperIme(
                ownPackageName = ownPackageName,
                id = id,
                label = label
            )
        ) {
            return
        }
        update { it.copy(previousImeId = id, previousImeLabel = label) }
    }

    companion object {
        private const val PREFS_NAME = "pixelvoice_ime_prefs"
        private const val KEY_AUTO_LISTEN = "auto_listen_on_start"
        private const val KEY_AUTO_RETURN = "auto_return_prev_ime"
        private const val KEY_AUTO_RETURN_DELAY = "auto_return_delay_ms"
        private const val KEY_MIGRATED_DELAY_2500 = "migrated_auto_return_delay_2500"
        private const val KEY_SILENCE_TIMEOUT = "silence_timeout_ms"
        private const val KEY_NO_SPEECH_TIMEOUT = "no_speech_timeout_ms"
        private const val KEY_GEMINI_POLISH = "gemini_polish_enabled"
        private const val KEY_POLISH_MODE = "polish_mode"
        private const val KEY_AUTO_PUNCTUATION = "auto_punctuation"
        private const val KEY_REMOVE_FILLERS = "remove_fillers"
        private const val KEY_INCLUDE_CONTEXT = "include_context"
        private const val KEY_LOCAL_TYPO_FIX = "local_taiwan_typo_fix"
        private const val KEY_LOCAL_LLM_ENABLED = "local_llm_enabled"
        private const val KEY_ACTIVE_LANG = "active_language_tag"
        private const val KEY_TARGET_TRANSLATION = "target_translation_lang"
        private const val KEY_TRANSLATION_TARGETS = "enabled_translation_targets"
        private const val KEY_ONLINE_POLISH_OVERRIDES = "online_polish_overrides"
        private const val KEY_LOCAL_LLM_ENGINE = "local_llm_engine"
        private const val KEY_CUSTOM_ASR_ENDPOINT = "custom_asr_endpoint"
        private const val KEY_CUSTOM_ASR_MODEL = "custom_asr_model"
        private const val KEY_CUSTOM_ASR_KEY = "custom_asr_key"
        private const val KEY_CUSTOM_LLM_ENABLED = "custom_llm_enabled"
        private const val KEY_CUSTOM_LLM_ENDPOINT = "custom_llm_endpoint"
        private const val KEY_CUSTOM_LLM_MODEL = "custom_llm_model"
        private const val KEY_CUSTOM_LLM_KEY = "custom_llm_key"
        private const val KEY_GITHUB_REPO = "github_repo_url"
        private const val KEY_AUTO_UPDATE = "auto_update_enabled"
        private const val KEY_PREV_IME_ID = "previous_ime_id"
        private const val KEY_PREV_IME_LABEL = "previous_ime_label"
        private const val KEY_THEME_MODE = "app_theme_mode"
        private const val KEY_FLOATING_BALL_ENABLED = "floating_ball_enabled"
        private const val KEY_FLOATING_AUTO_DISABLED = "floating_ball_auto_disabled"
        private const val KEY_FLOATING_A11Y_NOTICE_DISMISSED = "floating_a11y_notice_dismissed"
        private const val KEY_CHINA_ROM_GUIDE_SEEN = "china_rom_guide_seen"
        private const val KEY_RESET_MODELS_3435 = "reset_model_settings_3435"
        private const val KEY_FLOATING_BALL_ALPHA = "floating_ball_alpha"
        private const val KEY_FLOATING_OUTER_X = "floating_ball_outer_x"
        private const val KEY_FLOATING_OUTER_Y = "floating_ball_outer_y"
        private const val KEY_FLOATING_INNER_X = "floating_ball_inner_x"
        private const val KEY_FLOATING_INNER_Y = "floating_ball_inner_y"
        private const val KEY_BACKUP_DEVICE_NAME = "backup_device_name"
        private const val KEY_BACKUP_TREE_URI = "backup_tree_uri"
        private const val KEY_UI_LANGUAGE = "app_ui_language"
        private const val KEY_NOISE_FILTER_MODE = "noise_filter_mode"
        private const val KEY_HARDWARE_NR = "hardware_noise_reduction"
        private const val KEY_VOICEPRINT_LOCK = "voiceprint_lock_enabled"
        private const val KEY_VOICEPRINT_THRESHOLD = "voiceprint_threshold"
        private const val KEY_IME_BOTTOM_LIFT_DP = "ime_bottom_lift_dp"
        private const val KEY_LIVE_STREAMING_PREVIEW = "live_streaming_preview_enabled"
        private const val KEY_DISMISSED_XASR_UPGRADE_PROMPT = "dismissed_xasr_160ms_upgrade_prompt"
    }
}
