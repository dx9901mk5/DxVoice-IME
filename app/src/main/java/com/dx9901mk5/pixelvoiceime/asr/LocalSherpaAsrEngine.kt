package com.dx9901mk5.pixelvoiceime.asr

import com.dx9901mk5.pixelvoiceime.models.OfflineModelManager
import com.dx9901mk5.pixelvoiceime.models.VoiceLanguageCatalog
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflinePunctuation
import com.k2fsa.sherpa.onnx.OfflinePunctuationConfig
import com.k2fsa.sherpa.onnx.OfflinePunctuationModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

/**
 * High-speed on-device Sherpa-ONNX ASR + CT-Transformer punctuation engine.
 * Caches loaded native models in memory for instant startup and zero Google Speech dependency.
 */
class LocalSherpaAsrEngine(
    private val modelManager: OfflineModelManager
) {
    private val recognizerMutex = Mutex()
    private val decodeMutex = Mutex()
    private val punctMutex = Mutex()
    private val tagRegex = Regex("""<\|[^|]+\|>""")
    private var loadedPackId: String? = null
    private var loadedLanguageHint: String? = null
    private var recognizer: OfflineRecognizer? = null
    private var punctuation: OfflinePunctuation? = null
    private var loadedPunctPath: String? = null

    private fun resolveOfflinePackId(packId: String): String {
        return if (packId == VoiceLanguageCatalog.PACK_STREAMING_XASR_ZH_EN) {
            VoiceLanguageCatalog.PACK_SENSEVOICE_CJK
        } else {
            packId
        }
    }

    fun isReadyForLanguage(bcp47: String): Boolean {
        val item = VoiceLanguageCatalog.findByTag(bcp47)
        val effectivePackId = resolveOfflinePackId(item.packId)
        return when (effectivePackId) {
            VoiceLanguageCatalog.PACK_SENSEVOICE_CJK ->
                modelManager.findSenseVoiceFiles(effectivePackId) != null
            else ->
                modelManager.findWhisperFiles(effectivePackId) != null
        }
    }

    suspend fun preload(bcp47: String) = withContext(Dispatchers.IO) {
        ensureRecognizer(bcp47)
        ensurePunctuation()
    }

    suspend fun transcribePcm16(
        pcmBytes: ByteArray,
        bcp47: String
    ): Result<String> = withContext(Dispatchers.IO) {
        decodeMutex.withLock {
            decodePcmInternal(pcmBytes, bcp47)
        }
    }

    /**
     * Non-blocking live preview decode for Gboard-like "words appear while speaking" UX.
     * Skips immediately if another decode is already in flight so stale frames never queue up.
     */
    suspend fun transcribeLivePreview(
        pcmBytes: ByteArray,
        bcp47: String
    ): String? = withContext(Dispatchers.IO) {
        if (!decodeMutex.tryLock()) return@withContext null
        try {
            decodePcmInternal(pcmBytes, bcp47).getOrNull()?.takeIf { it.isNotBlank() }
        } finally {
            decodeMutex.unlock()
        }
    }

    private suspend fun decodePcmInternal(
        pcmBytes: ByteArray,
        bcp47: String
    ): Result<String> {
        val rec = ensureRecognizer(bcp47)
            ?: return Result.failure(IllegalStateException("尚未下載本地離線語音模型包"))

        val segments = splitPcmBySilence(pcmBytes)
        if (segments.isEmpty()) {
            return Result.success("")
        }

        val decodedParts = mutableListOf<String>()
        for (seg in segments) {
            val samples = pcm16ToFloatArray(seg)
            if (samples.size < 1600) continue
            val stream = rec.createStream()
            try {
                stream.acceptWaveform(samples, 16000)
                rec.decode(stream)
                val rawText = rec.getResult(stream).text
                if (rawText.contains("<|nospeech|>", ignoreCase = true) ||
                    rawText.contains("<|BGM|>", ignoreCase = true) ||
                    rawText.contains("<|Event_UNK|>", ignoreCase = true)
                ) {
                    continue
                }
                val isZh = bcp47.startsWith("zh", ignoreCase = true)
                var text = rawText
                    .replace(tagRegex, "")
                    .replace("<unk>", "", ignoreCase = true)
                    .replace("[UNK]", "", ignoreCase = true)
                    .trim(' ', '\t', '\n', '\r', '，', '。', '？', '！', '、', ',', '.', '?', '!')
                // Guard against occasional SenseVoice Korean/Kana hallucinations when Mandarin is selected
                if (isZh && text.isNotBlank()) {
                    val hasKoreanOrKana = text.any { ch ->
                        ch in '\uAC00'..'\uD7AF' || ch in '\u3040'..'\u30FF'
                    }
                    val hasCjk = text.any { ch -> ch in '\u4E00'..'\u9FFF' }
                    if (hasKoreanOrKana && !hasCjk) {
                        continue
                    }
                    text = text.filterNot { ch -> ch in '\uAC00'..'\uD7AF' || ch in '\u3040'..'\u30FF' }.trim()
                }
                if (text.isNotBlank() && text.any { it.isLetterOrDigit() }) {
                    decodedParts.add(text)
                }
            } finally {
                stream.release()
            }
        }

        val isCjk = bcp47.startsWith("zh", ignoreCase = true) ||
            bcp47.startsWith("ja", ignoreCase = true) ||
            bcp47.startsWith("ko", ignoreCase = true) ||
            bcp47.startsWith("yue", ignoreCase = true)
        val joined = if (isCjk) {
            buildString {
                decodedParts.forEachIndexed { idx, part ->
                    if (idx > 0 && length >= 3 && part.length >= 2) {
                        append('，')
                    }
                    append(part)
                }
            }
        } else {
            decodedParts.joinToString(", ")
        }
        return Result.success(joined)
    }

    suspend fun getPunctuationModel(): OfflinePunctuation? = withContext(Dispatchers.IO) {
        ensurePunctuation()
    }

    private suspend fun ensureRecognizer(bcp47: String): OfflineRecognizer? = recognizerMutex.withLock {
        val item = VoiceLanguageCatalog.findByTag(bcp47)
        val effectivePackId = resolveOfflinePackId(item.packId)
        val langHint = mapLanguageHint(bcp47)
        if (recognizer != null && loadedPackId == effectivePackId && loadedLanguageHint == langHint) {
            return recognizer
        }

        runCatching { recognizer?.release() }
        recognizer = null
        loadedPackId = null
        loadedLanguageHint = null

        val modelConfig = when (effectivePackId) {
            VoiceLanguageCatalog.PACK_SENSEVOICE_CJK -> {
                val (modelFile, tokensFile) = modelManager.findSenseVoiceFiles(effectivePackId) ?: return null
                OfflineModelConfig(
                    senseVoice = OfflineSenseVoiceModelConfig(
                        model = modelFile.absolutePath,
                        language = langHint,
                        useInverseTextNormalization = true
                    ),
                    tokens = tokensFile.absolutePath,
                    numThreads = 4,
                    debug = false,
                    provider = "cpu"
                )
            }
            else -> {
                val (encoder, decoder, tokens) = modelManager.findWhisperFiles(effectivePackId) ?: return null
                OfflineModelConfig(
                    whisper = OfflineWhisperModelConfig(
                        encoder = encoder.absolutePath,
                        decoder = decoder.absolutePath,
                        language = langHint,
                        task = "transcribe"
                    ),
                    tokens = tokens.absolutePath,
                    numThreads = 4,
                    debug = false,
                    provider = "cpu"
                )
            }
        }

        val config = OfflineRecognizerConfig(
            modelConfig = modelConfig,
            decodingMethod = "greedy_search"
        )
        return try {
            val created = OfflineRecognizer(assetManager = null, config = config)
            recognizer = created
            loadedPackId = effectivePackId
            loadedLanguageHint = langHint
            created
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun ensurePunctuation(): OfflinePunctuation? = punctMutex.withLock {
        val file = modelManager.findPunctuationModelFile() ?: return null
        if (punctuation != null && loadedPunctPath == file.absolutePath) {
            return punctuation
        }
        runCatching { punctuation?.release() }
        punctuation = null
        loadedPunctPath = null

        val config = OfflinePunctuationConfig(
            model = OfflinePunctuationModelConfig(
                ctTransformer = file.absolutePath,
                numThreads = 2,
                debug = false,
                provider = "cpu"
            )
        )
        return try {
            val created = OfflinePunctuation(assetManager = null, config = config)
            punctuation = created
            loadedPunctPath = file.absolutePath
            created
        } catch (_: Throwable) {
            null
        }
    }

    fun release() {
        recognizer?.release()
        recognizer = null
        punctuation?.release()
        punctuation = null
        loadedPackId = null
        loadedLanguageHint = null
        loadedPunctPath = null
    }

    private fun mapLanguageHint(bcp47: String): String {
        val lower = bcp47.lowercase()
        return when {
            lower.startsWith("yue") -> "yue"
            lower.startsWith("zh") -> "zh"
            lower.startsWith("en") -> "en"
            lower.startsWith("ja") -> "ja"
            lower.startsWith("ko") -> "ko"
            else -> lower.substringBefore('-')
        }
    }

    /**
     * Splits 16kHz 16-bit mono PCM bytes into speech segments whenever internal silence >= 950ms,
     * using an adaptive noise floor computed from the recording itself.
     */
    private fun splitPcmBySilence(pcmBytes: ByteArray): List<ByteArray> {
        val frameBytes = 1600 // 50ms at 16kHz 16-bit mono
        val minSilenceFrames = 19 // 19 * 50ms = 950ms (prevents over-splitting normal speech pauses)
        val minSpeechFramesPerSegment = 3 // 3 * 50ms = 150ms (keeps short replies like 好喔/謝謝)

        val frameRmsList = ArrayList<Float>(pcmBytes.size / frameBytes + 1)
        var pos = 0
        while (pos + frameBytes <= pcmBytes.size) {
            frameRmsList.add(frameRms(pcmBytes, pos, frameBytes))
            pos += frameBytes
        }
        if (frameRmsList.isEmpty()) {
            return if (pcmBytes.size > 3200) listOf(pcmBytes) else emptyList()
        }

        val sortedRms = frameRmsList.sorted()
        val noiseFloor = sortedRms[(sortedRms.size * 0.2f).toInt().coerceIn(0, sortedRms.lastIndex)]
        val speechThresholdRms = (noiseFloor * 1.85f).coerceIn(55f, 1800f)
        val minSegmentPeakRms = maxOf(85f, speechThresholdRms * 1.1f)

        val segments = mutableListOf<ByteArray>()
        var segStart = -1
        var lastVoiceEnd = -1
        var silentFrames = 0
        var activeSpeechFramesInSeg = 0
        var maxSegRms = 0f

        for (idx in frameRmsList.indices) {
            val framePos = idx * frameBytes
            val rms = frameRmsList[idx]
            if (rms >= speechThresholdRms) {
                if (segStart < 0) {
                    segStart = (framePos - frameBytes * 2).coerceAtLeast(0)
                    activeSpeechFramesInSeg = 0
                    maxSegRms = 0f
                }
                activeSpeechFramesInSeg++
                if (rms > maxSegRms) maxSegRms = rms
                lastVoiceEnd = (framePos + frameBytes * 2).coerceAtMost(pcmBytes.size)
                silentFrames = 0
            } else if (segStart >= 0) {
                silentFrames++
                if (silentFrames >= minSilenceFrames) {
                    if (activeSpeechFramesInSeg >= minSpeechFramesPerSegment &&
                        maxSegRms >= minSegmentPeakRms &&
                        lastVoiceEnd > segStart + 3200
                    ) {
                        segments.add(pcmBytes.copyOfRange(segStart, lastVoiceEnd))
                    }
                    segStart = -1
                    lastVoiceEnd = -1
                    silentFrames = 0
                    activeSpeechFramesInSeg = 0
                    maxSegRms = 0f
                }
            }
        }

        if (segStart >= 0 &&
            activeSpeechFramesInSeg >= minSpeechFramesPerSegment &&
            maxSegRms >= minSegmentPeakRms &&
            lastVoiceEnd > segStart + 3200
        ) {
            segments.add(pcmBytes.copyOfRange(segStart, lastVoiceEnd))
        }
        // Safe fallback: if recording passed capture VAD and has clear speech peak,
        // trim leading/trailing silence around the active region so SenseVoice doesn't hallucinate on long silence.
        if (segments.isEmpty() && pcmBytes.size > 3200) {
            val peakRms = frameRmsList.maxOrNull() ?: 0f
            if (peakRms >= 65f) {
                val trimThresh = maxOf(45f, peakRms * 0.25f)
                val firstActive = frameRmsList.indexOfFirst { it >= trimThresh }
                val lastActive = frameRmsList.indexOfLast { it >= trimThresh }
                if (firstActive >= 0 && lastActive >= firstActive) {
                    val startByte = ((firstActive - 2).coerceAtLeast(0)) * frameBytes
                    val endByte = (((lastActive + 3) * frameBytes).coerceAtMost(pcmBytes.size))
                    if (endByte > startByte + 3200) {
                        segments.add(pcmBytes.copyOfRange(startByte, endByte))
                    }
                }
            }
        }
        return segments
    }

    private fun frameRms(buf: ByteArray, offset: Int, len: Int): Float {
        var sum = 0.0
        var count = 0
        var i = offset
        while (i + 1 < offset + len) {
            val lo = buf[i].toInt() and 0xFF
            val hi = buf[i + 1].toInt()
            val sample = (hi shl 8) or lo
            sum += sample * sample.toDouble()
            count++
            i += 2
        }
        return if (count == 0) 0f else sqrt(sum / count).toFloat()
    }

    private fun pcm16ToFloatArray(pcmBytes: ByteArray): FloatArray {
        val count = pcmBytes.size / 2
        val out = FloatArray(count)
        for (i in 0 until count) {
            val lo = pcmBytes[i * 2].toInt() and 0xFF
            val hi = pcmBytes[i * 2 + 1].toInt()
            val sample = (hi shl 8) or lo
            out[i] = sample / 32768.0f
        }
        return out
    }
}
