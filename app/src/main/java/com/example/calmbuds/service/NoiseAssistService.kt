package com.example.calmbuds.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.calmbuds.MainActivity
import com.example.calmbuds.audio.AdaptiveEqController
import com.example.calmbuds.audio.AmbientNoiseMonitor
import com.example.calmbuds.audio.PinkNoiseMasker
import com.example.calmbuds.audio.SafeVolumeGuard
import com.example.calmbuds.data.HeadsetUsageTracker
import com.example.calmbuds.model.AmbientSoundType
import com.example.calmbuds.model.MicSource
import com.example.calmbuds.model.NoiseScene
import com.example.calmbuds.model.NoiseUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class NoiseAssistService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var monitorJob: Job? = null
    private var maskerJob: Job? = null

    private lateinit var monitor: AmbientNoiseMonitor
    private lateinit var masker: PinkNoiseMasker
    private lateinit var eqController: AdaptiveEqController
    private lateinit var audioManager: AudioManager

    // Smart auto-volume compensator state (zero-hiss real anti-noise utility)
    private var baselineVolume: Int? = null
    private var lastAppliedVolume: Int? = null
    private var lastVolumeAdjustMs: Long = 0L

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        audioManager = getSystemService(AudioManager::class.java)
        val guard = SafeVolumeGuard.getInstance(applicationContext)
        guard.start()
        _uiState.update { it.copy(maxSafeVolumeCap = guard.getCapPercent() / 100f) }
        masker = PinkNoiseMasker()
        eqController = AdaptiveEqController(audioSessionId = 0)

        monitor = AmbientNoiseMonitor { dbFs, scene ->
            val current = _uiState.value

            // Optional warm low-pass ambient soundscape (OFF by default — zero hiss)
            val soundActive = current.maskingEnabled && current.ambientSoundType != AmbientSoundType.OFF
            masker.setSoundType(if (soundActive) current.ambientSoundType else AmbientSoundType.OFF)
            val desiredGain = if (!soundActive) {
                0f
            } else if (current.autoMasking) {
                val normalized = ((dbFs + 48f) / 36f).coerceIn(0f, 1f)
                (normalized * current.maxSafeVolumeCap).coerceIn(0f, current.maxSafeVolumeCap)
            } else {
                current.manualMaskingLevel.coerceIn(0f, current.maxSafeVolumeCap)
            }
            masker.setTargetGain(desiredGain)

            // Adaptive vocal-clarity EQ
            eqController.applyScene(scene, current.adaptiveEqEnabled)

            // Zero-hiss intelligent media volume compensation
            val deltaSteps = updateAutoVolume(
                enabled = current.autoVolumeEnabled,
                scene = scene,
                maxSafeCap = current.maxSafeVolumeCap
            )

            _uiState.update {
                it.copy(
                    ambientDbFs = dbFs,
                    scene = scene,
                    appliedMaskingGain = desiredGain,
                    autoVolumeDeltaSteps = deltaSteps,
                    eqEngineStatus = eqController.statusText(),
                    statusMessage = "运行中 · ${scene.label}"
                )
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopAssist()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_PAUSE_MIC -> {
                pauseAmbientMicForRecording()
                return START_STICKY
            }
            ACTION_RESUME_MIC -> {
                resumeAmbientMicAfterRecording()
                return START_STICKY
            }
        }

        startForeground(NOTIFICATION_ID, buildNotification())
        HeadsetUsageTracker.getInstance(applicationContext).start()
        startAssist()
        return START_STICKY
    }

    private fun startAssist() {
        if (_uiState.value.isServiceRunning) return
        _uiState.update { it.copy(isServiceRunning = true, statusMessage = "启动中...") }

        eqController.setEnabled(_uiState.value.adaptiveEqEnabled)
        _uiState.update { it.copy(eqEngineStatus = eqController.statusText()) }

        monitorJob = scope.launch { monitor.start() }
        maskerJob = scope.launch { masker.start() }
    }

    private fun pauseAmbientMicForRecording() {
        if (!_uiState.value.isServiceRunning) return
        monitor.stop()
        monitorJob?.cancel()
        monitorJob = null
    }

    private fun resumeAmbientMicAfterRecording() {
        if (!_uiState.value.isServiceRunning) return
        if (monitorJob?.isActive == true) return
        monitorJob = scope.launch { monitor.start() }
    }

    private fun stopAssist() {
        restoreBaselineVolume()
        monitor.stop()
        masker.stop()
        eqController.release()
        monitorJob?.cancel()
        maskerJob?.cancel()
        _uiState.update {
            it.copy(
                isServiceRunning = false,
                appliedMaskingGain = 0f,
                autoVolumeDeltaSteps = 0,
                eqEngineStatus = "已停止",
                statusMessage = "已停止"
            )
        }
    }

    private fun updateAutoVolume(
        enabled: Boolean,
        scene: NoiseScene,
        maxSafeCap: Float
    ): Int {
        if (!enabled) {
            restoreBaselineVolume()
            return 0
        }

        val playing = runCatching { audioManager.isMusicActive }.getOrDefault(false)
        if (!playing) {
            return (lastAppliedVolume ?: 0) - (baselineVolume ?: lastAppliedVolume ?: 0)
        }

        val now = System.currentTimeMillis()
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)

        // Respect manual user volume changes
        if (baselineVolume == null || (lastAppliedVolume != null && curVol != lastAppliedVolume)) {
            baselineVolume = curVol
            lastAppliedVolume = curVol
        }

        val base = baselineVolume ?: curVol
        val desiredBoost = when (scene) {
            NoiseScene.QUIET -> 0
            NoiseScene.COMMUTE -> 1
            NoiseScene.LOUD -> 2
        }
        val guard = SafeVolumeGuard.getInstance(applicationContext)
        val effectiveCap = if (guard.isEnabled()) {
            guard.getCapPercent() / 100f
        } else {
            maxSafeCap
        }
        val capVol = ((maxVol * effectiveCap).toInt()).coerceIn(1, maxVol)
        val targetVol = if (guard.isEnabled()) {
            (base + desiredBoost).coerceAtMost(capVol).coerceIn(0, maxVol)
        } else {
            (base + desiredBoost).coerceAtMost(maxOf(base, capVol)).coerceIn(0, maxVol)
        }

        if (targetVol != curVol && now - lastVolumeAdjustMs >= VOLUME_COOLDOWN_MS) {
            val ok = runCatching {
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
            }.isSuccess
            if (ok) {
                lastAppliedVolume = targetVol
                lastVolumeAdjustMs = now
            }
        }
        return ((lastAppliedVolume ?: curVol) - base).coerceAtLeast(0)
    }

    private fun restoreBaselineVolume() {
        val base = baselineVolume
        val last = lastAppliedVolume
        if (base != null && last != null && last > base) {
            val cur = runCatching { audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrNull()
            if (cur == last) {
                runCatching { audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, base, 0) }
            }
        }
        baselineVolume = null
        lastAppliedVolume = null
    }

    override fun onDestroy() {
        stopAssist()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, NoiseAssistService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("聆光 · 听感优化与统计服务运行中")
            .setContentText("正在监测环境噪音并动态补偿音量与人声均衡")
            .setContentIntent(openIntent)
            .addAction(0, "停止", stopIntent)
            .setOngoing(true)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "听感优化与环境监测服务",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    companion object {
        const val ACTION_START = "com.example.calmbuds.ACTION_START"
        const val ACTION_STOP = "com.example.calmbuds.ACTION_STOP"
        const val ACTION_PAUSE_MIC = "com.example.calmbuds.ACTION_PAUSE_MIC"
        const val ACTION_RESUME_MIC = "com.example.calmbuds.ACTION_RESUME_MIC"
        private const val CHANNEL_ID = "calmbuds_noise_assist"
        private const val NOTIFICATION_ID = 1001
        private const val VOLUME_COOLDOWN_MS = 3000L

        private val _uiState = MutableStateFlow(NoiseUiState())
        val uiState: StateFlow<NoiseUiState> = _uiState.asStateFlow()

        fun setAutoVolumeEnabled(enabled: Boolean) {
            _uiState.update { it.copy(autoVolumeEnabled = enabled) }
        }

        fun setMaskingEnabled(enabled: Boolean) {
            _uiState.update { it.copy(maskingEnabled = enabled) }
        }

        fun setAmbientSoundType(type: AmbientSoundType) {
            _uiState.update { it.copy(ambientSoundType = type) }
        }

        fun setAutoMasking(auto: Boolean) {
            _uiState.update { it.copy(autoMasking = auto) }
        }

        fun setManualMaskingLevel(level: Float) {
            _uiState.update { it.copy(manualMaskingLevel = level.coerceIn(0f, 1f)) }
        }

        fun setMaxSafeVolumeCap(cap: Float) {
            _uiState.update { it.copy(maxSafeVolumeCap = cap.coerceIn(0.15f, 1f)) }
        }

        fun setAdaptiveEqEnabled(enabled: Boolean) {
            _uiState.update { it.copy(adaptiveEqEnabled = enabled) }
        }

        fun setSpeechMicSource(source: MicSource) {
            _uiState.update { it.copy(speechMicSource = source) }
        }
    }
}
