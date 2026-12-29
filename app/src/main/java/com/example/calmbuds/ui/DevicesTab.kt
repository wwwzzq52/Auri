package com.example.calmbuds.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.example.calmbuds.service.DeviceOrbMediaStore
import com.example.calmbuds.ui.components.AuroraEnergyOrbContainer
import com.example.calmbuds.ui.components.Device3DTurntable
import com.example.calmbuds.ui.components.DeviceOrbStyle
import com.example.calmbuds.ui.components.DeviceOrbStyleStore
import com.example.calmbuds.ui.components.DurationHeadline
import com.example.calmbuds.ui.components.GlassCard
import com.example.calmbuds.ui.components.IosTopCapsuleButton
import com.example.calmbuds.ui.components.PlusIcon
import com.example.calmbuds.ui.components.performButtonHaptic
import com.example.calmbuds.ui.theme.CalmColors
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

@Composable
fun DevicesTab(
    stats: StatsSnapshot,
    headset: HeadsetInfo,
    onSelectPeriod: (StatsPeriod) -> Unit,
    onOpenSortAndMerge: () -> Unit,
    onDeviceClick: (DeviceUsageStat) -> Unit,
    onDeviceLongClick: (DeviceUsageStat) -> Unit,
    onAddDeviceClick: () -> Unit,
    onPickCustomOrbMedia: () -> Unit = {}
) {
    val devices = stats.devicesSorted
    val cardCount = devices.size + 1 // Extra card for "扫描并配对新耳机"
    var topIndex by remember(cardCount) { mutableIntStateOf(0) }
    var orbSurgeTrigger by remember { mutableIntStateOf(0) }
    var cardDragFraction by remember { mutableFloatStateOf(0f) }
    val worldDrift = remember { Animatable(0f) }
    val orbScope = rememberCoroutineScope()
    val selectedOrbStyle by DeviceOrbStyleStore.style.collectAsState()
    val customMediaState by DeviceOrbMediaStore.state.collectAsState()
    val safeTop = topIndex.coerceIn(0, (cardCount - 1).coerceAtLeast(0))
    var showPeriodMenu by remember { mutableStateOf(false) }
    val view = LocalView.current
    val context = LocalContext.current
    val hasCustomPortal = selectedOrbStyle == DeviceOrbStyle.CUSTOM && customMediaState.hasCustom

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(bottom = 96.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Apple iOS 26 Floating Top Bar: Capsule Left | Bold Title | Capsule Period Picker Right
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 12.dp)
        ) {
            IosTopCapsuleButton(
                text = "管理设备",
                onClick = onOpenSortAndMerge,
                modifier = Modifier.align(Alignment.CenterStart)
            )
            Text(
                text = "设备",
                color = CalmColors.TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp,
                modifier = Modifier.align(Alignment.Center)
            )
            Box(modifier = Modifier.align(Alignment.CenterEnd)) {
                IosTopCapsuleButton(
                    text = "${stats.period.label} ▾",
                    onClick = { showPeriodMenu = true }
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
                                    color = if (period == stats.period) CalmColors.AccentBlue else CalmColors.TextPrimary,
                                    fontWeight = if (period == stats.period) FontWeight.SemiBold else FontWeight.Normal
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

        // Frameless nature light art linked in real time to bottom card drag & swipe inertia!
        AuroraEnergyOrbContainer(
            surgeTrigger = orbSurgeTrigger,
            style = selectedOrbStyle,
            dragFraction = cardDragFraction,
            worldDrift = worldDrift.value,
            onPickCustomMedia = onPickCustomOrbMedia,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            val primaryColor = if (hasCustomPortal) androidx.compose.ui.graphics.Color.White else CalmColors.TextPrimary
            val subColor = if (hasCustomPortal) androidx.compose.ui.graphics.Color.White.copy(alpha = 0.84f) else CalmColors.TextSecondary
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                DurationHeadline(
                    seconds = stats.periodTotalSec,
                    numberSize = 38.sp,
                    unitSize = 16.sp,
                    color = primaryColor,
                    unitColor = subColor
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (stats.period == StatsPeriod.ALL) "已记录历史总时长" else "「${stats.period.label}」累计总时长",
                    color = subColor,
                    fontSize = 12.5.sp
                )
            }
        }

        // Sleek 3-pill frosted animation gallery switcher (极光 | 星轨 | 自定义)
        Row(
            modifier = Modifier
                .padding(bottom = 10.dp)
                .clip(RoundedCornerShape(50))
                .background(CalmColors.PillBg)
                .border(0.75.dp, CalmColors.PillBorder, RoundedCornerShape(50))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DeviceOrbStyle.entries.forEach { orbStyle ->
                val active = orbStyle == selectedOrbStyle
                Box(
                    modifier = Modifier
                        .height(28.dp)
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (active) CalmColors.PillActive else androidx.compose.ui.graphics.Color.Transparent
                        )
                        .clickable {
                            DeviceOrbStyleStore.select(context, orbStyle)
                            performButtonHaptic(view, context, strong = false)
                            if (orbStyle == DeviceOrbStyle.CUSTOM && !customMediaState.hasCustom) {
                                onPickCustomOrbMedia()
                            }
                            orbSurgeTrigger++
                        }
                        .padding(horizontal = 13.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = orbStyle.label,
                        color = if (active) CalmColors.AccentBlue else CalmColors.TextSecondary,
                        fontSize = 11.5.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
                    )
                }
            }
        }

        // Draggable Physics Card Stack:
        // - Top card tilts proportionally to horizontal drag (never reversed!)
        // - Top hero light portal follows cardDragFraction smoothly in lockstep!
        // - Flick velocity or displacement past threshold flings card along drag direction
        // - Next card underneath smoothly scales from 0.95 -> 1.00 into place
        DraggableDeviceCardStack(
            devices = devices,
            headset = headset,
            topIndex = safeTop,
            dragFraction = cardDragFraction,
            onDragFractionChange = { cardDragFraction = it },
            onAdvanceNext = { dir ->
                if (cardCount > 1) {
                    topIndex = (safeTop + 1) % cardCount
                    orbSurgeTrigger++
                    orbScope.launch {
                        worldDrift.animateTo(
                            targetValue = worldDrift.targetValue + dir,
                            animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing)
                        )
                    }
                }
            },
            onDeviceClick = onDeviceClick,
            onDeviceLongClick = onDeviceLongClick,
            onAddDeviceClick = onAddDeviceClick,
            modifier = Modifier
                .fillMaxWidth()
                .height(298.dp)
                .padding(horizontal = 30.dp)
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Apple iOS elongated active capsule page indicator
        Row(
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val dotTotal = cardCount.coerceAtMost(10)
            repeat(dotTotal) { idx ->
                val active = idx == safeTop % dotTotal
                val dotW by animateDpAsState(
                    targetValue = if (active) 18.dp else 6.dp,
                    animationSpec = spring(dampingRatio = 0.68f, stiffness = 480f),
                    label = "dot_w"
                )
                Box(
                    modifier = Modifier
                        .width(dotW)
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(
                            if (active) {
                                if (CalmColors.isDark) CalmColors.IceBlue else CalmColors.AccentBlue
                            } else {
                                CalmColors.TextMuted.copy(alpha = 0.42f)
                            }
                        )
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = if (cardCount > 1) "左右拖拽甩卡切换 · 轻点查看 · 长按管理" else "轻点查看记录 · 长按卡片管理设备",
            color = CalmColors.TextMuted,
            fontSize = 11.5.sp
        )
        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun DraggableDeviceCardStack(
    devices: List<DeviceUsageStat>,
    headset: HeadsetInfo,
    topIndex: Int,
    dragFraction: Float,
    onDragFractionChange: (Float) -> Unit,
    onAdvanceNext: (Float) -> Unit,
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

    LaunchedEffect(offsetX.value, stackWidthPx) {
        onDragFractionChange((offsetX.value / stackWidthPx.coerceAtLeast(1f)).coerceIn(-1.4f, 1.4f))
    }

    val dragProgress = (abs(offsetX.value) / (stackWidthPx * 0.42f).coerceAtLeast(1f)).coerceIn(0f, 1f)
    val visibleDepths = minOf(3, cardCount)

    Box(
        modifier = modifier.onSizeChanged { stackWidthPx = it.width.toFloat().coerceAtLeast(1f) },
        contentAlignment = Alignment.TopCenter
    ) {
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
                val restTiltDeg = when {
                    cardCount <= 1 -> 0f
                    depth == 0 -> 0f
                    depth == 1 -> 5.6f * (1f - dragProgress)
                    else -> -5.6f * (1f - dragProgress) + 5.6f * dragProgress
                }
                val restPeekXDp = when {
                    cardCount <= 1 -> 0f
                    depth == 0 -> 0f
                    depth == 1 -> 14f * (1f - dragProgress)
                    else -> -14f * (1f - dragProgress) + 14f * dragProgress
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
                                        onAdvanceNext(dir)
                                        offsetX.snapTo(0f)
                                        isFlingingOut = false
                                    }
                                } else {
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
                        .height(274.dp)
                        .zIndex((visibleDepths - depth).toFloat())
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
                            dragFraction = if (depth == 0) dragFraction else 0f,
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
    dragFraction: Float,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    GlassCard(
        modifier = Modifier.fillMaxSize(),
        shape = RoundedCornerShape(28.dp),
        alphaTop = 0.90f,
        alphaBottom = 0.96f,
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
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.3).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (isConnected) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(CalmColors.SafeGreen.copy(alpha = 0.14f))
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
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
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold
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
                Device3DTurntable(
                    type = stat.device.iconType,
                    darkSurface = CalmColors.isDark,
                    animateRotation = interactive,
                    extraYawDeg = if (interactive) dragFraction * 48f else 0f,
                    modifier = Modifier
                        .width(168.dp)
                        .height(132.dp)
                )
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
        alphaTop = 0.80f,
        alphaBottom = 0.88f,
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
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(CalmColors.AccentSoft),
                contentAlignment = Alignment.Center
            ) {
                PlusIcon(tint = CalmColors.AccentBlue, size = 28.dp)
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "扫描并配对新耳机",
                color = CalmColors.TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(5.dp))
            Text(
                text = "支持任意标准蓝牙耳机",
                color = CalmColors.TextSecondary,
                fontSize = 12.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}
