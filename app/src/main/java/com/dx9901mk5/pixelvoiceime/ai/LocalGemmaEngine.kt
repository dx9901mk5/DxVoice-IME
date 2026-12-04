package com.dx9901mk5.pixelvoiceime.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.dx9901mk5.pixelvoiceime.BuildConfig
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale

/** Gemma 3n 模型匯入狀態。 */
sealed interface GemmaState {
    data object NotInstalled : GemmaState
    data class Importing(val progress: Float) : GemmaState
    data class Installed(val sizeBytes: Long, val fileName: String) : GemmaState
    data class Error(val message: String) : GemmaState
}

/**
 * 選配的離線 Gemma 3n E2B 引擎（與 Qwen 0.5B 二選一）。
 * 模型檔因授權需登入 Hugging Face 才能取得，所以由使用者自己下載後「匯入」；
 * 本類別只負責偵測、複製到 App 私有目錄、載入與推論（多語言潤稿與翻譯）。
 */
class LocalGemmaEngine(private val context: Context) {
    private val mutex = Mutex()
    private var llm: LlmInference? = null
    private var loadedPath: String? = null

    private val guardPrefs =
        context.applicationContext.getSharedPreferences("pixelvoice_gemma_guard", Context.MODE_PRIVATE)

    private val dir: File get() = File(context.filesDir, "gemma3n")

    private val _state = MutableStateFlow<GemmaState>(GemmaState.NotInstalled)
    val state: StateFlow<GemmaState> = _state

    init {
        runCatching { externalDir?.mkdirs() }
        refreshState()
    }

    /** 使用者可直接把下載好的模型檔移到這個資料夾（免複製），App 會自動偵測。 */
    private val externalDir: File? get() = context.getExternalFilesDir("gemma3n")

    private fun modelFile(): File? {
        val internal = dir.listFiles()
            ?.firstOrNull { it.isFile && it.name.startsWith("model.") && !it.name.endsWith(".part") }
            ?.takeIf { it.length() >= MIN_VALID_MODEL_BYTES }
        if (internal != null) return internal
        return externalDir?.listFiles()
            ?.firstOrNull {
                it.isFile && it.length() >= MIN_VALID_MODEL_BYTES &&
                    it.extension.lowercase(Locale.ROOT) in setOf("task", "litertlm", "bin")
            }
    }

    /** 給設定頁顯示的資料夾位置（同時建立資料夾，方便使用者在檔案管理員找到）。 */
    fun externalFolderHint(): String {
        val d = externalDir?.also { runCatching { it.mkdirs() } }
        return d?.absolutePath?.substringAfter("/Android/", "Android/")?.let { "Android/$it" }
            ?: "Android/data/${context.packageName}/files/gemma3n"
    }

    fun isReady(): Boolean = modelFile() != null

    fun refreshState() {
        val f = modelFile()
        _state.value = if (f != null) GemmaState.Installed(f.length(), f.name) else GemmaState.NotInstalled
    }

    /** 把使用者自己下載好的模型檔複製進 App（SAF Uri）。 */
    suspend fun importFrom(uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val resolver = context.contentResolver
            var displayName = "model.task"
            var total = 0L
            resolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val si = c.getColumnIndex(OpenableColumns.SIZE)
                    if (ni >= 0) displayName = c.getString(ni) ?: displayName
                    if (si >= 0) total = c.getLong(si)
                }
            }
            val ext = displayName.substringAfterLast('.', "task").lowercase(Locale.ROOT)
            if (ext !in setOf("task", "litertlm", "bin")) {
                val msg = "不是模型檔（需要 .task 或 .litertlm）"
                _state.value = GemmaState.Error(msg)
                return@withContext Result.failure(IllegalArgumentException(msg))
            }
            if (total in 1 until MIN_VALID_MODEL_BYTES) {
                val msg = "檔案太小，可能下載不完整"
                _state.value = GemmaState.Error(msg)
                return@withContext Result.failure(IllegalArgumentException(msg))
            }
            runCatching { release() }
            dir.mkdirs()
            dir.listFiles()?.forEach { it.delete() }
            val part = File(dir, "model.$ext.part")
            _state.value = GemmaState.Importing(0f)
            resolver.openInputStream(uri)?.use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(1 shl 20)
                    var copied = 0L
                    var lastReported = -1
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        copied += n
                        if (total > 0) {
                            val pct = (copied * 100 / total).toInt()
                            if (pct != lastReported) {
                                lastReported = pct
                                _state.value = GemmaState.Importing(copied.toFloat() / total)
                            }
                        }
                    }
                }
            } ?: throw IllegalStateException("無法讀取選取的檔案")
            val target = File(dir, "model.$ext")
            if (!part.renameTo(target)) throw IllegalStateException("儲存模型檔失敗（空間不足？）")
            guardPrefs.edit().clear().apply()
            refreshState()
            Result.success(Unit)
        } catch (t: Throwable) {
            runCatching { dir.listFiles()?.forEach { it.delete() } }
            val msg = t.localizedMessage ?: "匯入失敗"
            _state.value = GemmaState.Error(msg)
            Result.failure(t)
        }
    }

    fun delete() {
        release()
        dir.listFiles()?.forEach { it.delete() }
        externalDir?.listFiles()?.forEach { if (it.isFile) it.delete() }
        guardPrefs.edit().clear().apply()
        refreshState()
    }

    fun release() {
        runCatching { llm?.close() }
        llm = null
        loadedPath = null
    }

    /** 翻譯；失敗時呼叫端改走其他路徑。 */
    suspend fun translate(text: String, sourceTag: String, targetCode: String): Result<String> {
        val clean = text.trim()
        if (clean.isBlank()) return Result.success("")
        val src = englishName(sourceTag)
        val dst = englishName(targetCode)
        val prompt = buildString {
            appendLine("Translate the following $src text into $dst.")
            appendLine("Use natural wording and the punctuation conventions of $dst.")
            appendLine("Output only the translation on one line, with no quotes or explanation.")
            appendLine()
            append(clean)
        }
        return generate(prompt, clean, ratioMin = 0.2f, ratioMax = 4.0f)
    }

    /** 修正錯別字與標點（支援多語言）。 */
    suspend fun polish(text: String, languageTag: String, removeFillers: Boolean): Result<String> {
        val clean = text.trim()
        if (clean.isBlank()) return Result.success("")
        val lang = englishName(languageTag)
        val prompt = buildString {
            appendLine("Fix only the homophone typos and punctuation of the following $lang text.")
            appendLine("Keep the meaning and almost every original word. Do not answer it, add, or rewrite anything.")
            if (removeFillers) appendLine("You may remove spoken filler words.")
            appendLine("Output only the corrected text on one line, with no quotes or explanation.")
            appendLine()
            append(clean)
        }
        return generate(prompt, clean, ratioMin = 0.6f, ratioMax = 1.5f)
    }

    private fun englishName(tag: String): String {
        val t = tag.ifBlank { "zh-TW" }
        val loc = Locale.forLanguageTag(t)
        val name = loc.getDisplayName(Locale.ENGLISH)
        return name.ifBlank { t }
    }

    private suspend fun generate(
        prompt: String,
        original: String,
        ratioMin: Float,
        ratioMax: Float
    ): Result<String> = withContext(Dispatchers.IO) {
        val engine = ensureLoaded()
            ?: return@withContext Result.failure(IllegalStateException("Gemma 模型尚未匯入或無法載入"))
        try {
            val raw = withTimeoutOrNull(GENERATE_TIMEOUT_MS) { run(engine, prompt) }
                ?: return@withContext Result.failure(IllegalStateException("Gemma 回應逾時"))
            val out = raw
                .substringBefore("<end_of_turn>")
                .substringBefore("<eos>")
                .lineSequence().map { it.trim() }.firstOrNull { it.isNotBlank() }
                ?.trim('"', '「', '」', '“', '”')
                ?.trim()
                ?: return@withContext Result.failure(IllegalStateException("Gemma 沒有輸出"))
            if (out.contains('�') || out.contains("<start_of_turn>")) {
                return@withContext Result.failure(IllegalStateException("Gemma 輸出異常"))
            }
            val ratio = out.length.toFloat() / original.length.coerceAtLeast(1)
            if (ratio < ratioMin || ratio > ratioMax) {
                return@withContext Result.failure(IllegalStateException("Gemma 輸出長度異常"))
            }
            Result.success(out)
        } catch (t: Throwable) {
            Result.failure(RuntimeException(t.localizedMessage ?: "Gemma 推論失敗", t))
        }
    }

    private fun run(engine: LlmInference, prompt: String): String {
        val session = LlmInferenceSession.LlmInferenceSessionOptions.builder()
            .setTemperature(0.1f)
            .setTopK(8)
            .setTopP(0.9f)
            .build()
        return LlmInferenceSession.createFromOptions(engine, session).use { s ->
            s.addQueryChunk(prompt)
            s.generateResponse()
        }.trim()
    }

    private suspend fun ensureLoaded(): LlmInference? = mutex.withLock {
        val file = modelFile() ?: return null
        // 上次載入時整個程序被系統終結（記憶體不足）→ 本版本不再嘗試，避免反覆閃退
        val ver = BuildConfig.VERSION_CODE
        if (guardPrefs.getInt(KEY_VERSION, -1) == ver && guardPrefs.getBoolean(KEY_LOADING, false)) {
            guardPrefs.edit().putBoolean(KEY_FAILED, true).putBoolean(KEY_LOADING, false).apply()
        }
        if (guardPrefs.getInt(KEY_VERSION, -1) == ver && guardPrefs.getBoolean(KEY_FAILED, false)) return null
        if (llm != null && loadedPath == file.absolutePath) return llm
        release()
        guardPrefs.edit().putInt(KEY_VERSION, ver).putBoolean(KEY_LOADING, true).commit()
        val created = create(file.absolutePath, LlmInference.Backend.CPU)
            ?: create(file.absolutePath, LlmInference.Backend.GPU)
        guardPrefs.edit().putBoolean(KEY_LOADING, false).putBoolean(KEY_FAILED, created == null).apply()
        if (created != null) {
            llm = created
            loadedPath = file.absolutePath
        }
        created
    }

    private fun create(path: String, backend: LlmInference.Backend): LlmInference? = try {
        val opts = LlmInference.LlmInferenceOptions.builder()
            .setModelPath(path)
            .setMaxTokens(1024)
            .setPreferredBackend(backend)
            .build()
        LlmInference.createFromOptions(context.applicationContext, opts)
    } catch (_: Throwable) {
        null
    }

    /** 清除「載入失敗」旗標，讓使用者重新啟用時再試一次。 */
    fun clearFailure() {
        guardPrefs.edit().putBoolean(KEY_FAILED, false).putBoolean(KEY_LOADING, false).apply()
    }

    companion object {
        const val MODEL_PAGE_URL = "https://huggingface.co/google/gemma-3n-E2B-it-litert-preview"
        private const val MIN_VALID_MODEL_BYTES = 300L * 1024L * 1024L
        private const val GENERATE_TIMEOUT_MS = 30_000L
        private const val KEY_VERSION = "version_code"
        private const val KEY_LOADING = "loading"
        private const val KEY_FAILED = "failed"
    }
}
