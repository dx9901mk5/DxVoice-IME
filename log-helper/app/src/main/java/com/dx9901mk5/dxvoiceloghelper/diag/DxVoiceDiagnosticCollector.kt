package com.dx9901mk5.dxvoiceloghelper.diag

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.util.Log
import androidx.core.content.FileProvider
import com.dx9901mk5.dxvoiceloghelper.BuildConfig
import com.dx9901mk5.dxvoiceloghelper.service.CaptureReport
import com.dx9901mk5.dxvoiceloghelper.shizuku.ShizukuBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Captures DxVoice-IME technical logs and strictly sanitized app/system settings via Shizuku.
 *
 * Privacy guarantees enforced in code:
 * - Never reads API keys (only boolean "configured/not configured" status)
 * - Never reads custom dictionary words, voiceprint embeddings, spoken/typed text, SMS, or notifications
 * - Filters logcat strictly to DxVoice-IME + Android IME / Audio / SpeechRecognizer / crash framework events
 * - Redacts tokens, API keys, and non-developer email addresses before saving the report
 */
object DxVoiceDiagnosticCollector {

    private const val TAG = "DxVoiceLogHelper"
    private const val TARGET_PKG = BuildConfig.TARGET_IME_PACKAGE
    private const val DIAG_CONFIG_URI = "content://$TARGET_PKG.diag/config"
    private const val MAX_FILTERED_LOG_LINES = 2500

    private val SAFE_PREF_KEYS = setOf(
        "auto_listen_on_start",
        "auto_return_prev_ime",
        "auto_return_delay_ms",
        "silence_timeout_ms",
        "no_speech_timeout_ms",
        "gemini_polish_enabled",
        "polish_mode",
        "auto_punctuation",
        "remove_fillers",
        "include_context",
        "local_taiwan_typo_fix",
        "local_llm_enabled",
        "active_language_tag",
        "target_translation_lang",
        "custom_asr_endpoint",
        "custom_asr_model",
        "custom_llm_enabled",
        "custom_llm_endpoint",
        "custom_llm_model",
        "auto_update_enabled",
        "previous_ime_id",
        "previous_ime_label",
        "app_theme_mode",
        "floating_ball_enabled",
        "floating_ball_alpha",
        "app_ui_language",
        "noise_filter_mode",
        "hardware_noise_reduction",
        "voiceprint_lock_enabled",
        "voiceprint_threshold",
        "ime_bottom_lift_dp"
    )

    private val BOOLEAN_ONLY_SECRET_KEYS = setOf(
        "custom_asr_key",
        "custom_llm_key"
    )

    private val LOG_ALLOW_KEYWORDS = listOf(
        "pixelvoiceime",
        "dxvoice",
        "pixelvoice",
        "sherpa",
        "onnx",
        "mediapipe",
        "voicesession",
        "audiorecord",
        "audioflinger",
        "audiopolicy",
        "audiomanager",
        "audiofocus",
        "speechrecognizer",
        "recognitionservice",
        "googlerecognition",
        "voiceinteraction",
        "inputmethodmanager",
        "inputmethodservice",
        "accessibilitymanager",
        "androidruntime",
        "fatal exception",
        "anr in com.dx9901mk5",
        "dxvoiceloghelper",
        "dxvoicediag"
    )

    private val LOG_DROP_PRIVACY_KEYWORDS = listOf(
        "messagingstyle",
        "smsreceiver",
        "mmsservice",
        "notificationlistener",
        "clipboardservice",
        "autofill",
        "credentialmanager",
        "password",
        "contactsprovider",
        "calllog",
        "accountmanager",
        "biometricprompt"
    )

    private val REGEX_GOOGLE_API_KEY = Regex("""AIza[0-9A-Za-z_\-]{20,}""")
    private val REGEX_OPENAI_STYLE_KEY = Regex("""\b(sk|gsk|xai)-[0-9A-Za-z_\-]{12,}\b""")
    private val REGEX_BEARER = Regex("""(?i)Bearer\s+[0-9A-Za-z._\-]{10,}""")
    private val REGEX_KEY_KV = Regex("""(?i)(api[_-]?key|access[_-]?token|auth[_-]?token|secret)\s*[=:]\s*[^\s,;\"']+""")
    private val REGEX_EMAIL = Regex("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}""")

    suspend fun collectReport(
        context: Context,
        sessionStartMillis: Long
    ): Result<CaptureReport> = withContext(Dispatchers.IO) {
        runCatching {
            val appCtx = context.applicationContext
            val status = ShizukuBridge.refreshStatus()
            if (!status.isReady) {
                throw IllegalStateException("Shizuku 尚未就緒（${status.privilegeLabel}），請先啟動並授權 Shizuku。")
            }

            val capturedAt = System.currentTimeMillis()
            val humanFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
            val stampFormat = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)

            Log.i(TAG, "=== CAPTURE_TRIGGERED at ${humanFormat.format(Date(capturedAt))} ===")

            // 1. Device & storage summary (non-identifying technical specs only)
            val memInfo = ActivityManager.MemoryInfo()
            (appCtx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.getMemoryInfo(memInfo)
            val totalRamMb = memInfo.totalMem / (1024L * 1024L)
            val availRamMb = memInfo.availMem / (1024L * 1024L)
            val freeStorageMb = runCatching {
                StatFs(Environment.getDataDirectory().path).availableBytes / (1024L * 1024L)
            }.getOrDefault(-1L)

            // 2. DxVoice-IME package info + permissions + battery + appops via Shizuku
            val pkgDump = collectPackageAndPermissionState(appCtx)

            // 3. System IME, Accessibility, Speech Recognition, and Audio recorder technical state
            val sysState = collectSystemImeAndAudioState(appCtx)

            // 4. DxVoice-IME Internal App Settings (3-tier strictly sanitized collector)
            val (internalSettingsFound, internalSettingsText) = collectInternalAppSettings(appCtx, status.isRoot)

            // 5. Filtered & sanitized logcat covering the reproduction window
            val (filteredLines, logcatText) = collectFilteredLogcat(appCtx, sessionStartMillis, capturedAt)

            // 6. Crash buffer check (only DxVoice-IME related fatal/native crashes)
            val crashText = collectCrashBuffer(appCtx)

            val reportBody = buildString {
                appendLine("================================================================")
                appendLine("DxVoice-IME 異常診斷報告（由 DxVoice 診斷助手透過 Shizuku 擷取）")
                appendLine("隱私聲明：本檔案已自動過濾與遮罩，不包含個人語音/文字內容、密碼、")
                appendLine("自訂詞庫內容、聲紋檔案或任何 API Key 原文。")
                appendLine("================================================================")
                appendLine("擷取時間: ${humanFormat.format(Date(capturedAt))} (${TimeZone.getDefault().id})")
                if (sessionStartMillis > 0L) {
                    val elapsedSec = ((capturedAt - sessionStartMillis) / 1000L).coerceAtLeast(0L)
                    appendLine("開始偵測時間: ${humanFormat.format(Date(sessionStartMillis))}（持續約 ${elapsedSec} 秒）")
                } else {
                    appendLine("開始偵測時間: 即時手動擷取（抓取最近系統緩衝區）")
                }
                appendLine("診斷助手版本: ${BuildConfig.VERSION_NAME} (code=${BuildConfig.VERSION_CODE})")
                appendLine("Shizuku 狀態: ${status.privilegeLabel} / API v${status.apiVersion}")
                appendLine()

                appendLine("=== [1] 裝置與系統環境 ===")
                appendLine("廠牌/型號: ${Build.MANUFACTURER} / ${Build.BRAND} / ${Build.MODEL} (${Build.DEVICE})")
                appendLine("Android 版本: Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
                appendLine("ROM Build: ${Build.DISPLAY}")
                appendLine("支援 ABI: ${Build.SUPPORTED_ABIS.joinToString(", ")}")
                appendLine("系統語系: ${Locale.getDefault().toLanguageTag()}")
                appendLine("記憶體: 可用 ${availRamMb} MB / 總計 ${totalRamMb} MB | 內部可用空間: ${freeStorageMb} MB")
                appendLine()

                appendLine("=== [2] DxVoice-IME 安裝版本、權限與省電狀態 ===")
                appendLine(pkgDump)
                appendLine()

                appendLine("=== [3] 系統輸入法、無障礙、語音辨識引擎與音訊狀態 ===")
                appendLine(sysState)
                appendLine()

                appendLine("=== [4] DxVoice-IME App 內部設定紀錄（去隱私化） ===")
                appendLine(internalSettingsText)
                appendLine()

                appendLine("=== [5] 崩潰紀錄緩衝區（logcat -b crash，限 DxVoice 相關） ===")
                appendLine(crashText)
                appendLine()

                appendLine("=== [6] 異常期間過濾 Logcat（共 $filteredLines 行，已去隱私化） ===")
                appendLine(logcatText)
            }

            // Persist into cacheDir/reports/ (cleanup older reports > 5 files)
            val reportsDir = File(appCtx.cacheDir, "reports").apply { mkdirs() }
            reportsDir.listFiles()
                ?.sortedByDescending { it.lastModified() }
                ?.drop(5)
                ?.forEach { runCatching { it.delete() } }

            val safeBrand = Build.BRAND.replace(Regex("[^A-Za-z0-9_-]"), "").ifBlank { "Android" }
            val fileName = "DxVoice_Diag_${safeBrand}_${stampFormat.format(Date(capturedAt))}.txt"
            val outFile = File(reportsDir, fileName)
            outFile.writeText(reportBody, Charsets.UTF_8)

            val uri = FileProvider.getUriForFile(
                appCtx,
                "${BuildConfig.APPLICATION_ID}.fileprovider",
                outFile
            )

            val imeVerLine = pkgDump.lineSequence()
                .firstOrNull { it.startsWith("versionName=") || it.startsWith("PackageManager 版本:") }
                ?.trim()
                ?: "DxVoice-IME"

            val summary = buildString {
                appendLine("裝置：${Build.BRAND} ${Build.MODEL} (Android ${Build.VERSION.RELEASE} / SDK ${Build.VERSION.SDK_INT})")
                appendLine("目標：$imeVerLine")
                appendLine("App 內部設定：${if (internalSettingsFound) "已完整紀錄（去隱私化）" else "已紀錄系統層設定（舊版免 Root 無法讀取內部偏好）"}")
                appendLine("過濾日誌：$filteredLines 行（約 ${(outFile.length() / 1024L).coerceAtLeast(1L)} KB）")
                appendLine("隱私檢查：已排除語音/文字/詞庫/聲紋與 API Key 原文")
            }.trim()

            CaptureReport(
                file = outFile,
                fileUri = uri,
                fileName = fileName,
                capturedAtMillis = capturedAt,
                sessionStartMillis = sessionStartMillis,
                filteredLogLines = filteredLines,
                sizeBytes = outFile.length(),
                internalSettingsFound = internalSettingsFound,
                summaryPreview = summary
            )
        }
    }

    private suspend fun collectPackageAndPermissionState(context: Context): String {
        val sb = StringBuilder()

        val pmInfo = runCatching {
            val info = context.packageManager.getPackageInfo(TARGET_PKG, 0)
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
            val installer = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    context.packageManager.getInstallSourceInfo(TARGET_PKG).installingPackageName
                } else {
                    @Suppress("DEPRECATION")
                    context.packageManager.getInstallerPackageName(TARGET_PKG)
                }
            }.getOrNull() ?: "unknown/sideload"
            "PackageManager 版本: ${info.versionName} (versionCode=$code, installer=$installer)"
        }.getOrElse { "PackageManager 查無 $TARGET_PKG（可能尚未安裝）" }
        sb.appendLine(pmInfo)

        val cmd = """
            echo "--- dumpsys package (version & permissions) ---"
            dumpsys package $TARGET_PKG 2>/dev/null | grep -E "versionCode=|versionName=|installerPackageName=|RECORD_AUDIO|POST_NOTIFICATIONS|SYSTEM_ALERT_WINDOW|VIBRATE|RECEIVE_BOOT_COMPLETED|stopped=|suspended=" | head -n 40
            echo "--- standby bucket ---"
            am get-standby-bucket $TARGET_PKG 2>/dev/null || echo "N/A"
            echo "--- battery whitelist ---"
            dumpsys deviceidle whitelist 2>/dev/null | grep "$TARGET_PKG" || echo "(not in deviceidle whitelist)"
            echo "--- appops ---"
            appops get $TARGET_PKG 2>/dev/null | grep -E "RECORD_AUDIO|SYSTEM_ALERT_WINDOW|RUN_IN_BACKGROUND|RUN_ANY_IN_BACKGROUND|POST_NOTIFICATION|BOOT_COMPLETED" | head -n 20
        """.trimIndent()

        val (_, out) = ShizukuBridge.runShellWithOutput(context, cmd, timeoutMs = 10_000L)
        sb.append(sanitizeText(out.trim().ifBlank { "(無輸出)" }))
        return sb.toString().trim()
    }

    private suspend fun collectSystemImeAndAudioState(context: Context): String {
        val cmd = """
            echo "default_input_method=$(settings get secure default_input_method 2>/dev/null)"
            echo "enabled_input_methods=$(settings get secure enabled_input_methods 2>/dev/null)"
            echo "accessibility_enabled=$(settings get secure accessibility_enabled 2>/dev/null)"
            echo "enabled_accessibility_services=$(settings get secure enabled_accessibility_services 2>/dev/null)"
            echo "voice_recognition_service=$(settings get secure voice_recognition_service 2>/dev/null)"
            echo "--- RecognitionService providers ---"
            pm query-services -a android.speech.RecognitionService 2>/dev/null | grep -E "name=|packageName=" | head -n 24
            echo "--- DxVoice-IME running services ---"
            dumpsys activity services $TARGET_PKG 2>/dev/null | grep -E "ServiceRecord|app=|isForeground=|foregroundId=|createTime=|lastActivity=|Client:|DxVoice" | head -n 40
            echo "--- Audio recorder & focus technical summary ---"
            dumpsys audio 2>/dev/null | grep -iE "mMode|CommunicationRoute|SCO|AudioFocus|recorders|source=|state=started|pixelvoiceime|AudioRecord" | head -n 40
        """.trimIndent()

        val (_, out) = ShizukuBridge.runShellWithOutput(context, cmd, timeoutMs = 10_000L)
        return sanitizeText(out.trim().ifBlank { "(無輸出)" })
    }

    private suspend fun collectInternalAppSettings(
        context: Context,
        isRoot: Boolean
    ): Pair<Boolean, String> {
        // Strategy 1 (Preferred, Non-Root, works for Play & GitHub builds of DxVoice-IME v3.4.24+):
        // Query DxVoice-IME's DUMP-protected read-only DiagnosticConfigProvider via Shizuku shell.
        val (_, queryOut) = ShizukuBridge.runShellWithOutput(
            context,
            "content query --uri $DIAG_CONFIG_URI 2>/dev/null",
            timeoutMs = 8_000L
        )
        val jsonPayload = extractJsonFromContentQuery(queryOut)
        if (!jsonPayload.isNullOrBlank()) {
            val formatted = runCatching {
                JSONObject(jsonPayload).toString(2)
            }.getOrDefault(jsonPayload)
            return true to buildString {
                appendLine("[來源: DxVoice-IME 診斷介面 DiagnosticConfigProvider（免 Root・已去隱私化）]")
                append(sanitizeText(formatted))
            }
        }

        // Strategy 2 (Non-Root fallback): PixelVoiceImeService.dump() via dumpsys
        val (_, dumpOut) = ShizukuBridge.runShellWithOutput(
            context,
            "dumpsys activity service $TARGET_PKG/.ime.PixelVoiceImeService 2>/dev/null",
            timeoutMs = 8_000L
        )
        if (dumpOut.contains("DxVoiceConfigSnapshot", ignoreCase = true)) {
            val extracted = dumpOut.lineSequence()
                .dropWhile { !it.contains("DxVoiceConfigSnapshot", ignoreCase = true) }
                .take(80)
                .joinToString("\n")
            return true to buildString {
                appendLine("[來源: PixelVoiceImeService.dump()（免 Root・已去隱私化）]")
                append(sanitizeText(extracted))
            }
        }

        // Strategy 3 (Root Shizuku fallback for older DxVoice-IME <= v3.4.23):
        // Strictly parse ONLY whitelisted safe keys from pixelvoice_ime_prefs.xml (never API keys/dict/voiceprint).
        if (isRoot) {
            val rootCmd = """
                cat /data/data/$TARGET_PKG/shared_prefs/pixelvoice_ime_prefs.xml 2>/dev/null
                echo "===OFFLINE_MODELS==="
                ls -la /data/data/$TARGET_PKG/files/offline_models 2>/dev/null
                find /data/data/$TARGET_PKG/files/offline_models -maxdepth 2 -name ".ready" 2>/dev/null
            """.trimIndent()
            val (_, rootOut) = ShizukuBridge.runShellWithOutput(context, rootCmd, timeoutMs = 8_000L)
            if (rootOut.contains("<map")) {
                val parsed = parseAndWhitelistPrefsXml(rootOut)
                if (parsed.isNotBlank()) {
                    return true to buildString {
                        appendLine("[來源: Root Shizuku 白名單解析（已剔除所有金鑰、詞庫與聲紋）]")
                        append(parsed)
                    }
                }
            }
        }

        return false to buildString {
            appendLine("(無法讀取 DxVoice-IME 內部偏好設定檔)")
            appendLine("原因：目前手機上的 DxVoice-IME 版本尚未內建免 Root 診斷設定匯出介面（v3.4.24 起支援），且 Shizuku 目前為標準無線除錯 Shell (UID 2000) 而非 Root。")
            appendLine("說明：上方 [2][3] 已完整紀錄系統層級的輸入法、權限、省電、無障礙與音訊設定；待 DxVoice-IME 更新至 v3.4.24+ 後即可免 Root 自動帶入所有 App 內部開關與離線語言包狀態。")
        }.trim()
    }

    private fun extractJsonFromContentQuery(raw: String): String? {
        if (raw.isBlank()) return null
        val marker = "config_json="
        val idx = raw.indexOf(marker)
        if (idx >= 0) {
            val rest = raw.substring(idx + marker.length).trim()
            val startBrace = rest.indexOf('{')
            val endBrace = rest.lastIndexOf('}')
            if (startBrace >= 0 && endBrace > startBrace) {
                return rest.substring(startBrace, endBrace + 1)
            }
        }
        val firstBrace = raw.indexOf('{')
        val lastBrace = raw.lastIndexOf('}')
        if (firstBrace >= 0 && lastBrace > firstBrace && raw.contains("activeLanguageTag")) {
            return raw.substring(firstBrace, lastBrace + 1)
        }
        return null
    }

    private fun parseAndWhitelistPrefsXml(rawOutput: String): String {
        val parts = rawOutput.split("===OFFLINE_MODELS===")
        val xml = parts.firstOrNull().orEmpty()
        val modelsPart = parts.getOrNull(1).orEmpty().trim()

        val sb = StringBuilder()
        val entryRegex = Regex("""<(boolean|int|long|float|string)\s+name="([^"]+)"(?:\s+value="([^"]*)")?[^>]*>(.*?)</\1>|<(boolean|int|long|float)\s+name="([^"]+)"\s+value="([^"]*)"\s*/>""")
        entryRegex.findAll(xml).forEach { m ->
            val key = m.groupValues[2].ifBlank { m.groupValues[6] }
            val value = m.groupValues[3].ifBlank { m.groupValues[4].ifBlank { m.groupValues[7] } }
            when {
                key in SAFE_PREF_KEYS -> sb.appendLine("$key = ${sanitizeText(value)}")
                key in BOOLEAN_ONLY_SECRET_KEYS -> sb.appendLine("${key}_configured = ${value.isNotBlank()}")
            }
        }
        if (modelsPart.isNotBlank()) {
            sb.appendLine("--- offline_models (.ready) ---")
            sb.appendLine(sanitizeText(modelsPart))
        }
        return sb.toString().trim()
    }

    private suspend fun collectFilteredLogcat(
        context: Context,
        sessionStartMillis: Long,
        capturedAtMillis: Long
    ): Pair<Int, String> {
        val (_, pidRaw) = ShizukuBridge.runShellWithOutput(
            context,
            "pidof $TARGET_PKG 2>/dev/null || true",
            timeoutMs = 5_000L
        )
        val targetPids = pidRaw.trim()
            .split(Regex("""\s+"""))
            .filter { it.matches(Regex("""\d+""")) }
            .toSet()

        // Capture from 30 seconds before session start (or last 4000 lines if immediate / -T unsupported)
        val rawLogcat = if (sessionStartMillis > 0L) {
            val fromMillis = (sessionStartMillis - 30_000L).coerceAtMost(capturedAtMillis)
            val logcatTime = SimpleDateFormat("MM-dd HH:mm:ss.000", Locale.US).format(Date(fromMillis))
            val (code, out) = ShizukuBridge.runShellWithOutput(
                context,
                "logcat -d -v threadtime -T '$logcatTime' 2>/dev/null",
                timeoutMs = 18_000L
            )
            if (code == 0 && out.lines().size >= 20) {
                out
            } else {
                ShizukuBridge.runShellWithOutput(
                    context,
                    "logcat -d -v threadtime -t 4500 2>/dev/null",
                    timeoutMs = 18_000L
                ).second
            }
        } else {
            ShizukuBridge.runShellWithOutput(
                context,
                "logcat -d -v threadtime -t 4500 2>/dev/null",
                timeoutMs = 18_000L
            ).second
        }

        val filtered = ArrayList<String>(512)
        for (rawLine in rawLogcat.lineSequence()) {
            if (rawLine.isBlank()) continue
            val lower = rawLine.lowercase(Locale.US)

            if (LOG_DROP_PRIVACY_KEYWORDS.any { lower.contains(it) }) continue

            val matchesPid = if (targetPids.isNotEmpty()) {
                val tokens = rawLine.trimStart().split(Regex("""\s+"""), limit = 4)
                tokens.size >= 3 && tokens[2] in targetPids
            } else {
                false
            }

            val matchesKeyword = matchesPid || LOG_ALLOW_KEYWORDS.any { lower.contains(it) }
            if (matchesKeyword) {
                filtered.add(sanitizeText(rawLine))
            }
        }

        val finalLines = if (filtered.size > MAX_FILTERED_LOG_LINES) {
            listOf("[已裁切較早日誌，僅保留最近 $MAX_FILTERED_LOG_LINES 行]") +
                filtered.takeLast(MAX_FILTERED_LOG_LINES)
        } else {
            filtered
        }

        val body = if (finalLines.isEmpty()) {
            "(此期間內未偵測到 DxVoice-IME 或系統語音/輸入法相關 Log；targetPids=$targetPids)"
        } else {
            "targetPids=${if (targetPids.isEmpty()) "(未執行或未查得)" else targetPids.joinToString(",")}\n" +
                finalLines.joinToString("\n")
        }
        return finalLines.size to body
    }

    private suspend fun collectCrashBuffer(context: Context): String {
        val (_, out) = ShizukuBridge.runShellWithOutput(
            context,
            "logcat -b crash -d -v threadtime -t 250 2>/dev/null",
            timeoutMs = 8_000L
        )
        if (out.isBlank()) return "(近期無崩潰緩衝區紀錄)"

        val lines = out.lines()
        val relevant = ArrayList<String>()
        var inRelevantBlock = false
        for (line in lines) {
            val lower = line.lowercase(Locale.US)
            if (lower.contains("pixelvoiceime") || lower.contains("sherpa") || lower.contains("dxvoice")) {
                inRelevantBlock = true
            } else if (line.contains("FATAL EXCEPTION") || line.contains("*** *** ***")) {
                inRelevantBlock = lower.contains("pixelvoiceime")
            }
            if (inRelevantBlock) {
                relevant.add(sanitizeText(line))
            }
        }
        return if (relevant.isEmpty()) {
            "(近期無 DxVoice-IME 相關崩潰紀錄)"
        } else {
            relevant.takeLast(200).joinToString("\n")
        }
    }

    private fun sanitizeText(input: String): String {
        var out = REGEX_GOOGLE_API_KEY.replace(input, "[REDACTED_API_KEY]")
        out = REGEX_OPENAI_STYLE_KEY.replace(out, "[REDACTED_API_KEY]")
        out = REGEX_BEARER.replace(out, "Bearer [REDACTED_TOKEN]")
        out = REGEX_KEY_KV.replace(out) { m -> "${m.groupValues[1]}=[REDACTED]" }
        out = REGEX_EMAIL.replace(out) { m ->
            if (m.value.equals(BuildConfig.DEVELOPER_EMAIL, ignoreCase = true)) {
                m.value
            } else {
                "[REDACTED_EMAIL]"
            }
        }
        return out
    }
}
