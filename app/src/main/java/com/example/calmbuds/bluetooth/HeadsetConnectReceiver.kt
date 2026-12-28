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
import android.provider.Settings
import android.util.Log
import com.example.calmbuds.audio.SafeVolumeGuard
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

        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            CompanionPresenceManager.ensureObservingAll(appCtx)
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
            HeadsetPopupWindowManager.onHeadsetDisconnected(address)
            return
        }

        val name = runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: "蓝牙耳机"

        val decision: ConnectDecision = when (action) {
            BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
            BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED,
            ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED -> {
                val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                val prev = intent.getIntExtra(BluetoothProfile.EXTRA_PREVIOUS_STATE, -1)
                if (state == BluetoothProfile.STATE_DISCONNECTED) {
                    HeadsetPopupWindowManager.onHeadsetDisconnected(address)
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
                    HeadsetPopupWindowManager.onHeadsetDisconnected(address)
                    ConnectDecision.IGNORE
                } else if (state == BluetoothAdapter.STATE_CONNECTED && prev != BluetoothAdapter.STATE_CONNECTED) {
                    if (BluetoothAudioClassifier.isAudioHeadsetImmediate(device)) {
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
                if (BluetoothAudioClassifier.isAudioHeadsetImmediate(device)) {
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

        // Keep receiver process alive briefly via goAsync() so cold-started background processes
        // are not frozen before WindowManager draws the overlay or delayed Audio HAL checks finish.
        val pendingResult = goAsync()

        if (decision == ConnectDecision.IMMEDIATE) {
            triggerConnectActions(appCtx, device, name, address, action)
            mainHandler.postDelayed({ runCatching { pendingResult.finish() } }, 2800L)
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
            mainHandler.postDelayed({ checkAudioHal("T700") }, 700L)
            mainHandler.postDelayed({ checkAudioHal("T1600") }, 1600L)
            mainHandler.postDelayed({
                checkAudioHal("T2600")
                runCatching { pendingResult.finish() }
            }, 2600L)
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

        val prefs = appCtx.getSharedPreferences("calmbuds_prefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("connect_popup_enabled", true)) return
        if (!Settings.canDrawOverlays(appCtx)) return

        val (metaL, metaR, metaC) = readSplitMetadata(device)
        val fallbackBat = readBatterySafe(device)
        val leftBat = if (metaL in 0..100) metaL else fallbackBat
        val rightBat = if (metaR in 0..100) metaR else fallbackBat

        HeadsetPopupWindowManager.show(
            context = appCtx,
            deviceName = name,
            leftBattery = leftBat,
            rightBattery = rightBat,
            caseBattery = metaC,
            deviceAddress = address
        )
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
    }
}
