package com.example.calmbuds.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.calmbuds.audio.HeadsetLocationStore
import com.example.calmbuds.audio.SafeVolumeGuard
import com.example.calmbuds.data.HeadsetStatsRepository
import com.example.calmbuds.data.HeadsetUsageTracker
import com.example.calmbuds.service.HeadsetPopupListenerService
import com.example.calmbuds.service.HeadsetPopupWindowManager

/**
 * Listens for Bluetooth headset connection/disconnection and boot events while the app is in
 * background, immediately enforces the staggered ear-safe volume cap, and shows the system-wide
 * floating popup directly via WindowManager (never calling startService, avoiding Android 12-17
 * BackgroundServiceStartNotAllowedException).
 *
 * Uses [BluetoothAudioClassifier] + goAsync() delayed Audio HAL confirmation so third-party
 * earbuds like Lenovo EA220 (which may report UNCATEGORIZED BluetoothClass at ACL_CONNECTED)
 * still reliably trigger the desktop popup outside the app.
 */
class HeadsetConnectReceiver : BroadcastReceiver() {

    private val mainHandler = Handler(Looper.getMainLooper())

    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val appCtx = context.applicationContext
        Log.i("CalmPopup", "HeadsetConnectReceiver onReceive action=$action")

        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_LOCKED_BOOT_COMPLETED ||
            action == ACTION_QUICKBOOT_POWERON ||
            action == ACTION_HTC_QUICKBOOT_POWERON ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            HeadsetPopupWindowManager.onHeadsetDisconnected(null, appCtx)
            armBackgroundListeners(appCtx)
            return
        }

        if (action == BluetoothAdapter.ACTION_STATE_CHANGED) {
            val btState = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
            if (btState == BluetoothAdapter.STATE_ON) {
                armBackgroundListeners(appCtx)
            } else if (btState == BluetoothAdapter.STATE_OFF || btState == BluetoothAdapter.STATE_TURNING_OFF) {
                HeadsetPopupWindowManager.onHeadsetDisconnected(null, appCtx)
            }
            return
        }

        val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        } ?: return

        val address = runCatching { device.address }.getOrNull()

        if (action == BluetoothDevice.ACTION_ACL_DISCONNECTED) {
            HeadsetPopupWindowManager.onHeadsetDisconnected(address, appCtx)
            HeadsetLocationStore.captureSnapshotNow(appCtx, address ?: "default_headset")
            return
        }

        val name = runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: "蓝牙耳机"
        val knownTracked = HeadsetStatsRepository.getInstance(appCtx).hasTrackedDevice(address)

        val decision: ConnectDecision = when (action) {
            BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
            BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED,
            ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED -> {
                val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                val prev = intent.getIntExtra(BluetoothProfile.EXTRA_PREVIOUS_STATE, -1)
                if (state == BluetoothProfile.STATE_DISCONNECTED) {
                    HeadsetPopupWindowManager.onHeadsetDisconnected(address, appCtx)
                    ConnectDecision.IGNORE
                } else if (state == BluetoothProfile.STATE_CONNECTED && prev != BluetoothProfile.STATE_CONNECTED) {
                    ConnectDecision.IMMEDIATE
                } else {
                    ConnectDecision.IGNORE
                }
            }
            BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED -> {
                val state = intent.getIntExtra(BluetoothAdapter.EXTRA_CONNECTION_STATE, -1)
                val prev = intent.getIntExtra(BluetoothAdapter.EXTRA_PREVIOUS_CONNECTION_STATE, -1)
                if (state == BluetoothAdapter.STATE_DISCONNECTED) {
                    HeadsetPopupWindowManager.onHeadsetDisconnected(address, appCtx)
                    ConnectDecision.IGNORE
                } else if (state == BluetoothAdapter.STATE_CONNECTED && prev != BluetoothAdapter.STATE_CONNECTED) {
                    if (knownTracked || BluetoothAudioClassifier.isAudioHeadsetImmediate(device)) {
                        ConnectDecision.IMMEDIATE
                    } else if (BluetoothAudioClassifier.isAmbiguousNeedsAudioCheck(device)) {
                        ConnectDecision.DELAYED_AUDIO_CHECK
                    } else {
                        ConnectDecision.IGNORE
                    }
                } else {
                    ConnectDecision.IGNORE
                }
            }
            ACTION_A2DP_ACTIVE_DEVICE_CHANGED,
            ACTION_HEADSET_ACTIVE_DEVICE_CHANGED -> ConnectDecision.IMMEDIATE
            BluetoothDevice.ACTION_ACL_CONNECTED -> {
                if (knownTracked || BluetoothAudioClassifier.isAudioHeadsetImmediate(device)) {
                    ConnectDecision.IMMEDIATE
                } else if (BluetoothAudioClassifier.isAmbiguousNeedsAudioCheck(device)) {
                    ConnectDecision.DELAYED_AUDIO_CHECK
                } else {
                    ConnectDecision.IGNORE
                }
            }
            else -> ConnectDecision.IGNORE
        }

        if (decision == ConnectDecision.IGNORE) return

        // Keep cold-started receiver process alive via goAsync() safely inside Android's 10s limit
        // so the floating overlay / video wallpaper finishes rendering before process freeze.
        val pendingResult = goAsync()
        val receiveStartMs = System.currentTimeMillis()

        if (decision == ConnectDecision.IMMEDIATE) {
            triggerConnectActions(appCtx, device, name, address, action)
            mainHandler.postDelayed({ runCatching { pendingResult.finish() } }, 6500L)
        } else {
            // Ambiguous BluetoothClass (e.g. UNCATEGORIZED on some TWS chips): verify via Audio HAL
            var fired = false
            fun checkAudioHal(tag: String) {
                if (fired) return
                if (BluetoothAudioClassifier.isAudioHeadsetImmediate(device) ||
                    BluetoothAudioClassifier.isPresentInAudioOutputs(appCtx, address, name)
                ) {
                    fired = true
                    Log.i("CalmPopup", "Delayed Audio HAL confirmed headset: name=$name addr=$address ($tag)")
                    triggerConnectActions(appCtx, device, name, address, "${action}_$tag")
                }
            }
            mainHandler.postDelayed({ checkAudioHal("T650") }, 650L)
            mainHandler.postDelayed({ checkAudioHal("T1500") }, 1500L)
            mainHandler.postDelayed({
                checkAudioHal("T2500")
                val elapsed = System.currentTimeMillis() - receiveStartMs
                val remain = if (fired) (7500L - elapsed).coerceIn(1200L, 4500L) else 100L
                mainHandler.postDelayed({ runCatching { pendingResult.finish() } }, remain)
            }, 2500L)
        }
    }

    private fun armBackgroundListeners(appCtx: Context) {
        CompanionPresenceManager.ensureObservingAll(appCtx)
        runCatching { HeadsetUsageTracker.getInstance(appCtx).start() }
        val prefs = appCtx.getSharedPreferences("calmbuds_prefs", Context.MODE_PRIVATE)
        if (prefs.getBoolean("connect_popup_enabled", true) && !HeadsetPopupListenerService.isRunning.value) {
            val svc = Intent(appCtx, HeadsetPopupListenerService::class.java).apply {
                action = HeadsetPopupListenerService.ACTION_START
            }
            runCatching { ContextCompat.startForegroundService(appCtx, svc) }
        }
    }

    private fun triggerConnectActions(
        appCtx: Context,
        device: BluetoothDevice,
        name: String,
        address: String?,
        source: String
    ) {
        // Always enforce staggered ear-safe volume cap on headset connect (even if popup is off)
        SafeVolumeGuard.enforceOnConnect(appCtx, "RECEIVER_$source")
        runCatching { HeadsetUsageTracker.getInstance(appCtx).start() }
        HeadsetLocationStore.captureSnapshotNow(appCtx, address ?: name)

        val prefs = appCtx.getSharedPreferences("calmbuds_prefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("connect_popup_enabled", true)) return

        val (metaL, metaR, metaC) = readSplitMetadata(device)
        val fallbackBat = readBatterySafe(device)
        val leftBat = if (metaL in 0..100) metaL else fallbackBat
        val rightBat = if (metaR in 0..100) metaR else fallbackBat

        // Shows floating 3D/video desktop popup if overlay allowed, or high-priority heads-up card fallback
        HeadsetPopupWindowManager.show(
            context = appCtx,
            deviceName = name,
            leftBattery = leftBat,
            rightBattery = rightBat,
            caseBattery = metaC,
            deviceAddress = address
        )

        // Safely attempt to keep lightweight listener alive when system exemption allows
        if (!HeadsetPopupListenerService.isRunning.value) {
            val svc = Intent(appCtx, HeadsetPopupListenerService::class.java).apply {
                action = HeadsetPopupListenerService.ACTION_START
            }
            runCatching { ContextCompat.startForegroundService(appCtx, svc) }
        }
    }

    private fun readBatterySafe(device: BluetoothDevice): Int {
        return try {
            val method = device.javaClass.getMethod("getBatteryLevel")
            ((method.invoke(device) as? Int) ?: -1).takeIf { it in 0..100 } ?: -1
        } catch (_: Throwable) {
            -1
        }
    }

    private fun readSplitMetadata(device: BluetoothDevice): Triple<Int, Int, Int> {
        return try {
            val method = device.javaClass.getMethod("getMetadata", Int::class.javaPrimitiveType)
            fun fetch(key: Int): Int {
                val bytes = method.invoke(device, key) as? ByteArray ?: return -1
                return String(bytes, Charsets.UTF_8).trim().toIntOrNull()?.takeIf { it in 0..100 } ?: -1
            }
            Triple(fetch(10), fetch(11), fetch(12))
        } catch (_: Throwable) {
            Triple(-1, -1, -1)
        }
    }

    private enum class ConnectDecision {
        IGNORE,
        IMMEDIATE,
        DELAYED_AUDIO_CHECK
    }

    companion object {
        private const val ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED =
            "android.bluetooth.action.LE_AUDIO_CONNECTION_STATE_CHANGED"
        private const val ACTION_A2DP_ACTIVE_DEVICE_CHANGED =
            "android.bluetooth.a2dp.profile.action.ACTIVE_DEVICE_CHANGED"
        private const val ACTION_HEADSET_ACTIVE_DEVICE_CHANGED =
            "android.bluetooth.headset.profile.action.ACTIVE_DEVICE_CHANGED"
        private const val ACTION_QUICKBOOT_POWERON =
            "android.intent.action.QUICKBOOT_POWERON"
        private const val ACTION_HTC_QUICKBOOT_POWERON =
            "com.htc.intent.action.QUICKBOOT_POWERON"
    }
}
