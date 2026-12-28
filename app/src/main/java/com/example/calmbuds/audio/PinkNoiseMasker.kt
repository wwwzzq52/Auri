package com.example.calmbuds.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.example.calmbuds.model.AmbientSoundType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Warm, low-pass-filtered ambient soundscape generator (replaces bright raw pink-noise hiss).
 *
 * - DEEP_BROWN: Brownian integration + 2-stage ~340 Hz low-pass + DC blocker + slow ocean wave LFO.
 * - SOFT_RAIN: Gentle warm ~600 Hz low-passed bed + soft randomly decaying raindrop envelopes.
 * - CABIN: Smooth 2-stage ~450 Hz low-passed pink hum with slow breathing modulation.
 * - OFF: Silence (AudioTrack pauses cleanly while idle so zero background hiss can occur).
 */
class PinkNoiseMasker(
    private val sampleRate: Int = 44100
) {
    @Volatile
    private var running = false

    @Volatile
    private var targetGain = 0f

    @Volatile
    private var soundType: AmbientSoundType = AmbientSoundType.DEEP_BROWN

    private var currentGain = 0f

    // Pink filter state (Paul Kellet)
    private var b0 = 0.0
    private var b1 = 0.0
    private var b2 = 0.0
    private var b3 = 0.0
    private var b4 = 0.0
    private var b5 = 0.0
    private var b6 = 0.0

    // Brown / low-pass / DC blocker state
    private var brown = 0.0
    private var lp1 = 0.0
    private var lp2 = 0.0
    private var dcPrevIn = 0.0
    private var dcPrevOut = 0.0

    // Soft raindrop state
    private var dropEnv = 0.0
    private var dropPhase = 0.0
    private var dropFreq = 900.0
    private var dropDecay = 0.9985
    private var dropLp = 0.0

    // Slow organic LFO
    private var lfoPhase = 0.0

    fun setTargetGain(gain: Float) {
        targetGain = gain.coerceIn(0f, 1f)
    }

    fun setSoundType(type: AmbientSoundType) {
        soundType = type
    }

    suspend fun start() = withContext(Dispatchers.Default) {
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        val pcm = ShortArray(1024)
        running = true
        var playing = false

        try {
            while (isActive && running) {
                val activeType = soundType
                val effectiveTarget = if (activeType == AmbientSoundType.OFF) 0f else targetGain

                // Pause completely when off and faded out — guarantees zero hiss & saves battery.
                if (effectiveTarget <= 0.0005f && currentGain <= 0.0005f) {
                    currentGain = 0f
                    if (playing) {
                        runCatching {
                            track.pause()
                            track.flush()
                        }
                        playing = false
                    }
                    delay(80)
                    continue
                }

                if (!playing) {
                    runCatching { track.play() }
                    playing = true
                }

                for (i in pcm.indices) {
                    currentGain += (effectiveTarget - currentGain) * 0.0012f
                    val raw = when (activeType) {
                        AmbientSoundType.OFF -> 0.0
                        AmbientSoundType.DEEP_BROWN -> nextDeepBrownSample()
                        AmbientSoundType.SOFT_RAIN -> nextSoftRainSample()
                        AmbientSoundType.CABIN -> nextCabinSample()
                    }
                    val scaled = (raw * currentGain * 0.36 * Short.MAX_VALUE)
                        .toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    pcm[i] = scaled.toShort()
                }
                track.write(pcm, 0, pcm.size)
            }
        } finally {
            running = false
            runCatching { track.stop() }
            track.release()
        }
    }

    fun stop() {
        running = false
        targetGain = 0f
    }

    /** Warm deep ocean / low cabin rumble with all harsh highs rolled off above ~340 Hz. */
    private fun nextDeepBrownSample(): Double {
        val white = Random.nextDouble(-1.0, 1.0)
        brown = (brown + white * 0.032) * 0.996
        brown = brown.coerceIn(-1.0, 1.0)

        // 2-stage cascaded 1-pole low-pass (~340 Hz)
        val a = 0.046
        lp1 += a * (brown - lp1)
        lp2 += a * (lp1 - lp2)

        // Gentle DC blocker (~40 Hz)
        val dc = lp2 - dcPrevIn + 0.995 * dcPrevOut
        dcPrevIn = lp2
        dcPrevOut = dc

        // Slow soothing wave LFO (0.12 Hz)
        lfoPhase += (2.0 * PI * 0.12) / sampleRate
        if (lfoPhase > 2.0 * PI) lfoPhase -= 2.0 * PI
        val lfo = 0.86 + 0.14 * sin(lfoPhase)

        return (dc * 3.8 * lfo).coerceIn(-1.0, 1.0)
    }

    /** Gentle warm rain: low-passed pink bed (~600 Hz) + soft random droplet taps. */
    private fun nextSoftRainSample(): Double {
        val pink = nextWarmPink()
        val aBed = 0.078 // ~600 Hz cutoff
        lp1 += aBed * (pink - lp1)
        lp2 += aBed * (lp1 - lp2)

        // Trigger occasional soft raindrops (avg ~10–14/sec)
        if (dropEnv < 0.002 && Random.nextDouble() < 0.00028) {
            dropEnv = 0.20 + Random.nextDouble() * 0.35
            dropFreq = 680.0 + Random.nextDouble() * 580.0
            dropDecay = 0.9978 + Random.nextDouble() * 0.0014
        }
        var drop = 0.0
        if (dropEnv >= 0.002) {
            dropPhase += (2.0 * PI * dropFreq) / sampleRate
            if (dropPhase > 2.0 * PI) dropPhase -= 2.0 * PI
            val rawDrop = sin(dropPhase) * dropEnv
            dropLp += 0.18 * (rawDrop - dropLp)
            drop = dropLp * 0.45
            dropEnv *= dropDecay
        }

        lfoPhase += (2.0 * PI * 0.08) / sampleRate
        if (lfoPhase > 2.0 * PI) lfoPhase -= 2.0 * PI
        val breeze = 0.90 + 0.10 * sin(lfoPhase)

        return ((lp2 * 1.45 * breeze) + drop).coerceIn(-1.0, 1.0)
    }

    /** Smooth airplane cabin air hum: 2-stage low-passed pink (~450 Hz) + gentle breathing. */
    private fun nextCabinSample(): Double {
        val pink = nextWarmPink()
        val a = 0.060 // ~450 Hz cutoff
        lp1 += a * (pink - lp1)
        lp2 += a * (lp1 - lp2)

        lfoPhase += (2.0 * PI * 0.09) / sampleRate
        if (lfoPhase > 2.0 * PI) lfoPhase -= 2.0 * PI
        val mod = 0.92 + 0.08 * sin(lfoPhase)

        return (lp2 * 1.85 * mod).coerceIn(-1.0, 1.0)
    }

    private fun nextWarmPink(): Double {
        val white = Random.nextDouble(-1.0, 1.0)
        b0 = 0.99886 * b0 + white * 0.0555179
        b1 = 0.99332 * b1 + white * 0.0750759
        b2 = 0.96900 * b2 + white * 0.1538520
        b3 = 0.86650 * b3 + white * 0.3104856
        b4 = 0.55000 * b4 + white * 0.5329522
        b5 = -0.7616 * b5 - white * 0.0168980
        val out = b0 + b1 + b2 + b3 + b4 + b5 + b6 + white * 0.5362
        b6 = white * 0.115926
        return (out * 0.11).coerceIn(-1.0, 1.0)
    }
}
