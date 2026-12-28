package com.example.calmbuds.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.calmbuds.audio.AcousticCleanMode
import com.example.calmbuds.audio.AcousticCleanerUiState
import com.example.calmbuds.model.FindEarbudsChannel
import com.example.calmbuds.model.HeadsetInfo
import com.example.calmbuds.ui.components.GlassButton
import com.example.calmbuds.ui.components.GlassButtonTone
import com.example.calmbuds.ui.components.GlassCard
import com.example.calmbuds.ui.components.GlassSlidingSegmentedControl
import com.example.calmbuds.ui.components.RubberBandBottomSheet
import com.example.calmbuds.ui.theme.CalmColors

@Composable
fun AcousticCleanerSheet(
    headset: HeadsetInfo,
    cleanerState: AcousticCleanerUiState,
    onSelectMode: (AcousticCleanMode) -> Unit,
    onSelectChannel: (FindEarbudsChannel) -> Unit,
    onToggleClean: () -> Unit,
    onStopClean: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onDismiss: () -> Unit
) {
    DisposableEffect(Unit) {
        onDispose { onStopClean() }
    }

    val inf = rememberInfiniteTransition(label = "acoustic_wave")
    val wavePhase by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "acoustic_wave_phase"
    )

    RubberBandBottomSheet(
        onDismiss = {
            onStopClean()
            onDismiss()
        },
        initialFraction = 0.80f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 36.dp),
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
                        text = "耳机清理",
                        color = CalmColors.TextPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (headset.isConnected) {
                            "${headset.deviceName ?: "蓝牙耳机"} · 声波震出进水与灰尘"
                        } else {
                            "请先连接蓝牙耳机"
                        },
                        color = if (headset.isConnected) CalmColors.SafeGreen else CalmColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }

            // Mode selector: 排水 / 清灰
            val modes = AcousticCleanMode.entries
            GlassSlidingSegmentedControl(
                items = listOf("排水", "清灰"),
                selectedIndex = modes.indexOf(cleanerState.mode).coerceAtLeast(0),
                onSelectIndex = { idx -> modes.getOrNull(idx)?.let(onSelectMode) },
                height = 42.dp,
                fontSize = 13.sp
            )

            // Apple Watch-inspired Acoustic Resonance Visualizer Card
            GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 22.dp, horizontal = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    val accent = CalmColors.AccentBlue
                    val modeTint = if (cleanerState.mode == AcousticCleanMode.WATER_EJECT) {
                        accent
                    } else {
                        CalmColors.SafeGreen
                    }

                    Box(
                        modifier = Modifier.size(196.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val maxR = size.minDimension / 2f - 4.dp.toPx()

                            // Concentric base glow
                            drawCircle(
                                brush = Brush.radialGradient(
                                    0.0f to modeTint.copy(alpha = if (cleanerState.isRunning) 0.28f else 0.14f),
                                    0.65f to modeTint.copy(alpha = 0.08f),
                                    1.0f to Color.Transparent,
                                    center = Offset(cx, cy),
                                    radius = maxR
                                ),
                                radius = maxR,
                                center = Offset(cx, cy)
                            )

                            // Animated expanding acoustic wave rings when running
                            if (cleanerState.isRunning) {
                                for (k in 0..2) {
                                    val p = (wavePhase + k * 0.33f) % 1f
                                    val r = maxR * (0.34f + 0.64f * p)
                                    drawCircle(
                                        color = modeTint.copy(alpha = (1f - p) * 0.55f),
                                        radius = r,
                                        center = Offset(cx, cy),
                                        style = Stroke(width = 1.8.dp.toPx())
                                    )
                                }
                            } else {
                                drawCircle(
                                    color = modeTint.copy(alpha = 0.22f),
                                    radius = maxR * 0.72f,
                                    center = Offset(cx, cy),
                                    style = Stroke(width = 1.4.dp.toPx())
                                )
                            }

                            // Outer countdown progress ring
                            val ringStroke = 5.dp.toPx()
                            drawCircle(
                                color = modeTint.copy(alpha = 0.14f),
                                radius = maxR - ringStroke / 2f,
                                center = Offset(cx, cy),
                                style = Stroke(width = ringStroke)
                            )
                            val sweep = if (cleanerState.isRunning) {
                                (1f - cleanerState.progress).coerceIn(0f, 1f) * 360f
                            } else {
                                360f
                            }
                            drawArc(
                                color = modeTint,
                                startAngle = -90f,
                                sweepAngle = sweep,
                                useCenter = false,
                                topLeft = Offset(ringStroke, ringStroke),
                                size = androidx.compose.ui.geometry.Size(
                                    size.width - ringStroke * 2f,
                                    size.height - ringStroke * 2f
                                ),
                                style = Stroke(width = ringStroke, cap = StrokeCap.Round)
                            )
                        }

                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "00:%02d".format(cleanerState.remainingSec.coerceIn(0, 59)),
                                color = CalmColors.TextPrimary,
                                fontSize = 32.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.5).sp
                            )
                            Text(
                                text = if (cleanerState.isRunning) "清理中" else "准备就绪",
                                color = modeTint,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Text(
                        text = if (cleanerState.mode == AcousticCleanMode.WATER_EJECT) {
                            "用低频声波震出出音孔水渍"
                        } else {
                            "用高频声波抖落防尘网浮灰"
                        },
                        color = CalmColors.TextSecondary,
                        fontSize = 12.5.sp,
                        textAlign = TextAlign.Center
                    )

                    val channels = listOf(
                        FindEarbudsChannel.LEFT,
                        FindEarbudsChannel.BOTH,
                        FindEarbudsChannel.RIGHT
                    )
                    GlassSlidingSegmentedControl(
                        items = listOf("仅左耳", "双耳", "仅右耳"),
                        selectedIndex = channels.indexOf(cleanerState.channel).coerceAtLeast(0),
                        onSelectIndex = { idx -> channels.getOrNull(idx)?.let(onSelectChannel) },
                        height = 38.dp,
                        fontSize = 12.sp
                    )
                }
            }

            GlassButton(
                text = if (cleanerState.isRunning) "停止清理" else "开始清理（30 秒）",
                onClick = onToggleClean,
                tone = if (cleanerState.isRunning) GlassButtonTone.DANGER else GlassButtonTone.NEUTRAL,
                modifier = Modifier.fillMaxWidth()
            )

            if (cleanerState.systemMonoWarning) {
                GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "请先关闭手机「单声道音频」",
                            color = CalmColors.WarnAmber,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "手机开启了单声道合并，会导致点单耳清理时两只耳机一起响。",
                            color = CalmColors.TextSecondary,
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                        GlassButton(
                            text = "去系统设置关闭",
                            onClick = onOpenAccessibilitySettings,
                            tone = GlassButtonTone.NEUTRAL,
                            compact = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // Safety reminder card
            GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "使用前请先摘下耳机",
                        color = CalmColors.WarnAmber,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "将出音孔朝下轻放后再点击开始，切勿佩戴播放。",
                        color = CalmColors.TextSecondary,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                }
            }
        }
    }
}
