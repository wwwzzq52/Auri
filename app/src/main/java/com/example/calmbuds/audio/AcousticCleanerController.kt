package com.example.calmbuds.audio

import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import com.example.calmbuds.model.FindEarbudsChannel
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
import kotlin.math.roundToInt
import kotlin.math.sin

enum class AcousticCleanMode(val label: String, val subtitle: String, val durationSec: Int) {
    WATER_EJECT(
        label = "声波排水",
        subtitle = "165Hz 脉冲共振 · 驱离出音网水渍",
        durationSec = 30
    ),
    DUST_CLEAN(
        label = "高频清灰",
        subtitle = "高频扫频微振 · 抖落防尘网浮灰",
        durationSec = 30
    )
}

data class AcousticCleanerUiState(
    val mode: AcousticCleanMode = AcousticCleanMode.WATER_EJECT,
    val channel: FindEarbudsChannel = FindEarbudsChannel.BOTH,
    val isRunning: Boolean = false,
    val remainingSec: Int = 30,
    val progress: Float = 0f,
    val currentFreqHz: Int = 165,
    val systemMonoWarning: Boolean = false,
    val statusMessage: String = "请先摘下耳机并将出音孔朝下轻放，点击下方按钮开始声波清理。"
)

/**
 * Pure-Kotlin acoustic water-ejection & high-frequency dust-cleaning waveform generator.
 * Routes strictly to connected Bluetooth earbuds via USAGE_MEDIA + setPreferredDevice(btSink),
 * applies a gentle 2-second ramp-in, and restores the original volume on stop/completion.
 */
class AcousticCleanerController(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _uiState = MutableStateFlow(AcousticCleanerUiState())
    val uiState: StateFlow<AcousticCleanerUiState> = _uiState.asStateFlow()

    @Volatile
    private var running = false
    @Volatile
    private var sessionToken: Long = 0L
    private var cleanJob: Job? = null
    private var savedMusicVolume: Int? = null

    fun selectMode(mode: AcousticCleanMode) {
        if (running) stop()
        _uiState.update {
            it.copy(
                mode = mode,
                remainingSec = mode.durationSec,
                progress = 0f,
                currentFreqHz = if (mode == AcousticCleanMode.WATER_EJECT) 165 else 1200,
                statusMessage = mode.subtitle
            )
        }
    }

    fun selectChannel(channel: FindEarbudsChannel) {
        val monoOn = isSystemMonoEnabled()
        _uiState.update {
            it.copy(
                channel = channel,
                systemMonoWarning = monoOn && channel != FindEarbudsChannel.BOTH
            )
        }
    }

    fun refreshMonoStatus() {
        val monoOn = isSystemMonoEnabled()
        _uiState.update {
            it.copy(systemMonoWarning = monoOn && it.channel != FindEarbudsChannel.BOTH)
        }
    }

    private fun isSystemMonoEnabled(): Boolean {
        return runCatching {
            Settings.System.getInt(appContext.contentResolver, "master_mono", 0) == 1
        }.getOrDefault(false)
    }

    fun toggle() {
        if (running) stop() else start()
    }

    fun start() {
        if (running) return
        val btSink = BluetoothAudioRouting.findConnectedBluetoothOutput(audioManager)
        if (btSink == null) {
            _uiState.update {
                it.copy(
                    isRunning = false,
                    statusMessage = "未检测到已连接的蓝牙耳机音频通道，请先连接耳机后再运行声波清理。"
                )
            }
            return
        }

        val mode = _uiState.value.mode
        val durationSec = mode.durationSec.toDouble()
        val monoOn = isSystemMonoEnabled()
        val myToken = ++sessionToken
        running = true
        isCleaningGlobally = true
        // Pause global session-0 EQ while single-ear cleaning runs so zero stereo crossfeed occurs!
        EqualizerManager.getInstance(appContext).setTemporarilyBypassed(BYPASS_REASON, true)

        val am = audioManager
        val maxVol = am?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 15
        savedMusicVolume = am?.getStreamVolume(AudioManager.STREAM_MUSIC)
        val cleanVol = (maxVol * 0.88f).roundToInt().coerceIn(1, maxVol)
        runCatching { am?.setStreamVolume(AudioManager.STREAM_MUSIC, cleanVol, 0) }

        _uiState.update {
            it.copy(
                isRunning = true,
                remainingSec = mode.durationSec,
                progress = 0f,
                systemMonoWarning = monoOn && it.channel != FindEarbudsChannel.BOTH,
                statusMessage = if (monoOn && it.channel != FindEarbudsChannel.BOTH) {
                    "检测到系统辅助开启了「单声道音频」，双耳会同时发声！请先关闭系统单声道。"
                } else {
                    "正在运行${mode.label}（${it.channel.label} · 已禁用系统空间混音防串音）"
                }
            )
        }

        cleanJob = scope.launch {
            val (track, sr) = BluetoothAudioRouting.createPureStereoTrack(btSink)
            val routedOk = runCatching { track.setPreferredDevice(btSink) }.getOrDefault(false)
            if (!routedOk) {
                runCatching { track.release() }
                if (myToken == sessionToken) {
                    finishCleanup("无法锁定蓝牙耳机音频通道，已取消清理。")
                }
                return@launch
            }

            val framesPerChunk = 480
            val stereoPcm = ShortArray(framesPerChunk * 2)
            var totalFrame = 0L
            var phase1 = 0.0
            var phase2 = 0.0
            var lastUiTickSec = -1.0
            var completedNormally = false

            track.play()
            try {
                while (isActive && running && myToken == sessionToken) {
                    val tSecNow = totalFrame.toDouble() / sr
                    if (tSecNow >= durationSec) {
                        completedNormally = true
                        break
                    }

                    if (tSecNow - lastUiTickSec >= 0.25) {
                        lastUiTickSec = tSecNow
                        if (BluetoothAudioRouting.findConnectedBluetoothOutput(audioManager) == null) {
                            _uiState.update { it.copy(statusMessage = "蓝牙耳机已断开，清理已自动停止。") }
                            break
                        }
                        val rem = (durationSec - tSecNow).coerceAtLeast(0.0).roundToInt()
                        val prog = (tSecNow / durationSec).toFloat().coerceIn(0f, 1f)
                        val curFreq = computeInstantFreqHz(mode, tSecNow).roundToInt()
                        _uiState.update {
                            it.copy(
                                remainingSec = rem,
                                progress = prog,
                                currentFreqHz = curFreq
                            )
                        }
                    }

                    val ch = _uiState.value.channel
                    val playLeft = ch != FindEarbudsChannel.RIGHT
                    val playRight = ch != FindEarbudsChannel.LEFT

                    for (i in 0 until framesPerChunk) {
                        val t = totalFrame.toDouble() / sr
                        val fadeIn = (t / 2.0).coerceIn(0.0, 1.0)
                        val fadeOut = ((durationSec - t) / 0.6).coerceIn(0.0, 1.0)
                        val masterEnv = fadeIn * fadeOut

                        val sample = when (mode) {
                            AcousticCleanMode.WATER_EJECT -> {
                                val f = 165.0 + 14.0 * sin(2.0 * PI * 0.45 * t)
                                phase1 += (2.0 * PI * f) / sr
                                phase2 += (2.0 * PI * (f * 2.0)) / sr
                                if (phase1 > 2.0 * PI) phase1 -= 2.0 * PI
                                if (phase2 > 2.0 * PI) phase2 -= 2.0 * PI
                                val pulse = 0.55 + 0.45 * sin(2.0 * PI * 2.6 * t)
                                (sin(phase1) * 0.78 + sin(phase2) * 0.22) * pulse * masterEnv * 0.92
                            }
                            AcousticCleanMode.DUST_CLEAN -> {
                                val sweepU = (t % 2.5) / 2.5
                                val f = 450.0 + 2950.0 * sweepU
                                phase1 += (2.0 * PI * f) / sr
                                phase2 += (2.0 * PI * (f * 1.5)) / sr
                                if (phase1 > 2.0 * PI) phase1 -= 2.0 * PI
                                if (phase2 > 2.0 * PI) phase2 -= 2.0 * PI
                                val burstCycle = t % 0.35
                                val burstEnv = if (burstCycle < 0.24) sin(PI * (burstCycle / 0.24)) else 0.15
                                (sin(phase1) * 0.75 + sin(phase2) * 0.25) * burstEnv * masterEnv * 0.88
                            }
                        }.coerceIn(-1.0, 1.0)

                        val sampleShort = (sample * 32767.0).toInt().coerceIn(-32768, 32767).toShort()
                        stereoPcm[i * 2] = if (playLeft) sampleShort else 0
                        stereoPcm[i * 2 + 1] = if (playRight) sampleShort else 0
                        totalFrame++
                    }
                    track.write(stereoPcm, 0, stereoPcm.size)
                }
            } finally {
                runCatching { track.stop() }
                track.release()
                if (myToken == sessionToken) {
                    val msg = if (completedNormally) {
                        "${mode.label}已完成并恢复原音量！如有需要可轻甩耳机后再次运行。"
                    } else {
                        "已停止声波清理并恢复原音量。"
                    }
                    finishCleanup(msg)
                }
            }
        }
    }

    fun stop() {
        sessionToken++
        running = false
        isCleaningGlobally = false
        cleanJob?.cancel()
        cleanJob = null
        restoreSavedVolume()
        EqualizerManager.getInstance(appContext).setTemporarilyBypassed(BYPASS_REASON, false)
        SafeVolumeGuard.getInstance(appContext).refreshStateOnly()
        _uiState.update {
            it.copy(
                isRunning = false,
                remainingSec = it.mode.durationSec,
                progress = 0f,
                statusMessage = "已停止声波清理并恢复原音量。"
            )
        }
    }

    private fun finishCleanup(message: String) {
        running = false
        isCleaningGlobally = false
        restoreSavedVolume()
        EqualizerManager.getInstance(appContext).setTemporarilyBypassed(BYPASS_REASON, false)
        SafeVolumeGuard.getInstance(appContext).refreshStateOnly()
        _uiState.update {
            it.copy(
                isRunning = false,
                remainingSec = it.mode.durationSec,
                progress = 0f,
                statusMessage = message
            )
        }
    }

    private fun restoreSavedVolume() {
        val am = audioManager ?: return
        savedMusicVolume?.let { orig ->
            runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, orig, 0) }
            savedMusicVolume = null
        }
    }

    private fun computeInstantFreqHz(mode: AcousticCleanMode, t: Double): Double = when (mode) {
        AcousticCleanMode.WATER_EJECT -> 165.0 + 14.0 * sin(2.0 * PI * 0.45 * t)
        AcousticCleanMode.DUST_CLEAN -> 450.0 + 2950.0 * ((t % 2.5) / 2.5)
    }

    fun release() {
        stop()
        scope.cancel()
    }

    companion object {
        private const val BYPASS_REASON = "ACOUSTIC_CLEANER"

        @Volatile
        var isCleaningGlobally: Boolean = false
            private set
    }
}
