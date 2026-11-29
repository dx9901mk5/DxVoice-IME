package com.dx9901mk5.pixelvoiceime.ai

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.sqrt

data class EncodedAudio(
    val bytes: ByteArray,
    val fileName: String,
    val mimeType: String,
    val rawPcmBytes: Int,
    val trimmedPcmBytes: Int
)

/**
 * Trims leading/trailing dead silence from 16kHz 16-bit mono PCM and compresses it into
 * compact M4A (AAC-LC ~32kbps) via Android's built-in MediaCodec + MediaMuxer (~8-10x smaller
 * than raw WAV for dramatically faster OpenAI / Groq uploads). Falls back cleanly to trimmed WAV
 * on any device where hardware/software AAC encoding is unavailable.
 */
object AudioCompressor {

    private const val SAMPLE_RATE = 16000
    private const val CHANNELS = 1
    private const val AAC_BITRATE = 32000
    private const val FRAME_BYTES = 1600 // 50ms at 16kHz 16-bit mono

    fun trimSilence(pcmBytes: ByteArray): ByteArray {
        val frameCount = pcmBytes.size / FRAME_BYTES
        if (frameCount <= 6) return pcmBytes

        val rms = FloatArray(frameCount) { idx ->
            computeRms(pcmBytes, idx * FRAME_BYTES, FRAME_BYTES)
        }
        val peak = rms.maxOrNull() ?: 0f
        if (peak < 60f) return pcmBytes

        val threshold = maxOf(115f, peak * 0.12f)
        val first = rms.indexOfFirst { it >= threshold }
        val last = rms.indexOfLast { it >= threshold }
        if (first < 0 || last < first) return pcmBytes

        // Preserve generous 250ms lead-in and 300ms tail so initial/final consonants are never clipped
        val startFrame = (first - 5).coerceAtLeast(0)
        val endFrame = (last + 7).coerceAtMost(frameCount)
        val startByte = startFrame * FRAME_BYTES
        val endByte = (endFrame * FRAME_BYTES).coerceAtMost(pcmBytes.size)
        if (endByte - startByte < FRAME_BYTES * 3) return pcmBytes
        return pcmBytes.copyOfRange(startByte, endByte)
    }

    fun compressPcm16(
        context: Context,
        pcmBytes: ByteArray
    ): EncodedAudio {
        val trimmed = trimSilence(pcmBytes)
        val m4a = runCatching { encodeToM4a(context, trimmed) }.getOrNull()
        if (m4a != null && m4a.size >= 512 && m4a.size < trimmed.size) {
            return EncodedAudio(
                bytes = m4a,
                fileName = "audio.m4a",
                mimeType = "audio/mp4",
                rawPcmBytes = pcmBytes.size,
                trimmedPcmBytes = trimmed.size
            )
        }
        val wav = WavEncoder.pcm16ToWav(trimmed, sampleRate = SAMPLE_RATE, channels = CHANNELS)
        return EncodedAudio(
            bytes = wav,
            fileName = "audio.wav",
            mimeType = "audio/wav",
            rawPcmBytes = pcmBytes.size,
            trimmedPcmBytes = trimmed.size
        )
    }

    private fun encodeToM4a(context: Context, pcmBytes: ByteArray): ByteArray? {
        val outFile = File.createTempFile("dxvoice_aac_", ".m4a", context.cacheDir)
        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        return try {
            val format = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC,
                SAMPLE_RATE,
                CHANNELS
            ).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, AAC_BITRATE)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            }

            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()

            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var trackIndex = -1
            val bufferInfo = MediaCodec.BufferInfo()
            var inputOffset = 0
            var inputDone = false
            var outputDone = false
            var totalSamplesFed = 0L
            val timeoutUs = 10_000L

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(timeoutUs)
                    if (inIdx >= 0) {
                        val inBuf: ByteBuffer = codec.getInputBuffer(inIdx) ?: continue
                        inBuf.clear()
                        val remaining = pcmBytes.size - inputOffset
                        if (remaining <= 0) {
                            val ptsUs = (totalSamplesFed * 1_000_000L) / SAMPLE_RATE
                            codec.queueInputBuffer(
                                inIdx,
                                0,
                                0,
                                ptsUs,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputDone = true
                        } else {
                            val chunk = minOf(remaining, inBuf.capacity()) and 0x7FFFFFFE // even byte count
                            inBuf.put(pcmBytes, inputOffset, chunk)
                            val ptsUs = (totalSamplesFed * 1_000_000L) / SAMPLE_RATE
                            codec.queueInputBuffer(inIdx, 0, chunk, ptsUs, 0)
                            inputOffset += chunk
                            totalSamplesFed += (chunk / 2)
                        }
                    }
                }

                var outIdx = codec.dequeueOutputBuffer(bufferInfo, timeoutUs)
                while (outIdx >= 0 || outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (!muxerStarted) {
                            trackIndex = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    } else if (outIdx >= 0) {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        if (!isConfig && bufferInfo.size > 0 && muxerStarted && outBuf != null) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            muxer.writeSampleData(trackIndex, outBuf, bufferInfo)
                        }
                        val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        codec.releaseOutputBuffer(outIdx, false)
                        if (isEos) {
                            outputDone = true
                            break
                        }
                    }
                    outIdx = codec.dequeueOutputBuffer(bufferInfo, 0L)
                }
            }

            if (muxerStarted) {
                muxer.stop()
                muxerStarted = false
            }
            muxer.release()
            muxer = null
            codec.stop()
            codec.release()
            codec = null

            if (outFile.exists() && outFile.length() >= 512L) outFile.readBytes() else null
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { if (muxerStarted) muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { outFile.delete() }
        }
    }

    private fun computeRms(buf: ByteArray, offset: Int, length: Int): Float {
        var sum = 0.0
        var n = 0
        var i = offset
        val limit = (offset + length).coerceAtMost(buf.size)
        while (i + 1 < limit) {
            val lo = buf[i].toInt() and 0xFF
            val hi = buf[i + 1].toInt()
            val s = (hi shl 8) or lo
            sum += s.toDouble() * s.toDouble()
            n++
            i += 2
        }
        return if (n == 0) 0f else sqrt(sum / n).toFloat()
    }
}
