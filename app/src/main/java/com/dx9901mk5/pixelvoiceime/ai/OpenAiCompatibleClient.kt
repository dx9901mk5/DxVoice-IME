package com.dx9901mk5.pixelvoiceime.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * High-speed OpenAI-compatible ASR (/audio/transcriptions) and LLM (/chat/completions) client.
 *
 * Optimizations for mobile IME latency & reliability:
 * - Persistent HTTP/2 ConnectionPool + proactive TLS warmup while the user is speaking
 * - Accepts compact M4A (AAC-LC) or WAV audio (~8-10x smaller upload than raw WAV)
 * - Automatic Traditional Chinese (Taiwan) + custom dictionary + surrounding-context prompt injection
 * - Native SSE streaming (`stream=true`) for OpenAI `gpt-4o-mini-transcribe` / `gpt-4o-transcribe`
 * - Automatic single retry on transient network / 429 / 5xx errors
 */
class OpenAiCompatibleClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(4, 3, TimeUnit.MINUTES))
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
) {
    /**
     * Proactively establishes DNS + TCP + TLS1.3 connection to the ASR host while the user
     * is still speaking, shaving ~300-600ms off perceived upload latency on mobile networks.
     */
    suspend fun warmupConnection(endpoint: String) = withContext(Dispatchers.IO) {
        val trimmed = endpoint.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return@withContext
        }
        runCatching {
            val req = Request.Builder()
                .url(buildUrl(trimmed, "/models"))
                .head()
                .build()
            httpClient.newCall(req).execute().close()
        }
    }

    suspend fun transcribeAudio(
        audio: EncodedAudio,
        endpoint: String,
        model: String,
        apiKey: String,
        languageTag: String,
        promptHint: String = "",
        contextBeforeCursor: String = "",
        onStreamDelta: ((String) -> Unit)? = null
    ): GeminiResult<String> = withContext(Dispatchers.IO) {
        val url = buildUrl(endpoint, "/audio/transcriptions")
        val cleanModel = model.trim().ifBlank { "whisper-large-v3-turbo" }
        val isoLang = languageTag.substringBefore('-').lowercase().let {
            if (it == "yue") "zh" else it
        }
        val effectivePrompt = buildAsrPrompt(
            languageTag = languageTag,
            dictionaryPrompt = promptHint,
            contextBeforeCursor = contextBeforeCursor
        )
        val wantsSseStream = onStreamDelta != null && supportsSseStreaming(endpoint, cleanModel)

        var lastError: GeminiResult.Error? = null
        val maxAttempts = 2
        for (attempt in 1..maxAttempts) {
            val bodyBuilder = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart(
                    "file",
                    audio.fileName,
                    audio.bytes.toRequestBody(audio.mimeType.toMediaType())
                )
                .addFormDataPart("model", cleanModel)
                .addFormDataPart("language", isoLang)
                .addFormDataPart("response_format", "json")
                .addFormDataPart("temperature", "0")
            if (effectivePrompt.isNotBlank()) {
                bodyBuilder.addFormDataPart("prompt", effectivePrompt)
            }
            if (wantsSseStream) {
                bodyBuilder.addFormDataPart("stream", "true")
            }

            val reqBuilder = Request.Builder()
                .url(url)
                .post(bodyBuilder.build())
            if (wantsSseStream) {
                reqBuilder.addHeader("Accept", "text/event-stream, application/json")
            }
            if (apiKey.isNotBlank()) {
                reqBuilder.addHeader("Authorization", "Bearer ${apiKey.trim()}")
            }

            var retryAfterUse = false
            try {
                httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    val contentType = resp.header("Content-Type").orEmpty().lowercase()
                    if (!resp.isSuccessful) {
                        val rawErr = resp.body?.string().orEmpty()
                        val errMsg = parseOpenAiError(rawErr) ?: "HTTP ${resp.code}"
                        val err = GeminiResult.Error(errMsg, resp.code)
                        val isRetryable = resp.code == 429 || resp.code in 500..599
                        if (isRetryable && attempt < maxAttempts) {
                            lastError = err
                            retryAfterUse = true
                            return@use
                        }
                        return@withContext err
                    }

                    if (wantsSseStream && contentType.contains("text/event-stream")) {
                        val streamed = readSseTranscription(resp.body?.charStream(), onStreamDelta)
                        return@withContext GeminiResult.Success(streamed.trim())
                    }

                    val raw = resp.body?.string().orEmpty()
                    val text = runCatching { JSONObject(raw).optString("text") }.getOrNull()?.trim()
                        ?: raw.trim()
                    if (text.isNotBlank()) {
                        onStreamDelta?.invoke(text)
                    }
                    return@withContext GeminiResult.Success(text)
                }
                if (retryAfterUse) {
                    delay(350L)
                    continue
                }
            } catch (e: IOException) {
                val err = GeminiResult.Error(e.localizedMessage ?: "OpenAI / Groq 語音端點連線失敗")
                if (attempt < maxAttempts) {
                    lastError = err
                    delay(350L)
                    continue
                }
                return@withContext err
            } catch (e: Exception) {
                return@withContext GeminiResult.Error(e.localizedMessage ?: "OpenAI / Groq 語音端點辨識失敗")
            }
        }
        lastError ?: GeminiResult.Error("OpenAI / Groq 語音端點連線失敗")
    }

    /**
     * Backward-compatible overload accepting raw WAV bytes.
     */
    suspend fun transcribeAudio(
        wavBytes: ByteArray,
        endpoint: String,
        model: String,
        apiKey: String,
        languageTag: String,
        promptHint: String = ""
    ): GeminiResult<String> = transcribeAudio(
        audio = EncodedAudio(
            bytes = wavBytes,
            fileName = "audio.wav",
            mimeType = "audio/wav",
            rawPcmBytes = wavBytes.size,
            trimmedPcmBytes = wavBytes.size
        ),
        endpoint = endpoint,
        model = model,
        apiKey = apiKey,
        languageTag = languageTag,
        promptHint = promptHint
    )

    /**
     * Quickly verifies ASR endpoint reachability and API key validity inside Settings.
     */
    suspend fun testAsrConnection(
        endpoint: String,
        model: String,
        apiKey: String
    ): GeminiResult<String> = withContext(Dispatchers.IO) {
        val cleanEndpoint = endpoint.trim()
        if (cleanEndpoint.isBlank()) {
            return@withContext GeminiResult.Error("請先輸入端點網址")
        }
        val cleanModel = model.trim().ifBlank { "whisper-large-v3-turbo" }
        val startMs = System.currentTimeMillis()
        try {
            val reqBuilder = Request.Builder()
                .url(buildUrl(cleanEndpoint, "/models"))
                .get()
            if (apiKey.isNotBlank()) {
                reqBuilder.addHeader("Authorization", "Bearer ${apiKey.trim()}")
            }
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                val elapsed = System.currentTimeMillis() - startMs
                val raw = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    val hasModel = raw.contains(cleanModel, ignoreCase = true)
                    val note = if (hasModel) {
                        "連線成功（${elapsed}ms，已確認模型 $cleanModel）"
                    } else {
                        "連線與金鑰驗證成功（${elapsed}ms，使用模型 $cleanModel）"
                    }
                    return@withContext GeminiResult.Success(note)
                }
                if (resp.code == 401 || resp.code == 403) {
                    val msg = parseOpenAiError(raw) ?: "API Key 無效或權限不足（HTTP ${resp.code}）"
                    return@withContext GeminiResult.Error(msg, resp.code)
                }
            }

            // Minimal self-hosted Whisper servers may not expose /models; probe with 0.3s silent WAV
            val silentWav = WavEncoder.pcm16ToWav(ByteArray(9600))
            return@withContext when (
                val probe = transcribeAudio(
                    wavBytes = silentWav,
                    endpoint = cleanEndpoint,
                    model = cleanModel,
                    apiKey = apiKey,
                    languageTag = "zh-TW"
                )
            ) {
                is GeminiResult.Success -> {
                    val elapsed = System.currentTimeMillis() - startMs
                    GeminiResult.Success("語音端點回應正常（${elapsed}ms，模型 $cleanModel）")
                }
                is GeminiResult.Error -> probe
            }
        } catch (e: Exception) {
            GeminiResult.Error(e.localizedMessage ?: "端點連線失敗，請檢查網址或網路")
        }
    }

    suspend fun polishOrTranslateText(
        text: String,
        endpoint: String,
        model: String,
        apiKey: String,
        languageTag: String,
        autoPunctuation: Boolean,
        removeFillers: Boolean,
        targetTranslationName: String = "",
        referenceHints: String = ""
    ): GeminiResult<String> = withContext(Dispatchers.IO) {
        val clean = text.trim()
        if (clean.isBlank()) return@withContext GeminiResult.Success("")

        val url = buildUrl(endpoint, "/chat/completions")
        val sysPrompt = buildString {
            appendLine("你是高精度語音輸入法文字後處理引擎。")
            appendLine("- 目標語系：$languageTag（若為 zh-TW 請嚴格保持繁體中文台灣用語）。")
            appendLine("- 修正同音異字、誤判詞彙與語病，不可改變原意。")
            if (autoPunctuation) {
                appendLine("- 中文標點規則：話語停頓與子句間使用全形逗號「，」，僅在整段話最後結尾使用句號「。」（或「？」「！」）。")
            }
            if (removeFillers) {
                appendLine("- 去除無意義口語贅詞（嗯、啊、呃、那個等）。")
            }
            if (referenceHints.isNotBlank()) {
                appendLine("- 修飾依據／個人詞庫（僅作同音字與專有名詞拼寫參考，嚴禁無中生有插入未說出的詞）：")
                appendLine(referenceHints)
            }
            if (targetTranslationName.isNotBlank()) {
                appendLine("- 最後請將修潤後的結果直接翻譯成「$targetTranslationName」。")
            }
            append("- 嚴格規則：只輸出最終文字本身，不要加任何解釋、引號或 Markdown。")
        }

        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", sysPrompt))
            .put(JSONObject().put("role", "user").put("content", clean))

        val payload = JSONObject()
            .put("model", model.trim().ifBlank { "deepseek-chat" })
            .put("messages", messages)
            .put("temperature", 0.1)
            .put("max_tokens", 512)

        val reqBuilder = Request.Builder()
            .url(url)
            .addHeader("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
        if (apiKey.isNotBlank()) {
            reqBuilder.addHeader("Authorization", "Bearer ${apiKey.trim()}")
        }

        try {
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val errMsg = parseOpenAiError(raw) ?: "HTTP ${resp.code}"
                    return@withContext GeminiResult.Error(errMsg, resp.code)
                }
                val rawContent = JSONObject(raw)
                    .optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    .orEmpty()
                val content = rawContent
                    .replace(THINK_TAG_REGEX, "")
                    .trim()
                if (content.isBlank()) {
                    GeminiResult.Error("LLM 端點回傳空白內容")
                } else {
                    GeminiResult.Success(content)
                }
            }
        } catch (e: Exception) {
            GeminiResult.Error(e.localizedMessage ?: "LLM 端點連線失敗")
        }
    }

    private fun supportsSseStreaming(endpoint: String, model: String): Boolean {
        val lowerModel = model.lowercase()
        if (!lowerModel.contains("transcribe")) return false
        val lowerEndpoint = endpoint.lowercase()
        return lowerEndpoint.contains("api.openai.com") || lowerModel.startsWith("gpt-")
    }

    private fun readSseTranscription(
        reader: java.io.Reader?,
        onStreamDelta: ((String) -> Unit)?
    ): String {
        if (reader == null) return ""
        val accumulated = StringBuilder()
        var doneText = ""
        reader.buffered().useLines { lines ->
            for (line in lines) {
                val trimmed = line.trim()
                if (!trimmed.startsWith("data:")) continue
                val payload = trimmed.removePrefix("data:").trim()
                if (payload.isBlank() || payload == "[DONE]") continue
                val obj = runCatching { JSONObject(payload) }.getOrNull() ?: continue
                when (obj.optString("type")) {
                    "transcript.text.delta" -> {
                        val delta = obj.optString("delta")
                        if (delta.isNotEmpty()) {
                            accumulated.append(delta)
                            onStreamDelta?.invoke(accumulated.toString())
                        }
                    }
                    "transcript.text.done" -> {
                        val full = obj.optString("text")
                        if (full.isNotBlank()) {
                            doneText = full
                            onStreamDelta?.invoke(full)
                        }
                    }
                    else -> {
                        val delta = obj.optString("delta")
                        if (delta.isNotEmpty()) {
                            accumulated.append(delta)
                            onStreamDelta?.invoke(accumulated.toString())
                        }
                    }
                }
            }
        }
        return doneText.ifBlank { accumulated.toString() }
    }

    private fun buildAsrPrompt(
        languageTag: String,
        dictionaryPrompt: String,
        contextBeforeCursor: String
    ): String {
        val parts = mutableListOf<String>()
        if (languageTag.equals("zh-TW", ignoreCase = true) ||
            languageTag.equals("zh-HK", ignoreCase = true) ||
            languageTag.equals("zh-Hant", ignoreCase = true)
        ) {
            parts.add("以下是繁體中文（台灣用語）語音輸入，請加上自然全形標點符號。")
        }
        val cleanCtx = contextBeforeCursor.trim().takeLast(36)
        if (cleanCtx.isNotBlank()) {
            parts.add("前文：$cleanCtx")
        }
        val cleanDict = dictionaryPrompt.trim()
        if (cleanDict.isNotBlank()) {
            parts.add(cleanDict)
        }
        return parts.joinToString(" ").take(540)
    }

    private fun buildUrl(base: String, suffix: String): String {
        val trimmed = base.trim().removeSuffix("/")
        return if (trimmed.endsWith(suffix)) trimmed else "$trimmed$suffix"
    }

    private fun parseOpenAiError(rawJson: String): String? {
        return try {
            JSONObject(rawJson).optJSONObject("error")?.optString("message")?.ifBlank { null }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private val THINK_TAG_REGEX = Regex("""<think>[\s\S]*?</think>""", RegexOption.IGNORE_CASE)
    }
}
