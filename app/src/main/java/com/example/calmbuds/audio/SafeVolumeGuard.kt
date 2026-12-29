package com.example.calmbuds.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

data class SafeVolumeGuardState(
    val enabled: Boolean = true,
    val capPercent: Int = 60,
    val currentVolumePercent: Int = 0,
    val currentStep: Int = 0,
    val maxStep: Int = 15,
    val isBluetoothRouted: Boolean = false,
    val lastClampedMs: Long = 0L,
    val lastClampedFromPercent: Int = 0,
    val clampedCount: Int = 0
)

/**
 * Dual-layer hard Bluetooth media volume ceiling:
 * 1. Hardware layer: immediately snaps STREAM_MUSIC back down to capSteps on VOLUME_CHANGED,
 *    ContentObserver, active watchdog polling (120 ms while music is playing / 400 ms idle),
 *    and staggered post-connect / post-clamp bounce-back checks (+60 ms / +160 ms).
 * 2. Acoustic digital layer: the instant curVol exceeds capSteps, applies negative digital
 *    pre-amp attenuation (up to -36 dB) through EqualizerManager so the song CANNOT crescendo
 *    upward even during brief AVRCP Absolute Volume hardware races!
 */
class SafeVolumeGuard private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow(readSnapshot(lastClampedMs = 0L, fromPct = 0, count = 0))
    val state: StateFlow<SafeVolumeGuardState> = _state.asStateFlow()

    private var started = false
    private var receiverRegistered = false
    private var observerRegistered = false
    private var audioCallbackRegistered = false
    @Volatile
    private var audioCallbackReadyAtMs: Long = 0L
    @Volatile
    private var lastUiShownMs: Long = 0L

    private var watchdogJob: Job? = null
    private var burstRunnables: MutableList<Runnable> = mutableListOf()

    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_VOLUME_CHANGED -> {
                    val stream = intent.getIntExtra(EXTRA_VOLUME_STREAM_TYPE, -1)
                    if (stream != AudioManager.STREAM_MUSIC) return
                    val newVal = intent.getIntExtra(EXTRA_VOLUME_STREAM_VALUE, -1)
                    val am = audioManager ?: return
                    val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                    val capSteps = ((maxVol * getCapPercent()) / 100).coerceIn(1, maxVol)
                    // NEVER suppress clamping when volume exceeds ceiling!
                    if (newVal > capSteps || am.getStreamVolume(AudioManager.STREAM_MUSIC) > capSteps) {
                        enforceIfNeeded(reason = "VOLUME_CHANGED", showSystemUi = true)
                    } else {
                        resetDigitalSafetyCut()
                        refreshStateOnly()
                    }
                }
                ACTION_STREAM_DEVICES_CHANGED -> {
                    val stream = intent.getIntExtra(EXTRA_VOLUME_STREAM_TYPE, -1)
                    if (stream == AudioManager.STREAM_MUSIC || stream == -1) {
                        updateWatchdogState()
                        if (isBluetoothMusicOutputActive()) {
                            enforceOnConnect("STREAM_DEVICES_CHANGED")
                        } else {
                            resetDigitalSafetyCut()
                            refreshStateOnly()
                        }
                    }
                }
                AudioManager.ACTION_AUDIO_BECOMING_NOISY -> {
                    resetDigitalSafetyCut()
                    updateWatchdogState()
                    refreshStateOnly()
                }
            }
        }
    }

    private val volumeObserver = object : ContentObserver(mainHandler) {
        override fun onChange(selfChange: Boolean, uri: android.net.Uri?) {
            val path = uri?.lastPathSegment.orEmpty()
            if (path.isNotEmpty() && !path.contains("volume", ignoreCase = true)) return
            if (!isEnabled() || !isBluetoothMusicOutputActive()) return
            val am = audioManager ?: return
            val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val capSteps = ((maxVol * getCapPercent()) / 100).coerceIn(1, maxVol)
            if (am.getStreamVolume(AudioManager.STREAM_MUSIC) > capSteps) {
                enforceIfNeeded(reason = "SETTINGS_OBSERVER", showSystemUi = false)
            }
        }
    }

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            updateWatchdogState()
            val hasBtSink = addedDevices.any { it.isSink && it.isBluetoothOutputType() }
            if (hasBtSink && System.currentTimeMillis() >= audioCallbackReadyAtMs) {
                enforceOnConnect("AUDIO_DEVICE_ADDED")
            } else {
                refreshStateOnly()
            }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            updateWatchdogState()
            if (!isBluetoothMusicOutputActive()) {
                resetDigitalSafetyCut()
            }
            refreshStateOnly()
        }
    }

    fun start() {
        if (started) {
            updateWatchdogState()
            refreshStateOnly()
            return
        }
        started = true

        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(ACTION_VOLUME_CHANGED)
                addAction(ACTION_STREAM_DEVICES_CHANGED)
                addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            }
            runCatching {
                ContextCompat.registerReceiver(
                    appContext,
                    volumeReceiver,
                    filter,
                    ContextCompat.RECEIVER_EXPORTED
                )
                receiverRegistered = true
            }
        }

        if (!observerRegistered) {
            runCatching {
                appContext.contentResolver.registerContentObserver(
                    Settings.System.CONTENT_URI,
                    true,
                    volumeObserver
                )
                observerRegistered = true
            }
        }

        if (!audioCallbackRegistered) {
            runCatching {
                audioCallbackReadyAtMs = System.currentTimeMillis() + 1400L
                audioManager?.registerAudioDeviceCallback(audioDeviceCallback, mainHandler)
                audioCallbackRegistered = true
            }
        }

        updateWatchdogState()
        refreshStateOnly()
        if (isBluetoothMusicOutputActive()) {
            enforceIfNeeded(reason = "START", showSystemUi = false)
        }
    }

    @Synchronized
    private fun updateWatchdogState() {
        val shouldRun = isEnabled() && isBluetoothMusicOutputActive()
        if (!shouldRun) {
            watchdogJob?.cancel()
            watchdogJob = null
            resetDigitalSafetyCut()
            return
        }
        if (watchdogJob?.isActive == true) return
        watchdogJob = scope.launch {
            while (isActive) {
                if (!isEnabled() || !isBluetoothMusicOutputActive()) {
                    resetDigitalSafetyCut()
                    break
                }
                enforceIfNeeded(reason = "WATCHDOG", showSystemUi = false)
                val playing = runCatching { audioManager?.isMusicActive == true }.getOrDefault(false)
                delay(if (playing) WATCHDOG_PLAYING_MS else WATCHDOG_IDLE_MS)
            }
        }
    }

    fun isEnabled(): Boolean = prefs.getBoolean(KEY_ENABLED, true)

    fun getCapPercent(): Int = prefs.getInt(KEY_PERCENT, DEFAULT_CAP_PERCENT)
        .coerceIn(MIN_CAP_PERCENT, MAX_CAP_PERCENT)

    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
        updateWatchdogState()
        if (enabled) {
            enforceIfNeeded(reason = "USER_ENABLE", showSystemUi = true)
        } else {
            resetDigitalSafetyCut()
            refreshStateOnly()
        }
    }

    fun setCapPercent(percent: Int) {
        val clamped = percent.coerceIn(MIN_CAP_PERCENT, MAX_CAP_PERCENT)
        prefs.edit().putInt(KEY_PERCENT, clamped).apply()
        updateWatchdogState()
        if (isEnabled()) {
            enforceIfNeeded(reason = "USER_SLIDER", showSystemUi = true)
        } else {
            resetDigitalSafetyCut()
            refreshStateOnly()
        }
    }

    fun enforceOnConnect(reason: String) {
        start()
        updateWatchdogState()
        mainHandler.post {
            burstRunnables.forEach { mainHandler.removeCallbacks(it) }
            burstRunnables.clear()

            CONNECT_BURST_DELAYS_MS.forEachIndexed { idx, delayMs ->
                val task = Runnable {
                    enforceIfNeeded(
                        reason = "${reason}_T${delayMs}ms",
                        showSystemUi = idx == 0
                    )
                }
                burstRunnables.add(task)
                if (delayMs == 0L) {
                    task.run()
                } else {
                    mainHandler.postDelayed(task, delayMs)
                }
            }
        }
    }

    fun enforceIfNeeded(reason: String, showSystemUi: Boolean = false): Boolean {
        val am = audioManager ?: return false
        val btRouted = isBluetoothMusicOutputActive()
        val enabled = isEnabled()
        val capPercent = getCapPercent()
        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val curVol = am.getStreamVolume(AudioManager.STREAM_MUSIC)

        if (!enabled || !btRouted ||
            FindEarbudsController.isRingingGlobally ||
            AcousticCleanerController.isCleaningGlobally ||
            HearingTestEngine.isTestingGlobally
        ) {
            resetDigitalSafetyCut()
            _state.value = readSnapshot(
                lastClampedMs = _state.value.lastClampedMs,
                fromPct = _state.value.lastClampedFromPercent,
                count = _state.value.clampedCount,
                btRoutedOverride = btRouted
            )
            return false
        }

        val capSteps = ((maxVol * capPercent) / 100).coerceIn(1, maxVol)
        if (curVol > capSteps) {
            val fromPct = (curVol * 100f / maxVol).roundToInt().coerceIn(0, 100)
            val now = System.currentTimeMillis()
            val excessSteps = (curVol - capSteps).coerceAtLeast(1)

            // 1. Acoustic digital pre-amp clamp immediately kills upward loudness spikes during AVRCP race
            val digitalCutDb = -(excessSteps * 4.0f).coerceAtMost(36f)
            runCatching {
                EqualizerManager.getInstance(appContext).setSafetyAttenuationDb(digitalCutDb)
            }

            // 2. Hardware volume snap-back (rate-limit system volume UI flag to avoid flicker)
            val allowUi = showSystemUi && (now - lastUiShownMs >= 1500L)
            if (allowUi) lastUiShownMs = now
            val flags = if (allowUi) AudioManager.FLAG_SHOW_UI else 0
            val ok = runCatching {
                am.setStreamVolume(AudioManager.STREAM_MUSIC, capSteps, flags)
                true
            }.onFailure { err ->
                Log.w(TAG, "setStreamVolume failed ($reason)", err)
            }.getOrDefault(false)

            // 3. Re-verify rapidly against delayed AVRCP Absolute Volume bounce-back from earbuds
            mainHandler.postDelayed({ verifyBounceBack() }, 60L)
            mainHandler.postDelayed({ verifyBounceBack() }, 160L)

            if (ok) {
                Log.i(TAG, "Clamped BT STREAM_MUSIC $curVol -> $capSteps / $maxVol (cut=${digitalCutDb}dB, cap=$capPercent%, reason=$reason)")
                _state.value = readSnapshot(
                    lastClampedMs = now,
                    fromPct = fromPct,
                    count = _state.value.clampedCount + 1,
                    btRoutedOverride = true
                )
                return true
            }
        } else {
            resetDigitalSafetyCut()
        }

        _state.value = readSnapshot(
            lastClampedMs = _state.value.lastClampedMs,
            fromPct = _state.value.lastClampedFromPercent,
            count = _state.value.clampedCount,
            btRoutedOverride = btRouted
        )
        return false
    }

    private fun verifyBounceBack() {
        val am = audioManager ?: return
        if (!isEnabled() || !isBluetoothMusicOutputActive()) {
            resetDigitalSafetyCut()
            return
        }
        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val capSteps = ((maxVol * getCapPercent()) / 100).coerceIn(1, maxVol)
        val curVol = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (curVol > capSteps) {
            val excessSteps = (curVol - capSteps).coerceAtLeast(1)
            runCatching {
                EqualizerManager.getInstance(appContext)
                    .setSafetyAttenuationDb(-(excessSteps * 4.0f).coerceAtMost(36f))
            }
            runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, capSteps, 0) }
        } else {
            resetDigitalSafetyCut()
        }
    }

    private fun resetDigitalSafetyCut() {
        runCatching {
            EqualizerManager.getInstance(appContext).setSafetyAttenuationDb(0f)
        }
    }

    fun refreshStateOnly() {
        updateWatchdogState()
        _state.value = readSnapshot(
            lastClampedMs = _state.value.lastClampedMs,
            fromPct = _state.value.lastClampedFromPercent,
            count = _state.value.clampedCount
        )
    }

    fun isBluetoothMusicOutputActive(): Boolean {
        val am = audioManager ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val routed = runCatching {
                am.getAudioDevicesForAttributes(MEDIA_ATTRIBUTES)
            }.getOrNull()
            if (!routed.isNullOrEmpty()) {
                return routed.any { it.isBluetoothOutputType() }
            }
        }
        val outputs = runCatching { am.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull()
            ?: return false
        return outputs.any { it.isBluetoothOutputType() }
    }

    private fun AudioDeviceInfo.isBluetoothOutputType(): Boolean {
        return when (type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> true
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_BLE_BROADCAST -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            else -> false
        }
    }

    private fun readSnapshot(
        lastClampedMs: Long,
        fromPct: Int,
        count: Int,
        btRoutedOverride: Boolean? = null
    ): SafeVolumeGuardState {
        val am = audioManager
        val maxVol = am?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 15
        val curVol = am?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
        val curPct = (curVol * 100f / maxVol).roundToInt().coerceIn(0, 100)
        return SafeVolumeGuardState(
            enabled = isEnabled(),
            capPercent = getCapPercent(),
            currentVolumePercent = curPct,
            currentStep = curVol,
            maxStep = maxVol,
            isBluetoothRouted = btRoutedOverride ?: isBluetoothMusicOutputActive(),
            lastClampedMs = lastClampedMs,
            lastClampedFromPercent = fromPct,
            clampedCount = count
        )
    }

    companion object {
        private const val TAG = "CalmVolumeGuard"
        private const val PREFS_NAME = "calmbuds_prefs"
        private const val KEY_ENABLED = "connect_safe_enabled"
        private const val KEY_PERCENT = "connect_safe_percent"
        private const val DEFAULT_CAP_PERCENT = 60
        const val MIN_CAP_PERCENT = 15
        const val MAX_CAP_PERCENT = 95
        private const val WATCHDOG_PLAYING_MS = 120L
        private const val WATCHDOG_IDLE_MS = 400L

        private const val ACTION_VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"
        private const val ACTION_STREAM_DEVICES_CHANGED = "android.media.STREAM_DEVICES_CHANGED_ACTION"
        private const val EXTRA_VOLUME_STREAM_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE"
        private const val EXTRA_VOLUME_STREAM_VALUE = "android.media.EXTRA_VOLUME_STREAM_VALUE"

        private val CONNECT_BURST_DELAYS_MS = longArrayOf(0L, 250L, 600L, 1100L, 1800L, 2800L, 4200L)

        private val MEDIA_ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        @Volatile
        private var instance: SafeVolumeGuard? = null

        fun getInstance(context: Context): SafeVolumeGuard {
            return instance ?: synchronized(this) {
                instance ?: SafeVolumeGuard(context.applicationContext).also { instance = it }
            }
        }

        fun enforceOnConnect(context: Context, reason: String) {
            getInstance(context).enforceOnConnect(reason)
        }
    }
}
