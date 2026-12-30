package com.example.calmbuds.model

/**
 * A Bluetooth device discovered by in-app scanning (or already bonded).
 */
data class DiscoveredHeadset(
    val address: String,
    val name: String?,
    val rssi: Int?,
    val majorClass: Int?,      // BluetoothClass.Device.Major.*, null if unknown
    val isAudioDevice: Boolean,
    val bondState: Int,        // BluetoothDevice.BOND_NONE / BOND_BONDING / BOND_BONDED
    val typeLabel: String,     // 经典 / BLE / 双模 / 未知
    val deviceClass: Int? = null
)

/**
 * UI state for the in-app scan & pair flow.
 */
data class PairingUiState(
    val isScanning: Boolean = false,
    val discovered: List<DiscoveredHeadset> = emptyList(),
    val bondedAudio: List<DiscoveredHeadset> = emptyList(),
    val pairingAddress: String? = null,
    val showAllDevices: Boolean = false,
    val message: String = "先让耳机进入配对模式（通常是从充电盒取出，或长按按键 3~5 秒直到指示灯红蓝交替闪烁），再点击「扫描附近耳机」。"
)
