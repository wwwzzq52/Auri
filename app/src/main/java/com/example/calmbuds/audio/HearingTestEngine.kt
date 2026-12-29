package com.example.calmbuds.audio

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import com.example.calmbuds.model.HEARING_TEST_FREQS_HZ
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

enum class TestEar(val label: String) {
    LEFT("左耳"),
    RIGHT("右耳")
}

data class HearingTestUiState(
    val isTesting: Boolean = false,
    val currentEar: TestEar = TestEar.LEFT,
    val freqIndex: Int = 0,               // 0..5 across 250..8000 Hz
    val toneLevelDbFs: Float = -38f,      // -60 dBFS (very quiet) .. -6 dBFS (loud, ear-safe cap)
    val leftMeasuredDb: List<Float?> = List(6) { null },
    val rightMeasuredDb: List<Float?> = List(6) { null },
    val statusNote: String = "在安静环境中佩戴耳机，从轻声开始调节到「刚好能听见」该频率纯音。"
) {
    val currentFreqHz: Int get() = HEARING_TEST_FREQS_HZ.getOrElse(freqIndex) { 1000 }
    val completedSteps: Int get() = leftMeasuredDb.count { it != null } + rightMeasuredDb.count { it != null }
    val totalSteps: Int get() = HEARING_TEST_FREQS_HZ.size * 2
}

/**
 * 48 kHz Pure-Tone Audiometric Sweep Synthesizer with exact 25 ms Hann-window fade-in/out.
 *
 * Android 17 Strict Lifecycle Compliance:
 * - Requests AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE before playback.
 * - Explicitly sets SPATIALIZATION_BEHAVIOR_NEVER and bypasses global EQ so L/R isolation is exact.
 * - Immediately stops writes, releases AudioTrack, and abandons AudioFocus on ON_PAUSE / background!
 */
class HearingTestEngine(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _uiState = MutableStateFlow(HearingTestUiState())
    val uiState: StateFlow<HearingTestUiState> = _uiState.asStateFlow()

    @Volatile
    private var playing = false

    @Volatile
    private var sessionToken: Long = 0L

    @Volatile
    private var activeFreqHz: Double = 1000.0

    @Volatile
    private var activeEar: TestEar = TestEar.LEFT

    @Volatile
    private var activeLevelDbFs: Float = -38f

    private var playJob: Job? = null
    private var focusRequest: AudioFocusRequest? = null

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (change == AudioManager.AUDIOFOCUS_LOSS ||
            change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
        ) {
            pauseAndReleaseAudio("检测到其他音频抢占焦点，已暂停测听。")
        }
    }

    fun startOrResumeTest() {
        val s = _uiState.value
        activeEar = s.currentEar
        activeFreqHz = s.currentFreqHz.toDouble()
        activeLevelDbFs = s.toneLevelDbFs
        startToneLoop()
    }

    fun adjustLevelDb(deltaDb: Float) {
        val next = (_uiState.value.toneLevelDbFs + deltaDb).coerceIn(MIN_DBFS, MAX_DBFS)
        activeLevelDbFs = next
        _uiState.update { it.copy(toneLevelDbFs = next) }
    }

    fun setLevelDb(levelDb: Float) {
        val next = levelDb.coerceIn(MIN_DBFS, MAX_DBFS)
        activeLevelDbFs = next
        _uiState.update { it.copy(toneLevelDbFs = next) }
    }

    fun selectStep(ear: TestEar, freqIdx: Int) {
        val clamped = freqIdx.coerceIn(0, HEARING_TEST_FREQS_HZ.lastIndex)
        activeEar = ear
        activeFreqHz = HEARING_TEST_FREQS_HZ[clamped].toDouble()
        _uiState.update {
            it.copy(
                currentEar = ear,
                freqIndex = clamped,
                toneLevelDbFs = -38f
            )
        }
        activeLevelDbFs = -38f
    }

    /**
     * Records the user's "barely audible" threshold for the current ear & frequency, and advances
     * cleanly to the next step. Returns the finished (leftThresholds, rightThresholds) pair once
     * all 12 points are captured.
     */
    fun confirmCurrentThreshold(): Pair<List<Float>, List<Float>>? {
        val s = _uiState.value
        // Convert dBFS (-60..-6) into positive relative threshold elevation (0..54 dB)
        val thresholdElevation = (s.toneLevelDbFs - MIN_DBFS).coerceIn(0f, MAX_DBFS - MIN_DBFS)
        val newLeft = s.leftMeasuredDb.toMutableList()
        val newRight = s.rightMeasuredDb.toMutableList()
        if (s.currentEar == TestEar.LEFT) {
            newLeft[s.freqIndex] = thresholdElevation
        } else {
            newRight[s.freqIndex] = thresholdElevation
        }

        val allDone = newLeft.all { it != null } && newRight.all { it != null }
        if (allDone) {
            pauseAndReleaseAudio("双耳 6 频点测听完成！已自动生成左右耳独立补偿曲线。")
            _uiState.update {
                it.copy(
                    leftMeasuredDb = newLeft,
                    rightMeasuredDb = newRight
                )
            }
            return newLeft.map { it ?: 0f } to newRight.map { it ?: 0f }
        }

        // Advance to next unmeasured step
        val nextEar: TestEar
        val nextIdx: Int
        if (s.freqIndex < HEARING_TEST_FREQS_HZ.lastIndex) {
            nextEar = s.currentEar
            nextIdx = s.freqIndex + 1
        } else {
            nextEar = if (s.currentEar == TestEar.LEFT) TestEar.RIGHT else TestEar.LEFT
            nextIdx = 0
        }

        activeEar = nextEar
        activeFreqHz = HEARING_TEST_FREQS_HZ[nextIdx].toDouble()
        activeLevelDbFs = -38f

        _uiState.update {
            it.copy(
                currentEar = nextEar,
                freqIndex = nextIdx,
                toneLevelDbFs = -38f,
                leftMeasuredDb = newLeft,
                rightMeasuredDb = newRight,
                statusNote = "正在测试 ${nextEar.label} ${HEARING_TEST_FREQS_HZ[nextIdx]} Hz · 请调至刚好能听见"
            )
        }
        return null
    }

    fun resetTest() {
        pauseAndReleaseAudio("已重置测听记录，点击开始重新测听。")
        activeEar = TestEar.LEFT
        activeFreqHz = HEARING_TEST_FREQS_HZ[0].toDouble()
        activeLevelDbFs = -38f
        _uiState.value = HearingTestUiState()
    }

    /**
     * MUST be called from Activity/Compose ON_PAUSE & ON_STOP!
     * Immediately halts PCM writes, stops/releases AudioTrack, and abandons AudioFocus.
     */
    fun pauseAndReleaseAudio(note: String = "已暂停提示音。") {
        sessionToken++
        playing = false
        isTestingGlobally = false
        playJob?.cancel()
        playJob = null
        abandonFocus()
        EqualizerManager.getInstance(appContext).setTemporarilyBypassed(BYPASS_REASON, false)
        SafeVolumeGuard.getInstance(appContext).refreshStateOnly()
        _uiState.update {
            it.copy(isTesting = false, statusNote = note)
        }
    }

    fun release() {
        pauseAndReleaseAudio()
        scope.cancel()
    }

    private fun startToneLoop() {
        if (playing) return
        val btSink = BluetoothAudioRouting.findConnectedBluetoothOutput(audioManager)
        if (btSink == null) {
            _uiState.update {
                it.copy(
                    isTesting = false,
                    statusNote = "请先连接蓝牙耳机后再开始个性化听感测听。"
                )
            }
            return
        }

        val attrs = BluetoothAudioRouting.buildPureStereoAttributes()

        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener(focusChangeListener)
            .build()
        val granted = audioManager?.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (!granted) {
            _uiState.update {
                it.copy(isTesting = false, statusNote = "请先暂停其他音乐后重试。")
            }
            return
        }
        focusRequest = req

        // Bypass global EQ & SafeVolumeGuard during hearing test so L/R isolation stays exact
        EqualizerManager.getInstance(appContext).setTemporarilyBypassed(BYPASS_REASON, true)
        val myToken = ++sessionToken
        isTestingGlobally = true
        playing = true
        _uiState.update {
            it.copy(
                isTesting = true,
                statusNote = "正在播放${it.currentEar.label}提示音，请调至刚好能听见"
            )
        }

        playJob = scope.launch {
            val (track, sr) = BluetoothAudioRouting.createPureStereoTrack(btSink)

            val chunkFrames = 480
            val stereoPcm = ShortArray(chunkFrames * 2)
            val cycleFrames = (CYCLE_MS * sr) / 1000
            val toneFrames = (TONE_MS * sr) / 1000
            val hannFrames = (HANN_FADE_MS * sr) / 1000

            var frameInCycle = 0
            var phase = 0.0
            track.play()

            try {
                while (isActive && playing && myToken == sessionToken) {
                    val freq = activeFreqHz
                    val ear = activeEar
                    // Ear-safe dynamic range capped at MAX_DBFS (-6 dBFS ≈ 0.50 peak)
                    val amp = 10.0.pow(activeLevelDbFs.toDouble() / 20.0).coerceIn(0.0005, 0.51)
                    val playLeft = ear == TestEar.LEFT
                    val playRight = ear == TestEar.RIGHT
                    val phaseInc = (2.0 * PI * freq) / sr

                    for (i in 0 until chunkFrames) {
                        val env = when {
                            frameInCycle < hannFrames -> {
                                0.5 * (1.0 - cos(PI * frameInCycle.toDouble() / hannFrames))
                            }
                            frameInCycle < toneFrames - hannFrames -> 1.0
                            frameInCycle < toneFrames -> {
                                val k = (toneFrames - frameInCycle).toDouble()
                                0.5 * (1.0 - cos(PI * k / hannFrames))
                            }
                            else -> 0.0
                        }

                        val sampleShort = if (env > 1e-6) {
                            phase += phaseInc
                            if (phase > 2.0 * PI) phase -= 2.0 * PI
                            ((sin(phase) * env * amp).coerceIn(-1.0, 1.0) * 32767.0).toInt().coerceIn(-32768, 32767).toShort()
                        } else {
                            phase = 0.0
                            0.toShort()
                        }

                        stereoPcm[i * 2] = if (playLeft) sampleShort else 0
                        stereoPcm[i * 2 + 1] = if (playRight) sampleShort else 0

                        frameInCycle++
                        if (frameInCycle >= cycleFrames) frameInCycle = 0
                    }

                    val written = track.write(stereoPcm, 0, stereoPcm.size)
                    if (written < 0) break
                }
            } finally {
                runCatching {
                    track.pause()
                    track.flush()
                    track.stop()
                }
                track.release()
                if (myToken == sessionToken) {
                    playing = false
                    isTestingGlobally = false
                    abandonFocus()
                    EqualizerManager.getInstance(appContext).setTemporarilyBypassed(BYPASS_REASON, false)
                    SafeVolumeGuard.getInstance(appContext).refreshStateOnly()
                    _uiState.update { it.copy(isTesting = false) }
                }
            }
        }
    }

    private fun abandonFocus() {
        focusRequest?.let { req ->
            runCatching { audioManager?.abandonAudioFocusRequest(req) }
            focusRequest = null
        }
    }

    companion object {
        private const val BYPASS_REASON = "HEARING_TEST"
        private const val HANN_FADE_MS = 25
        private const val TONE_MS = 320
        private const val CYCLE_MS = 600
        const val MIN_DBFS = -60f
        const val MAX_DBFS = -6f

        @Volatile
        var isTestingGlobally: Boolean = false
            private set
    }
}
