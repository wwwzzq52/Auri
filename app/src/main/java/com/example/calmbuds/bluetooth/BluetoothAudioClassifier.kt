package com.example.calmbuds.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

/**
 * Universal Bluetooth audio headset detector designed for third-party earbuds (including
 * Lenovo EA-series, JL/Bluetrum/BES chips, and LE Audio buds) that frequently report
 * Major.UNCATEGORIZED (0x1F00) or null BluetoothClass at ACL_CONNECTED time.
 */
object BluetoothAudioClassifier {

    // Standard Bluetooth audio profile 16-bit UUID prefixes (lowercased)
    private val AUDIO_UUID_PREFIXES = setOf(
        "0000110b", // A2DP Audio Sink
        "0000110d", // Advanced Audio Distribution
        "0000111e", // Hands-Free (HFP)
        "00001108", // Headset (HSP)
        "0000110c", // AVRCP Target
        "0000110e", // AVRCP Controller
        "0000110f", // AVRCP Controller
        "0000184e", // LE Audio Stream Control (ASCS)
        "00001850", // LE Audio Published Audio Capabilities (PACS)
        "00001853", // LE Audio Common Audio Service (CAS)
        "00001844"  // LE Audio Volume Control (VCS)
    )

    private val NON_AUDIO_MAJOR_CLASSES = setOf(
        BluetoothClass.Device.Major.PHONE,
        BluetoothClass.Device.Major.COMPUTER,
        BluetoothClass.Device.Major.PERIPHERAL,
        BluetoothClass.Device.Major.IMAGING,
        BluetoothClass.Device.Major.NETWORKING,
        BluetoothClass.Device.Major.HEALTH,
        BluetoothClass.Device.Major.TOY
    )

    private val HEADSET_NAME_KEYWORDS = listOf(
        "ea", "buds", "pods", "air", "tws", "ear", "headset", "headphone",
        "lenovo", "thinkplus", "livepods", "fanbiya", "sony", "wh-", "wf-",
        "bose", "jbl", "edifier", "qcy", "baseus", "enco", "freebuds",
        "xiaomi", "redmi", "sound", "audio", "pro", "max", "mini", "耳机", "音箱",
        "音响", "speaker", "soundbar", "homepod", "marshall", "sonos", "harman",
        "beosound", "soundlink", "flip", "charge", "pulse", "clip", "xtreme",
        "srs-", "小爱", "天猫精灵", "小度", "neckband", "颈挂", "挂脖", "bullets", "wi-"
    )

    /**
     * Returns true if [device] is immediately identifiable as a Bluetooth audio headset/speaker.
     */
    @SuppressLint("MissingPermission")
    fun isAudioHeadsetImmediate(device: BluetoothDevice): Boolean {
        val btClass = runCatching { device.bluetoothClass }.getOrNull()
        val major = btClass?.majorDeviceClass

        // 1. Standard AUDIO_VIDEO major device class
        if (major == BluetoothClass.Device.Major.AUDIO_VIDEO) return true

        // 2. Audio or Render service bit set (common on JL/Bluetrum/Lenovo TWS chips even with UNCATEGORIZED major)
        if (btClass != null) {
            val hasAudioSvc = runCatching {
                btClass.hasService(BluetoothClass.Service.AUDIO) ||
                    btClass.hasService(BluetoothClass.Service.RENDER)
            }.getOrDefault(false)
            if (hasAudioSvc && major !in NON_AUDIO_MAJOR_CLASSES) return true
        }

        // 3. Cached SDP UUIDs include A2DP / HFP / HSP / AVRCP / LE Audio
        val uuids = runCatching { device.uuids }.getOrNull()
        if (!uuids.isNullOrEmpty()) {
            val hasAudioUuid = uuids.any { parcelUuid ->
                val str = parcelUuid?.uuid?.toString()?.lowercase() ?: return@any false
                AUDIO_UUID_PREFIXES.any { prefix -> str.startsWith(prefix) }
            }
            if (hasAudioUuid) return true
        }

        // 4. For uncategorized / misc / null class, check headset naming heuristics (never match phones/PCs)
        if (major == null ||
            major == BluetoothClass.Device.Major.UNCATEGORIZED ||
            major == BluetoothClass.Device.Major.MISC
        ) {
            val lowerName = runCatching { device.name }.getOrNull()?.lowercase().orEmpty()
            if (lowerName.isNotBlank() && HEADSET_NAME_KEYWORDS.any { it in lowerName }) {
                return true
            }
        }

        return false
    }

    /**
     * Returns true if the device class is ambiguous (UNCATEGORIZED / MISC / null) and warrants a
     * short delayed check against AudioManager's active Bluetooth output devices.
     */
    @SuppressLint("MissingPermission")
    fun isAmbiguousNeedsAudioCheck(device: BluetoothDevice): Boolean {
        val major = runCatching { device.bluetoothClass?.majorDeviceClass }.getOrNull()
        return major == null ||
            major == BluetoothClass.Device.Major.UNCATEGORIZED ||
            major == BluetoothClass.Device.Major.MISC
    }

    /**
     * Queries Android Audio HAL output devices to confirm whether a Bluetooth audio sink
     * (optionally matching [address] or [name]) is currently connected.
     */
    fun isPresentInAudioOutputs(context: Context, address: String?, name: String?): Boolean {
        val am = context.applicationContext.getSystemService(AudioManager::class.java) ?: return false
        val outputs = runCatching { am.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull()
            ?: return false
        val btOutputs = outputs.filter { d ->
            when (d.type) {
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> true
                AudioDeviceInfo.TYPE_BLE_HEADSET,
                AudioDeviceInfo.TYPE_BLE_SPEAKER,
                AudioDeviceInfo.TYPE_BLE_BROADCAST -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                else -> false
            }
        }
        if (btOutputs.isEmpty()) return false
        if (address.isNullOrBlank() && name.isNullOrBlank()) return true

        val matched = btOutputs.any { d ->
            val dAddr = runCatching { d.address }.getOrNull()
            val dName = d.productName?.toString()
            (!address.isNullOrBlank() && !dAddr.isNullOrBlank() && dAddr.equals(address, ignoreCase = true)) ||
                (!name.isNullOrBlank() && !dName.isNullOrBlank() && dName.equals(name, ignoreCase = true))
        }
        // On some Android builds AudioDeviceInfo.address is empty; if any BT audio sink appeared right after ACL, accept it
        return matched || btOutputs.any { runCatching { it.address }.getOrNull().isNullOrBlank() }
    }
}
