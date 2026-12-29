package com.example.calmbuds.ui.components

import android.graphics.Paint
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.calmbuds.ui.theme.CalmColors
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Physics-driven bottom sheet with:
 * - Logarithmic/hyperbolic rubber-band damping when over-dragging past the top anchor.
 * - Velocity-projected multi-anchor snapping (EXPANDED / HALF / DISMISSED) with spring rebound.
 * - Seamless NestedScrollConnection cooperation with inner scrollable content.
 * - Flowing Liquid Glass top rim & translucent dark surface.
 */
@Composable
fun RubberBandBottomSheet(
    onDismiss: () -> Unit,
    initialFraction: Float = 0.62f,
    content: @Composable ColumnScope.() -> Unit
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        ProvideLiquidLight {
            val light = LocalLiquidLight.current
            val palette = CalmColors.palette
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val containerHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                val statusBarTopPx = WindowInsets.statusBars.getTop(density).toFloat()
                val navBarBottomPx = WindowInsets.navigationBars.getBottom(density).toFloat()
                    .coerceAtLeast(with(density) { 16.dp.toPx() })
                val expandedY = maxOf(statusBarTopPx + with(density) { 10.dp.toPx() }, containerHeightPx * 0.055f)
                val halfY = (containerHeightPx * (1f - initialFraction.coerceIn(0.35f, 0.92f)))
                    .coerceAtLeast(expandedY)
                val dismissedY = containerHeightPx
                val maxStretchPx = with(density) { 96.dp.toPx() }

                val offsetY = remember { Animatable(dismissedY) }
                // Track raw undamped drag position so upward rubber-band stays continuous
                var rawDragY by remember { mutableFloatStateOf(halfY) }
                var isDismissing by remember { mutableStateOf(false) }

                fun applyRubberBand(rawY: Float): Float {
                    if (rawY >= expandedY) return rawY.coerceAtMost(dismissedY)
                    val over = expandedY - rawY
                    val damped = (over * maxStretchPx) / (over + maxStretchPx * 1.65f)
                    return expandedY - damped
                }

                fun performFastDismiss(velocityY: Float = 0f) {
                    if (isDismissing) return
                    isDismissing = true
                    scope.launch {
                        val remainingPx = (dismissedY - offsetY.value).coerceAtLeast(0f)
                        val frac = (remainingPx / containerHeightPx).coerceIn(0.15f, 1f)
                        // Faster flicks close even quicker; finite tween guarantees zero asymptotic 2s tail!
                        val speedBoost = (velocityY / 6000f).coerceIn(0f, 0.45f)
                        val durationMs = ((210f * frac) * (1f - speedBoost)).roundToInt().coerceIn(90, 210)
                        offsetY.animateTo(
                            targetValue = dismissedY,
                            animationSpec = tween(durationMillis = durationMs, easing = FastOutSlowInEasing)
                        )
                        onDismiss()
                    }
                }

                fun settleWithVelocity(velocityY: Float) {
                    if (isDismissing) return
                    val current = offsetY.value
                    val targetY = computeSnapAnchor(
                        currentY = current,
                        velocityY = velocityY,
                        expandedY = expandedY,
                        halfY = halfY,
                        dismissedY = dismissedY
                    )
                    if (targetY >= dismissedY - 1f) {
                        performFastDismiss(velocityY.coerceAtLeast(0f))
                    } else {
                        scope.launch {
                            offsetY.animateTo(
                                targetValue = targetY,
                                animationSpec = spring(
                                    dampingRatio = 0.68f,
                                    stiffness = 400f,
                                    visibilityThreshold = 2f
                                ),
                                initialVelocity = velocityY
                            )
                            rawDragY = targetY
                        }
                    }
                }

                fun animateDismiss() {
                    performFastDismiss(0f)
                }

                LaunchedEffect(Unit) {
                    offsetY.animateTo(
                        targetValue = halfY,
                        animationSpec = spring(
                            dampingRatio = 0.72f,
                            stiffness = 400f,
                            visibilityThreshold = 2f
                        )
                    )
                    rawDragY = halfY
                }

                val nestedScrollConnection = remember(expandedY, halfY, dismissedY) {
                    object : NestedScrollConnection {
                        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                            val dy = available.y
                            // Dragging upward while sheet is not yet fully expanded: expand sheet smoothly
                            // and consume ONLY the exact delta needed to reach expandedY so inner scroll flows seamlessly!
                            if (dy < 0f && offsetY.value > expandedY + 0.5f) {
                                val distToExpand = offsetY.value - expandedY
                                val consumedY = maxOf(dy, -distToExpand)
                                val next = (offsetY.value + consumedY).coerceAtLeast(expandedY)
                                rawDragY = next
                                scope.launch { offsetY.snapTo(next) }
                                return Offset(0f, consumedY)
                            }
                            return Offset.Zero
                        }

                        override fun onPostScroll(
                            consumed: Offset,
                            available: Offset,
                            source: NestedScrollSource
                        ): Offset {
                            val dy = available.y
                            // Inner list reached top and user keeps pulling down -> drag sheet down
                            if (dy > 0f && source == NestedScrollSource.UserInput) {
                                rawDragY = offsetY.value + dy
                                val next = applyRubberBand(rawDragY)
                                scope.launch { offsetY.snapTo(next) }
                                return Offset(0f, dy)
                            }
                            // Inner list reached bottom and user pulls up -> rubber-band over-stretch
                            if (dy < 0f && source == NestedScrollSource.UserInput && offsetY.value <= expandedY + 1f) {
                                rawDragY = minOf(rawDragY, offsetY.value) + dy
                                val next = applyRubberBand(rawDragY)
                                scope.launch { offsetY.snapTo(next) }
                                return Offset(0f, dy)
                            }
                            return Offset.Zero
                        }

                        override suspend fun onPreFling(available: Velocity): Velocity {
                            if (offsetY.value > expandedY + 2f || offsetY.value < expandedY - 1f) {
                                settleWithVelocity(available.y)
                                return available
                            }
                            return Velocity.Zero
                        }

                        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                            if (offsetY.value > expandedY + 2f || offsetY.value < expandedY - 1f) {
                                settleWithVelocity(available.y)
                                return available
                            }
                            return Velocity.Zero
                        }
                    }
                }

                // Dimmed scrim proportional to visible sheet height
                val openProgress = (1f - ((offsetY.value - expandedY) / (dismissedY - expandedY).coerceAtLeast(1f)))
                    .coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = (if (palette.isDark) 0.56f else 0.34f) * openProgress))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = ::animateDismiss
                        )
                )

                val topShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
                val rimPaint = remember {
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                    }
                }

                // Sheet container
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(with(density) { (containerHeightPx - expandedY + maxStretchPx).toDp() })
                        .offset { IntOffset(0, offsetY.value.roundToInt()) }
                        .nestedScroll(nestedScrollConnection)
                        .clip(topShape)
                        .background(
                            Brush.verticalGradient(
                                0.0f to palette.sheetTop,
                                0.35f to palette.sheetMid,
                                1.0f to palette.sheetBottom
                            )
                        )
                        .drawWithContent {
                            drawContent()
                            val sw = 1.1.dp.toPx()
                            val r = 28.dp.toPx()
                            rimPaint.strokeWidth = sw
                            drawIntoCanvas { canvas ->
                                rimPaint.color = if (palette.isDark) {
                                    android.graphics.Color.argb(
                                        ((0.22f + 0.10f * light.breath) * 255).toInt().coerceIn(0, 255),
                                        220, 235, 255
                                    )
                                } else {
                                    android.graphics.Color.argb(210, 224, 228, 235)
                                }
                                canvas.nativeCanvas.drawRoundRect(
                                    sw / 2f,
                                    sw / 2f,
                                    size.width - sw / 2f,
                                    size.height + r,
                                    r,
                                    r,
                                    rimPaint
                                )
                            }
                        }
                ) {
                    // Dedicated rubber-band drag handle area
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .pointerInput(expandedY, halfY, dismissedY) {
                                val velocityTracker = VelocityTracker()
                                detectVerticalDragGestures(
                                    onDragStart = {
                                        velocityTracker.resetTracking()
                                        rawDragY = offsetY.value
                                    },
                                    onVerticalDrag = { change, dragAmount ->
                                        change.consume()
                                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                                        rawDragY += dragAmount
                                        val next = applyRubberBand(rawDragY)
                                        scope.launch { offsetY.snapTo(next) }
                                    },
                                    onDragEnd = {
                                        val vy = velocityTracker.calculateVelocity().y
                                        settleWithVelocity(vy)
                                    },
                                    onDragCancel = {
                                        settleWithVelocity(0f)
                                    }
                                )
                            }
                            .padding(top = 12.dp, bottom = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .width(42.dp)
                                .height(4.5.dp)
                                .clip(RoundedCornerShape(50))
                                .background(palette.sheetHandle)
                        )
                    }

                    // Keep scrollable content strictly above the visible screen bottom AND system nav bar
                    // at ANY sheet height so bottom buttons (like 清空统计记录) are always 100% visible & tappable!
                    val hiddenBottomPx = (offsetY.value - expandedY + maxStretchPx + navBarBottomPx).coerceAtLeast(navBarBottomPx)
                    val hiddenBottomDp = with(density) { hiddenBottomPx.toDp() }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(bottom = hiddenBottomDp),
                        content = content
                    )
                }
            }
        }
    }
}

/**
 * Velocity-aware anchor selection:
 * - Fast flicks step cleanly across anchors (or dismiss immediately on strong downward flick).
 * - Moderate / slow releases project currentY + velocityY * 0.18s to the nearest anchor.
 */
private fun computeSnapAnchor(
    currentY: Float,
    velocityY: Float,
    expandedY: Float,
    halfY: Float,
    dismissedY: Float
): Float {
    // Over-stretched above top anchor -> always rubber-band back to EXPANDED
    if (currentY < expandedY) return expandedY

    // Strong downward flick -> dismiss directly
    if (velocityY > 2200f) return dismissedY

    // Moderate downward flick -> step down one anchor
    if (velocityY > 900f) {
        return if (currentY < (expandedY + halfY) / 2f) halfY else dismissedY
    }

    // Upward flick -> snap to EXPANDED
    if (velocityY < -900f) return expandedY

    // Kinematic lookahead (180 ms) to nearest anchor
    val projectedY = currentY + velocityY * 0.18f
    val anchors = floatArrayOf(expandedY, halfY, dismissedY)
    var best = anchors[0]
    var bestDist = abs(projectedY - best)
    for (i in 1 until anchors.size) {
        val d = abs(projectedY - anchors[i])
        if (d < bestDist) {
            bestDist = d
            best = anchors[i]
        }
    }
    return best
}
