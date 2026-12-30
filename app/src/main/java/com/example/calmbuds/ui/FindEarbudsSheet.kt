package com.example.calmbuds.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.calmbuds.model.FindEarbudsChannel
import com.example.calmbuds.model.FindEarbudsUiState
import com.example.calmbuds.model.HeadsetInfo
import com.example.calmbuds.ui.components.EarbudsMapCard
import com.example.calmbuds.ui.components.GlassButton
import com.example.calmbuds.ui.components.GlassButtonTone
import com.example.calmbuds.ui.components.GlassCard
import com.example.calmbuds.ui.components.GlassSlidingSegmentedControl
import com.example.calmbuds.ui.components.IosInsetDivider
import com.example.calmbuds.ui.components.RubberBandBottomSheet
import com.example.calmbuds.ui.theme.CalmColors
import com.example.calmbuds.util.MapNavigationHelper
import kotlin.math.roundToInt

/**
 * Clean, map-first Find Earbuds sheet:
 * 1. Top: Embedded GCJ-02/WGS-84 auto-aligned street map + last-known address + China map picker
 *    supporting 高德地图 / 百度地图 / 腾讯地图 / 华为花瓣地图 / universal geo: chooser.
 * 2. Bottom: Earbuds-only progressive chime (Left / Both / Right) that starts gentle and ramps up.
 */
@Composable
fun FindEarbudsSheet(
    headset: HeadsetInfo,
    findState: FindEarbudsUiState,
    onStartRadar: () -> Unit,
    onStopRadar: () -> Unit,
    onRequestLocationPermission: () -> Unit,
    onOpenExternalMap: (Double, Double, String) -> Unit,
    onSelectChannel: (FindEarbudsChannel) -> Unit,
    onToggleRing: () -> Unit,
    onDismiss: () -> Unit
) {
    DisposableEffect(Unit) {
        onStartRadar()
        onDispose { onStopRadar() }
    }

    val context = LocalContext.current
    val devName = headset.deviceName ?: "蓝牙耳机"
    val installedMaps = remember(context) { MapNavigationHelper.getInstalledMapApps(context) }
    var showMapPicker by remember { mutableStateOf(false) }

    RubberBandBottomSheet(
        onDismiss = {
            onStopRadar()
            onDismiss()
        },
        initialFraction = 0.84f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "查找耳机",
                        color = CalmColors.TextPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = devName + if (headset.isConnected) " · 已连接" else " · 未连接（显示最后位置）",
                        color = if (headset.isConnected) CalmColors.SafeGreen else CalmColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }

            // 1. TOP: Embedded Street Map showing exact last-known headset position
            EarbudsMapCard(
                latitude = findState.latitude,
                longitude = findState.longitude,
                deviceName = devName,
                isRinging = findState.isRinging
            )

            // Prominent Lost / Last-Known Address Card directly under the map
            GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "最后位置",
                        color = CalmColors.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = findState.addressLabel,
                        color = CalmColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 21.sp
                    )
                    if (findState.locationTimeLabel.isNotBlank()) {
                        Text(
                            text = findState.locationTimeLabel,
                            color = CalmColors.TextMuted,
                            fontSize = 11.5.sp
                        )
                    }

                    if (!findState.hasLocationPermission) {
                        GlassButton(
                            text = "允许定位以记录耳机位置",
                            onClick = onRequestLocationPermission,
                            tone = GlassButtonTone.NEUTRAL,
                            compact = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else if (findState.latitude != null && findState.longitude != null) {
                        GlassButton(
                            text = if (showMapPicker) "收起地图列表" else "去地图导航（支持高德/百度/腾讯/花瓣）",
                            onClick = {
                                if (installedMaps.size <= 1) {
                                    onOpenExternalMap(findState.latitude, findState.longitude, devName)
                                } else {
                                    showMapPicker = !showMapPicker
                                }
                            },
                            tone = GlassButtonTone.NEUTRAL,
                            compact = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (showMapPicker) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp)
                            ) {
                                installedMaps.forEachIndexed { idx, mapApp ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable {
                                                MapNavigationHelper.launchMap(
                                                    context = context,
                                                    app = mapApp,
                                                    wgsLat = findState.latitude,
                                                    wgsLng = findState.longitude,
                                                    label = devName
                                                )
                                                showMapPicker = false
                                            }
                                            .padding(horizontal = 10.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = mapApp.displayName,
                                            color = CalmColors.TextPrimary,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            text = "${mapApp.coordLabel} →",
                                            color = CalmColors.AccentBlue,
                                            fontSize = 11.5.sp
                                        )
                                    }
                                    if (idx < installedMaps.lastIndex) {
                                        IosInsetDivider(indentStart = 10.dp)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 2. Earbuds-ONLY Progressive Chime Card (Left / Both / Right)
            GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "播放查找铃声",
                        color = CalmColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )

                    val channels = listOf(
                        FindEarbudsChannel.LEFT,
                        FindEarbudsChannel.BOTH,
                        FindEarbudsChannel.RIGHT
                    )
                    GlassSlidingSegmentedControl(
                        items = listOf("仅左耳", "双耳", "仅右耳"),
                        selectedIndex = channels.indexOf(findState.channel).coerceAtLeast(0),
                        onSelectIndex = { idx -> channels.getOrNull(idx)?.let(onSelectChannel) },
                        height = 40.dp,
                        fontSize = 12.5.sp
                    )

                    if (findState.isRinging) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("音量渐强中", color = CalmColors.TextSecondary, fontSize = 11.5.sp)
                                Text(
                                    text = "${(15 + findState.ringRampProgress * 85).roundToInt()}%",
                                    color = CalmColors.TextPrimary,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            LinearProgressIndicator(
                                progress = { (0.15f + findState.ringRampProgress * 0.85f).coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(50)),
                                color = CalmColors.SafeGreen,
                                trackColor = CalmColors.BarTrack
                            )
                        }
                    }

                    GlassButton(
                        text = if (findState.isRinging) "停止响铃" else "开始响铃",
                        onClick = onToggleRing,
                        tone = if (findState.isRinging) GlassButtonTone.DANGER else GlassButtonTone.NEUTRAL,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text(
                        text = if (findState.isRinging) {
                            "正在耳机端响铃，音量由小到大，不会通过手机外放"
                        } else {
                            "仅通过耳机发声，音量由小到大，防止误触吓到耳朵"
                        },
                        color = CalmColors.TextMuted,
                        fontSize = 11.5.sp,
                        textAlign = TextAlign.Center,
                        lineHeight = 16.sp,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
