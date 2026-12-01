package com.example.security

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin on-device DSP acoustic voiceprint engine.
 * Captures 16kHz PCM audio via AudioRecord on Dispatchers.IO and computes a 24-D L2-normalized
 * feature vector (20 Mel-like spectral bands + RMS energy + ZCR + Pitch F0 + Dynamic Range).
 */
class AudioVoiceprintEngine(private val context: Context) {

    companion object {
        private const val SAMPLE_RATE = 16000
        private const val VECTOR_DIM = 24

        fun averageVectors(samples: List<FloatArray>): FloatArray {
            if (samples.isEmpty()) return FloatArray(VECTOR_DIM)
            val dim = samples.first().size
            val avg = FloatArray(dim) { i ->
                samples.map { it[i] }.average().toFloat()
            }
            return normalizeL2(avg)
        }

        fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
            if (a.size != b.size || a.isEmpty()) return 0f
            var dot = 0f
            var na = 0f
            var nb = 0f
            for (i in a.indices) {
                dot += a[i] * b[i]
                na += a[i] * a[i]
                nb += b[i] * b[i]
            }
            val denom = sqrt(na) * sqrt(nb)
            return if (denom > 1e-6f) (dot / denom).coerceIn(-1f, 1f) else 0f
        }

        fun matchesOwner(sample: FloatArray, reference: FloatArray?, threshold: Float): Boolean {
            if (reference == null) return true // Not yet enrolled
            return cosineSimilarity(sample, reference) >= threshold
        }

        private fun normalizeL2(vec: FloatArray): FloatArray {
            var sumSq = 0f
            for (v in vec) sumSq += v * v
            val norm = sqrt(sumSq)
            if (norm < 1e-6f) return vec
            return FloatArray(vec.size) { i -> vec[i] / norm }
        }
    }

    suspend fun recordSample(
        durationMs: Long = 2400L,
        onLevelUpdate: (Float) -> Unit = {}
    ): Result<FloatArray> = withContext(Dispatchers.IO) {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return@withContext Result.failure(SecurityException("Microphone permission required"))
        }

        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val recorder = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
        }.getOrElse {
            return@withContext Result.failure(it)
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return@withContext Result.failure(IllegalStateException("AudioRecord failed to initialize"))
        }

        val totalSamplesTarget = ((SAMPLE_RATE * durationMs) / 1000L).toInt()
        val captured = FloatArray(totalSamplesTarget)
        val chunk = ShortArray(1024)
        var offset = 0

        try {
            recorder.startRecording()
            while (offset < totalSamplesTarget) {
                val read = recorder.read(chunk, 0, minOf(chunk.size, totalSamplesTarget - offset))
                if (read > 0) {
                    var sumSq = 0.0
                    for (i in 0 until read) {
                        val s = chunk[i] / 32768f
                        captured[offset + i] = s
                        sumSq += s * s
                    }
                    val rms = sqrt(sumSq / read).toFloat().coerceIn(0f, 1f)
                    onLevelUpdate((rms * 4.5f).coerceIn(0f, 1f))
                    offset += read
                } else if (read < 0) {
                    break
                }
            }
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
        }

        if (offset < SAMPLE_RATE / 2) {
            return@withContext Result.failure(IllegalStateException("Audio capture too short"))
        }

        val vector = withContext(Dispatchers.Default) {
            extractAcousticVector(captured.copyOf(offset))
        }
        Result.success(vector)
    }

    /**
     * Extracts a compact 24-dimensional voiceprint descriptor from PCM audio.
     */
    fun extractAcousticVector(pcm: FloatArray): FloatArray {
        val frameSize = 512
        val hop = 256
        val bands = 20
        val bandAcc = DoubleArray(bands)
        var activeFrames = 0
        var zcrSum = 0.0
        var rmsSum = 0.0
        var peakRms = 0.0

        // Mel-like frequencies from 120 Hz to 3800 Hz
        val targetFreqs = DoubleArray(bands) { b ->
            120.0 + (3680.0 * b / (bands - 1))
        }

        var idx = 0
        while (idx + frameSize <= pcm.size) {
            var energy = 0.0
            var crossings = 0
            for (i in 0 until frameSize) {
                val cur = pcm[idx + i].toDouble()
                energy += cur * cur
                if (i > 0 && ((pcm[idx + i - 1] >= 0f) != (pcm[idx + i] >= 0f))) {
                    crossings++
                }
            }
            val rms = sqrt(energy / frameSize)
            if (rms > 0.012) {
                activeFrames++
                rmsSum += rms
                peakRms = max(peakRms, rms)
                zcrSum += crossings.toDouble() / frameSize

                // Goertzel-style DFT energy across 20 voice spectrum bands
                for (b in 0 until bands) {
                    val omega = 2.0 * PI * targetFreqs[b] / SAMPLE_RATE
                    var re = 0.0
                    var im = 0.0
                    for (n in 0 until frameSize step 2) {
                        val w = 0.54 - 0.46 * cos(2.0 * PI * n / frameSize) // Hamming window
                        val sample = pcm[idx + n] * w
                        re += sample * cos(omega * n)
                        im -= sample * sin(omega * n)
                    }
                    val mag = ln(1.0 + sqrt(re * re + im * im))
                    bandAcc[b] += mag
                }
            }
            idx += hop
        }

        val vec = FloatArray(VECTOR_DIM)
        val denom = max(1, activeFrames).toDouble()
        for (b in 0 until bands) {
            vec[b] = (bandAcc[b] / denom).toFloat()
        }
        vec[20] = (rmsSum / denom).toFloat() * 5f
        vec[21] = (zcrSum / denom).toFloat() * 4f
        vec[22] = estimatePitchScore(pcm)
        vec[23] = (peakRms / max(0.001, rmsSum / denom)).toFloat() * 0.25f

        return normalizeL2(vec)
    }

    private fun estimatePitchScore(pcm: FloatArray): Float {
        val len = minOf(pcm.size, 2048)
        if (len < 512) return 0.5f
        val minLag = SAMPLE_RATE / 340 // ~47 samples (340 Hz)
        val maxLag = SAMPLE_RATE / 75  // ~213 samples (75 Hz)
        var bestLag = minLag
        var bestCorr = -1.0
        for (lag in minLag..minOf(maxLag, len / 2)) {
            var corr = 0.0
            for (i in 0 until len - lag step 2) {
                corr += pcm[i] * pcm[i + lag]
            }
            if (corr > bestCorr) {
                bestCorr = corr
                bestLag = lag
            }
        }
        val f0 = SAMPLE_RATE.toFloat() / bestLag
        return ((f0 - 75f) / 265f).coerceIn(0f, 1f)
    }
}
