package com.example.calmbuds.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import com.example.calmbuds.model.DenoiseStrength
import com.example.calmbuds.model.MicSource
import com.example.calmbuds.model.SpeechTestUiState
import com.example.calmbuds.model.SpeechTrackMode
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

/**
 * Dual-buffer speech recording & instant A/B comparison engine.
 *
 * Captures raw PCM16 and denoised PCM16 simultaneously so the user can switch seamlessly between
 * 原声 (A) and 降噪后 (B) mid-playback without restarting, AND re-process the same recording
 * immediately when switching 轻度 / 标准 / 强力 strength presets.
 */
class SpeechComparisonRecorder(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _uiState = MutableStateFlow(SpeechTestUiState())
    val uiState: StateFlow<SpeechTestUiState> = _uiState.asStateFlow()

    private val denoiser = SpectralSpeechDenoiser()

    private var recordJob: Job? = null
    private var playJob: Job? = null

    @Volatile
    private var recordingFlag = false

    @Volatile
    private var playingFlag = false

    @Volatile
    private var activeTrackMode = SpeechTrackMode.DENOISED

    private var rawBuffer: ShortArray = ShortArray(0)
    private var denoisedBuffer: ShortArray = ShortArray(0)
    private var resumeAmbientCallback: (() -> Unit)? = null

    fun setMicSource(source: MicSource) {
        _uiState.update { it.copy(micSource = source) }
    }

    fun setStrength(strength: DenoiseStrength) {
        denoiser.strength = strength
        _uiState.update { it.copy(strength = strength) }

        // If a clip is already recorded, re-process immediately so user can compare strengths!
        val existingRaw = rawBuffer
        if (existingRaw.isNotEmpty() && !recordingFlag) {
            scope.launch {
                val (newDenoised, avgSup) = SpectralSpeechDenoiser(strength).processBufferCopy(existingRaw)
                denoisedBuffer = newDenoised
                _uiState.update {
                    it.copy(
                        avgSuppressionDb = avgSup,
                        statusMessage = "已用「${strength.label}」模式重新降噪（平均抑制 -${"%.1f".format(avgSup)} dB）"
                    )
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun startRecording(
        onPauseAmbientMic: () -> Unit,
        onResumeAmbientMic: () -> Unit
    ) {
        if (recordingFlag) return
        stopPlayback()
        onPauseAmbientMic()
        resumeAmbientCallback = onResumeAmbientMic

        val micSource = _uiState.value.micSource
        val strength = _uiState.value.strength
        denoiser.strength = strength
        denoiser.reset()

        recordingFlag = true
        _uiState.update {
            it.copy(
                isRecording = true,
                isPlaying = false,
                recordedSeconds = 0f,
                playbackProgress = 0f,
                avgSuppressionDb = 0f,
                waveformBars = List(BAR_COUNT) { 0.08f },
                statusMessage = "正在录音…"
            )
        }

        recordJob = scope.launch {
            val usedBtMic = if (micSource == MicSource.BLUETOOTH_SCO) {
                tryRouteBluetoothMic()
            } else {
                false
            }
            val routeMsg = when {
                micSource == MicSource.BLUETOOTH_SCO && usedBtMic -> "正在使用蓝牙耳机麦克风录音…"
                micSource == MicSource.BLUETOOTH_SCO -> "未检测到蓝牙通话麦，已自动回退到手机麦克风…"
                else -> "正在使用手机麦克风录音…"
            }
            _uiState.update { it.copy(statusMessage = routeMsg) }

            val sr = SpectralSpeechDenoiser.SAMPLE_RATE
            val hop = SpectralSpeechDenoiser.HOP_SIZE
            val minBuf = AudioRecord.getMinBufferSize(
                sr,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(hop * 8)

            val recorder = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sr,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf
                )
            }.getOrNull()

            if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder?.release()
                clearBluetoothMicRoute()
                recordingFlag = false
                resumeAmbientCallback?.invoke()
                resumeAmbientCallback = null
                _uiState.update {
                    it.copy(
                        isRecording = false,
                        statusMessage = "麦克风打开失败，请确认已授予录音权限且未被其他应用占用"
                    )
                }
                return@launch
            }

            val maxSamples = sr * MAX_RECORD_SECONDS
            val rawOut = ShortArray(maxSamples)
            val denOut = ShortArray(maxSamples)
            val inHop = ShortArray(hop)
            val outHop = ShortArray(hop)
            val bars = FloatArray(BAR_COUNT) { 0.08f }

            var written = 0
            var supSum = 0f
            var hopCount = 0

            recorder.startRecording()
            try {
                while (isActive && recordingFlag && written + hop <= maxSamples) {
                    val read = recorder.read(inHop, 0, hop)
                    if (read == hop) {
                        denoiser.processHop(inHop, outHop)
                        System.arraycopy(inHop, 0, rawOut, written, hop)
                        System.arraycopy(outHop, 0, denOut, written, hop)
                        written += hop
                        supSum += denoiser.lastSuppressionDb
                        hopCount++

                        // Scroll waveform bars every ~4 hops (~32 ms)
                        if (hopCount % 4 == 0) {
                            val level = SpectralSpeechDenoiser.estimateRmsLevel(inHop, hop)
                            System.arraycopy(bars, 1, bars, 0, BAR_COUNT - 1)
                            bars[BAR_COUNT - 1] = level
                            val secs = written.toFloat() / sr
                            val avgSup = supSum / hopCount
                            _uiState.update {
                                it.copy(
                                    recordedSeconds = secs,
                                    avgSuppressionDb = avgSup,
                                    waveformBars = bars.toList()
                                )
                            }
                        }
                    }
                }
            } finally {
                recordingFlag = false
                runCatching { recorder.stop() }
                recorder.release()
                clearBluetoothMicRoute()
                resumeAmbientCallback?.invoke()
                resumeAmbientCallback = null
            }

            rawBuffer = rawOut.copyOf(written)
            denoisedBuffer = denOut.copyOf(written)
            val finalSecs = written.toFloat() / sr
            val finalSup = if (hopCount > 0) supSum / hopCount else 0f

            // Build summary waveform spanning the whole clip for playback scrubbing feel
            val summaryBars = buildSummaryWaveform(rawBuffer, BAR_COUNT)

            _uiState.update {
                it.copy(
                    isRecording = false,
                    hasRecording = written >= hop * 4,
                    recordedSeconds = finalSecs,
                    avgSuppressionDb = finalSup,
                    playbackProgress = 0f,
                    waveformBars = summaryBars,
                    statusMessage = if (written >= hop * 4) {
                        "录音完成（${"%.1f".format(finalSecs)}s），点击「原声 A」或「降噪后 B」试听对比"
                    } else {
                        "录音时间太短，请至少录 1 秒以上"
                    }
                )
            }
        }
    }

    fun stopRecording() {
        recordingFlag = false
    }

    fun startOrSwitchPlayback(mode: SpeechTrackMode) {
        activeTrackMode = mode
        if (playingFlag) {
            // Instant mid-playback A/B switch without restarting!
            _uiState.update {
                it.copy(
                    activeTrack = mode,
                    statusMessage = "正在播放：${mode.label}（可随时切换对比）"
                )
            }
            return
        }

        val raw = rawBuffer
        val den = denoisedBuffer
        if (raw.isEmpty() || den.isEmpty()) return

        playingFlag = true
        _uiState.update {
            it.copy(
                isPlaying = true,
                activeTrack = mode,
                playbackProgress = 0f,
                statusMessage = "正在播放：${mode.label}（可随时切换对比）"
            )
        }

        playJob = scope.launch {
            val sr = SpectralSpeechDenoiser.SAMPLE_RATE
            val chunk = 512
            val minBuf = AudioTrack.getMinBufferSize(
                sr,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(chunk * 4)

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sr)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            val total = minOf(raw.size, den.size)
            var cursor = 0
            track.play()
            try {
                while (isActive && playingFlag && cursor < total) {
                    val count = minOf(chunk, total - cursor)
                    val src = if (activeTrackMode == SpeechTrackMode.ORIGINAL) raw else den
                    track.write(src, cursor, count)
                    cursor += count
                    val progress = (cursor.toFloat() / total).coerceIn(0f, 1f)
                    _uiState.update { it.copy(playbackProgress = progress) }
                }
            } finally {
                playingFlag = false
                runCatching { track.stop() }
                track.release()
                _uiState.update {
                    it.copy(
                        isPlaying = false,
                        playbackProgress = 0f,
                        statusMessage = "播放结束，可继续切换「原声 A」与「降噪后 B」对比"
                    )
                }
            }
        }
    }

    fun stopPlayback() {
        playingFlag = false
        playJob?.cancel()
        playJob = null
        _uiState.update { it.copy(isPlaying = false, playbackProgress = 0f) }
    }

    fun release() {
        recordingFlag = false
        playingFlag = false
        recordJob?.cancel()
        playJob?.cancel()
        clearBluetoothMicRoute()
        scope.cancel()
    }

    private fun tryRouteBluetoothMic(): Boolean {
        val am = audioManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                val target = am.availableCommunicationDevices.firstOrNull { dev ->
                    dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                } ?: return@runCatching false
                am.setCommunicationDevice(target)
            }.getOrDefault(false)
        } else {
            false
        }
    }

    private fun clearBluetoothMicRoute() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { audioManager?.clearCommunicationDevice() }
        }
    }

    private fun buildSummaryWaveform(samples: ShortArray, buckets: Int): List<Float> {
        if (samples.isEmpty()) return List(buckets) { 0.08f }
        val step = (samples.size / buckets).coerceAtLeast(1)
        val temp = ShortArray(step)
        return List(buckets) { b ->
            val start = b * step
            if (start >= samples.size) return@List 0.08f
            val len = minOf(step, samples.size - start)
            System.arraycopy(samples, start, temp, 0, len)
            SpectralSpeechDenoiser.estimateRmsLevel(temp, len)
        }
    }

    companion object {
        private const val BAR_COUNT = 32
        private const val MAX_RECORD_SECONDS = 60
    }
}
