package com.example.calmbuds.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.calmbuds.ui.theme.CalmColors
import kotlin.math.roundToInt

/**
 * Apple Find-My inspired Near-Field Bluetooth RSSI Radar Distance Heatmap:
 * - Animated sonar sweep + concentric distance rings.
 * - Radial thermal heatmap smoothly shifts Cold Blue (far) -> Cyan -> Warm Amber -> Hot Emerald/Coral (very close).
 * - Displays live dBm, estimated meters, heat percentage, and approaching/receding trend.
 */
@Composable
fun EarbudsRadarHeatmapCard(
    rssiDbm: Int?,
    heatLevel: Float,
    estimatedMeters: Float?,
    distanceLabel: String,
    signalTrend: String,
    rssiSource: String,
    isScanning: Boolean,
    isConnected: Boolean,
    modifier: Modifier = Modifier
) {
    val palette = CalmColors.palette
    val animatedHeat by animateFloatAsState(
        targetValue = if (rssiDbm != null) heatLevel.coerceIn(0f, 1f) else 0.10f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 220f),
        label = "radar_heat"
    )
    val inf = rememberInfiniteTransition(label = "radar_anim")
    val sweepAngle by inf.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "radar_sweep"
    )
    val pulse by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "radar_pulse"
    )

    val hotColor = when {
        rssiDbm == null -> Color(0xFF3B82F6)
        animatedHeat >= 0.72f -> Color(0xFF22C55E) // Hot / right next to you
        animatedHeat >= 0.45f -> Color(0xFFF59E0B) // Warm / nearby
        animatedHeat >= 0.22f -> Color(0xFF0EA5E9) // Cool / same room
        else -> Color(0xFF3B82F6)                  // Cold / far
    }

    GlassCard(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "蓝牙近场雷达热力图",
                        color = CalmColors.TextPrimary,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = when {
                            rssiDbm != null && signalTrend.isNotBlank() -> "$signalTrend · $rssiSource"
                            isConnected -> "正在读取蓝牙信号强度…"
                            isScanning -> "正在扫描附近蓝牙信号…"
                            else -> "蓝牙测距未开启"
                        },
                        color = CalmColors.TextSecondary,
                        fontSize = 11.5.sp
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = distanceLabel,
                        color = hotColor,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = rssiDbm?.let { "$it dBm · 热度 ${(animatedHeat * 100).roundToInt()}%" } ?: "等待信号",
                        color = CalmColors.TextSecondary,
                        fontSize = 11.sp
                    )
                }
            }

            // Thermal Radar Canvas
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(196.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFF0C121D))
                    .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp))
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val maxR = minOf(size.width, size.height) * 0.46f

                    // Thermal radial heatmap glow driven by live RSSI heatLevel
                    val heatRadius = (maxR * (0.38f + 0.72f * animatedHeat)).coerceAtLeast(18f)
                    val thermalStops = if (rssiDbm != null) {
                        arrayOf(
                            0.00f to hotColor.copy(alpha = 0.62f * (0.4f + 0.6f * animatedHeat)),
                            0.35f to Color(0xFFF59E0B).copy(alpha = 0.34f * animatedHeat),
                            0.68f to Color(0xFF0EA5E9).copy(alpha = 0.24f),
                            1.00f to Color.Transparent
                        )
                    } else {
                        arrayOf(
                            0.00f to Color(0xFF3B82F6).copy(alpha = 0.24f),
                            0.60f to Color(0xFF1D4ED8).copy(alpha = 0.12f),
                            1.00f to Color.Transparent
                        )
                    }
                    drawCircle(
                        brush = Brush.radialGradient(
                            colorStops = thermalStops,
                            center = Offset(cx, cy),
                            radius = heatRadius
                        ),
                        radius = heatRadius,
                        center = Offset(cx, cy)
                    )

                    // Subtle radar crosshairs
                    val gridCol = Color.White.copy(alpha = 0.08f)
                    drawLine(gridCol, Offset(cx - maxR, cy), Offset(cx + maxR, cy), strokeWidth = 1f)
                    drawLine(gridCol, Offset(cx, cy - maxR), Offset(cx, cy + maxR), strokeWidth = 1f)

                    // 4 concentric range rings (1m / 3m / 6m / 10m)
                    val ringFractions = listOf(0.26f, 0.50f, 0.75f, 1.0f)
                    ringFractions.forEachIndexed { i, frac ->
                        val r = maxR * frac
                        drawCircle(
                            color = hotColor.copy(alpha = 0.18f + (3 - i) * 0.06f),
                            radius = r,
                            center = Offset(cx, cy),
                            style = Stroke(width = 1.dp.toPx())
                        )
                    }

                    // Rotating sonar sweep cone
                    if (isScanning || rssiDbm != null) {
                        rotate(degrees = sweepAngle, pivot = Offset(cx, cy)) {
                            drawArc(
                                brush = Brush.sweepGradient(
                                    0.00f to Color.Transparent,
                                    0.78f to Color.Transparent,
                                    0.96f to hotColor.copy(alpha = 0.30f),
                                    1.00f to hotColor.copy(alpha = 0.65f),
                                    center = Offset(cx, cy)
                                ),
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = true,
                                topLeft = Offset(cx - maxR, cy - maxR),
                                size = Size(maxR * 2f, maxR * 2f)
                            )
                        }
                    }

                    // Expanding proximity sonar pulse
                    val pulseR = maxR * (0.14f + 0.84f * pulse)
                    drawCircle(
                        color = hotColor.copy(alpha = (1f - pulse) * 0.52f),
                        radius = pulseR,
                        center = Offset(cx, cy),
                        style = Stroke(width = 1.6.dp.toPx())
                    )

                    // Center live heat core dot
                    val coreR = (6.dp.toPx() + 4.dp.toPx() * animatedHeat)
                    drawCircle(
                        color = hotColor.copy(alpha = 0.35f),
                        radius = coreR * 1.9f,
                        center = Offset(cx, cy)
                    )
                    drawCircle(
                        color = hotColor,
                        radius = coreR,
                        center = Offset(cx, cy)
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 2.6.dp.toPx(),
                        center = Offset(cx, cy)
                    )
                }

                // Bottom thermal legend bar
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("远 · 冷", color = Color(0xFF60A5FA), fontSize = 10.sp, fontWeight = FontWeight.Medium)
                    Text(
                        text = if (estimatedMeters != null) {
                            "估算距离 ≈ ${"%.1f".format(estimatedMeters)} m"
                        } else {
                            "移动手机观察热力变化"
                        },
                        color = Color(0xFFE2E8F0),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text("近 · 热", color = Color(0xFF4ADE80), fontSize = 10.sp, fontWeight = FontWeight.Medium)
                }
            }

            if (rssiDbm == null && isConnected) {
                Text(
                    text = "提示：部分经典蓝牙耳机在已连接状态下不主动发送 RSSI，可先尝试使用下方渐进铃声或最后定位寻找。",
                    color = palette.textMuted,
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
            }
        }
    }
}
