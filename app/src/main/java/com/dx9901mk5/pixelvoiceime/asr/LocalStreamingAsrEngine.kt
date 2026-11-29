package com.dx9901mk5.pixelvoiceime.asr

import android.util.Log
import com.dx9901mk5.pixelvoiceime.models.OfflineModelManager
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * True frame-by-frame (50ms chunk -> ~160ms latency) on-device streaming ASR powered by
 * Sherpa-ONNX OnlineRecognizer + X-ASR 160ms Streaming Zipformer2 Transducer (zh-en + punctuation).
 *
 * Delivers Gboard-grade word-by-word live typing 100% offline with zero Google Speech dependency,
 * while retaining full compatibility with post-utterance accuracy refinement (OpenAI/Groq/Gemini/Qwen2.5).
 */
class LocalStreamingAsrEngine(
    private val modelManager: OfflineModelManager
) {
    private val recognizerMutex = Mutex()
    @Volatile
    private var recognizer: OnlineRecognizer? = null
    private var loadedEncoderPath: String? = null

    fun isLoaded(): Boolean = recognizer != null

    fun isReadyForLanguage(bcp47: String): Boolean {
        val lower = bcp47.lowercase()
        val supported = lower.startsWith("zh") || lower.startsWith("en")
        return supported && modelManager.findStreamingXasrFiles() != null
    }

    suspend fun preload() = withContext(Dispatchers.IO) {
        ensureRecognizer()
    }

    suspend fun openSession(): StreamingSession? = withContext(Dispatchers.IO) {
        val rec = ensureRecognizer() ?: return@withContext null
        val stream = runCatching { rec.createStream("") }.getOrNull() ?: return@withContext null
        StreamingSession(rec, stream)
    }

    private suspend fun ensureRecognizer(): OnlineRecognizer? = recognizerMutex.withLock {
        val files = modelManager.findStreamingXasrFiles() ?: return null
        if (recognizer != null && loadedEncoderPath == files.encoder.absolutePath) {
            return recognizer
        }
        runCatching { recognizer?.release() }
        recognizer = null
        loadedEncoderPath = null

        return try {
            val config = OnlineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = 16000, featureDim = 80),
                modelConfig = OnlineModelConfig(
                    transducer = OnlineTransducerModelConfig(
                        encoder = files.encoder.absolutePath,
                        decoder = files.decoder.absolutePath,
                        joiner = files.joiner.absolutePath
                    ),
                    tokens = files.tokens.absolutePath,
                    numThreads = 2,
                    debug = false,
                    provider = "cpu",
                    modelType = "zipformer2"
                ),
                enableEndpoint = false,
                decodingMethod = "greedy_search"
            )
            val created = OnlineRecognizer(assetManager = null, config = config)
            recognizer = created
            loadedEncoderPath = files.encoder.absolutePath
            Log.i("DxVoiceDiag", "Loaded X-ASR 160ms OnlineRecognizer successfully")
            created
        } catch (t: Throwable) {
            Log.e("DxVoiceDiag", "Failed to load X-ASR 160ms OnlineRecognizer: ${t.message}")
            null
        }
    }

    fun release() {
        runCatching { recognizer?.release() }
        recognizer = null
        loadedEncoderPath = null
    }

    /**
     * Stateful single-utterance streaming session. All calls must happen sequentially on the capture IO thread.
     */
    class StreamingSession(
        private val recognizer: OnlineRecognizer,
        private val stream: OnlineStream
    ) {
        private val lock = Any()
        @Volatile
        private var released = false
        private var lastCleanedText = ""

        /**
         * Feeds a 50ms 16kHz 16-bit mono PCM chunk and incrementally decodes newly ready frames.
         * Returns the updated cleaned transcript text, or null if unchanged.
         */
        fun feedPcm16(pcmBytes: ByteArray, length: Int): String? {
            if (released || length < 2) return null
            val samples = pcm16ToFloatArray(pcmBytes, length)
            synchronized(lock) {
                if (released) return null
                return runCatching {
                    stream.acceptWaveform(samples, 16000)
                    while (recognizer.isReady(stream)) {
                        recognizer.decode(stream)
                    }
                    val cleaned = cleanStreamingOutput(recognizer.getResult(stream).text)
                    if (cleaned != lastCleanedText) {
                        lastCleanedText = cleaned
                        cleaned
                    } else {
                        null
                    }
                }.getOrNull()
            }
        }

        fun currentText(): String = lastCleanedText

        /**
         * Flushes the final ~160ms lookahead frames with tail silence padding and releases native stream.
         */
        fun finishAndRelease(): String {
            synchronized(lock) {
                if (released) return lastCleanedText
                released = true
                return try {
                    // Feed 350ms silence tail so the final zipformer chunk is completely emitted
                    stream.acceptWaveform(FloatArray(5600), 16000)
                    stream.inputFinished()
                    while (recognizer.isReady(stream)) {
                        recognizer.decode(stream)
                    }
                    val finalCleaned = cleanStreamingOutput(recognizer.getResult(stream).text)
                    if (finalCleaned.isNotBlank()) {
                        lastCleanedText = finalCleaned
                    }
                    lastCleanedText
                } catch (_: Throwable) {
                    lastCleanedText
                } finally {
                    runCatching { stream.release() }
                }
            }
        }

        fun cancelAndRelease() {
            synchronized(lock) {
                if (released) return
                released = true
                runCatching { stream.release() }
            }
        }
    }

    companion object {
        private val CJK_SPACE_REGEX = Regex("""(?<=[\p{IsHan}])\s+(?=[\p{IsHan}])""")
        private val PUNCT_SPACE_REGEX = Regex("""\s+([，。？！、；：])|([，。？！、；：])\s+""")

        private fun pcm16ToFloatArray(buf: ByteArray, length: Int): FloatArray {
            val count = length / 2
            val out = FloatArray(count)
            for (i in 0 until count) {
                val lo = buf[i * 2].toInt() and 0xFF
                val hi = buf[i * 2 + 1].toInt()
                out[i] = ((hi shl 8) or lo) / 32768.0f
            }
            return out
        }

        internal fun cleanStreamingOutput(raw: String): String {
            if (raw.isBlank()) return ""
            return raw
                .replace('\u2581', ' ')
                .replace(Regex("""<\|[^|]+\|>"""), "")
                .replace("<unk>", "", ignoreCase = true)
                .replace("[UNK]", "", ignoreCase = true)
                .replace(CJK_SPACE_REGEX, "")
                .replace(PUNCT_SPACE_REGEX, "$1$2")
                .replace(Regex("""\s{2,}"""), " ")
                .trim()
        }
    }
}
