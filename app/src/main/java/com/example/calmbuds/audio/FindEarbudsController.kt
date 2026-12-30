package com.example.calmbuds.audio

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.CancellationSignal
import android.os.Looper
import androidx.core.content.ContextCompat
import com.example.calmbuds.model.FindEarbudsChannel
import com.example.calmbuds.model.FindEarbudsUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Persists the last known high-accuracy GPS location & resolved street address for each headset.
 * Updated on connect, periodically while connected, immediately on disconnect, and live while searching.
 */
object HeadsetLocationStore {
    private const val PREFS = "calmbuds_locations"

    data class SavedLocation(
        val lat: Double,
        val lng: Double,
        val accuracy: Float,
        val address: String,
        val timestampMs: Long
    )

    fun save(context: Context, deviceKey: String, loc: SavedLocation) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit()
            .putString("${deviceKey}_lat", loc.lat.toString())
            .putString("${deviceKey}_lng", loc.lng.toString())
            .putFloat("${deviceKey}_acc", loc.accuracy)
            .putString("${deviceKey}_addr", loc.address)
            .putLong("${deviceKey}_ts", loc.timestampMs)
            .putString("last_key", deviceKey)
            .apply()
    }

    fun load(context: Context, deviceKey: String?): SavedLocation? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = deviceKey ?: prefs.getString("last_key", null) ?: return null
        val lat = prefs.getString("${key}_lat", null)?.toDoubleOrNull() ?: return null
        val lng = prefs.getString("${key}_lng", null)?.toDoubleOrNull() ?: return null
        val acc = prefs.getFloat("${key}_acc", 20f)
        val addr = prefs.getString("${key}_addr", null) ?: "%.5f°N, %.5f°E".format(lat, lng)
        val ts = prefs.getLong("${key}_ts", 0L)
        return SavedLocation(lat, lng, acc, addr, ts)
    }

    @SuppressLint("MissingPermission")
    fun captureSnapshotNow(context: Context, deviceKey: String) {
        val appCtx = context.applicationContext
        val hasPerm = ContextCompat.checkSelfPermission(
            appCtx, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
            appCtx, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm) return

        val lm = appCtx.getSystemService(LocationManager::class.java) ?: return
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && lm.allProviders.contains(LocationManager.FUSED_PROVIDER)) {
                add(LocationManager.FUSED_PROVIDER)
            }
            if (lm.allProviders.contains(LocationManager.GPS_PROVIDER)) add(LocationManager.GPS_PROVIDER)
            if (lm.allProviders.contains(LocationManager.NETWORK_PROVIDER)) add(LocationManager.NETWORK_PROVIDER)
        }

        fun persistLocation(loc: Location) {
            val coords = "%.5f°N, %.5f°E".format(loc.latitude, loc.longitude)
            val now = System.currentTimeMillis()
            save(
                appCtx,
                deviceKey,
                SavedLocation(loc.latitude, loc.longitude, loc.accuracy, coords, now)
            )
            Thread {
                val resolved = resolveAddressSync(appCtx, loc.latitude, loc.longitude)
                if (!resolved.isNullOrBlank()) {
                    save(
                        appCtx,
                        deviceKey,
                        SavedLocation(loc.latitude, loc.longitude, loc.accuracy, resolved, now)
                    )
                }
            }.start()
        }

        // First persist the freshest cached fix immediately (instant durability on disconnect)
        val bestCached = providers.mapNotNull { p ->
            runCatching { lm.getLastKnownLocation(p) }.getOrNull()
        }.maxByOrNull { it.time }
        if (bestCached != null) {
            persistLocation(bestCached)
        }

        // On Android 11+ request a fresh single high-accuracy fix asynchronously
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val freshProvider = providers.firstOrNull() ?: return
            val cancelSignal = CancellationSignal()
            runCatching {
                lm.getCurrentLocation(
                    freshProvider,
                    cancelSignal,
                    appCtx.mainExecutor
                ) { freshLoc ->
                    if (freshLoc != null) {
                        persistLocation(freshLoc)
                    }
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    fun resolveAddressSync(context: Context, lat: Double, lng: Double): String? {
        return runCatching {
            val geocoder = Geocoder(context, Locale.CHINA)
            val list = geocoder.getFromLocation(lat, lng, 1)
            val addr = list?.firstOrNull() ?: return@runCatching null
            addr.getAddressLine(0)
                ?: listOfNotNull(addr.locality, addr.subLocality, addr.thoroughfare, addr.featureName)
                    .joinToString("")
                    .takeIf { it.isNotBlank() }
        }.getOrNull()
    }
}

/**
 * Shared Bluetooth stereo audio sink & pure low-latency stereo AudioTrack builder used by
 * FindEarbudsController, AcousticCleanerController, and HearingTestEngine.
 *
 * CRITICAL (ColorOS / Realme UI / OplusAudioX fix):
 * Normal deep-buffer USAGE_MEDIA tracks route through AudioOut_25 where OEM post-processors
 * (OplusAudioX / OReality / Dolby) apply stereo widening & crossfeed that leaks Left into Right!
 * Requesting PERFORMANCE_MODE_LOW_LATENCY at the exact native HAL sample rate (48 kHz) routes the
 * track straight into the `low_latency_out` fast mixer (0 Effect Chains -> bit-exact L/R isolation!).
 */
object BluetoothAudioRouting {
    fun findConnectedBluetoothOutput(audioManager: AudioManager?): AudioDeviceInfo? {
        val am = audioManager ?: return null
        val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        // Strictly prefer stereo Bluetooth sinks (A2DP / LE Audio) over 1-channel mono SCO!
        val priority = listOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_HEARING_AID
        )
        for (type in priority) {
            val match = outputs.firstOrNull { it.isSink && it.type == type }
            if (match != null) return match
        }
        return null
    }

    fun nativeSampleRate(): Int {
        return runCatching {
            AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC).takeIf { it in 44100..96000 }
        }.getOrNull() ?: 48_000
    }

    fun buildPureStereoAttributes(): AudioAttributes {
        return AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME) // Keeps STREAM_MUSIC volume while preferring clean low-latency path
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2) {
                    setSpatializationBehavior(AudioAttributes.SPATIALIZATION_BEHAVIOR_NEVER)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setHapticChannelsMuted(true)
                }
            }
            .build()
    }

    fun createPureStereoTrack(btSink: AudioDeviceInfo): Pair<AudioTrack, Int> {
        val sr = nativeSampleRate()
        val minBuf = AudioTrack.getMinBufferSize(
            sr,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(1920)

        val attrs = buildPureStereoAttributes()
        val format = AudioFormat.Builder()
            .setSampleRate(sr)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .build()

        // Request PERFORMANCE_MODE_LOW_LATENCY so AudioPolicy picks `low_latency_out` (0 Effect Chains, bypasses OplusAudioX!)
        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .build()
        }.getOrElse {
            AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }

        runCatching { track.setPreferredDevice(btSink) }
        android.util.Log.i(
            "AuriAudio",
            "PureStereoTrack ready: sr=$sr perf=${track.performanceMode} ch=${track.channelCount} devType=${btSink.type}"
        )
        return track to sr
    }
}

/**
 * Find My Earbuds v1.1 controller:
 * 1. STRICTLY earbuds-only audio routing (`USAGE_MEDIA` + `AudioTrack.setPreferredDevice(btSink)`):
 *    NEVER plays on phone speaker! Automatically stops if BT headset disconnects mid-ring.
 * 2. Gentle-to-loud 10-second progressive high-frequency chime with independent L / R / Both channel
 *    selection to protect a wearer's ears against accidental triggering.
 * 3. Multi-source near-field Bluetooth RSSI engine (BLE scan + active GATT `readRemoteRssi()` +
 *    Classic discovery `EXTRA_RSSI`) feeding a smooth Radar Distance Heatmap.
 * 4. High-accuracy GPS + Geocoder location persistence.
 */
class FindEarbudsController(context: Context) {

    private val appContext = context.applicationContext
    private val bluetoothAdapter = appContext.getSystemService(BluetoothManager::class.java)?.adapter
    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    private val locationManager = appContext.getSystemService(LocationManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _uiState = MutableStateFlow(FindEarbudsUiState())
    val uiState: StateFlow<FindEarbudsUiState> = _uiState.asStateFlow()

    @Volatile
    private var ringing = false

    @Volatile
    private var sessionToken: Long = 0L

    @Volatile
    private var currentChannel = FindEarbudsChannel.BOTH

    private var ringJob: Job? = null
    private var gattPollJob: Job? = null
    private var activeGatt: BluetoothGatt? = null
    private var savedMusicVolume: Int? = null
    private var targetAddress: String? = null
    private var targetName: String? = null
    private var scanActive = false
    private var classicReceiverRegistered = false
    private var locationActive = false

    // Smoothed RSSI state (EMA filter for silky radar heatmap)
    private var smoothedRssi: Float? = null
    private var previousRssiForTrend: Float? = null

    private val timeFormatter = DateTimeFormatter.ofPattern("M/d HH:mm")

    private val bleCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val dev = result.device ?: return
            val addrMatch = targetAddress != null && dev.address.equals(targetAddress, ignoreCase = true)
            val nameMatch = targetName != null &&
                runCatching { dev.name }.getOrNull()?.equals(targetName, ignoreCase = true) == true
            if (addrMatch || nameMatch) {
                ingestRssiSample(result.rssi, "BLE 广播")
            }
        }
    }

    private val classicRssiReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != BluetoothDevice.ACTION_FOUND) return
            val dev = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
            } ?: return
            val rssiShort = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE)
            if (rssiShort == Short.MIN_VALUE) return

            val addrMatch = targetAddress != null && dev.address.equals(targetAddress, ignoreCase = true)
            val nameMatch = targetName != null &&
                runCatching { dev.name }.getOrNull()?.equals(targetName, ignoreCase = true) == true
            if (addrMatch || nameMatch) {
                ingestRssiSample(rssiShort.toInt(), "经典蓝牙 RSSI")
            }
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                runCatching { gatt.readRemoteRssi() }
            }
        }

        override fun onReadRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS && rssi in -115..-5) {
                ingestRssiSample(rssi, "实时连接 RSSI")
            }
        }
    }

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            applyNewLocation(location)
        }
    }

    fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun setChannel(channel: FindEarbudsChannel) {
        currentChannel = channel
        _uiState.update { it.copy(channel = channel) }
    }

    fun toggleRing() {
        if (ringing) stopRing() else startRing()
    }

    fun startRing() {
        if (ringing) return

        // Strictly verify Bluetooth earbuds output is active — NEVER ring on phone speaker!
        val btSink = BluetoothAudioRouting.findConnectedBluetoothOutput(audioManager)
        if (btSink == null) {
            _uiState.update {
                it.copy(
                    isRinging = false,
                    isBluetoothAudioReady = false,
                    statusNote = "未检测到已连接的蓝牙耳机音频通道，为避免手机外放响铃已拦截。请确认耳机在蓝牙连接范围内。"
                )
            }
            return
        }

        val myToken = ++sessionToken
        ringing = true
        isRingingGlobally = true
        EqualizerManager.getInstance(appContext).setTemporarilyBypassed(BYPASS_REASON, true)

        val am = audioManager
        val maxVol = am?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 15
        val origVol = am?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: (maxVol / 2)
        savedMusicVolume = origVol

        // Start gently at ~35% hardware volume (never instant 100% ear-blast!)
        val startVol = (maxVol * 0.35f).roundToInt().coerceIn(1, maxVol)
        runCatching { am?.setStreamVolume(AudioManager.STREAM_MUSIC, startVol, 0) }

        _uiState.update {
            it.copy(
                isRinging = true,
                ringRampProgress = 0.08f,
                isBluetoothAudioReady = true,
                statusNote = "仅耳机端渐进响铃中（${currentChannel.label}）· 音量将在 10 秒内由小到大"
            )
        }

        ringJob = scope.launch {
            val (track, sr) = BluetoothAudioRouting.createPureStereoTrack(btSink)
            val routedOk = runCatching { track.setPreferredDevice(btSink) }.getOrDefault(false)
            if (!routedOk) {
                runCatching { track.release() }
                if (myToken == sessionToken) {
                    ringing = false
                    isRingingGlobally = false
                    restoreSavedVolume()
                    EqualizerManager.getInstance(appContext).setTemporarilyBypassed(BYPASS_REASON, false)
                    _uiState.update {
                        it.copy(
                            isRinging = false,
                            ringRampProgress = 0f,
                            statusNote = "无法锁定蓝牙耳机音频通道，为避免手机扬声器发声已取消响铃。"
                        )
                    }
                }
                return@launch
            }

            val framesPerChunk = 480
            val stereoPcm = ShortArray(framesPerChunk * 2)
            var totalFrame = 0L
            var phase1 = 0.0
            var phase2 = 0.0
            var lastVolStepSet = startVol
            var lastUiReportSec = -1.0
            track.play()

            try {
                while (isActive && ringing && myToken == sessionToken) {
                    val tSecNow = totalFrame.toDouble() / sr
                    // Guard against mid-ring Bluetooth disconnect -> immediately stop so phone never plays!
                    if (tSecNow - lastUiReportSec >= 0.35) {
                        lastUiReportSec = tSecNow
                        if (BluetoothAudioRouting.findConnectedBluetoothOutput(audioManager) == null) {
                            _uiState.update {
                                it.copy(statusNote = "耳机已断开连接，已自动停止响铃。")
                            }
                            break
                        }
                        val progress = (tSecNow / RAMP_DURATION_SEC).toFloat().coerceIn(0f, 1f)
                        val targetStep = (startVol + (maxVol - startVol) * progress).roundToInt().coerceIn(startVol, maxVol)
                        if (targetStep != lastVolStepSet) {
                            lastVolStepSet = targetStep
                            runCatching { am?.setStreamVolume(AudioManager.STREAM_MUSIC, targetStep, 0) }
                        }
                        val pct = (15 + progress * 85).roundToInt()
                        _uiState.update {
                            it.copy(
                                ringRampProgress = progress,
                                statusNote = "仅耳机端响铃（${currentChannel.label}）· 当前响度 $pct%"
                            )
                        }
                    }

                    val ch = currentChannel
                    val playLeft = ch != FindEarbudsChannel.RIGHT
                    val playRight = ch != FindEarbudsChannel.LEFT

                    for (i in 0 until framesPerChunk) {
                        val tSec = totalFrame.toDouble() / sr
                        val u = (tSec / RAMP_DURATION_SEC).coerceIn(0.0, 1.0)
                        val ramp = 0.14 + 0.84 * (u * u * (3.0 - 2.0 * u))

                        val cycleT = tSec % 0.82
                        val (freq, env) = when {
                            cycleT < 0.09 -> 2793.8 to envelope(cycleT / 0.09)
                            cycleT in 0.13..0.22 -> 3520.0 to envelope((cycleT - 0.13) / 0.09)
                            cycleT in 0.26..0.44 -> 4186.0 to envelope((cycleT - 0.26) / 0.18)
                            else -> 0.0 to 0.0
                        }

                        val sampleShort = if (freq > 0.0 && env > 0.001) {
                            phase1 += (2.0 * PI * freq) / sr
                            phase2 += (2.0 * PI * (freq * 1.5)) / sr
                            if (phase1 > 2.0 * PI) phase1 -= 2.0 * PI
                            if (phase2 > 2.0 * PI) phase2 -= 2.0 * PI
                            val raw = sin(phase1) * 0.82 + sin(phase2) * 0.18
                            ((raw * env * ramp).coerceIn(-1.0, 1.0) * 32767.0).toInt().coerceIn(-32768, 32767).toShort()
                        } else {
                            0.toShort()
                        }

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
                    ringing = false
                    isRingingGlobally = false
                    restoreSavedVolume()
                    EqualizerManager.getInstance(appContext).setTemporarilyBypassed(BYPASS_REASON, false)
                    SafeVolumeGuard.getInstance(appContext).refreshStateOnly()
                    _uiState.update {
                        it.copy(
                            isRinging = false,
                            ringRampProgress = 0f,
                            statusNote = "已停止响铃并恢复原音量。铃声仅在耳机端播放，不会由手机外放。"
                        )
                    }
                }
            }
        }
    }

    fun stopRing() {
        sessionToken++
        ringing = false
        isRingingGlobally = false
        ringJob?.cancel()
        ringJob = null
        restoreSavedVolume()
        EqualizerManager.getInstance(appContext).setTemporarilyBypassed(BYPASS_REASON, false)
        SafeVolumeGuard.getInstance(appContext).refreshStateOnly()
        _uiState.update { it.copy(isRinging = false, ringRampProgress = 0f) }
    }

    private fun restoreSavedVolume() {
        val am = audioManager ?: return
        savedMusicVolume?.let { orig ->
            runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, orig, 0) }
            savedMusicVolume = null
        }
    }

    @SuppressLint("MissingPermission")
    fun startRadarAndLocation(deviceAddress: String?, deviceName: String?) {
        targetAddress = deviceAddress
        targetName = deviceName
        smoothedRssi = null
        previousRssiForTrend = null

        val saved = HeadsetLocationStore.load(appContext, deviceAddress ?: deviceName)
        val hasLoc = hasLocationPermission()
        val btReady = BluetoothAudioRouting.findConnectedBluetoothOutput(audioManager) != null
        _uiState.update { cur ->
            cur.copy(
                hasLocationPermission = hasLoc,
                isBluetoothAudioReady = btReady,
                latitude = saved?.lat ?: cur.latitude,
                longitude = saved?.lng ?: cur.longitude,
                accuracyMeters = saved?.accuracy ?: cur.accuracyMeters,
                addressLabel = saved?.address ?: if (hasLoc) "正在定位…" else "需要定位权限以在地图上显示位置",
                locationTimeLabel = saved?.let { "上次记录 · ${formatTimeLabel(it.timestampMs)}" } ?: ""
            )
        }

        startLocationUpdates()
        startMultiSourceRadar()
    }

    @SuppressLint("MissingPermission")
    fun startLocationUpdates() {
        val hasLoc = hasLocationPermission()
        _uiState.update { it.copy(hasLocationPermission = hasLoc) }
        if (!hasLoc || locationActive) return

        val lm = locationManager ?: return
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && lm.allProviders.contains(LocationManager.FUSED_PROVIDER)) {
                add(LocationManager.FUSED_PROVIDER)
            }
            if (lm.allProviders.contains(LocationManager.GPS_PROVIDER)) add(LocationManager.GPS_PROVIDER)
            if (lm.allProviders.contains(LocationManager.NETWORK_PROVIDER)) add(LocationManager.NETWORK_PROVIDER)
        }

        val cached = providers.mapNotNull { p ->
            runCatching { lm.getLastKnownLocation(p) }.getOrNull()
        }.maxByOrNull { it.time }
        if (cached != null) {
            applyNewLocation(cached)
        }

        providers.forEach { provider ->
            runCatching {
                lm.requestLocationUpdates(provider, 2500L, 1.5f, locationListener, Looper.getMainLooper())
                locationActive = true
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startMultiSourceRadar() {
        if (!hasScanPermission()) {
            _uiState.update { it.copy(distanceLabel = "需要附近设备权限测距", isScanningRadar = false) }
            return
        }
        val adapter = bluetoothAdapter ?: return
        if (!adapter.isEnabled) {
            _uiState.update { it.copy(distanceLabel = "请先开启蓝牙", isScanningRadar = false) }
            return
        }

        // 1. BLE low-latency advertisement scan
        if (!scanActive) {
            val scanner = adapter.bluetoothLeScanner
            if (scanner != null) {
                val settings = ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                    .build()
                scanActive = runCatching { scanner.startScan(null, settings, bleCallback) }.isSuccess
            }
        }

        // 2. Classic discovery EXTRA_RSSI listener
        if (!classicReceiverRegistered) {
            val filter = IntentFilter(BluetoothDevice.ACTION_FOUND)
            runCatching {
                ContextCompat.registerReceiver(appContext, classicRssiReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
                classicReceiverRegistered = true
            }
        }

        // 3. Active GATT remote RSSI polling (works even when connected earbuds stop advertising!)
        val addr = targetAddress
        if (!addr.isNullOrBlank() && hasConnectPermission()) {
            gattPollJob?.cancel()
            gattPollJob = scope.launch {
                val dev = runCatching { adapter.getRemoteDevice(addr) }.getOrNull()
                if (dev != null) {
                    @Suppress("DEPRECATION")
                    activeGatt = runCatching {
                        dev.connectGatt(appContext, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
                    }.getOrNull()
                    while (isActive) {
                        delay(900L)
                        runCatching { activeGatt?.readRemoteRssi() }
                        val btReady = BluetoothAudioRouting.findConnectedBluetoothOutput(audioManager) != null
                        _uiState.update { it.copy(isBluetoothAudioReady = btReady) }
                    }
                }
            }
        }

        _uiState.update {
            it.copy(
                isScanningRadar = true,
                distanceLabel = "正在感知近场信号…"
            )
        }
    }

    private fun ingestRssiSample(rawRssi: Int, sourceLabel: String) {
        val clamped = rawRssi.coerceIn(-105, -25)
        val prev = smoothedRssi
        val ema = if (prev == null) clamped.toFloat() else (prev * 0.62f + clamped * 0.38f)
        smoothedRssi = ema

        val prevTrend = previousRssiForTrend
        val trend = when {
            prevTrend == null -> "信号已锁定"
            ema - prevTrend >= 1.8f -> "正在靠近 ↑"
            ema - prevTrend <= -1.8f -> "正在远离 ↓"
            else -> "距离稳定"
        }
        previousRssiForTrend = ema

        val rssiInt = ema.roundToInt()
        // Map -94 dBm (cold 0.0) .. -40 dBm (hot 1.0)
        val heat = ((ema + 94f) / 54f).coerceIn(0f, 1f)
        // Log-distance path-loss estimate (TxPower ≈ -56 dBm, n = 2.2)
        val meters = 10.0.pow((-56.0 - ema) / (10.0 * 2.2)).toFloat().coerceIn(0.2f, 18f)

        _uiState.update {
            it.copy(
                rssiDbm = rssiInt,
                heatLevel = heat,
                estimatedMeters = meters,
                signalTrend = trend,
                rssiSource = sourceLabel,
                distanceLabel = classifyDistance(rssiInt, meters)
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun stopRadarAndLocation() {
        if (scanActive) {
            scanActive = false
            if (hasScanPermission()) {
                runCatching { bluetoothAdapter?.bluetoothLeScanner?.stopScan(bleCallback) }
            }
        }
        if (classicReceiverRegistered) {
            classicReceiverRegistered = false
            runCatching { appContext.unregisterReceiver(classicRssiReceiver) }
        }
        gattPollJob?.cancel()
        gattPollJob = null
        runCatching {
            activeGatt?.disconnect()
            activeGatt?.close()
        }
        activeGatt = null

        if (locationActive) {
            locationActive = false
            runCatching { locationManager?.removeUpdates(locationListener) }
        }
        _uiState.update { it.copy(isScanningRadar = false) }
    }

    fun release() {
        stopRing()
        stopRadarAndLocation()
        scope.cancel()
    }

    private fun applyNewLocation(loc: Location) {
        val now = System.currentTimeMillis()
        val coordsText = "%.5f°N, %.5f°E".format(loc.latitude, loc.longitude)
        val key = targetAddress ?: targetName ?: "default_headset"

        _uiState.update {
            it.copy(
                hasLocationPermission = true,
                latitude = loc.latitude,
                longitude = loc.longitude,
                accuracyMeters = loc.accuracy,
                addressLabel = if (it.addressLabel.startsWith("正在定位") || it.addressLabel.startsWith("需要定位") || it.addressLabel == "暂未获取位置") {
                    coordsText
                } else {
                    it.addressLabel
                },
                locationTimeLabel = "刚刚更新"
            )
        }

        scope.launch(Dispatchers.IO) {
            val resolved = HeadsetLocationStore.resolveAddressSync(appContext, loc.latitude, loc.longitude) ?: coordsText
            HeadsetLocationStore.save(
                appContext,
                key,
                HeadsetLocationStore.SavedLocation(
                    lat = loc.latitude,
                    lng = loc.longitude,
                    accuracy = loc.accuracy,
                    address = resolved,
                    timestampMs = now
                )
            )
            _uiState.update {
                it.copy(
                    addressLabel = resolved,
                    locationTimeLabel = "实时定位 · ${formatTimeLabel(now)}"
                )
            }
        }
    }

    private fun formatTimeLabel(ts: Long): String {
        if (ts <= 0L) return ""
        return Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).format(timeFormatter)
    }

    private fun envelope(u: Double): Double = sin(PI * u.coerceIn(0.0, 1.0))

    private fun classifyDistance(rssi: Int, meters: Float): String {
        val mStr = if (meters < 1.0f) "约 ${"%.1f".format(meters)} 米" else "约 ${meters.roundToInt()} 米"
        return when {
            rssi >= -52 -> "就在身边（$mStr）"
            rssi >= -68 -> "较近（$mStr）"
            rssi >= -82 -> "较远（$mStr）"
            else -> "信号微弱（> 8 米）"
        }
    }

    private fun hasScanPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_SCAN
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun hasConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    companion object {
        private const val BYPASS_REASON = "FIND_EARBUDS"
        private const val RAMP_DURATION_SEC = 10.0

        @Volatile
        var isRingingGlobally: Boolean = false
            private set
    }
}
