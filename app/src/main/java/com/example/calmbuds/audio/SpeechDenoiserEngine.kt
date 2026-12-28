package com.example.calmbuds.audio

import com.example.calmbuds.model.DenoiseStrength
import com.example.calmbuds.model.MicSource
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

interface SpeechDenoiserEngine {
    fun initialize(sampleRate: Int = 16000): Boolean
    fun processFrame(input: ShortArray, output: ShortArray): Float // VAD probability (0..1)
    fun release()
}

/**
 * Pure-Kotlin real-time STFT Decision-Directed Wiener speech denoiser (16 kHz mono, zero NDK dependency).
 *
 * Pipeline per 128-sample hop (8 ms):
 * 1. 1st-order high-pass filter (~85 Hz) removing wind/handling rumble.
 * 2. 256-sample periodic Hann analysis window + iterative Radix-2 Cooley-Tukey FFT.
 * 3. Online stationary noise PSD estimator (tracks fan/AC/traffic floor while protecting speech).
 * 4. Decision-directed Wiener gain with preset oversubtraction & floor + frequency/time smoothing
 *    to suppress "musical noise" artifacts.
 * 5. Inverse FFT + 50% overlap-add synthesis + gentle soft limiter.
 */
class SpectralSpeechDenoiser(
    @Volatile var strength: DenoiseStrength = DenoiseStrength.STANDARD
) : SpeechDenoiserEngine {

    private val frameSize = FRAME_SIZE
    private val hopSize = HOP_SIZE
    private val bins = frameSize / 2 + 1

    private val window = DoubleArray(frameSize) { i ->
        0.5 * (1.0 - cos(2.0 * PI * i / frameSize))
    }

    private val inputRing = DoubleArray(frameSize)
    private val overlapOut = DoubleArray(hopSize)

    private val fftReal = DoubleArray(frameSize)
    private val fftImag = DoubleArray(frameSize)

    private val noisePsd = DoubleArray(bins) { 1e-4 }
    private val prevGain = DoubleArray(bins) { 1.0 }
    private val currGain = DoubleArray(bins) { 1.0 }
    private val smoothGain = DoubleArray(bins) { 1.0 }
    private val prevSpeechPsd = DoubleArray(bins)

    private var frameCount = 0
    private var hpPrevIn = 0.0
    private var hpPrevOut = 0.0

    var lastSuppressionDb: Float = 0f
        private set

    override fun initialize(sampleRate: Int): Boolean {
        reset()
        return true
    }

    fun reset() {
        inputRing.fill(0.0)
        overlapOut.fill(0.0)
        noisePsd.fill(1e-4)
        prevGain.fill(1.0)
        currGain.fill(1.0)
        smoothGain.fill(1.0)
        prevSpeechPsd.fill(0.0)
        frameCount = 0
        hpPrevIn = 0.0
        hpPrevOut = 0.0
        lastSuppressionDb = 0f
    }

    override fun processFrame(input: ShortArray, output: ShortArray): Float {
        val total = min(input.size, output.size)
        if (total < hopSize) {
            input.copyInto(output, endIndex = total)
            return 0f
        }
        val inHop = ShortArray(hopSize)
        val outHop = ShortArray(hopSize)
        var vadSum = 0f
        var hops = 0
        var offset = 0
        while (offset + hopSize <= total) {
            System.arraycopy(input, offset, inHop, 0, hopSize)
            vadSum += processHop(inHop, outHop)
            System.arraycopy(outHop, 0, output, offset, hopSize)
            offset += hopSize
            hops++
        }
        if (offset < total) {
            System.arraycopy(input, offset, output, offset, total - offset)
        }
        return if (hops > 0) vadSum / hops else 0f
    }

    /**
     * Processes exactly [HOP_SIZE] (128) PCM16 samples and writes denoised samples to [outHop].
     * Returns estimated speech presence probability (0f..1f).
     */
    fun processHop(inHop: ShortArray, outHop: ShortArray): Float {
        // Shift old half frame left and load new high-passed hop
        System.arraycopy(inputRing, hopSize, inputRing, 0, hopSize)
        for (i in 0 until hopSize) {
            val raw = inHop[i] / 32768.0
            // 1st-order high-pass filter (~85 Hz @ 16 kHz)
            val hp = 0.967 * (hpPrevOut + raw - hpPrevIn)
            hpPrevIn = raw
            hpPrevOut = hp
            inputRing[hopSize + i] = hp
        }

        // Apply Hann analysis window
        for (i in 0 until frameSize) {
            fftReal[i] = inputRing[i] * window[i]
            fftImag[i] = 0.0
        }

        // Forward FFT
        fft(fftReal, fftImag, inverse = false)

        val (oversub, floorGain) = when (strength) {
            DenoiseStrength.LIGHT -> 1.15 to 0.14
            DenoiseStrength.STANDARD -> 1.75 to 0.06
            DenoiseStrength.STRONG -> 2.55 to 0.025
        }

        frameCount++
        var totalInEnergy = 1e-12
        var totalOutEnergy = 1e-12
        var speechBins = 0

        for (k in 0 until bins) {
            val re = fftReal[k]
            val im = fftImag[k]
            val power = re * re + im * im
            totalInEnergy += power

            // Seed noise floor from the first 10 frames (~80 ms)
            if (frameCount <= 10) {
                noisePsd[k] = if (frameCount == 1) max(power, 1e-6) else (noisePsd[k] * 0.78 + power * 0.22)
            } else {
                val postSnr = power / max(noisePsd[k], 1e-9)
                when {
                    // Track downward quickly when quieter than current noise floor
                    power < noisePsd[k] -> noisePsd[k] = noisePsd[k] * 0.90 + power * 0.10
                    // Track upward slowly only when unlikely to be strong speech
                    postSnr < 2.4 -> noisePsd[k] = noisePsd[k] * 0.985 + power * 0.015
                }
            }

            val noiseFloor = max(noisePsd[k] * oversub, 1e-9)
            val postSnr = power / noiseFloor
            if (postSnr > 3.2 && k in 3..95) speechBins++

            // Decision-directed a-priori SNR estimate (Ephraim-Malah style)
            val alphaDd = 0.92
            val instSnr = max(postSnr - 1.0, 0.0)
            val prevTerm = prevSpeechPsd[k] / noiseFloor
            val priorSnr = alphaDd * prevTerm + (1.0 - alphaDd) * instSnr

            val wiener = priorSnr / (priorSnr + 1.0)
            val clamped = max(wiener, floorGain)

            // Smooth gain over time to avoid fluttering/musical noise
            currGain[k] = prevGain[k] * 0.35 + clamped * 0.65
            prevGain[k] = currGain[k]
            prevSpeechPsd[k] = (currGain[k] * currGain[k]) * power
        }

        // Light 3-bin frequency smoothing
        for (k in 0 until bins) {
            smoothGain[k] = when (k) {
                0 -> currGain[0] * 0.8 + currGain[1] * 0.2
                bins - 1 -> currGain[bins - 2] * 0.2 + currGain[bins - 1] * 0.8
                else -> currGain[k - 1] * 0.2 + currGain[k] * 0.6 + currGain[k + 1] * 0.2
            }
        }

        // Apply symmetric real-signal spectral mask
        for (k in 0 until bins) {
            val g = smoothGain[k]
            fftReal[k] *= g
            fftImag[k] *= g
            totalOutEnergy += fftReal[k] * fftReal[k] + fftImag[k] * fftImag[k]
            if (k in 1 until bins - 1) {
                val mirror = frameSize - k
                fftReal[mirror] *= g
                fftImag[mirror] *= g
            }
        }

        // Inverse FFT
        fft(fftReal, fftImag, inverse = true)

        // Overlap-add synthesis (periodic Hann at 50% overlap sums to constant 1.0)
        for (i in 0 until hopSize) {
            val sample = overlapOut[i] + fftReal[i]
            // Gentle soft limiter preventing clipping on loud plosives
            val limited = tanh(sample * 1.08) / 1.08
            outHop[i] = (limited * 32767.0).toInt().coerceIn(-32768, 32767).toShort()
            overlapOut[i] = fftReal[hopSize + i]
        }

        val suppression = (-10.0 * log10(max(totalOutEnergy / totalInEnergy, 1e-4))).toFloat().coerceIn(0f, 32f)
        lastSuppressionDb = lastSuppressionDb * 0.82f + suppression * 0.18f

        val vadProb = (speechBins / 18f).coerceIn(0f, 1f)
        return vadProb
    }

    override fun release() {
        reset()
    }

    /**
     * In-place iterative Radix-2 Cooley-Tukey FFT (length must be power of 2).
     */
    private fun fft(re: DoubleArray, im: DoubleArray, inverse: Boolean) {
        val n = re.size
        // Bit-reversal permutation
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }

        val sign = if (inverse) 1.0 else -1.0
        var len = 2
        while (len <= n) {
            val half = len shr 1
            val angle = sign * (2.0 * PI / len)
            val wLenRe = cos(angle)
            val wLenIm = sin(angle)
            var start = 0
            while (start < n) {
                var wRe = 1.0
                var wIm = 0.0
                for (k in 0 until half) {
                    val uIdx = start + k
                    val vIdx = uIdx + half
                    val vRe = re[vIdx] * wRe - im[vIdx] * wIm
                    val vIm = re[vIdx] * wIm + im[vIdx] * wRe
                    val uRe = re[uIdx]
                    val uIm = im[uIdx]
                    re[uIdx] = uRe + vRe
                    im[uIdx] = uIm + vIm
                    re[vIdx] = uRe - vRe
                    im[vIdx] = uIm - vIm
                    val nextWRe = wRe * wLenRe - wIm * wLenIm
                    wIm = wRe * wLenIm + wIm * wLenRe
                    wRe = nextWRe
                }
                start += len
            }
            len = len shl 1
        }

        if (inverse) {
            val invN = 1.0 / n
            for (i in 0 until n) {
                re[i] *= invN
                im[i] *= invN
            }
        }
    }

    /** Utility helper for offline re-processing with a new preset strength. */
    fun processBufferCopy(raw: ShortArray): Pair<ShortArray, Float> {
        reset()
        val out = ShortArray(raw.size)
        val inHop = ShortArray(hopSize)
        val outHop = ShortArray(hopSize)
        var supSum = 0f
        var hops = 0
        var offset = 0
        while (offset + hopSize <= raw.size) {
            System.arraycopy(raw, offset, inHop, 0, hopSize)
            processHop(inHop, outHop)
            System.arraycopy(outHop, 0, out, offset, hopSize)
            supSum += lastSuppressionDb
            hops++
            offset += hopSize
        }
        val avgSup = if (hops > 0) supSum / hops else 0f
        return out to avgSup
    }

    companion object {
        const val SAMPLE_RATE = 16000
        const val FRAME_SIZE = 256
        const val HOP_SIZE = 128

        fun estimateRmsLevel(samples: ShortArray, count: Int = samples.size): Float {
            if (count <= 0) return 0f
            var sum = 0.0
            for (i in 0 until count) {
                val v = samples[i] / 32768.0
                sum += v * v
            }
            val rms = sqrt(sum / count)
            val db = 20.0 * ln(max(rms, 1e-5)) / ln(10.0)
            return ((db + 55.0) / 50.0).toFloat().coerceIn(0.06f, 1f)
        }
    }
}

object SpeechMicRouterNote {
    fun describe(source: MicSource): String = when (source) {
        MicSource.PHONE -> "手机麦克风：采样清晰、底噪更低，配合软件降噪通常比蓝牙通话麦更好听。"
        MicSource.BLUETOOTH_SCO -> "蓝牙耳机麦克风：通过 Android 通信设备路由采集，若未连接蓝牙通话麦会自动回退到手机麦。"
    }
}
