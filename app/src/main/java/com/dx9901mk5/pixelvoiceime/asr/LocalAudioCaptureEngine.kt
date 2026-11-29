package com.dx9901mk5.pixelvoiceime.asr

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import com.dx9901mk5.pixelvoiceime.data.NoiseFilterMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.sqrt

/**
 * Direct 16kHz PCM AudioRecord capture with hardened RMS Voice Activity Detection (VAD),
 * zero-cost live snapshot emission (for local Sherpa word-by-word preview), and optional
 * mid-sentence clause chunking (for pure-cloud OpenAI/Groq progressive streaming without
 * requiring the expensive Realtime WebSocket API).
 */
class LocalAudioCaptureEngine {

    interface Callbacks {
        fun onAmplitude(normalized: Float, speechDetected: Boolean)
        fun onCaptured(pcmBytes: ByteArray)
        fun onNoSpeechTimeout()
        fun onError(message: String)

        /** Emitted periodically (~800ms) while speaking so local Sherpa can show live Gboard-like preview. */
        fun onLiveSnapshot(pcmBytes: ByteArray) {}

        /**
         * Called on the capture IO thread for every 50ms 16kHz 16-bit PCM frame.
         * Used by true streaming ASR (e.g. X-ASR 160ms OnlineRecognizer).
         * Returning true signals that the neural ASR emitted new spoken tokens, keeping VAD active
         * even for soft indoor whispers below the RMS threshold.
         */
        fun onAudioFrame(pcmBytes: ByteArray, length: Int): Boolean = false

        /**
         * Emitted when [enableClauseStreaming] is true and a natural mid-sentence breath (~1150ms)
         * occurs after >= 1.2s of speech. [onCaptured] then receives only the remaining tail bytes.
         */
        fun onClauseChunk(pcmBytes: ByteArray) {}
    }

    private var captureJob: Job? = null
    @Volatile
    private var manualFinishRequested: Boolean = false

    @SuppressLint("MissingPermission")
    fun start(
        scope: CoroutineScope,
        silenceTimeoutMs: Long,
        noSpeechTimeoutMs: Long,
        noiseFilterMode: NoiseFilterMode = NoiseFilterMode.NORMAL,
        hardwareNoiseReduction: Boolean = true,
        enableLiveSnapshots: Boolean = false,
        enableClauseStreaming: Boolean = false,
        callbacks: Callbacks
    ) {
        stop()
        manualFinishRequested = false

        captureJob = scope.launch(Dispatchers.IO) {
            val sampleRate = 16000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) {
                withContext(Dispatchers.Main) { callbacks.onError("裝置不支援 16kHz 麥克風錄音") }
                return@launch
            }

            // Prefer VOICE_RECOGNITION first; if an OEM HAL yields dead silence,
            // automatically switch to raw MediaRecorder.AudioSource.MIC mid-session.
            val primarySources = listOf(
                MediaRecorder.AudioSource.VOICE_RECOGNITION to (hardwareNoiseReduction && noiseFilterMode != NoiseFilterMode.NORMAL),
                MediaRecorder.AudioSource.MIC to false
            )

            val pcmOut = ByteArrayOutputStream()
            val frameBuffer = ByteArray(1600) // ~50ms at 16kHz 16-bit mono
            var startTime = System.currentTimeMillis()
            var speechStarted = false
            var consecutiveSpeechFrames = 0
            var lastSpeechTime = startTime
            var noiseFloorRms = if (noiseFilterMode == NoiseFilterMode.NORMAL) 42f else 95f
            var calibratedFrames = 0
            var peakRms = 0f

            // Live preview & clause-streaming trackers
            var lastSnapshotTime = 0L
            var lastSnapshotByteSize = 0
            var clauseStartByteOffset = 0
            var clauseHasSpeech = false
            var clauseSpeechFrames = 0
            var clauseEmittedCount = 0

            // 100Hz 1st-order high-pass filter state (cuts AC hum, wind rumble, traffic bass in noisy modes)
            var hpPrevIn = 0f
            var hpPrevOut = 0f
            val hpAlpha = 0.962f
            val applySoftwareHpf = hardwareNoiseReduction && noiseFilterMode != NoiseFilterMode.NORMAL

            val (thresholdMultiplier, thresholdFloor, thresholdCap) = when (noiseFilterMode) {
                NoiseFilterMode.NORMAL -> Triple(1.32f, 48f, 650f)
                NoiseFilterMode.NOISY -> Triple(1.75f, 135f, 1100f)
                NoiseFilterMode.NEAR_FIELD -> Triple(2.15f, 215f, 1500f)
            }

            var sourceIdx = 0
            var switchedToMicFallback = false
            while (isActive && sourceIdx < primarySources.size) {
                val (audioSource, attachHalEffects) = primarySources[sourceIdx]
                val recorder = try {
                    AudioRecord(
                        audioSource,
                        sampleRate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        minBuf * 2
                    )
                } catch (e: Exception) {
                    if (sourceIdx + 1 < primarySources.size) {
                        sourceIdx++
                        continue
                    }
                    withContext(Dispatchers.Main) {
                        callbacks.onError(e.localizedMessage ?: "無法開啟麥克風")
                    }
                    return@launch
                }

                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    recorder.release()
                    if (sourceIdx + 1 < primarySources.size) {
                        sourceIdx++
                        continue
                    }
                    withContext(Dispatchers.Main) { callbacks.onError("麥克風初始化失敗") }
                    return@launch
                }

                var noiseSuppressor: NoiseSuppressor? = null
                var echoCanceler: AcousticEchoCanceler? = null
                if (attachHalEffects) {
                    runCatching {
                        if (NoiseSuppressor.isAvailable()) {
                            noiseSuppressor = NoiseSuppressor.create(recorder.audioSessionId)?.apply {
                                enabled = true
                            }
                        }
                        if (AcousticEchoCanceler.isAvailable()) {
                            echoCanceler = AcousticEchoCanceler.create(recorder.audioSessionId)?.apply {
                                enabled = true
                            }
                        }
                    }
                }

                var retryWithFallbackSource = false
                try {
                    recorder.startRecording()
                    val attemptStartTime = System.currentTimeMillis()
                    while (isActive) {
                        val read = recorder.read(frameBuffer, 0, frameBuffer.size)
                        if (read <= 0) continue

                        if (applySoftwareHpf) {
                            var i = 0
                            while (i + 1 < read) {
                                val lo = frameBuffer[i].toInt() and 0xFF
                                val hi = frameBuffer[i + 1].toInt()
                                val x = ((hi shl 8) or lo).toFloat()
                                val y = hpAlpha * (hpPrevOut + x - hpPrevIn)
                                hpPrevIn = x
                                hpPrevOut = y
                                val clamped = y.toInt().coerceIn(-32768, 32767)
                                frameBuffer[i] = (clamped and 0xFF).toByte()
                                frameBuffer[i + 1] = ((clamped shr 8) and 0xFF).toByte()
                                i += 2
                            }
                        }

                        pcmOut.write(frameBuffer, 0, read)
                        val streamingSpeechDetected = callbacks.onAudioFrame(frameBuffer, read)
                        val rms = computeRms(frameBuffer, read)
                        if (rms > peakRms) peakRms = rms
                        val now = System.currentTimeMillis()

                        // Detect broken OEM VOICE_RECOGNITION / NoiseSuppressor HAL producing dead zeros
                        if (!switchedToMicFallback &&
                            sourceIdx == 0 &&
                            (now - attemptStartTime) >= 1200L &&
                            peakRms < 15f
                        ) {
                            switchedToMicFallback = true
                            retryWithFallbackSource = true
                            pcmOut.reset()
                            calibratedFrames = 0
                            noiseFloorRms = if (noiseFilterMode == NoiseFilterMode.NORMAL) 42f else 95f
                            peakRms = 0f
                            hpPrevIn = 0f
                            hpPrevOut = 0f
                            startTime = now
                            lastSpeechTime = now
                            clauseStartByteOffset = 0
                            clauseHasSpeech = false
                            clauseSpeechFrames = 0
                            lastSnapshotByteSize = 0
                            break
                        }

                        // Adaptive min-tracking noise floor calibration:
                        // Also gently adapts upward during quiet non-speech periods so steady OEM/AC hum
                        // can never lock silence detection indefinitely.
                        val currentDynamicThreshold = (noiseFloorRms * thresholdMultiplier)
                            .coerceIn(thresholdFloor, thresholdCap)

                        if (calibratedFrames < 4) {
                            if (rms > 1f) {
                                noiseFloorRms = if (calibratedFrames == 0) {
                                    rms.coerceAtMost(260f)
                                } else {
                                    minOf(noiseFloorRms, rms).coerceIn(22f, 260f)
                                }
                                calibratedFrames++
                            }
                        } else if (!speechStarted && rms < noiseFloorRms * 1.5f) {
                            noiseFloorRms = (noiseFloorRms * 0.90f + rms * 0.10f).coerceIn(22f, 420f)
                        } else if (rms < noiseFloorRms) {
                            noiseFloorRms = (noiseFloorRms * 0.88f + rms * 0.12f).coerceIn(22f, 380f)
                        } else if (speechStarted && rms < currentDynamicThreshold * 0.92f) {
                            noiseFloorRms = (noiseFloorRms * 0.96f + rms * 0.04f).coerceIn(22f, 380f)
                        }

                        val dynamicThreshold = (noiseFloorRms * thresholdMultiplier)
                            .coerceIn(thresholdFloor, thresholdCap)
                        val normalized = (rms / (dynamicThreshold * 2.2f)).coerceIn(0.05f, 1f)

                        if (rms >= dynamicThreshold) {
                            consecutiveSpeechFrames++
                            // Require >=2 consecutive frames (100ms) or a clear voice peak (>=1.45x)
                            // so single 50ms ambient crackles/hum spikes never reset silence timeout.
                            val confirmedSpeechFrame = consecutiveSpeechFrames >= 2 || rms >= dynamicThreshold * 1.45f
                            if (confirmedSpeechFrame) {
                                speechStarted = true
                                lastSpeechTime = now
                                clauseHasSpeech = true
                                clauseSpeechFrames++
                            }
                        } else {
                            consecutiveSpeechFrames = 0
                        }

                        if (streamingSpeechDetected) {
                            speechStarted = true
                            lastSpeechTime = now
                            clauseHasSpeech = true
                            clauseSpeechFrames++
                        }

                        withContext(Dispatchers.Main) {
                            callbacks.onAmplitude(normalized, speechStarted)
                        }

                        // Emit periodic live PCM snapshot (~800ms) for zero-cost local Sherpa live preview
                        if (enableLiveSnapshots &&
                            speechStarted &&
                            !manualFinishRequested &&
                            (now - lastSnapshotTime) >= LIVE_SNAPSHOT_INTERVAL_MS &&
                            pcmOut.size() - lastSnapshotByteSize >= 9600 // >= 300ms new audio
                        ) {
                            lastSnapshotTime = now
                            lastSnapshotByteSize = pcmOut.size()
                            val snapshot = pcmOut.toByteArray()
                            val bounded = if (snapshot.size > MAX_LIVE_SNAPSHOT_BYTES) {
                                snapshot.copyOfRange(snapshot.size - MAX_LIVE_SNAPSHOT_BYTES, snapshot.size)
                            } else {
                                snapshot
                            }
                            withContext(Dispatchers.Main) {
                                callbacks.onLiveSnapshot(bounded)
                            }
                        }

                        // Emit completed mid-sentence clause chunk (~750ms natural breath after >=1.5s speech)
                        // for pure-cloud progressive OpenAI/Groq streaming without double-billing!
                        val silentMs = now - lastSpeechTime
                        if (enableClauseStreaming &&
                            speechStarted &&
                            clauseHasSpeech &&
                            clauseSpeechFrames >= 24 && // >= ~1.2s active speech frames
                            silentMs in CLAUSE_PAUSE_MS until (silenceTimeoutMs - 300L).coerceAtLeast(CLAUSE_PAUSE_MS + 200L) &&
                            !manualFinishRequested
                        ) {
                            val totalBytes = pcmOut.size()
                            if (totalBytes - clauseStartByteOffset >= 32_000) { // >= 1.0s audio
                                val full = pcmOut.toByteArray()
                                val chunk = full.copyOfRange(clauseStartByteOffset, full.size)
                                clauseStartByteOffset = full.size
                                clauseHasSpeech = false
                                clauseSpeechFrames = 0
                                clauseEmittedCount++
                                withContext(Dispatchers.Main) {
                                    callbacks.onClauseChunk(chunk)
                                }
                            }
                        }

                        if (manualFinishRequested) {
                            break
                        }

                        if (speechStarted && silentMs >= silenceTimeoutMs) {
                            break
                        }

                        if (!speechStarted && (now - startTime) >= noSpeechTimeoutMs) {
                            withContext(Dispatchers.Main) { callbacks.onNoSpeechTimeout() }
                            return@launch
                        }

                        // Hard safety cap: 45 seconds per utterance
                        if ((now - startTime) >= 45_000L) {
                            break
                        }
                    }
                } catch (e: Exception) {
                    if (isActive) {
                        withContext(Dispatchers.Main) {
                            callbacks.onError(e.localizedMessage ?: "錄音中斷")
                        }
                    }
                    return@launch
                } finally {
                    try {
                        noiseSuppressor?.release()
                    } catch (_: Exception) {
                    }
                    try {
                        echoCanceler?.release()
                    } catch (_: Exception) {
                    }
                    try {
                        recorder.stop()
                    } catch (_: Exception) {
                    }
                    recorder.release()
                }

                if (retryWithFallbackSource) {
                    sourceIdx++
                    continue
                }
                break
            }

            if (!isActive) return@launch
            val allBytes = pcmOut.toByteArray()
            val finalBytes = if (enableClauseStreaming && clauseEmittedCount > 0) {
                if (clauseHasSpeech && allBytes.size - clauseStartByteOffset > 4800) {
                    allBytes.copyOfRange(clauseStartByteOffset, allBytes.size)
                } else {
                    ByteArray(0)
                }
            } else {
                allBytes
            }

            val hasSoftManualSpeech = manualFinishRequested && peakRms >= 35f && allBytes.size > 3200
            if (clauseEmittedCount > 0 || ((speechStarted || hasSoftManualSpeech) && finalBytes.size > 3200)) {
                withContext(Dispatchers.Main) { callbacks.onCaptured(finalBytes) }
            } else {
                withContext(Dispatchers.Main) { callbacks.onNoSpeechTimeout() }
            }
        }
    }

    fun requestFinish() {
        manualFinishRequested = true
    }

    fun stop() {
        captureJob?.cancel()
        captureJob = null
    }

    private fun computeRms(buffer: ByteArray, length: Int): Float {
        var sum = 0.0
        var samples = 0
        var i = 0
        while (i + 1 < length) {
            val lo = buffer[i].toInt() and 0xFF
            val hi = buffer[i + 1].toInt()
            val sample = (hi shl 8) or lo
            sum += sample.toDouble() * sample.toDouble()
            samples++
            i += 2
        }
        return if (samples == 0) 0f else sqrt(sum / samples).toFloat()
    }

    companion object {
        private const val LIVE_SNAPSHOT_INTERVAL_MS = 820L
        private const val CLAUSE_PAUSE_MS = 1150L
        private const val MAX_LIVE_SNAPSHOT_BYTES = 16000 * 2 * 14 // keep latest 14s for fast live preview
    }
}
