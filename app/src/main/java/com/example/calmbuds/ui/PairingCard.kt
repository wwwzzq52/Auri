package com.example.calmbuds.ui

import android.bluetooth.BluetoothDevice
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.calmbuds.model.DiscoveredHeadset
import com.example.calmbuds.model.PairingUiState
import com.example.calmbuds.ui.components.GlassButton
import com.example.calmbuds.ui.components.GlassButtonTone
import com.example.calmbuds.ui.components.GlassCard
import com.example.calmbuds.ui.components.GlassToggleSwitch
import com.example.calmbuds.ui.theme.CalmColors

@Composable
fun PairingCard(
    pairing: PairingUiState,
    connectedAddress: String?,
    onScan: () -> Unit,
    onStopScan: () -> Unit,
    onPair: (String) -> Unit,
    onToggleShowAll: (Boolean) -> Unit,
    onOpenBluetoothSettings: () -> Unit
) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "添加 / 配对耳机",
                color = CalmColors.TextPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                pairing.message,
                color = CalmColors.TextSecondary,
                fontSize = 12.sp
            )

            if (pairing.isScanning) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(50)),
                    color = CalmColors.AccentBlue,
                    trackColor = CalmColors.BarTrack
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (pairing.isScanning) {
                    GlassButton(
                        text = "停止扫描",
                        onClick = onStopScan,
                        tone = GlassButtonTone.NEUTRAL,
                        compact = true,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    GlassButton(
                        text = "扫描附近耳机",
                        onClick = onScan,
                        tone = GlassButtonTone.NEUTRAL,
                        compact = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                GlassButton(
                    text = "系统蓝牙设置",
                    onClick = onOpenBluetoothSettings,
                    tone = GlassButtonTone.NEUTRAL,
                    compact = true,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "显示全部附近设备",
                    color = CalmColors.TextSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f)
                )
                GlassToggleSwitch(
                    checked = pairing.showAllDevices,
                    onCheckedChange = onToggleShowAll
                )
            }

            if (pairing.discovered.isNotEmpty()) {
                HorizontalDivider(color = CalmColors.Divider)
                Text("附近的设备", color = CalmColors.TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                pairing.discovered.take(30).forEach { device ->
                    DeviceRow(
                        device = device,
                        isPairing = pairing.pairingAddress == device.address,
                        isConnected = connectedAddress == device.address,
                        onPair = { onPair(device.address) }
                    )
                }
            }

            if (pairing.bondedAudio.isNotEmpty()) {
                HorizontalDivider(color = CalmColors.Divider)
                Text("已配对的设备（${pairing.bondedAudio.size}）", color = CalmColors.TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                pairing.bondedAudio.forEach { device ->
                    DeviceRow(
                        device = device,
                        isPairing = false,
                        isConnected = connectedAddress == device.address,
                        onPair = {}
                    )
                }
            }
        }
    }
}

@Composable
private fun DeviceRow(
    device: DiscoveredHeadset,
    isPairing: Boolean,
    isConnected: Boolean,
    onPair: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = device.name ?: "未命名设备",
                color = CalmColors.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            if (device.address.isNotBlank()) {
                Text(
                    text = device.address,
                    color = CalmColors.TextMuted,
                    fontSize = 11.sp
                )
            }
        }

        when {
            isConnected -> Text("已连接", color = CalmColors.SafeGreen, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            isPairing || device.bondState == BluetoothDevice.BOND_BONDING -> Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = CalmColors.AccentBlue)
                Text("配对中", color = CalmColors.AccentBlue, fontSize = 12.sp)
            }
            device.bondState == BluetoothDevice.BOND_BONDED ->
                Text("已配对", color = CalmColors.TextSecondary, fontSize = 12.sp)
            else -> GlassButton(
                text = "配对",
                onClick = onPair,
                tone = GlassButtonTone.NEUTRAL,
                compact = true
            )
        }
    }
}
