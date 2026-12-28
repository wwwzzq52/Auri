package com.example.calmbuds

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import com.example.calmbuds.audio.AcousticCleanerController
import com.example.calmbuds.audio.EqualizerManager
import com.example.calmbuds.audio.FindEarbudsController
import com.example.calmbuds.audio.HearingTestEngine
import com.example.calmbuds.audio.SpatialAudioController
import com.example.calmbuds.bluetooth.CompanionPresenceManager
import com.example.calmbuds.bluetooth.HeadsetPairingManager
import com.example.calmbuds.data.HeadsetUsageTracker
import com.example.calmbuds.data.WeatherRepository
import com.example.calmbuds.service.HeadsetPopupListenerService
import com.example.calmbuds.service.PopupWallpaperStore
import com.example.calmbuds.ui.CalmBudsApp
import com.example.calmbuds.ui.theme.AppThemeMode
import com.example.calmbuds.ui.theme.ThemePreferenceStore

class MainActivity : ComponentActivity() {

    private lateinit var usageTracker: HeadsetUsageTracker
    private lateinit var pairingManager: HeadsetPairingManager
    private lateinit var equalizerManager: EqualizerManager
    private lateinit var findController: FindEarbudsController
    private lateinit var cleanerController: AcousticCleanerController
    private lateinit var hearingTestEngine: HearingTestEngine
    private lateinit var spatialAudioController: SpatialAudioController
    private lateinit var weatherRepository: WeatherRepository
    private val hasOverlayPermissionState = mutableStateOf(false)
    private val isIgnoringBatteryOptState = mutableStateOf(false)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val bluetoothPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            usageTracker.onBluetoothPermissionGranted()
            syncBondedToStats()
            ensurePopupListenerRunning()
        } else {
            usageTracker.refreshHeadset()
        }
    }

    private val scanPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results.isNotEmpty() && results.values.all { it }) {
            usageTracker.onBluetoothPermissionGranted()
            syncBondedToStats()
            ensurePopupListenerRunning()
            ensureBluetoothOnThenScan()
        } else {
            pairingManager.startScan()
        }
    }

    private val enableBluetoothLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (pairingManager.isBluetoothEnabled()) {
            usageTracker.refreshHeadset()
        }
        pairingManager.startScan()
    }

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        ) {
            findController.startLocationUpdates()
            weatherRepository.refreshIfStale(force = true)
        }
    }

    private val wallpaperPickerLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            Thread {
                PopupWallpaperStore.saveFromUri(applicationContext, uri)
            }.start()
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemePreferenceStore.init(applicationContext)
        val initialDark = ThemePreferenceStore.isDarkNow(this)
        applySystemBarStyle(initialDark)
        super.onCreate(savedInstanceState)

        usageTracker = HeadsetUsageTracker.getInstance(applicationContext)
        usageTracker.start()
        CompanionPresenceManager.ensureObservingAll(applicationContext)

        PopupWallpaperStore.init(applicationContext)
        equalizerManager = EqualizerManager.getInstance(applicationContext)
        findController = FindEarbudsController(applicationContext)
        cleanerController = AcousticCleanerController(applicationContext)
        hearingTestEngine = HearingTestEngine(applicationContext)
        spatialAudioController = SpatialAudioController(applicationContext)
        weatherRepository = WeatherRepository.getInstance(applicationContext)
        weatherRepository.refreshIfStale()
        hasOverlayPermissionState.value = Settings.canDrawOverlays(this)
        isIgnoringBatteryOptState.value = checkIgnoringBatteryOptimizations()

        pairingManager = HeadsetPairingManager(applicationContext) {
            usageTracker.refreshHeadset()
            syncBondedToStats()
            mainHandler.postDelayed({ usageTracker.refreshHeadset() }, 2500)
            mainHandler.postDelayed({ usageTracker.refreshHeadset() }, 6000)
        }
        syncBondedToStats()

        val repo = usageTracker.repository

        setContent {
            val themeMode by ThemePreferenceStore.mode.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val useDark = when (themeMode) {
                AppThemeMode.SYSTEM -> systemDark
                AppThemeMode.LIGHT -> false
                AppThemeMode.DARK -> true
            }
            LaunchedEffect(useDark) {
                applySystemBarStyle(useDark)
            }

            val headset by usageTracker.headsetInfo.collectAsState()
            val ancState by usageTracker.ancState.collectAsState()
            val weatherState by weatherRepository.state.collectAsState()
            val safeVolumeState by usageTracker.safeVolumeState.collectAsState()
            val wearReminderState by usageTracker.wearReminderState.collectAsState()
            val liveDb by usageTracker.liveEstimatedDb.collectAsState()
            val isAudioPlaying by usageTracker.isAudioPlaying.collectAsState()
            val pairing by pairingManager.state.collectAsState()
            val eqState by equalizerManager.uiState.collectAsState()
            val hearingTestState by hearingTestEngine.uiState.collectAsState()
            val spatialState by spatialAudioController.uiState.collectAsState()
            val findState by findController.uiState.collectAsState()
            val cleanerState by cleanerController.uiState.collectAsState()
            val connectPopupTrigger by usageTracker.connectPopupTrigger.collectAsState()
            val statsSnapshot by repo.statsSnapshot.collectAsState()
            val devicesSnapshot by repo.devicesSnapshot.collectAsState()

            CalmBudsApp(
                themeMode = themeMode,
                onSelectThemeMode = { mode ->
                    ThemePreferenceStore.setMode(applicationContext, mode)
                },
                headset = headset,
                weather = weatherState,
                ancState = ancState,
                safeVolumeState = safeVolumeState,
                wearReminderState = wearReminderState,
                liveDb = liveDb,
                isAudioPlaying = isAudioPlaying,
                onRefreshWeather = {
                    if (!weatherRepository.hasLocationPermission()) {
                        requestLocationPermission()
                    } else {
                        weatherRepository.refreshIfStale(force = true)
                    }
                },
                onSelectAncMode = { mode -> usageTracker.ancController.setAncMode(mode) },
                pairing = pairing,
                statsSnapshot = statsSnapshot,
                devicesSnapshot = devicesSnapshot,
                onSelectStatsPeriod = repo::setStatsPeriod,
                onSelectDevicesPeriod = repo::setDevicesPeriod,
                onRequestBluetoothPermission = ::requestBluetoothPermission,
                onRefreshHeadset = { usageTracker.refreshHeadset() },
                onScanHeadsets = ::onScanClicked,
                onStopScan = { pairingManager.stopScan() },
                onPairHeadset = { address -> pairingManager.pair(address) },
                onToggleShowAllDevices = { pairingManager.setShowAllDevices(it) },
                onOpenBluetoothSettings = ::openBluetoothSettings,
                eqState = eqState,
                onToggleEqEnabled = equalizerManager::setEnabled,
                onSelectEqPreset = equalizerManager::selectPreset,
                onEqBandGainChange = equalizerManager::setBandGain,
                onChannelBalanceChange = equalizerManager::setChannelBalance,
                onUpdateHearingProfile = equalizerManager::updateHearingProfile,
                hearingTestState = hearingTestState,
                onStartHearingTest = hearingTestEngine::startOrResumeTest,
                onPauseHearingTest = { hearingTestEngine.pauseAndReleaseAudio("已暂停提示音。") },
                onAdjustToneDb = hearingTestEngine::adjustLevelDb,
                onSetToneDb = hearingTestEngine::setLevelDb,
                onSelectHearingStep = hearingTestEngine::selectStep,
                onConfirmHearingThreshold = {
                    val done = hearingTestEngine.confirmCurrentThreshold()
                    if (done != null) {
                        val (leftT, rightT) = done
                        val cur = equalizerManager.uiState.value.hearingProfile
                        equalizerManager.updateHearingProfile(
                            cur.copy(
                                leftThresholdsDb = leftT,
                                rightThresholdsDb = rightT,
                                compensationEnabled = true,
                                isCalibrated = true
                            )
                        )
                        Toast.makeText(this, "专属听感优化已开启", Toast.LENGTH_SHORT).show()
                    }
                },
                onResetHearingTest = {
                    hearingTestEngine.resetTest()
                    val cur = equalizerManager.uiState.value.hearingProfile
                    equalizerManager.updateHearingProfile(
                        cur.copy(isCalibrated = false, compensationEnabled = false)
                    )
                },
                spatialState = spatialState,
                onSelectSpatialMode = spatialAudioController::selectMode,
                onRefreshSpatialSystem = spatialAudioController::refreshSystemSpatializerState,
                onOpenAccessibilitySettings = ::openAccessibilitySettings,
                findState = findState,
                onStartFindRadar = {
                    findController.startRadarAndLocation(headset.deviceAddress, headset.deviceName)
                },
                onStopFindRadar = {
                    findController.stopRadarAndLocation()
                    findController.stopRing()
                },
                onRequestLocationPermission = ::requestLocationPermission,
                onOpenExternalMap = ::openExternalMap,
                onSelectFindChannel = findController::setChannel,
                onToggleFindRing = findController::toggleRing,
                cleanerState = cleanerState,
                onSelectCleanerMode = cleanerController::selectMode,
                onSelectCleanerChannel = cleanerController::selectChannel,
                onToggleCleaner = cleanerController::toggle,
                onStopCleaner = cleanerController::stop,
                hasOverlayPermission = hasOverlayPermissionState.value,
                isIgnoringBatteryOpt = isIgnoringBatteryOptState.value,
                connectPopupTrigger = connectPopupTrigger,
                onRequestOverlayPermission = ::openOverlayPermissionSettings,
                onRequestIgnoreBatteryOpt = ::requestIgnoreBatteryOptimizations,
                onOpenAppBackgroundSettings = ::openAppBackgroundSettings,
                onToggleConnectPopup = { enabled ->
                    repo.setConnectPopupEnabled(enabled)
                    if (enabled) {
                        ensurePopupListenerRunning()
                    } else {
                        stopPopupListener()
                    }
                },
                onPickPopupWallpaper = {
                    runCatching { wallpaperPickerLauncher.launch("image/*") }
                },
                onClearPopupWallpaper = {
                    PopupWallpaperStore.clear(applicationContext)
                },
                onPopupWallpaperDimChange = { dim ->
                    PopupWallpaperStore.setDimAlpha(applicationContext, dim)
                },
                onToggleWearReminder = { enabled ->
                    if (enabled) requestNotificationPermissionIfNeeded()
                    usageTracker.wearReminder.setEnabled(enabled)
                },
                onWearReminderSecondsChange = { seconds ->
                    usageTracker.wearReminder.setThresholdSeconds(seconds)
                },
                onResetWearReminder = {
                    usageTracker.wearReminder.resetSession()
                    Toast.makeText(this, "已重新计时", Toast.LENGTH_SHORT).show()
                },
                onLoadDeviceSessions = { id -> repo.getSessionsForDevice(id) },
                onRenameDevice = repo::renameDevice,
                onSelectDeviceIcon = repo::setDeviceIcon,
                onMergeDevices = repo::mergeDevice,
                onUnmergeDevice = repo::unmergeDevice,
                onDeleteDevice = repo::deleteDevice,
                onSelectSortMode = repo::setSortMode,
                onMoveDevice = repo::moveDeviceOrder,
                onToggleOnlyWhenPlaying = repo::setCountOnlyWhenPlaying,
                onToggleConnectSafeGuard = repo::setConnectSafeGuardEnabled,
                onConnectSafeVolumeChange = repo::setConnectSafeVolumePercent,
                onClearRealRecords = repo::clearRealRecords
            )
        }
    }

    private fun applySystemBarStyle(isDark: Boolean) {
        val style = if (isDark) {
            SystemBarStyle.dark(Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }

    override fun onResume() {
        super.onResume()
        hasOverlayPermissionState.value = Settings.canDrawOverlays(this)
        isIgnoringBatteryOptState.value = checkIgnoringBatteryOptimizations()
        CompanionPresenceManager.ensureObservingAll(applicationContext)
        if (::usageTracker.isInitialized) {
            usageTracker.refreshHeadset()
            usageTracker.safeVolumeGuard.refreshStateOnly()
            ensurePopupListenerRunning()
        }
        if (::equalizerManager.isInitialized) {
            equalizerManager.refreshSystemAccessibilityFlags()
        }
        if (::cleanerController.isInitialized) {
            cleanerController.refreshMonoStatus()
        }
        if (::spatialAudioController.isInitialized) {
            spatialAudioController.refreshSystemSpatializerState()
        }
        if (::weatherRepository.isInitialized) {
            weatherRepository.refreshIfStale()
        }
        if (::pairingManager.isInitialized) {
            syncBondedToStats()
        }
    }

    private fun checkIgnoringBatteryOptimizations(): Boolean {
        val pm = getSystemService(PowerManager::class.java) ?: return false
        return runCatching { pm.isIgnoringBatteryOptimizations(packageName) }.getOrDefault(false)
    }

    @SuppressLint("BatteryLife")
    private fun requestIgnoreBatteryOptimizations() {
        val directIntent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:$packageName")
        )
        runCatching { startActivity(directIntent) }.onFailure {
            openAppBackgroundSettings()
        }
    }

    private fun openAppBackgroundSettings() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:$packageName")
        )
        runCatching { startActivity(intent) }.onFailure {
            runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
    }

    private fun ensurePopupListenerRunning() {
        if (!usageTracker.repository.isConnectPopupEnabled()) return
        if (!Settings.canDrawOverlays(this)) return
        if (!usageTracker.headsetMonitor.hasConnectPermission()) return
        if (HeadsetPopupListenerService.isRunning.value) return
        val intent = Intent(this, HeadsetPopupListenerService::class.java).apply {
            action = HeadsetPopupListenerService.ACTION_START
        }
        runCatching { ContextCompat.startForegroundService(this, intent) }
    }

    private fun stopPopupListener() {
        if (!HeadsetPopupListenerService.isRunning.value) return
        val intent = Intent(this, HeadsetPopupListenerService::class.java).apply {
            action = HeadsetPopupListenerService.ACTION_STOP
        }
        runCatching { startService(intent) }
    }

    override fun onPause() {
        // Android 17 mandatory guard: stop hearing test & in-app binaural audition immediately on background/lock
        if (::hearingTestEngine.isInitialized) {
            hearingTestEngine.pauseAndReleaseAudio()
        }
        if (::spatialAudioController.isInitialized) {
            spatialAudioController.stopAudition()
        }
        super.onPause()
    }

    override fun onStop() {
        if (::pairingManager.isInitialized) {
            pairingManager.stopScan()
        }
        super.onStop()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        if (::findController.isInitialized) {
            findController.release()
        }
        if (::cleanerController.isInitialized) {
            cleanerController.release()
        }
        if (::hearingTestEngine.isInitialized) {
            hearingTestEngine.release()
        }
        if (::spatialAudioController.isInitialized) {
            spatialAudioController.release()
        }
        if (::pairingManager.isInitialized) {
            pairingManager.release()
        }
        super.onDestroy()
    }

    private fun openAccessibilitySettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }.onFailure {
            runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun requestLocationPermission() {
        locationPermissionLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }

    private fun openExternalMap(lat: Double, lng: Double, label: String) {
        val encoded = Uri.encode(label)
        val uri = Uri.parse("geo:$lat,$lng?q=$lat,$lng($encoded)")
        val intent = Intent(Intent.ACTION_VIEW, uri)
        runCatching { startActivity(intent) }
    }

    private fun openOverlayPermissionSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        runCatching { startActivity(intent) }.onFailure {
            runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
    }

    private fun syncBondedToStats() {
        pairingManager.refreshBonded()
        usageTracker.syncBondedDevices(pairingManager.state.value.bondedAudio)
    }

    private fun requestBluetoothPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !usageTracker.headsetMonitor.hasConnectPermission()
        ) {
            bluetoothPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            usageTracker.onBluetoothPermissionGranted()
            syncBondedToStats()
        }
    }

    private fun onScanClicked() {
        if (!pairingManager.isBluetoothSupported()) {
            pairingManager.startScan()
            return
        }
        if (!pairingManager.hasScanPermissions()) {
            scanPermissionLauncher.launch(pairingManager.requiredScanPermissions())
            return
        }
        ensureBluetoothOnThenScan()
    }

    private fun ensureBluetoothOnThenScan() {
        if (pairingManager.isBluetoothEnabled()) {
            pairingManager.startScan()
        } else {
            try {
                enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            } catch (_: SecurityException) {
                pairingManager.startScan()
            } catch (_: ActivityNotFoundException) {
                openBluetoothSettings()
            }
        }
    }

    private fun openBluetoothSettings() {
        try {
            startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }
}
