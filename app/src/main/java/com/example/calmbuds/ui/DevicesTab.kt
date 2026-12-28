package com.example.calmbuds.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.calmbuds.model.DeviceUsageStat
import com.example.calmbuds.model.HeadsetInfo
import com.example.calmbuds.model.StatsPeriod
import com.example.calmbuds.model.StatsSnapshot
import com.example.calmbuds.model.formatSharePercent
import com.example.calmbuds.ui.components.DeviceArtwork
import com.example.calmbuds.ui.components.DurationHeadline
import com.example.calmbuds.ui.components.GlassCard
import com.example.calmbuds.ui.components.PlusIcon
import com.example.calmbuds.ui.components.performButtonHaptic
import com.example.calmbuds.ui.theme.CalmColors
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sign
import kotlin.math.sin
import kotlin.random.Random

@Composable
fun DevicesTab(
    stats: StatsSnapshot,
    headset: HeadsetInfo,
    onSelectPeriod: (StatsPeriod) -> Unit,
    onOpenSortAndMerge: () -> Unit,
    onDeviceClick: (DeviceUsageStat) -> Unit,
    onDeviceLongClick: (DeviceUsageStat) -> Unit,
    onAddDeviceClick: () -> Unit
) {
    val devices = stats.devicesSorted
    val cardCount = devices.size + 1 // Extra card for "扫描并配对新耳机"
    var topIndex by remember(cardCount) { mutableIntStateOf(0) }
    val safeTop = topIndex.coerceIn(0, (cardCount - 1).coerceAtLeast(0))
    var showPeriodMenu by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(bottom = 96.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top bar: 排序与合并 | 设备 | 总共 ▾
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp)
        ) {
            Text(
                text = "排序与合并",
                color = CalmColors.TextPrimary.copy(alpha = 0.90f),
                fontSize = 14.sp,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onOpenSortAndMerge)
                    .padding(vertical = 4.dp, horizontal = 2.dp)
            )
            Text(
                text = "设备",
                color = CalmColors.TextPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.Center)
            )
            Box(modifier = Modifier.align(Alignment.CenterEnd)) {
                Text(
                    text = "${stats.period.label} ▾",
                    color = CalmColors.TextPrimary.copy(alpha = 0.92f),
                    fontSize = 14.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { showPeriodMenu = true }
                        .padding(vertical = 4.dp, horizontal = 4.dp)
                )
                DropdownMenu(
                    expanded = showPeriodMenu,
                    onDismissRequest = { showPeriodMenu = false },
                    containerColor = CalmColors.CardSurface
                ) {
                    StatsPeriod.entries.forEach { period ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = period.label,
                                    color = if (period == stats.period) CalmColors.AccentBlue else CalmColors.TextPrimary
                                )
                            },
                            onClick = {
                                onSelectPeriod(period)
                                showPeriodMenu = false
                            }
                        )
                    }
                }
            }
        }

        // Starfield particle ring hero
        StarfieldDurationHero(
            totalSeconds = stats.periodTotalSec,
            subtitle = if (stats.period == StatsPeriod.ALL) "已记录历史总时长" else "「${stats.period.label}」累计总时长",
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        )

        // Draggable Physics Card Stack:
        // - Top card tilts proportionally to horizontal drag
        // - Flick velocity or displacement past threshold flings card off-screen
        // - Next card underneath smoothly scales from 0.95 -> 1.00 into place
        // - Below threshold springs cleanly back to center
        DraggableDeviceCardStack(
            devices = devices,
            headset = headset,
            topIndex = safeTop,
            onAdvanceNext = {
                if (cardCount > 1) {
                    topIndex = (safeTop + 1) % cardCount
                }
            },
            onDeviceClick = onDeviceClick,
            onDeviceLongClick = onDeviceLongClick,
            onAddDeviceClick = onAddDeviceClick,
            modifier = Modifier
                .fillMaxWidth()
                .height(302.dp)
                .padding(horizontal = 32.dp)
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Stack indicator dots
        Row(
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(cardCount.coerceAtMost(10)) { idx ->
                val active = idx == safeTop % cardCount.coerceAtMost(10)
                Box(
                    modifier = Modifier
                        .size(if (active) 7.5.dp else 5.5.dp)
                        .clip(CircleShape)
                        .background(
                            if (active) CalmColors.AccentBlue else CalmColors.TextMuted.copy(alpha = 0.45f)
                        )
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = if (cardCount > 1) "左右拖拽甩卡切换 · 轻点查看 · 长按管理" else "轻点查看记录 · 长按卡片管理设备",
            color = CalmColors.TextMuted,
            fontSize = 12.sp
        )
        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun DraggableDeviceCardStack(
    devices: List<DeviceUsageStat>,
    headset: HeadsetInfo,
    topIndex: Int,
    onAdvanceNext: () -> Unit,
    onDeviceClick: (DeviceUsageStat) -> Unit,
    onDeviceLongClick: (DeviceUsageStat) -> Unit,
    onAddDeviceClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cardCount = devices.size + 1
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val context = LocalContext.current

    var stackWidthPx by remember { mutableStateOf(900f) }
    val offsetX = remember { Animatable(0f) }
    var isFlingingOut by remember { mutableStateOf(false) }

    // Continuous 0..1 promotion progress drives smooth 0.95 -> 1.00 scale on next card underneath!
    val dragProgress = (abs(offsetX.value) / (stackWidthPx * 0.42f).coerceAtLeast(1f)).coerceIn(0f, 1f)
    val visibleDepths = minOf(3, cardCount)

    Box(
        modifier = modifier.onSizeChanged { stackWidthPx = it.width.toFloat().coerceAtLeast(1f) },
        contentAlignment = Alignment.TopCenter
    ) {
        // Draw back-to-front so depth 0 sits cleanly on top
        for (depth in (visibleDepths - 1) downTo 0) {
            val itemIdx = (topIndex + depth) % cardCount
            key(itemIdx, depth) {
                val scale = when (depth) {
                    0 -> 1f
                    1 -> 0.95f + 0.05f * dragProgress
                    else -> 0.90f + 0.05f * dragProgress
                }
                val yLiftDp = when (depth) {
                    0 -> 0f
                    1 -> 12f * (1f - dragProgress)
                    else -> 22f - 10f * dragProgress
                }
                // Fanned tilted multi-device card deck look at rest, smoothly straightening on swipe!
                val restTiltDeg = when {
                    cardCount <= 1 -> 0f
                    depth == 0 -> 0f
                    depth == 1 -> 5.8f * (1f - dragProgress)
                    else -> -5.8f * (1f - dragProgress) + 5.8f * dragProgress
                }
                val restPeekXDp = when {
                    cardCount <= 1 -> 0f
                    depth == 0 -> 0f
                    depth == 1 -> 15f * (1f - dragProgress)
                    else -> -15f * (1f - dragProgress) + 15f * dragProgress
                }
                val alphaVal = when (depth) {
                    0 -> 1f
                    1 -> 0.90f + 0.10f * dragProgress
                    else -> 0.72f + 0.18f * dragProgress
                }

                val dragMod = if (depth == 0 && cardCount > 1) {
                    Modifier.pointerInput(topIndex, cardCount) {
                        val velocityTracker = VelocityTracker()
                        detectHorizontalDragGestures(
                            onDragStart = {
                                if (!isFlingingOut) {
                                    velocityTracker.resetTracking()
                                }
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                if (isFlingingOut) return@detectHorizontalDragGestures
                                change.consume()
                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                scope.launch {
                                    offsetX.snapTo(offsetX.value + dragAmount)
                                }
                            },
                            onDragEnd = {
                                if (isFlingingOut) return@detectHorizontalDragGestures
                                val vx = velocityTracker.calculateVelocity().x
                                val curX = offsetX.value
                                val velocityThreshold = 900f
                                val distThreshold = stackWidthPx * 0.34f
                                val shouldFlyOut = abs(vx) > velocityThreshold || abs(curX) > distThreshold

                                if (shouldFlyOut) {
                                    isFlingingOut = true
                                    // Always follow the true finger / drag direction (never reversed!)
                                    val dir = when {
                                        abs(curX) > 24f -> sign(curX)
                                        abs(vx) > 50f -> sign(vx)
                                        else -> 1f
                                    }
                                    performButtonHaptic(view, context, strong = false)
                                    scope.launch {
                                        offsetX.animateTo(
                                            targetValue = dir * stackWidthPx * 1.55f,
                                            animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
                                        )
                                        onAdvanceNext()
                                        offsetX.snapTo(0f)
                                        isFlingingOut = false
                                    }
                                } else {
                                    // Snap back elastically to origin when below threshold
                                    scope.launch {
                                        offsetX.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(
                                                dampingRatio = 0.56f,
                                                stiffness = 420f,
                                                visibilityThreshold = 1.5f
                                            )
                                        )
                                    }
                                }
                            },
                            onDragCancel = {
                                if (!isFlingingOut) {
                                    scope.launch {
                                        offsetX.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(dampingRatio = 0.58f, stiffness = 420f)
                                        )
                                    }
                                }
                            }
                        )
                    }
                } else {
                    Modifier
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(276.dp)
                        .zIndex((visibleDepths - depth).toFloat())
                        // CRITICAL: attach drag pointerInput BEFORE graphicsLayer translation/rotation
                        // so coordinates & velocity stay in stationary parent space and NEVER invert!
                        .then(dragMod)
                        .graphicsLayer {
                            if (depth == 0) {
                                translationX = offsetX.value
                                translationY = abs(offsetX.value) * 0.04f
                                rotationZ = ((offsetX.value / stackWidthPx) * 14f).coerceIn(-18f, 18f)
                            } else {
                                translationX = restPeekXDp.dp.toPx()
                                translationY = yLiftDp.dp.toPx()
                                rotationZ = restTiltDeg
                            }
                            scaleX = scale
                            scaleY = scale
                            alpha = alphaVal
                        }
                ) {
                    if (itemIdx < devices.size) {
                        val stat = devices[itemIdx]
                        val isConnected = headset.isConnected && (
                            headset.deviceAddress == stat.device.id ||
                                stat.mergedChildren.any { it.id == headset.deviceAddress }
                            )
                        DeviceStackCardContent(
                            stat = stat,
                            headset = headset,
                            isConnected = isConnected,
                            interactive = depth == 0,
                            onClick = { onDeviceClick(stat) },
                            onLongClick = { onDeviceLongClick(stat) }
                        )
                    } else {
                        AddDeviceStackCard(
                            interactive = depth == 0,
                            onClick = onAddDeviceClick
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DeviceStackCardContent(
    stat: DeviceUsageStat,
    headset: HeadsetInfo,
    isConnected: Boolean,
    interactive: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    GlassCard(
        modifier = Modifier.fillMaxSize(),
        shape = RoundedCornerShape(28.dp),
        alphaTop = 0.78f,
        alphaBottom = 0.88f,
        onClick = if (interactive) onClick else null,
        onLongClick = if (interactive) onLongClick else null
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(22.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stat.device.displayName,
                    color = CalmColors.TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (isConnected) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(CalmColors.SafeGreen)
                        )
                        val badgeText = buildString {
                            val l = headset.displayLeftBattery
                            val r = headset.displayRightBattery
                            val c = headset.caseBatteryPercent
                            if (l != null || r != null) {
                                append("L ${l ?: "--"}% · R ${r ?: "--"}%")
                                if (c != null) append(" · 盒 $c%")
                            } else {
                                append("在线")
                            }
                        }
                        Text(
                            text = badgeText,
                            color = CalmColors.SafeGreen,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                DeviceArtwork(type = stat.device.iconType, size = 114.dp)
            }

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                DurationHeadline(
                    seconds = stat.totalSec,
                    numberSize = 34.sp,
                    unitSize = 15.sp
                )
                Text(
                    text = "${formatSharePercent(stat.sharePercent)} 的佩戴时长" +
                        if (stat.mergedChildren.isNotEmpty()) " · 已合并 ${stat.mergedChildren.size} 台" else "",
                    color = CalmColors.TextSecondary,
                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
private fun AddDeviceStackCard(
    interactive: Boolean,
    onClick: () -> Unit
) {
    GlassCard(
        modifier = Modifier.fillMaxSize(),
        shape = RoundedCornerShape(28.dp),
        alphaTop = 0.64f,
        alphaBottom = 0.74f,
        onClick = if (interactive) onClick else null
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(66.dp)
                    .clip(CircleShape)
                    .background(CalmColors.AccentSoft),
                contentAlignment = Alignment.Center
            ) {
                PlusIcon(tint = CalmColors.AccentBlue, size = 30.dp)
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "扫描并配对新耳机",
                color = CalmColors.TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "支持任意标准蓝牙耳机",
                color = CalmColors.TextSecondary,
                fontSize = 12.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

private data class StarDot(
    val angleRad: Float,
    val radiusFraction: Float,
    val sizeDp: Float,
    val alpha: Float,
    val twinklePhase: Float
)

@Composable
private fun StarfieldDurationHero(
    totalSeconds: Long,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    val stars = remember {
        val rng = Random(1234)
        List(210) { i ->
            val angle = rng.nextFloat() * (Math.PI.toFloat() * 2f)
            val radius = if (i < 165) {
                0.38f + rng.nextFloat() * 0.58f
            } else {
                0.15f + rng.nextFloat() * 0.90f
            }
            StarDot(
                angleRad = angle,
                radiusFraction = radius,
                sizeDp = 0.8f + rng.nextFloat() * 1.9f,
                alpha = 0.25f + rng.nextFloat() * 0.72f,
                twinklePhase = rng.nextFloat() * 6.28f
            )
        }
    }

    val transition = rememberInfiniteTransition(label = "starfield")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2.0).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "star_phase"
    )

    val starTint = CalmColors.palette.starColor
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .size(270.dp)
                .fillMaxSize()
        ) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxR = minOf(size.width, size.height) / 2f
            stars.forEach { star ->
                val a = star.angleRad + phase * 0.08f
                val r = maxR * star.radiusFraction
                val x = center.x + cos(a) * r
                val y = center.y + sin(a) * r
                val pulse = 0.70f + 0.30f * sin(phase * 2f + star.twinklePhase)
                drawCircle(
                    color = starTint.copy(alpha = (star.alpha * pulse).coerceIn(0.10f, 0.90f)),
                    radius = star.sizeDp.dp.toPx(),
                    center = Offset(x, y)
                )
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            DurationHeadline(
                seconds = totalSeconds,
                numberSize = 38.sp,
                unitSize = 17.sp
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = subtitle,
                color = CalmColors.TextSecondary,
                fontSize = 13.sp
            )
        }
    }
}
