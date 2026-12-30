package com.example.calmbuds.data

import android.content.Context
import android.media.AudioManager
import com.example.calmbuds.audio.HeadsetLocationStore
import com.example.calmbuds.audio.SafeVolumeGuard
import com.example.calmbuds.audio.SafeVolumeGuardState
import com.example.calmbuds.bluetooth.BluetoothHeadsetMonitor
import com.example.calmbuds.bluetooth.HeadsetAncController
import com.example.calmbuds.model.AncUiState
import com.example.calmbuds.model.DiscoveredHeadset
import com.example.calmbuds.model.HeadsetInfo
import com.example.calmbuds.service.HeadsetPopupWindowManager
import com.example.calmbuds.service.WearDurationReminder
import com.example.calmbuds.service.WearReminderState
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
import kotlin.math.pow

/**
 * Coordinates the shared BluetoothHeadsetMonitor, SafeVolumeGuard, WearDurationReminder, and
 * HeadsetStatsRepository.
 *
 * Power-optimized design: the 5-second sampling loop ONLY runs while a Bluetooth headset is
 * actively connected. When earbuds are disconnected / in the case, zero background timers run.
 */
class HeadsetUsageTracker private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(AudioManager::class.java)

    val repository: HeadsetStatsRepository = HeadsetStatsRepository.getInstance(appContext)
    val headsetMonitor: BluetoothHeadsetMonitor = BluetoothHeadsetMonitor(appContext)
    val ancController: HeadsetAncController = HeadsetAncController(appContext)
    val safeVolumeGuard: SafeVolumeGuard = SafeVolumeGuard.getInstance(appContext)
    val wearReminder: WearDurationReminder = WearDurationReminder.getInstance(appContext)
    val headsetInfo: StateFlow<HeadsetInfo> = headsetMonitor.headsetInfo
    val ancState: StateFlow<AncUiState> = ancController.uiState
    val safeVolumeState: StateFlow<SafeVolumeGuardState> = safeVolumeGuard.state
    val wearReminderState: StateFlow<WearReminderState> = wearReminder.state

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tickJob: Job? = null
    private var connectGuardJob: Job? = null
    private var lastConnectedId: String? = null
    private var lastGuardedId: String? = null
    private var lastLocationCaptureMs: Long = 0L
    private var trackerStartedAtMs: Long = 0L

    private val _liveEstimatedDb = MutableStateFlow(0f)
    val liveEstimatedDb: StateFlow<Float> = _liveEstimatedDb.asStateFlow()

    private val _isAudioPlaying = MutableStateFlow(false)
    val isAudioPlaying: StateFlow<Boolean> = _isAudioPlaying.asStateFlow()

    private val _connectPopupTrigger = MutableStateFlow(0L)
    val connectPopupTrigger: StateFlow<Long> = _connectPopupTrigger.asStateFlow()

    fun start() {
        if (trackerStartedAtMs == 0L) {
            trackerStartedAtMs = System.currentTimeMillis()
        }
        safeVolumeGuard.start()
        headsetMonitor.onPrimaryDeviceChanged = { device ->
            ancController.inspectDevice(device)
        }
        headsetMonitor.onHeadsetConnectedEvent = { name, addr, bat ->
            safeVolumeGuard.enforceOnConnect("MONITOR_EVENT")
            wearReminder.onConnected(name)
            HeadsetLocationStore.captureSnapshotNow(appContext, addr ?: name)
            val prefs = appContext.getSharedPreferences("calmbuds_prefs", Context.MODE_PRIVATE)
            if (prefs.getBoolean("connect_popup_enabled", true) &&
                !HeadsetPopupWindowManager.hasShownForCurrentSession(appContext, addr, name)
            ) {
                _connectPopupTrigger.value = System.currentTimeMillis()
                HeadsetPopupWindowManager.show(
                    context = appContext,
                    deviceName = name,
                    leftBattery = bat ?: -1,
                    rightBattery = bat ?: -1,
                    caseBattery = -1,
                    deviceAddress = addr
                )
            }
            ensureTickLoopRunning()
        }
        headsetMonitor.onHeadsetDisconnectedEvent = { addr ->
            HeadsetPopupWindowManager.onHeadsetDisconnected(addr, appContext)
            safeVolumeGuard.refreshStateOnly()
            wearReminder.onDisconnected()
            HeadsetLocationStore.captureSnapshotNow(appContext, addr ?: lastConnectedId ?: "default_headset")
        }
        headsetMonitor.start()

        // React instantaneously on headset connection: volume guard, popup, wear timer & idle sleep
        if (connectGuardJob?.isActive != true) {
            connectGuardJob = scope.launch {
                var initialized = false
                headsetMonitor.headsetInfo.collect { info ->
                    val addr = info.deviceAddress?.takeIf { info.isConnected }
                    if (info.isConnected) {
                        wearReminder.onConnected(info.deviceName)
                        ensureTickLoopRunning()
                    } else {
                        wearReminder.onDisconnected()
                        stopTickLoopAndFinalize()
                    }

                    if (!initialized) {
                        initialized = true
                        lastGuardedId = addr
                        if (addr != null) {
                            HeadsetPopupWindowManager.markSessionAlreadyShown(appContext, addr, info.deviceName)
                            safeVolumeGuard.enforceIfNeeded("INIT_CONNECTED", showSystemUi = false)
                        }
                        return@collect
                    }
                    if (addr != null && addr != lastGuardedId) {
                        lastGuardedId = addr
                        // Headsets discovered during the initial 3s proxy-binding grace window were
                        // ALREADY connected before the user entered the app — never replay the popup!
                        val inStartupGrace = (System.currentTimeMillis() - trackerStartedAtMs) < 3000L
                        if (inStartupGrace) {
                            HeadsetPopupWindowManager.markSessionAlreadyShown(appContext, addr, info.deviceName)
                            safeVolumeGuard.enforceIfNeeded("STARTUP_CONNECTED", showSystemUi = false)
                        } else {
                            safeVolumeGuard.enforceOnConnect("FLOW_CONNECTED")
                            triggerConnectPopup(info)
                        }
                    } else if (addr == null) {
                        if (lastGuardedId != null) {
                            HeadsetPopupWindowManager.onHeadsetDisconnected(lastGuardedId, appContext)
                            lastGuardedId = null
                        } else if (!info.isConnected) {
                            HeadsetPopupWindowManager.onHeadsetDisconnected(null, appContext)
                        }
                    }
                }
            }
        }
    }

    @Synchronized
    private fun ensureTickLoopRunning() {
        if (tickJob?.isActive == true) return
        tickJob = scope.launch {
            while (isActive) {
                val info = headsetMonitor.headsetInfo.value
                if (!info.isConnected) break
                sampleOnce(info)
                delay(TICK_INTERVAL_SEC * 1000L)
            }
        }
    }

    @Synchronized
    private fun stopTickLoopAndFinalize() {
        tickJob?.cancel()
        tickJob = null
        _isAudioPlaying.value = false
        _liveEstimatedDb.value = 0f
        if (lastConnectedId != null) {
            lastConnectedId = null
            repository.finalizeActiveSessions(System.currentTimeMillis())
        }
    }

    private fun triggerConnectPopup(info: HeadsetInfo) {
        val prefs = appContext.getSharedPreferences("calmbuds_prefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("connect_popup_enabled", true)) return
        if (HeadsetPopupWindowManager.hasShownForCurrentSession(appContext, info.deviceAddress, info.deviceName)) {
            return
        }
        _connectPopupTrigger.value = System.currentTimeMillis()
        HeadsetPopupWindowManager.show(
            context = appContext,
            deviceName = info.deviceName ?: "蓝牙耳机",
            leftBattery = info.displayLeftBattery ?: -1,
            rightBattery = info.displayRightBattery ?: -1,
            caseBattery = info.caseBatteryPercent ?: -1,
            deviceAddress = info.deviceAddress
        )
    }

    fun refreshHeadset() {
        headsetMonitor.refresh()
    }

    fun onBluetoothPermissionGranted() {
        headsetMonitor.onPermissionGranted()
    }

    fun syncBondedDevices(bonded: List<DiscoveredHeadset>) {
        repository.syncBondedDevices(bonded)
    }

    private fun sampleOnce(info: HeadsetInfo) {
        val deviceId = info.deviceAddress?.takeIf { info.isConnected }
        val now = System.currentTimeMillis()

        val playing = runCatching { audioManager?.isMusicActive == true }.getOrDefault(false)
        val estimatedDb = estimateHeadphoneDb(playing)
        _isAudioPlaying.value = playing
        _liveEstimatedDb.value = if (info.isConnected) estimatedDb else 0f

        if (info.isConnected) {
            wearReminder.onConnectedTick(TICK_INTERVAL_SEC, info.deviceName, now)
            // Periodically refresh accurate last-worn GPS position every 90s while wearing earbuds
            if (now - lastLocationCaptureMs >= 90_000L) {
                lastLocationCaptureMs = now
                HeadsetLocationStore.captureSnapshotNow(
                    appContext,
                    deviceId ?: info.deviceName ?: "default_headset"
                )
            }
        }

        if (deviceId != null) {
            lastConnectedId = deviceId
            repository.tickConnectedDevice(
                deviceId = deviceId,
                deviceName = info.deviceName?.takeIf { it.isNotBlank() } ?: deviceId,
                nowMs = now,
                estimatedDb = estimatedDb,
                isAudioPlaying = playing,
                stepSeconds = TICK_INTERVAL_SEC,
                deviceClass = headsetMonitor.currentDeviceClass()
            )
        } else if (lastConnectedId != null) {
            lastConnectedId = null
            repository.finalizeActiveSessions(now)
        }
    }

    private fun estimateHeadphoneDb(isPlaying: Boolean): Float {
        if (!isPlaying) return 46f
        val am = audioManager ?: return 68f
        val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1).toFloat()
        val ratio = (cur / max).coerceIn(0f, 1f)
        if (ratio <= 0f) return 40f
        return (44f + 50f * ratio.pow(0.85f)).coerceIn(40f, 96f)
    }

    companion object {
        private const val TICK_INTERVAL_SEC = 5L

        @Volatile
        private var instance: HeadsetUsageTracker? = null

        fun getInstance(context: Context): HeadsetUsageTracker {
            return instance ?: synchronized(this) {
                instance ?: HeadsetUsageTracker(context.applicationContext).also { instance = it }
            }
        }
    }
}
