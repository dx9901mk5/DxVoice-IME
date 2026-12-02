package com.dx9901mk5.pixelvoiceime.ai

import android.icu.text.Transliterator
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import kotlin.coroutines.resume

data class TranslationTargetOption(
    val code: String,
    val shortLabel: String,
    val fullName: String
)

/**
 * Lightweight on-device post-ASR translator powered by Google ML Kit (~30MB per language),
 * with optional fallback to Gemini API when online.
 *
 * 目標語言代碼：空字串＝不翻譯；"zh-TW"＝繁體中文；"zh-CN"＝簡體中文；其餘為 ML Kit 語言代碼（en、ja、th、vi…）。
 * 舊版存的 "zh" 視為 "zh-TW"。
 */
object LocalTranslator {

    const val ORIGINAL = ""
    const val DEFAULT_ENABLED = "zh-TW,zh-CN,en"

    private val ORIGINAL_OPTION = TranslationTargetOption(ORIGINAL, "原文", "不翻譯 (維持原語言)")

    /** 所有可選的目標語言（不含「原文」），繁中、簡中排最前，其餘依中文名稱排序。 */
    val allTargets: List<TranslationTargetOption> by lazy {
        val others = TranslateLanguage.getAllLanguages()
            .filter { it != TranslateLanguage.CHINESE }
            .map { code ->
                val loc = Locale.forLanguageTag(code)
                val zhName = loc.getDisplayName(Locale.TAIWAN)
                val nativeName = loc.getDisplayName(loc)
                val full = if (nativeName.isNotBlank() && nativeName != zhName) "$zhName ($nativeName)" else zhName
                val short = zhName.removeSuffix("文").removeSuffix("語").removeSuffix("语").take(2).ifBlank { code }
                TranslationTargetOption(code, short, full)
            }
            .sortedBy { it.fullName }
        listOf(
            TranslationTargetOption("zh-TW", "繁中", "繁體中文"),
            TranslationTargetOption("zh-CN", "簡中", "簡體中文")
        ) + others
    }

    /** 含「原文」的完整清單（舊程式相容）。 */
    val targets: List<TranslationTargetOption> by lazy { listOf(ORIGINAL_OPTION) + allTargets }

    fun normalizeCode(code: String): String = if (code == "zh") "zh-TW" else code

    fun findTarget(code: String): TranslationTargetOption {
        val c = normalizeCode(code)
        return targets.firstOrNull { it.code == c } ?: ORIGINAL_OPTION
    }

    fun parseEnabled(csv: String): List<String> {
        val known = allTargets.map { it.code }.toSet()
        return csv.split(',').map { it.trim() }.filter { it in known }.distinct()
    }

    /** 鍵盤上循環切換的順序：原文 → 使用者勾選的語言。 */
    fun cycleOrder(enabledCsv: String): List<String> = listOf(ORIGINAL) + parseEnabled(enabledCsv)

    private val OFFLINE_FRIENDLY = setOf("zh-TW", "zh-CN", "en", "ja", "ko", "es", "fr", "de")

    /**
     * 該目標語言是否走線上模型潤稿（Gemini／第三方 API）。
     * 使用者可逐語言自訂（overrides 格式 "th:1,en:0"）；未自訂時，中英日韓西法德用離線，其餘語言預設線上。
     */
    fun prefersOnlinePolish(code: String, overrides: String): Boolean {
        val c = normalizeCode(code)
        if (c.isBlank()) return false
        overrides.split(',').forEach { e ->
            val parts = e.split(':')
            if (parts.size == 2 && parts[0].trim() == c) return parts[1].trim() == "1"
        }
        return c !in OFFLINE_FRIENDLY
    }

    fun setOnlinePolish(overrides: String, code: String, online: Boolean): String {
        val c = normalizeCode(code)
        val kept = overrides.split(',').map { it.trim() }.filter { it.isNotBlank() && !it.startsWith("$c:") }
        return (kept + "$c:${if (online) 1 else 0}").joinToString(",")
    }

    fun isChinese(code: String) = code.startsWith("zh", ignoreCase = true) || code.startsWith("yue", ignoreCase = true)

    private val toSimplified: Transliterator? by lazy {
        runCatching { Transliterator.getInstance("Traditional-Simplified") }.getOrNull()
    }

    private fun toSimplifiedText(text: String): String = toSimplified?.transliterate(text) ?: text

    suspend fun translateOnDevice(
        text: String,
        sourceBcp47: String,
        targetCode: String
    ): Result<String> {
        if (targetCode.isBlank() || text.isBlank()) return Result.success(text)
        val target = normalizeCode(targetCode)

        // 來源與目標都是中文：只做繁簡轉換，不需下載翻譯模型
        if (isChinese(sourceBcp47) && isChinese(target)) {
            return Result.success(formatForTarget(convertChinese(text, target), target))
        }

        val srcLang = mapToMlKitLang(sourceBcp47)
            ?: return Result.failure(IllegalArgumentException("不支援的來源語言：$sourceBcp47"))
        val dstLang = mapToMlKitLang(target)
            ?: return Result.failure(IllegalArgumentException("不支援的目標語言：$targetCode"))
        if (srcLang == dstLang) return Result.success(text)

        val options = TranslatorOptions.Builder()
            .setSourceLanguage(srcLang)
            .setTargetLanguage(dstLang)
            .build()
        val client = Translation.getClient(options)

        return try {
            val downloadOk = suspendCancellableCoroutine<Result<Unit>> { cont ->
                client.downloadModelIfNeeded(DownloadConditions.Builder().build())
                    .addOnSuccessListener { if (cont.isActive) cont.resume(Result.success(Unit)) }
                    .addOnFailureListener { e -> if (cont.isActive) cont.resume(Result.failure(e)) }
            }
            if (downloadOk.isFailure) {
                return Result.failure(downloadOk.exceptionOrNull() ?: IllegalStateException("翻譯模型下載失敗"))
            }

            suspendCancellableCoroutine { cont ->
                client.translate(text)
                    .addOnSuccessListener { out ->
                        val finalOut = formatForTarget(convertChinese(out, target), target)
                        if (cont.isActive) cont.resume(Result.success(finalOut))
                    }
                    .addOnFailureListener { e ->
                        if (cont.isActive) cont.resume(Result.failure(e))
                    }
            }
        } finally {
            client.close()
        }
    }

    private fun convertChinese(text: String, target: String): String = when {
        target.equals("zh-CN", ignoreCase = true) -> toSimplifiedText(text)
        isChinese(target) -> LocalTextPolisher.toTraditionalTaiwan(text)
        else -> text
    }

    /**
     * 離線翻譯後依目標語言修飾標點：
     * 非中日文目標把全形標點改成半形（泰文不加句號與空白），中文目標維持全形。
     */
    fun formatForTarget(text: String, target: String): String {
        val t = text.trim()
        if (t.isEmpty()) return t
        val code = normalizeCode(target).lowercase()
        if (isChinese(code) || code.startsWith("ja")) {
            return t.replace(Regex("""[,]+\s*"""), "，").replace(Regex("""\s*[，]+\s*"""), "，")
                .replace(Regex("""[，、；]+([。？！])"""), "$1")
        }
        var out = t
            .replace("，", ", ").replace("、", ", ").replace("；", "; ").replace("：", ": ")
            .replace("。", ". ").replace("？", "? ").replace("！", "! ")
            .replace("（", " (").replace("）", ") ")
            .replace("「", "\"").replace("」", "\"")
        out = out.replace(Regex("""\s{2,}"""), " ").replace(Regex("""\s+([,.;:?!])"""), "$1").trim()
        return out
    }

    /** 預先下載翻譯語言包，之後離線也能翻譯。 */
    suspend fun downloadPack(code: String): Result<Unit> {
        val lang = mapToMlKitLang(normalizeCode(code)) ?: return Result.failure(IllegalArgumentException("不支援：$code"))
        val model = TranslateRemoteModel.Builder(lang).build()
        return awaitTask(RemoteModelManager.getInstance().download(model, DownloadConditions.Builder().build()))
            .map { }
    }

    /** 已下載到手機的翻譯語言包（ML Kit 語言代碼）。 */
    suspend fun downloadedPacks(): Set<String> {
        val res = awaitTask(RemoteModelManager.getInstance().getDownloadedModels(TranslateRemoteModel::class.java))
        return res.getOrNull()?.map { it.language }?.toSet().orEmpty()
    }

    fun mlKitLangFor(code: String): String? = mapToMlKitLang(normalizeCode(code))

    private suspend fun <T> awaitTask(task: Task<T>): Result<T> = suspendCancellableCoroutine { cont ->
        task.addOnSuccessListener { if (cont.isActive) cont.resume(Result.success(it)) }
            .addOnFailureListener { if (cont.isActive) cont.resume(Result.failure(it)) }
    }

    private fun mapToMlKitLang(tag: String): String? {
        val lower = tag.lowercase()
        return when {
            lower.startsWith("zh") || lower.startsWith("yue") -> TranslateLanguage.CHINESE
            else -> TranslateLanguage.fromLanguageTag(lower.substringBefore('-'))
        }
    }
}
