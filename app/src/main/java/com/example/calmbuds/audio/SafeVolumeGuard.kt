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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
 * Enforces a real, immediate hardware media volume ceiling whenever a Bluetooth headset is the
 * active audio output device:
 * 1. Staggered multi-stage enforcement burst on headset connection (defeats Android A2DP volume
 *    restore & delayed AVRCP Absolute Volume handshakes that occur 300ms-3500ms after ACL/HFP).
 * 2. Real-time interception via VOLUME_CHANGED_ACTION + STREAM_DEVICES_CHANGED_ACTION +
 *    Settings.System ContentObserver + AudioDeviceCallback so raising volume past the limit while
 *    connected immediately snaps back to the safe ceiling.
 * 3. Automatically yields while FindEarbudsController is actively ringing at max volume.
 */
class SafeVolumeGuard private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(readSnapshot(lastClampedMs = 0L, fromPct = 0, count = 0))
    val state: StateFlow<SafeVolumeGuardState> = _state.asStateFlow()

    private var started = false
    private var receiverRegistered = false
    private var observerRegistered = false
    private var audioCallbackRegistered = false
    @Volatile
    private var audioCallbackReadyAtMs: Long = 0L

    @Volatile
    private var lastSelfClampMs: Long = 0L
    @Volatile
    private var lastSelfClampTarget: Int = -1
    private var burstRunnables: MutableList<Runnable> = mutableListOf()

    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_VOLUME_CHANGED -> {
                    val stream = intent.getIntExtra(EXTRA_VOLUME_STREAM_TYPE, -1)
                    if (stream != AudioManager.STREAM_MUSIC) return
                    val newVal = intent.getIntExtra(EXTRA_VOLUME_STREAM_VALUE, -1)
                    val now = System.currentTimeMillis()
                    if (newVal == lastSelfClampTarget && now - lastSelfClampMs < 280L) {
                        refreshStateOnly()
                        return
                    }
                    enforceIfNeeded(reason = "VOLUME_CHANGED", showSystemUi = true)
                }
                ACTION_STREAM_DEVICES_CHANGED -> {
                    val stream = intent.getIntExtra(EXTRA_VOLUME_STREAM_TYPE, -1)
                    if (stream == AudioManager.STREAM_MUSIC || stream == -1) {
                        if (isBluetoothMusicOutputActive()) {
                            enforceOnConnect("STREAM_DEVICES_CHANGED")
                        } else {
                            refreshStateOnly()
                        }
                    }
                }
                AudioManager.ACTION_AUDIO_BECOMING_NOISY -> {
                    refreshStateOnly()
                }
            }
        }
    }

    private val volumeObserver = object : ContentObserver(mainHandler) {
        override fun onChange(selfChange: Boolean, uri: android.net.Uri?) {
            // Skip unrelated Settings.System changes (e.g. screen brightness) to save battery
            val path = uri?.lastPathSegment.orEmpty()
            if (path.isNotEmpty() && !path.contains("volume", ignoreCase = true)) return
            val now = System.currentTimeMillis()
            if (now - lastSelfClampMs < 280L) return
            if (!isBluetoothMusicOutputActive()) return
            enforceIfNeeded(reason = "SETTINGS_OBSERVER", showSystemUi = false)
        }
    }

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            val hasBtSink = addedDevices.any { it.isSink && it.isBluetoothOutputType() }
            if (hasBtSink && System.currentTimeMillis() >= audioCallbackReadyAtMs) {
                enforceOnConnect("AUDIO_DEVICE_ADDED")
            } else {
                refreshStateOnly()
            }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            refreshStateOnly()
        }
    }

    fun start() {
        if (started) {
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

        refreshStateOnly()
        if (isBluetoothMusicOutputActive()) {
            enforceIfNeeded(reason = "START", showSystemUi = false)
        }
    }

    fun isEnabled(): Boolean = prefs.getBoolean(KEY_ENABLED, true)

    fun getCapPercent(): Int = prefs.getInt(KEY_PERCENT, DEFAULT_CAP_PERCENT).coerceIn(MIN_CAP_PERCENT, MAX_CAP_PERCENT)

    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
        if (enabled) {
            enforceIfNeeded(reason = "USER_ENABLE", showSystemUi = true)
        } else {
            refreshStateOnly()
        }
    }

    fun setCapPercent(percent: Int) {
        val clamped = percent.coerceIn(MIN_CAP_PERCENT, MAX_CAP_PERCENT)
        prefs.edit().putInt(KEY_PERCENT, clamped).apply()
        if (isEnabled()) {
            enforceIfNeeded(reason = "USER_SLIDER", showSystemUi = true)
        } else {
            refreshStateOnly()
        }
    }

    /**
     * Launches a staggered multi-stage volume guard burst right after Bluetooth headset connect
     * so we reliably catch:
     * - Delayed A2DP routing switch (often 400-1000ms after ACL_CONNECTED)
     * - Android AudioService per-device volume restoration
     * - Delayed AVRCP Absolute Volume sync from earbuds (up to ~3s after connect)
     */
    fun enforceOnConnect(reason: String) {
        start()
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
            lastSelfClampMs = now
            lastSelfClampTarget = capSteps
            val flags = if (showSystemUi) AudioManager.FLAG_SHOW_UI else 0
            val ok = runCatching {
                am.setStreamVolume(AudioManager.STREAM_MUSIC, capSteps, flags)
                true
            }.onFailure { err ->
                Log.w(TAG, "setStreamVolume failed ($reason)", err)
            }.getOrDefault(false)

            if (ok) {
                Log.i(TAG, "Clamped BT STREAM_MUSIC $curVol -> $capSteps / $maxVol (cap=$capPercent%, reason=$reason)")
                _state.value = readSnapshot(
                    lastClampedMs = now,
                    fromPct = fromPct,
                    count = _state.value.clampedCount + 1,
                    btRoutedOverride = true
                )
                return true
            }
        }

        _state.value = readSnapshot(
            lastClampedMs = _state.value.lastClampedMs,
            fromPct = _state.value.lastClampedFromPercent,
            count = _state.value.clampedCount,
            btRoutedOverride = btRouted
        )
        return false
    }

    fun refreshStateOnly() {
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
