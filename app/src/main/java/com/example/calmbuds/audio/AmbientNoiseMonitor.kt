package com.example.calmbuds.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.example.calmbuds.model.NoiseScene
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Monitors ambient loudness using the phone microphone (low-overhead RMS -> smoothed dBFS).
 * Includes hysteresis thresholds so NoiseScene doesn't flicker around boundary values.
 */
class AmbientNoiseMonitor(
    private val sampleRate: Int = 16000,
    private val onReading: (dbFs: Float, scene: NoiseScene) -> Unit
) {
    @Volatile
    private var running = false
    private var smoothedDb = -60f
    private var currentScene = NoiseScene.QUIET

    @SuppressLint("MissingPermission")
    suspend fun start() = withContext(Dispatchers.IO) {
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(sampleRate / 5)

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf
        )

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return@withContext
        }

        val buffer = ShortArray(minBuf / 2)
        running = true
        recorder.startRecording()

        try {
            while (isActive && running) {
                val read = recorder.read(buffer, 0, buffer.size)
                if (read > 0) {
                    val db = computeDbFs(buffer, read)
                    // Exponential moving average for smooth metering
                    smoothedDb = smoothedDb * 0.82f + db * 0.18f
                    currentScene = classifyWithHysteresis(smoothedDb, currentScene)
                    onReading(smoothedDb, currentScene)
                }
            }
        } finally {
            running = false
            runCatching { recorder.stop() }
            recorder.release()
        }
    }

    fun stop() {
        running = false
    }

    private fun computeDbFs(samples: ShortArray, count: Int): Float {
        var sumSq = 0.0
        for (i in 0 until count) {
            val normalized = samples[i] / 32768.0
            sumSq += normalized * normalized
        }
        val rms = sqrt(sumSq / count).coerceAtLeast(1e-6)
        return (20.0 * log10(rms)).toFloat().coerceIn(-60f, 0f)
    }

    private fun classifyWithHysteresis(db: Float, current: NoiseScene): NoiseScene {
        return when (current) {
            NoiseScene.QUIET -> when {
                db > -26f -> NoiseScene.LOUD
                db > -38f -> NoiseScene.COMMUTE
                else -> NoiseScene.QUIET
            }
            NoiseScene.COMMUTE -> when {
                db > -26f -> NoiseScene.LOUD
                db < -42f -> NoiseScene.QUIET
                else -> NoiseScene.COMMUTE
            }
            NoiseScene.LOUD -> when {
                db < -42f -> NoiseScene.QUIET
                db < -30f -> NoiseScene.COMMUTE
                else -> NoiseScene.LOUD
            }
        }
    }
}
