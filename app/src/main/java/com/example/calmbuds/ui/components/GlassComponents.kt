package com.example.calmbuds.ui.components

import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.SweepGradient
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.calmbuds.model.MainTab
import com.example.calmbuds.model.StatsPeriod
import com.example.calmbuds.model.formatDurationParts
import com.example.calmbuds.ui.theme.CalmColors
import com.example.calmbuds.ui.theme.CalmPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

enum class GlassButtonTone {
    ACCENT,
    NEUTRAL,
    DANGER
}

/**
 * Unified crisp tactile vibration for all buttons, switches, chips, and segmented controls.
 */
fun performButtonHaptic(view: View, context: Context, strong: Boolean = false) {
    val hapticConst = if (strong) {
        HapticFeedbackConstants.VIRTUAL_KEY
    } else {
        HapticFeedbackConstants.CLOCK_TICK
    }
    view.performHapticFeedback(hapticConst)
    runCatching {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (vibrator?.hasVibrator() == true) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val effect = if (strong) {
                    VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
                } else {
                    VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
                }
                vibrator.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(if (strong) 18L else 10L)
            }
        }
    }
}

private class FlowingRimCache {
    private var lastW = -1f
    private var lastH = -1f
    private var lastTint = 0
    private var lastAlphaScale = -1f
    private var shader: SweepGradient? = null
    private val matrix = Matrix()
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }

    fun getPaint(
        w: Float,
        h: Float,
        angleDeg: Float,
        strokeWidthPx: Float,
        tint: Color,
        alphaScale: Float,
        pressed: Boolean
    ): Paint {
        val cx = w / 2f
        val cy = h / 2f
        val tintArgb = tint.toArgb()
        val effectiveScale = if (pressed) alphaScale * 1.15f else alphaScale

        if (shader == null || lastW != w || lastH != h || lastTint != tintArgb || lastAlphaScale != effectiveScale) {
            lastW = w
            lastH = h
            lastTint = tintArgb
            lastAlphaScale = effectiveScale

            fun c(a: Float) = tint.copy(alpha = (a * effectiveScale).coerceIn(0f, 1f)).toArgb()
            val colors = intArrayOf(
                c(0.56f),
                c(0.26f),
                c(0.05f),
                c(0.18f),
                c(0.40f),
                c(0.18f),
                c(0.05f),
                c(0.26f),
                c(0.56f)
            )
            val positions = floatArrayOf(0f, 0.125f, 0.25f, 0.375f, 0.50f, 0.625f, 0.75f, 0.875f, 1f)
            shader = SweepGradient(cx, cy, colors, positions)
        }

        matrix.setRotate(angleDeg, cx, cy)
        shader?.setLocalMatrix(matrix)
        paint.shader = shader
        paint.strokeWidth = strokeWidthPx
        return paint
    }
}

private fun DrawScope.drawSoftGlassShadow(
    shadowPaint: Paint,
    glowPaint: Paint? = null,
    cornerRadiusPx: Float,
    dxPx: Float,
    dyPx: Float,
    blurPx: Float,
    shadowColor: Color,
    glowColor: Color = Color.Transparent,
    glowBlurPx: Float = 0f
) {
    if (size.width <= 0f || size.height <= 0f) return
    drawIntoCanvas { canvas ->
        val nc = canvas.nativeCanvas
        if (glowPaint != null && glowColor.alpha > 0.01f && glowBlurPx >= 1f) {
            glowPaint.color = glowColor.toArgb()
            glowPaint.maskFilter = BlurMaskFilter(glowBlurPx.coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
            nc.drawRoundRect(
                -1f,
                -1f,
                size.width + 1f,
                size.height + 1f,
                cornerRadiusPx,
                cornerRadiusPx,
                glowPaint
            )
        }
        shadowPaint.color = shadowColor.toArgb()
        shadowPaint.maskFilter = BlurMaskFilter(blurPx.coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
        nc.drawRoundRect(
            dxPx,
            dyPx,
            size.width + dxPx,
            size.height + dyPx,
            cornerRadiusPx,
            cornerRadiusPx,
            shadowPaint
        )
    }
}

/**
 * Dark-mode Liquid Glass caustic depth sheen (used ONLY in Dark Mode; no glaring white spot).
 */
private fun DrawScope.drawDarkLiquidSheen(
    light: LiquidLightState,
    tint: Color = Color(0xFFDCEBFF),
    secondaryTint: Color = Color(0xFF4B91FF),
    intensity: Float = 1f,
    pressed: Boolean = false
) {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return

    val rad = Math.toRadians(light.angleDeg.toDouble())
    val maxDim = maxOf(w, h)
    val breathMul = 0.88f + 0.20f * light.breath

    val cx1 = (0.35f + 0.26f * cos(rad).toFloat() + light.tiltX * 0.16f).coerceIn(-0.1f, 1.1f) * w
    val cy1 = (0.28f + 0.20f * sin(rad).toFloat() + light.tiltY * 0.14f).coerceIn(-0.1f, 1.1f) * h
    drawRect(
        brush = Brush.radialGradient(
            colors = listOf(
                tint.copy(alpha = (0.10f * intensity * breathMul).coerceIn(0f, 0.18f)),
                Color.Transparent
            ),
            center = Offset(cx1, cy1),
            radius = (maxDim * 0.88f).coerceAtLeast(1f)
        )
    )

    val cx2 = (0.65f - 0.22f * cos(rad).toFloat() - light.tiltX * 0.12f).coerceIn(-0.1f, 1.1f) * w
    val cy2 = (0.72f - 0.18f * sin(rad).toFloat() - light.tiltY * 0.10f).coerceIn(-0.1f, 1.1f) * h
    drawRect(
        brush = Brush.radialGradient(
            colors = listOf(
                secondaryTint.copy(alpha = (0.07f * intensity).coerceIn(0f, 0.14f)),
                Color.Transparent
            ),
            center = Offset(cx2, cy2),
            radius = (maxDim * 0.78f).coerceAtLeast(1f)
        )
    )

    drawRect(
        brush = Brush.verticalGradient(
            0.00f to Color.White.copy(alpha = 0.06f * intensity),
            0.35f to Color.Transparent,
            0.72f to Color.Transparent,
            1.00f to Color.Black.copy(alpha = if (pressed) 0.24f else 0.16f)
        )
    )
}

private fun DrawScope.drawDeepInnerShadow(depth: Float, isDark: Boolean) {
    if (depth <= 0.01f || size.width <= 0f || size.height <= 0f) return
    val d = depth.coerceIn(0f, 1f)
    val strength = if (isDark) 1f else 0.45f
    drawRect(
        brush = Brush.verticalGradient(
            0.00f to Color.Black.copy(alpha = 0.34f * d * strength),
            0.28f to Color.Black.copy(alpha = 0.10f * d * strength),
            0.60f to Color.Transparent,
            1.00f to Color.White.copy(alpha = 0.06f * d * strength)
        )
    )
}

private fun DrawScope.drawFlowingFresnelRim(
    cache: FlowingRimCache,
    light: LiquidLightState,
    cornerRadiusPx: Float,
    strokeWidthPx: Float = 1.15.dp.toPx(),
    tint: Color = Color(0xFFDCEBFF),
    alphaScale: Float = 1f,
    pressed: Boolean = false
) {
    if (size.width <= 0f || size.height <= 0f) return
    val inset = strokeWidthPx / 2f
    val r = (cornerRadiusPx - inset).coerceAtLeast(0f)
    val paint = cache.getPaint(
        w = size.width,
        h = size.height,
        angleDeg = light.angleDeg,
        strokeWidthPx = strokeWidthPx,
        tint = tint,
        alphaScale = alphaScale,
        pressed = pressed
    )
    drawIntoCanvas { canvas ->
        canvas.nativeCanvas.drawRoundRect(
            inset,
            inset,
            size.width - inset,
            size.height - inset,
            r,
            r,
            paint
        )
    }
}

/**
 * Authentic Apple iOS 26 page backdrop:
 * - Light Mode: Official iOS systemGroupedBackground (#F2F2F7), ultra-clean and quiet.
 * - Dark Mode:  Deep OLED obsidian canvas (#0C1018 -> #05070B) with a whisper-subtle ambient
 *               top sapphire bloom — ZERO noisy blueprint engineering grid lines!
 */
@Composable
fun BlueprintBackground(
    @Suppress("UNUSED_PARAMETER") showGrid: Boolean = true,
    showTopGlow: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    val light = LocalLiquidLight.current
    val palette = CalmColors.palette

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                if (palette.isDark) {
                    Brush.verticalGradient(
                        0.0f to palette.bgTop,
                        0.32f to palette.bgMid,
                        1.0f to palette.bgBottom
                    )
                } else {
                    Brush.verticalGradient(listOf(palette.bgTop, palette.bgBottom))
                }
            )
    ) {
        if (palette.isDark && showTopGlow) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val driftX = (light.tiltX * 22.dp.toPx()) + (sin(Math.toRadians(light.angleDeg.toDouble())).toFloat() * 10.dp.toPx())
                val driftY = (light.tiltY * 16.dp.toPx()) + (cos(Math.toRadians(light.angleDeg.toDouble())).toFloat() * 8.dp.toPx())
                val radiusScale = 0.78f + 0.06f * light.breath
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            palette.topGlow.copy(alpha = 0.13f + 0.03f * light.breath),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.5f + driftX, size.height * 0.09f + driftY),
                        radius = size.width * radiusScale
                    ),
                    radius = size.width * radiusScale,
                    center = Offset(size.width * 0.5f + driftX, size.height * 0.09f + driftY)
                )
            }
        }
        content()
    }
}

/**
 * Apple iOS 26 HIG Grouped Surface Card (concentric 24.dp continuous radius):
 * - Light Mode: Crisp pure white grouped card (#FFFFFF) with hairline 0.65.dp border & soft elevation.
 * - Dark Mode:  Elevated translucent OLED obsidian card (#1B1F2A -> #12151D) with subtle
 *               3D touch tilt, directional specular reflection & quiet Fresnel rim.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    alphaTop: Float = 0.88f,
    alphaBottom: Float = 0.94f,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = CalmColors.palette
    val view = LocalView.current
    val context = LocalContext.current
    val isInteractive = onClick != null || onLongClick != null
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val clickableModifier = if (isInteractive) {
        Modifier.combinedClickable(
            interactionSource = interactionSource,
            indication = null,
            onClick = {
                performButtonHaptic(view, context, strong = false)
                onClick?.invoke()
            },
            onLongClick = onLongClick?.let { lc ->
                {
                    performButtonHaptic(view, context, strong = true)
                    lc()
                }
            }
        )
    } else {
        Modifier
    }

    // Light Mode: Pure clean flat card (no liquid glass, matching reference Image 1)
    if (!palette.isDark) {
        val pressScale by animateFloatAsState(
            targetValue = if (isInteractive && pressed) 0.985f else 1f,
            animationSpec = spring(dampingRatio = 0.75f, stiffness = 540f),
            label = "light_card_scale"
        )
        val shadowPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }

        Box(
            modifier = modifier
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .drawBehind {
                    drawSoftGlassShadow(
                        shadowPaint = shadowPaint,
                        cornerRadiusPx = 24.dp.toPx(),
                        dxPx = 0f,
                        dyPx = 3.dp.toPx(),
                        blurPx = 10.dp.toPx(),
                        shadowColor = palette.shadowColor.copy(alpha = 0.045f)
                    )
                }
                .clip(shape)
                .background(palette.cardSurface)
                .border(0.65.dp, palette.cardBorderTop, shape)
                .then(clickableModifier),
            content = content
        )
        return
    }

    // Dark Mode: Preserve signature Liquid Glass with subtle 3D tilt, touch reflection & flowing Fresnel rim
    val light = LocalLiquidLight.current
    var cardSize by remember { mutableStateOf(IntSize.Zero) }
    var isTouching by remember { mutableStateOf(false) }
    var touchPos by remember { mutableStateOf(Offset.Zero) }

    val nx = if (isTouching && cardSize.width > 0) {
        ((touchPos.x / cardSize.width) * 2f - 1f).coerceIn(-1f, 1f)
    } else {
        0f
    }
    val ny = if (isTouching && cardSize.height > 0) {
        ((touchPos.y / cardSize.height) * 2f - 1f).coerceIn(-1f, 1f)
    } else {
        0f
    }

    val maxTiltDeg = if (cardSize.height > 650) 1.6f else 2.3f
    val tiltSpec = if (isTouching) {
        spring<Float>(dampingRatio = 0.78f, stiffness = 520f)
    } else {
        spring(dampingRatio = 0.56f, stiffness = 340f)
    }
    val rotX by animateFloatAsState(
        targetValue = if (isTouching) -ny * maxTiltDeg else 0f,
        animationSpec = tiltSpec,
        label = "card_rot_x"
    )
    val rotY by animateFloatAsState(
        targetValue = if (isTouching) nx * maxTiltDeg else 0f,
        animationSpec = tiltSpec,
        label = "card_rot_y"
    )
    val scale by animateFloatAsState(
        targetValue = when {
            isInteractive && pressed -> 0.982f
            isTouching -> 0.995f
            else -> 1f
        },
        animationSpec = if (isTouching || pressed) {
            spring(dampingRatio = 0.80f, stiffness = 620f)
        } else {
            spring(dampingRatio = 0.50f, stiffness = 380f)
        },
        label = "card_scale"
    )
    val touchGlowAlpha by animateFloatAsState(
        targetValue = if (isTouching) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.80f, stiffness = 360f),
        label = "card_touch_glow"
    )

    val shadowPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val rimCache = remember { FlowingRimCache() }

    val cardLight = if (touchGlowAlpha > 0.05f && (nx != 0f || ny != 0f)) {
        val touchDeg = ((Math.toDegrees(atan2(ny.toDouble(), nx.toDouble())).toFloat() % 360f) + 360f) % 360f
        light.copy(angleDeg = touchDeg)
    } else {
        light
    }

    Box(
        modifier = modifier
            .onSizeChanged { cardSize = it }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val active = event.changes.firstOrNull { it.pressed }
                        if (active != null) {
                            touchPos = active.position
                            isTouching = true
                        } else {
                            isTouching = false
                        }
                    }
                }
            }
            .graphicsLayer {
                rotationX = rotX
                rotationY = rotY
                cameraDistance = 18f * density
                scaleX = scale
                scaleY = scale
            }
            .drawBehind {
                drawSoftGlassShadow(
                    shadowPaint = shadowPaint,
                    cornerRadiusPx = 20.dp.toPx(),
                    dxPx = (2.dp.toPx() - rotY * 0.45f),
                    dyPx = ((if (isTouching) 4.dp else 7.dp).toPx() + rotX * 0.45f),
                    blurPx = (if (isTouching) 10.dp else 14.dp).toPx(),
                    shadowColor = Color.Black.copy(alpha = 0.46f)
                )
            }
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    0.0f to palette.cardTop.copy(alpha = alphaTop),
                    0.55f to palette.cardMid.copy(alpha = (alphaTop + alphaBottom) / 2f),
                    1.0f to palette.cardBottom.copy(alpha = alphaBottom)
                )
            )
            .drawWithContent {
                drawDarkLiquidSheen(
                    light = cardLight,
                    tint = palette.rimHighlight,
                    secondaryTint = palette.accentGlow,
                    intensity = 0.72f,
                    pressed = pressed && isInteractive
                )
                if (touchGlowAlpha > 0.01f && size.width > 0f && size.height > 0f) {
                    val maxDim = maxOf(size.width, size.height)
                    drawRect(
                        brush = Brush.radialGradient(
                            0.00f to palette.rimHighlight.copy(alpha = 0.20f * touchGlowAlpha),
                            0.42f to palette.accentGlow.copy(alpha = 0.09f * touchGlowAlpha),
                            1.00f to Color.Transparent,
                            center = touchPos,
                            radius = (maxDim * 0.58f).coerceAtLeast(1f)
                        )
                    )
                }
                drawContent()
                drawFlowingFresnelRim(
                    cache = rimCache,
                    light = cardLight,
                    cornerRadiusPx = 24.dp.toPx(),
                    strokeWidthPx = (0.95f + 0.25f * touchGlowAlpha).dp.toPx(),
                    tint = palette.rimHighlight,
                    alphaScale = 0.48f + 0.26f * touchGlowAlpha,
                    pressed = pressed && isInteractive
                )
            }
            .then(clickableModifier),
        content = content
    )
}

/**
 * Tactile circular button (clean white circle in Light Mode; dark liquid glass circle in Dark Mode).
 */
@Composable
fun GlassCircleButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    tone: GlassButtonTone = GlassButtonTone.NEUTRAL,
    content: @Composable BoxScope.() -> Unit
) {
    val light = LocalLiquidLight.current
    val palette = CalmColors.palette
    val view = LocalView.current
    val context = LocalContext.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = if (pressed) {
            spring(dampingRatio = 0.82f, stiffness = 750f)
        } else {
            spring(dampingRatio = 0.38f, stiffness = 380f)
        },
        label = "circle_scale"
    )
    val pressDepth by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 620f),
        label = "circle_depth"
    )
    val pressOffsetY by animateDpAsState(
        targetValue = if (pressed) 1.5.dp else 0.dp,
        animationSpec = if (pressed) {
            spring(dampingRatio = 0.80f, stiffness = 700f)
        } else {
            spring(dampingRatio = 0.42f, stiffness = 400f)
        },
        label = "circle_offset"
    )
    val shadowPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val rimCache = remember { FlowingRimCache() }

    val (topCol, botCol) = when (tone) {
        GlassButtonTone.ACCENT -> palette.accentBtnTop to palette.accentBtnBot
        GlassButtonTone.DANGER -> palette.dangerBtnTop to palette.dangerBtnBot
        GlassButtonTone.NEUTRAL -> palette.circleBtnTop to palette.circleBtnBot
    }

    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationY = pressOffsetY.toPx()
            }
            .drawBehind {
                val r = this.size.minDimension / 2f
                drawSoftGlassShadow(
                    shadowPaint = shadowPaint,
                    cornerRadiusPx = r,
                    dxPx = if (palette.isDark) (2f - 1.2f * pressDepth).dp.toPx() else 0f,
                    dyPx = (if (palette.isDark) 5f - 3.5f * pressDepth else 5f - 2.5f * pressDepth).dp.toPx(),
                    blurPx = (if (palette.isDark) 9f - 5f * pressDepth else 14f - 5f * pressDepth).dp.toPx(),
                    shadowColor = palette.shadowColor.copy(alpha = if (palette.isDark) 0.48f - 0.10f * pressDepth else 0.09f)
                )
            }
            .clip(CircleShape)
            .background(Brush.verticalGradient(listOf(topCol, botCol)))
            .then(
                if (!palette.isDark) {
                    Modifier.border(
                        width = 1.0.dp,
                        brush = Brush.linearGradient(
                            0.0f to Color.White.copy(alpha = 0.92f),
                            0.5f to Color(0xFFC5CEDA).copy(alpha = 0.55f),
                            1.0f to Color(0xFFA6B2C4).copy(alpha = 0.65f)
                        ),
                        shape = CircleShape
                    )
                } else {
                    Modifier.drawWithContent {
                        drawDarkLiquidSheen(light = light, intensity = 0.75f, pressed = pressed)
                        drawDeepInnerShadow(depth = pressDepth, isDark = true)
                        drawContent()
                        drawFlowingFresnelRim(
                            cache = rimCache,
                            light = light,
                            cornerRadiusPx = this.size.minDimension / 2f,
                            strokeWidthPx = 1.15.dp.toPx(),
                            tint = palette.rimHighlight,
                            alphaScale = 0.72f,
                            pressed = pressed
                        )
                    }
                }
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null
            ) {
                performButtonHaptic(view, context, strong = true)
                onClick()
            },
        contentAlignment = Alignment.Center,
        content = content
    )
}

/**
 * Tactile pill button:
 * - Light Mode: crisp clean solid pill (royal blue primary, clean slate secondary), zero white spotlight.
 * - Dark Mode:  liquid glass sheen + flowing rim + deep inner shadow on press.
 * - Both Modes: scale(0.96) physical press compression + overshoot rebound + click vibration.
 */
@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tone: GlassButtonTone = GlassButtonTone.NEUTRAL,
    enabled: Boolean = true,
    compact: Boolean = false
) {
    val light = LocalLiquidLight.current
    val palette = CalmColors.palette
    val view = LocalView.current
    val context = LocalContext.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val effectivePressed = enabled && pressed

    val scale by animateFloatAsState(
        targetValue = if (effectivePressed) 0.96f else 1f,
        animationSpec = if (effectivePressed) {
            spring(dampingRatio = 0.82f, stiffness = 750f)
        } else {
            spring(dampingRatio = 0.38f, stiffness = 380f)
        },
        label = "btn_scale"
    )
    val pressDepth by animateFloatAsState(
        targetValue = if (effectivePressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 620f),
        label = "btn_depth"
    )
    val pressOffsetY by animateDpAsState(
        targetValue = if (effectivePressed) 1.5.dp else 0.dp,
        animationSpec = if (effectivePressed) {
            spring(dampingRatio = 0.80f, stiffness = 700f)
        } else {
            spring(dampingRatio = 0.42f, stiffness = 400f)
        },
        label = "btn_offset"
    )
    val shadowPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val rimCache = remember { FlowingRimCache() }

    val (topTint, midTint, botTint, textColor) = toneColors(palette, tone)
    val height = if (compact) 38.dp else 46.dp
    val hPadding = if (compact) 14.dp else 20.dp
    val fontSize = if (compact) 12.5.sp else 14.sp

    Box(
        modifier = modifier
            .height(height)
            .alpha(if (enabled) 1f else 0.48f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationY = pressOffsetY.toPx()
            }
            .drawBehind {
                if (enabled) {
                    val r = this.size.height / 2f
                    if (palette.isDark) {
                        drawSoftGlassShadow(
                            shadowPaint = shadowPaint,
                            cornerRadiusPx = r,
                            dxPx = (1.5f - 1f * pressDepth).dp.toPx(),
                            dyPx = (4.5f - 3.2f * pressDepth).dp.toPx(),
                            blurPx = (8f - 4.5f * pressDepth).dp.toPx(),
                            shadowColor = Color.Black.copy(alpha = 0.48f - 0.12f * pressDepth)
                        )
                    } else {
                        // Crisp frosted glass ambient shadow (Light Mode)
                        drawSoftGlassShadow(
                            shadowPaint = shadowPaint,
                            cornerRadiusPx = r,
                            dxPx = 0f,
                            dyPx = (4.dp.toPx() - 2.dp.toPx() * pressDepth),
                            blurPx = (11.dp.toPx() - 4.dp.toPx() * pressDepth),
                            shadowColor = palette.shadowColor.copy(alpha = 0.11f - 0.03f * pressDepth)
                        )
                    }
                }
            }
            .clip(RoundedCornerShape(50))
            .background(
                Brush.verticalGradient(
                    0.00f to topTint,
                    0.50f to midTint,
                    1.00f to botTint
                )
            )
            .then(
                if (!palette.isDark) {
                    Modifier
                        .border(
                            width = 1.0.dp,
                            brush = if (tone == GlassButtonTone.DANGER) {
                                Brush.linearGradient(
                                    listOf(Color.White.copy(alpha = 0.85f), Color(0xFFEF4444).copy(alpha = 0.42f))
                                )
                            } else {
                                Brush.linearGradient(
                                    0.0f to Color.White.copy(alpha = 0.90f),
                                    0.45f to Color(0xFFC5CEDA).copy(alpha = 0.55f),
                                    1.0f to Color(0xFFA2AFC2).copy(alpha = 0.68f)
                                )
                            },
                            shape = RoundedCornerShape(50)
                        )
                        .drawWithContent {
                            drawRect(
                                brush = Brush.verticalGradient(
                                    0.0f to Color.White.copy(alpha = 0.52f),
                                    0.42f to Color.Transparent,
                                    1.0f to Color(0xFF7D8BA0).copy(alpha = if (effectivePressed) 0.16f else 0.08f)
                                )
                            )
                            drawDeepInnerShadow(depth = pressDepth, isDark = false)
                            drawContent()
                        }
                } else {
                    Modifier.drawWithContent {
                        drawDarkLiquidSheen(
                            light = light,
                            tint = palette.rimHighlight,
                            secondaryTint = palette.accentGlow,
                            intensity = if (enabled) 0.78f else 0.30f,
                            pressed = effectivePressed
                        )
                        drawDeepInnerShadow(depth = pressDepth, isDark = true)
                        drawContent()
                        drawFlowingFresnelRim(
                            cache = rimCache,
                            light = light,
                            cornerRadiusPx = this.size.height / 2f,
                            strokeWidthPx = 1.15.dp.toPx(),
                            tint = palette.rimHighlight,
                            alphaScale = if (enabled) 0.68f else 0.30f,
                            pressed = effectivePressed
                        )
                    }
                }
            )
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null
            ) {
                performButtonHaptic(view, context, strong = true)
                onClick()
            }
            .padding(horizontal = hPadding),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = fontSize,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Clean native pill switch directly matching the user's reference screenshots (Images 1 & 2):
 * - Smooth royal-blue track when ON, clean neutral gray track when OFF.
 * - Clean solid white circular thumb with gentle shadow — zero white spotlight blob.
 * - Tactile click vibration on every toggle.
 */
@Composable
fun GlassToggleSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val palette = CalmColors.palette
    val view = LocalView.current
    val context = LocalContext.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val fraction by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 500f),
        label = "switch_pos"
    )
    val trackTop by animateColorAsState(
        targetValue = if (checked) palette.switchTrackOnTop else palette.switchTrackOffTop,
        label = "switch_track_top"
    )
    val trackBot by animateColorAsState(
        targetValue = if (checked) palette.switchTrackOnBot else palette.switchTrackOffBot,
        label = "switch_track_bot"
    )

    val shadowPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    // Authentic Apple iOS 51x31dp toggle switch with signature press-stretch thumb!
    val trackW = 51.dp
    val trackH = 31.dp
    val thumbH = 27.dp
    val thumbW by animateDpAsState(
        targetValue = if (pressed && enabled) 32.dp else 27.dp,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 560f),
        label = "switch_thumb_w"
    )

    Box(
        modifier = modifier
            .size(width = trackW, height = trackH)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(RoundedCornerShape(50))
            .background(Brush.verticalGradient(listOf(trackTop, trackBot)))
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null
            ) {
                performButtonHaptic(view, context, strong = true)
                onCheckedChange(!checked)
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val travel = (trackW - thumbW - 4.dp).coerceAtLeast(0.dp)
        val xOffset = 2.dp + (travel * fraction)

        Box(
            modifier = Modifier
                .offset(x = xOffset)
                .size(width = thumbW, height = thumbH)
                .graphicsLayer {
                    scaleY = if (pressed && enabled) 1.03f else 1f
                }
                .drawBehind {
                    drawSoftGlassShadow(
                        shadowPaint = shadowPaint,
                        cornerRadiusPx = this.size.height / 2f,
                        dxPx = 0f,
                        dyPx = 1.8.dp.toPx(),
                        blurPx = 4.dp.toPx(),
                        shadowColor = Color.Black.copy(alpha = 0.20f)
                    )
                }
                .clip(RoundedCornerShape(50))
                .background(if (checked) palette.switchThumbOn else palette.switchThumbOff)
        )
    }
}

/**
 * Tactile rounded pill chip with high-contrast selection and haptic feedback.
 */
@Composable
fun GlassChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null
) {
    val light = LocalLiquidLight.current
    val palette = CalmColors.palette
    val view = LocalView.current
    val context = LocalContext.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.95f else 1f,
        animationSpec = if (pressed) {
            spring(dampingRatio = 0.82f, stiffness = 750f)
        } else {
            spring(dampingRatio = 0.40f, stiffness = 380f)
        },
        label = "chip_scale"
    )
    val rimCache = remember { FlowingRimCache() }

    val topCol by animateColorAsState(
        targetValue = if (selected) palette.chipSelectedTop else palette.chipUnselectedTop,
        label = "chip_top"
    )
    val botCol by animateColorAsState(
        targetValue = if (selected) palette.chipSelectedBot else palette.chipUnselectedBot,
        label = "chip_bot"
    )
    val txtCol by animateColorAsState(
        targetValue = if (selected) palette.chipSelectedText else palette.chipUnselectedText,
        label = "chip_txt"
    )

    Row(
        modifier = modifier
            .height(34.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(50))
            .background(Brush.verticalGradient(listOf(topCol, botCol)))
            .then(
                if (!palette.isDark) {
                    Modifier.border(
                        width = if (selected) 0.dp else 1.0.dp,
                        color = if (selected) Color.Transparent else Color(0xFFBDC6D6),
                        shape = RoundedCornerShape(50)
                    )
                } else {
                    Modifier.drawWithContent {
                        drawContent()
                        drawFlowingFresnelRim(
                            cache = rimCache,
                            light = light,
                            cornerRadiusPx = this.size.height / 2f,
                            strokeWidthPx = 1.0.dp.toPx(),
                            tint = palette.rimHighlight,
                            alphaScale = if (selected) 0.80f else 0.45f,
                            pressed = pressed
                        )
                    }
                }
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null
            ) {
                performButtonHaptic(view, context, strong = false)
                onClick()
            }
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        leadingIcon?.invoke()
        Text(
            text = label,
            color = txtCol,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

private data class ButtonToneColors(
    val top: Color,
    val mid: Color,
    val bot: Color,
    val text: Color
)

private fun toneColors(palette: CalmPalette, tone: GlassButtonTone): ButtonToneColors = when (tone) {
    GlassButtonTone.ACCENT -> ButtonToneColors(
        top = palette.accentBtnTop,
        mid = palette.accentBtnMid,
        bot = palette.accentBtnBot,
        text = palette.accentBtnText
    )
    GlassButtonTone.NEUTRAL -> ButtonToneColors(
        top = palette.neutralBtnTop,
        mid = palette.neutralBtnMid,
        bot = palette.neutralBtnBot,
        text = palette.neutralBtnText
    )
    GlassButtonTone.DANGER -> ButtonToneColors(
        top = palette.dangerBtnTop,
        mid = palette.dangerBtnMid,
        bot = palette.dangerBtnBot,
        text = palette.dangerBtnText
    )
}

@Composable
fun CardBadgeHeader(
    title: String,
    icon: @Composable () -> Unit,
    trailing: (@Composable RowScope.() -> Unit)? = null
) {
    val palette = CalmColors.palette

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(palette.accentSoft),
            contentAlignment = Alignment.Center
        ) {
            icon()
        }
        Text(
            text = title,
            color = palette.textPrimary,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        trailing?.invoke(this)
    }
}

@Composable
fun IosTopCapsuleButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = CalmColors.palette
    val view = LocalView.current
    val context = LocalContext.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = if (pressed) spring(dampingRatio = 0.82f, stiffness = 750f) else spring(dampingRatio = 0.40f, stiffness = 380f),
        label = "top_capsule_scale"
    )
    val shadowPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }

    Box(
        modifier = modifier
            .height(34.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .drawBehind {
                drawSoftGlassShadow(
                    shadowPaint = shadowPaint,
                    cornerRadiusPx = size.height / 2f,
                    dxPx = 0f,
                    dyPx = (if (palette.isDark) 4.dp else 3.dp).toPx(),
                    blurPx = (if (palette.isDark) 10.dp else 9.dp).toPx(),
                    shadowColor = palette.shadowColor.copy(alpha = if (palette.isDark) 0.40f else 0.08f)
                )
            }
            .clip(RoundedCornerShape(50))
            .background(
                if (palette.isDark) {
                    Brush.verticalGradient(listOf(Color(0xE01F2534), Color(0xE0161B26)))
                } else {
                    Brush.verticalGradient(listOf(Color(0xFFFFFFFF), Color(0xFFF0F3F8)))
                }
            )
            .border(
                width = 0.85.dp,
                color = if (palette.isDark) Color(0xFFDCEBFF).copy(alpha = 0.14f) else Color(0xFFCCD4E0),
                shape = RoundedCornerShape(50)
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null
            ) {
                performButtonHaptic(view, context, strong = false)
                onClick()
            }
            .padding(horizontal = 13.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = palette.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
fun IosInsetGroupedRow(
    title: String,
    subtitle: String? = null,
    badgeColor: Color,
    badgeIcon: @Composable () -> Unit,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit
) {
    val view = LocalView.current
    val context = LocalContext.current
    val rowMod = if (onClick != null) {
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable {
                performButtonHaptic(view, context, strong = false)
                onClick()
            }
            .padding(vertical = 8.dp)
    } else {
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
    }

    Row(
        modifier = rowMod,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        IosSquircleBadge(backgroundColor = badgeColor) {
            badgeIcon()
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = title,
                color = CalmColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = CalmColors.TextSecondary,
                    fontSize = 11.5.sp
                )
            }
        }
        trailing()
    }
}

@Composable
fun IosInsetDivider(indentStart: Dp = 42.dp) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = indentStart)
            .height(0.65.dp)
            .background(CalmColors.Divider)
    )
}

@Composable
fun DurationHeadline(
    seconds: Long,
    numberSize: TextUnit = 32.sp,
    unitSize: TextUnit = 15.sp,
    color: Color = CalmColors.TextPrimary,
    unitColor: Color = CalmColors.TextSecondary,
    modifier: Modifier = Modifier
) {
    val (hours, hUnit, mins) = formatDurationParts(seconds)
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.Bottom
    ) {
        Text(
            text = hours,
            color = color,
            fontSize = numberSize,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.8).sp,
            style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
        )
        Text(
            text = hUnit,
            color = unitColor,
            fontSize = unitSize,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 1.dp, end = 4.dp, bottom = 3.dp)
        )
        Text(
            text = mins,
            color = color,
            fontSize = numberSize,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.8).sp,
            style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
        )
        Text(
            text = "min",
            color = unitColor,
            fontSize = unitSize,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 2.dp, bottom = 3.dp)
        )
    }
}

/**
 * Reusable translucent frosted-glass sliding segmented control modeled after Video 1 & Video 2:
 * - Soft pale translucent ice-blue glass indicator (lighter tint, never heavy opaque block).
 * - Smooth finger-tracking horizontal glide + tap support with live color interpolation across items.
 * - Refractive glass lens magnification & underdamped spring rebound on press/release.
 * - Preserves crisp haptic tick vibration on every switch.
 */
@Composable
fun GlassSlidingSegmentedControl(
    items: List<String>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 42.dp,
    fontSize: TextUnit = 13.sp
) {
    if (items.isEmpty()) return
    val light = LocalLiquidLight.current
    val palette = CalmColors.palette
    val view = LocalView.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val shadowPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val barRimCache = remember { FlowingRimCache() }
    val lensRimCache = remember { FlowingRimCache() }

    val safeSelected = selectedIndex.coerceIn(0, items.lastIndex)
    val latestSelected by rememberUpdatedState(safeSelected)
    val latestOnSelect by rememberUpdatedState(onSelectIndex)

    var trackWidthPx by remember { mutableStateOf(0f) }
    var isPressing by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableStateOf(safeSelected.toFloat()) }
    var lastHapticIndex by remember { mutableStateOf(safeSelected) }

    val targetIndex = if (isDragging) dragFraction else safeSelected.toFloat()
    val animatedIndex by animateFloatAsState(
        targetValue = targetIndex,
        animationSpec = if (isDragging) {
            spring(dampingRatio = 0.86f, stiffness = 1100f)
        } else {
            spring(dampingRatio = 0.48f, stiffness = 420f)
        },
        label = "seg_lens_idx"
    )
    val lensScaleX by animateFloatAsState(
        targetValue = when {
            isDragging -> 1.07f
            isPressing -> 1.04f
            else -> 1f
        },
        animationSpec = if (isPressing || isDragging) {
            spring(dampingRatio = 0.72f, stiffness = 620f)
        } else {
            spring(dampingRatio = 0.40f, stiffness = 380f)
        },
        label = "seg_lens_sx"
    )
    val lensScaleY by animateFloatAsState(
        targetValue = when {
            isDragging -> 1.12f
            isPressing -> 1.06f
            else -> 1f
        },
        animationSpec = if (isPressing || isDragging) {
            spring(dampingRatio = 0.72f, stiffness = 620f)
        } else {
            spring(dampingRatio = 0.40f, stiffness = 380f)
        },
        label = "seg_lens_sy"
    )
    val barScale by animateFloatAsState(
        targetValue = if (isPressing && !isDragging) 0.985f else 1f,
        animationSpec = if (isPressing) {
            spring(dampingRatio = 0.80f, stiffness = 680f)
        } else {
            spring(dampingRatio = 0.42f, stiffness = 380f)
        },
        label = "seg_bar_scale"
    )

    val padDp = 3.5.dp
    val innerHeight = (height - padDp * 2).coerceAtLeast(24.dp)
    val pillRadius = RoundedCornerShape(50)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .graphicsLayer {
                scaleX = barScale
                scaleY = barScale
            }
            .drawBehind {
                drawSoftGlassShadow(
                    shadowPaint = shadowPaint,
                    cornerRadiusPx = size.height / 2f,
                    dxPx = 0f,
                    dyPx = (if (palette.isDark) 5.dp else 3.dp).toPx(),
                    blurPx = (if (palette.isDark) 12.dp else 9.dp).toPx(),
                    shadowColor = palette.shadowColor.copy(alpha = if (palette.isDark) 0.42f else 0.08f)
                )
            }
            .clip(pillRadius)
            .background(
                if (palette.isDark) {
                    Brush.verticalGradient(
                        0.0f to Color(0xC2262B36),
                        0.5f to Color(0xBA1D212B),
                        1.0f to Color(0xB5171A22)
                    )
                } else {
                    // Distinct cool frosted slate track so pure-white floating active pill pops clearly!
                    Brush.verticalGradient(
                        0.0f to Color(0xFFE4E9F2),
                        0.5f to Color(0xFFDCE2ED),
                        1.0f to Color(0xFFD5DCE8)
                    )
                }
            )
            .drawWithContent {
                if (palette.isDark) {
                    drawDarkLiquidSheen(light = light, intensity = 0.55f)
                } else {
                    drawRect(
                        brush = Brush.verticalGradient(
                            0.0f to Color.White.copy(alpha = 0.40f),
                            0.45f to Color.Transparent,
                            1.0f to Color(0xFF8B98AD).copy(alpha = 0.10f)
                        )
                    )
                }
                drawContent()
                if (palette.isDark) {
                    drawFlowingFresnelRim(
                        cache = barRimCache,
                        light = light,
                        cornerRadiusPx = size.height / 2f,
                        strokeWidthPx = 1.0.dp.toPx(),
                        tint = palette.rimHighlight,
                        alphaScale = 0.65f
                    )
                }
            }
            .then(
                if (!palette.isDark) {
                    Modifier.border(
                        width = 1.0.dp,
                        brush = Brush.linearGradient(
                            0.0f to Color.White.copy(alpha = 0.85f),
                            0.5f to Color(0xFFC2CBD9).copy(alpha = 0.65f),
                            1.0f to Color(0xFFA8B4C6).copy(alpha = 0.72f)
                        ),
                        shape = pillRadius
                    )
                } else {
                    Modifier
                }
            )
            .pointerInput(items.size) {
                val dragSlopPx = 8.dp.toPx()
                fun xToIdx(x: Float): Int {
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    return ((x / w) * items.size).toInt().coerceIn(0, items.lastIndex)
                }
                fun xToFrac(x: Float): Float {
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    return ((x / w) * items.size - 0.5f).coerceIn(0f, (items.size - 1).toFloat())
                }
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val downPos = down.position
                    isPressing = true
                    var startedDrag = false
                    var lastPos = downPos
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            lastPos = change.position
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            val dx = abs(lastPos.x - downPos.x)
                            val dy = abs(lastPos.y - downPos.y)
                            if (!startedDrag && dx > dragSlopPx && dx > dy * 0.9f) {
                                startedDrag = true
                                isDragging = true
                                lastHapticIndex = xToIdx(lastPos.x)
                                performButtonHaptic(view, context, strong = false)
                            }
                            if (startedDrag) {
                                change.consume()
                                val frac = xToFrac(lastPos.x)
                                dragFraction = frac
                                val nearest = (frac + 0.5f).toInt().coerceIn(0, items.lastIndex)
                                if (nearest != lastHapticIndex) {
                                    lastHapticIndex = nearest
                                    performButtonHaptic(view, context, strong = false)
                                    latestOnSelect(nearest)
                                }
                            }
                        }
                        val finalIdx = xToIdx(lastPos.x)
                        if (startedDrag) {
                            if (finalIdx != latestSelected) {
                                latestOnSelect(finalIdx)
                            }
                            performButtonHaptic(view, context, strong = false)
                        } else {
                            performButtonHaptic(view, context, strong = false)
                            if (finalIdx != latestSelected) {
                                latestOnSelect(finalIdx)
                            }
                        }
                    } finally {
                        isPressing = false
                        isDragging = false
                    }
                }
            }
            .padding(padDp)
            .onSizeChanged { trackWidthPx = it.width.toFloat() }
    ) {
        val segWidthPx = if (trackWidthPx > 0f) trackWidthPx / items.size else 0f
        val segWidthDp = with(density) { segWidthPx.toDp() }
        val offsetXDp = with(density) { (segWidthPx * animatedIndex).toDp() }

        // Frosted glass sliding indicator pill (Light Mode: elevated milky frosted white; Dark: pale blue glass)
        if (segWidthPx > 1f) {
            val lensShadowPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
            Box(
                modifier = Modifier
                    .offset(x = offsetXDp)
                    .width(segWidthDp)
                    .height(innerHeight)
                    .graphicsLayer {
                        scaleX = lensScaleX
                        scaleY = lensScaleY
                    }
                    .drawBehind {
                        if (!palette.isDark) {
                            drawSoftGlassShadow(
                                shadowPaint = lensShadowPaint,
                                cornerRadiusPx = size.height / 2f,
                                dxPx = 0f,
                                dyPx = 2.dp.toPx(),
                                blurPx = 7.dp.toPx(),
                                shadowColor = Color(0xFF101828).copy(alpha = 0.08f)
                            )
                        }
                    }
                    .clip(pillRadius)
                    .background(
                        Brush.verticalGradient(
                            if (palette.isDark) {
                                listOf(
                                    Color(0xFF58A6FF).copy(alpha = if (isDragging) 0.30f else 0.22f),
                                    Color(0xFF3B93FF).copy(alpha = if (isDragging) 0.20f else 0.14f)
                                )
                            } else {
                                listOf(
                                    Color.White.copy(alpha = if (isDragging) 0.94f else 0.88f),
                                    Color(0xFFF7F9FC).copy(alpha = if (isDragging) 0.86f else 0.78f)
                                )
                            }
                        )
                    )
                    .drawWithContent {
                        drawRect(
                            brush = Brush.verticalGradient(
                                0.0f to Color.White.copy(alpha = if (palette.isDark) 0.16f else 0.65f),
                                0.45f to Color.Transparent,
                                1.0f to Color(0xFF94A3B8).copy(alpha = if (palette.isDark) 0.06f else 0.05f)
                            )
                        )
                        drawContent()
                        if (palette.isDark) {
                            drawFlowingFresnelRim(
                                cache = lensRimCache,
                                light = light,
                                cornerRadiusPx = size.height / 2f,
                                strokeWidthPx = 1.05.dp.toPx(),
                                tint = Color(0xFFB3D9FF),
                                alphaScale = if (isDragging) 0.92f else 0.72f,
                                pressed = isDragging
                            )
                        }
                    }
                    .then(
                        if (!palette.isDark) {
                            Modifier.border(
                                width = 0.9.dp,
                                brush = Brush.linearGradient(
                                    0.0f to Color.White.copy(alpha = 0.95f),
                                    0.5f to Color.White.copy(alpha = 0.50f),
                                    1.0f to Color(0xFFAEB6C4).copy(alpha = 0.26f)
                                ),
                                shape = pillRadius
                            )
                        } else {
                            Modifier
                        }
                    )
            )
        }

        Row(modifier = Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            val activeTextColor = palette.navActiveTint
            val inactiveTextColor = if (palette.isDark) palette.textSecondary else Color(0xFF646972)
            items.forEachIndexed { idx, label ->
                val focus = (1f - abs(animatedIndex - idx.toFloat())).coerceIn(0f, 1f)
                val blendedColor = lerp(inactiveTextColor, activeTextColor, focus)
                val itemScale = 1f + 0.03f * focus
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = itemScale
                            scaleY = itemScale
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = blendedColor,
                        fontSize = fontSize,
                        fontWeight = if (focus > 0.5f) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun PeriodSegmentedControl(
    selected: StatsPeriod,
    onSelect: (StatsPeriod) -> Unit,
    modifier: Modifier = Modifier
) {
    val entries = StatsPeriod.entries
    GlassSlidingSegmentedControl(
        items = entries.map { it.label },
        selectedIndex = entries.indexOf(selected).coerceAtLeast(0),
        onSelectIndex = { idx -> entries.getOrNull(idx)?.let(onSelect) },
        modifier = modifier,
        height = 42.dp,
        fontSize = 13.sp
    )
}

@Composable
fun FloatingBottomNavBar(
    selectedTab: MainTab,
    onSelectTab: (MainTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = CalmColors.palette
    val context = LocalContext.current
    val view = LocalView.current
    val shadowPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }

    val tabs = MainTab.entries
    val selectedIndex = tabs.indexOf(selectedTab).coerceAtLeast(0)
    val latestSelectedTab by rememberUpdatedState(selectedTab)
    val latestOnSelectTab by rememberUpdatedState(onSelectTab)
    val gestureScope = rememberCoroutineScope()

    var barWidthPx by remember { mutableStateOf(0f) }
    var isPressing by remember { mutableStateOf(false) }
    var isLongDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableStateOf(selectedIndex.toFloat()) }
    var lastHapticIndex by remember { mutableStateOf(selectedIndex) }

    val targetLensIndex = if (isLongDragging) dragFraction else selectedIndex.toFloat()
    val animatedLensIndex by animateFloatAsState(
        targetValue = targetLensIndex,
        animationSpec = if (isLongDragging) {
            spring(dampingRatio = 0.86f, stiffness = 1200f)
        } else {
            spring(dampingRatio = 0.46f, stiffness = 400f)
        },
        label = "nav_lens_index"
    )
    // Video 2 bouncy refractive glass lens swell on press & slide with underdamped rebound
    val lensScaleX by animateFloatAsState(
        targetValue = when {
            isLongDragging -> 1.09f
            isPressing -> 1.04f
            else -> 1f
        },
        animationSpec = if (isLongDragging || isPressing) {
            spring(dampingRatio = 0.70f, stiffness = 620f)
        } else {
            spring(dampingRatio = 0.38f, stiffness = 360f)
        },
        label = "nav_lens_sx"
    )
    val lensScaleY by animateFloatAsState(
        targetValue = when {
            isLongDragging -> 1.13f
            isPressing -> 1.06f
            else -> 1f
        },
        animationSpec = if (isLongDragging || isPressing) {
            spring(dampingRatio = 0.70f, stiffness = 620f)
        } else {
            spring(dampingRatio = 0.38f, stiffness = 360f)
        },
        label = "nav_lens_sy"
    )
    // Stay physically pressed down the ENTIRE time finger is held, rebounding ONLY after release!
    val dockScale by animateFloatAsState(
        targetValue = if (isPressing) 0.94f else 1f,
        animationSpec = if (isPressing) {
            spring(dampingRatio = 0.82f, stiffness = 700f)
        } else {
            spring(dampingRatio = 0.36f, stiffness = 360f)
        },
        label = "nav_dock_scale"
    )
    val dockPressY by animateDpAsState(
        targetValue = if (isPressing) 3.dp else 0.dp,
        animationSpec = if (isPressing) {
            spring(dampingRatio = 0.82f, stiffness = 700f)
        } else {
            spring(dampingRatio = 0.40f, stiffness = 380f)
        },
        label = "nav_dock_press_y"
    )

    val itemWidthDp = 92.dp
    val hPadDp = 8.dp
    val vPadDp = 6.dp
    val capsuleShape = RoundedCornerShape(50)

    Box(
        modifier = modifier
            .onSizeChanged { barWidthPx = it.width.toFloat() }
            .graphicsLayer {
                scaleX = dockScale
                scaleY = dockScale
                translationY = dockPressY.toPx()
            }
            .drawBehind {
                drawSoftGlassShadow(
                    shadowPaint = shadowPaint,
                    cornerRadiusPx = this.size.height / 2f,
                    dxPx = 0f,
                    dyPx = (if (isPressing) 4.dp else if (palette.isDark) 10.dp else 8.dp).toPx(),
                    blurPx = (if (isPressing) 12.dp else if (palette.isDark) 20.dp else 24.dp).toPx(),
                    shadowColor = palette.shadowColor.copy(alpha = if (palette.isDark) 0.56f else 0.11f)
                )
            }
    ) {
        // Single unified frosted glass layer in BOTH Light and Dark themes (removed duplicate dark rim!)
        RealTimeFrostedGlassLayer(
            shape = capsuleShape,
            isDark = palette.isDark,
            blurRadius = 28.dp,
            milkyOverlayAlpha = if (palette.isDark) 0.78f else 0.72f,
            modifier = Modifier
                .pointerInput(Unit) {
                    val dragSlopPx = 10.dp.toPx()
                    val tapSlopPx = 28.dp.toPx()

                    fun xToTabIndex(x: Float): Int {
                        val w = barWidthPx.takeIf { it > 0f } ?: size.width.toFloat().coerceAtLeast(1f)
                        return ((x / w) * tabs.size).toInt().coerceIn(0, tabs.lastIndex)
                    }

                    fun xToFraction(x: Float): Float {
                        val w = barWidthPx.takeIf { it > 0f } ?: size.width.toFloat().coerceAtLeast(1f)
                        return ((x / w) * tabs.size - 0.5f).coerceIn(0f, (tabs.size - 1).toFloat())
                    }

                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        val downPos = down.position
                        isPressing = true
                        var dragging = false
                        var movedTooFarForTap = false

                        val holdJob = gestureScope.launch {
                            delay(180L)
                            if (!dragging) {
                                dragging = true
                                isLongDragging = true
                                performButtonHaptic(view, context, strong = true)
                                val frac = xToFraction(downPos.x)
                                dragFraction = frac
                                val idx = xToTabIndex(downPos.x)
                                lastHapticIndex = idx
                                if (tabs[idx] != latestSelectedTab) {
                                    latestOnSelectTab(tabs[idx])
                                }
                            }
                        }

                        try {
                            var lastPos = downPos
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                lastPos = change.position

                                if (!change.pressed) {
                                    change.consume()
                                    break
                                }

                                val dx = abs(lastPos.x - downPos.x)
                                val dy = abs(lastPos.y - downPos.y)
                                if (dx > tapSlopPx || dy > tapSlopPx) {
                                    movedTooFarForTap = true
                                }

                                if (!dragging && dx > dragSlopPx && dx > dy * 1.1f) {
                                    holdJob.cancel()
                                    dragging = true
                                    isLongDragging = true
                                    performButtonHaptic(view, context, strong = true)
                                    lastHapticIndex = xToTabIndex(lastPos.x)
                                }

                                if (dragging) {
                                    change.consume()
                                    val frac = xToFraction(lastPos.x)
                                    dragFraction = frac
                                    val nearest = (frac + 0.5f).toInt().coerceIn(0, tabs.lastIndex)
                                    if (nearest != lastHapticIndex) {
                                        lastHapticIndex = nearest
                                        performButtonHaptic(view, context, strong = false)
                                        latestOnSelectTab(tabs[nearest])
                                    }
                                }
                            }

                            holdJob.cancel()
                            if (dragging) {
                                isLongDragging = false
                                val finalIdx = xToTabIndex(lastPos.x)
                                if (tabs[finalIdx] != latestSelectedTab) {
                                    latestOnSelectTab(tabs[finalIdx])
                                }
                                performButtonHaptic(view, context, strong = false)
                            } else if (!movedTooFarForTap) {
                                val tapIdx = xToTabIndex(lastPos.x)
                                performButtonHaptic(view, context, strong = false)
                                if (tabs[tapIdx] != latestSelectedTab) {
                                    latestOnSelectTab(tabs[tapIdx])
                                }
                            }
                        } finally {
                            holdJob.cancel()
                            isPressing = false
                            isLongDragging = false
                        }
                    }
                }
                .padding(horizontal = hPadDp, vertical = vPadDp)
        ) {
            // Single clean soft active highlight pill (no heavy double-bordered inner box in Dark Mode!)
            Box(
                modifier = Modifier
                    .offset(x = itemWidthDp * animatedLensIndex)
                    .width(itemWidthDp)
                    .height(50.dp)
                    .graphicsLayer {
                        scaleX = lensScaleX
                        scaleY = lensScaleY
                    }
                    .clip(capsuleShape)
                    .background(
                        if (palette.isDark) {
                            Brush.verticalGradient(
                                listOf(
                                    Color.White.copy(alpha = if (isPressing) 0.16f else 0.11f),
                                    Color.White.copy(alpha = if (isPressing) 0.08f else 0.05f)
                                )
                            )
                        } else {
                            Brush.verticalGradient(
                                listOf(
                                    Color.White.copy(alpha = if (isPressing) 0.62f else 0.34f),
                                    Color(0xFFE6EBF3).copy(alpha = if (isPressing) 0.36f else 0.16f)
                                )
                            )
                        }
                    )
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                tabs.forEachIndexed { idx, tab ->
                    // Selected: deep black filled icon + crisp black label (Image 2); Unselected: dark gray outline + gray label
                    val focus = (1f - abs(animatedLensIndex - idx.toFloat())).coerceIn(0f, 1f)
                    val tint = lerp(palette.navInactiveTint, palette.navActiveTint, focus)
                    val iconScale = 1f + 0.06f * focus
                    Column(
                        modifier = Modifier
                            .width(itemWidthDp)
                            .height(50.dp)
                            .graphicsLayer {
                                scaleX = iconScale
                                scaleY = iconScale
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        when (tab) {
                            MainTab.TODAY -> TodayGridIcon(tint = tint, size = 21.dp, filledProgress = focus)
                            MainTab.STATS -> StatsBarsIcon(tint = tint, size = 21.dp, filledProgress = focus)
                            MainTab.DEVICES -> DevicesEarbudsIcon(tint = tint, size = 21.dp, filledProgress = focus)
                        }
                        Text(
                            text = tab.label,
                            color = tint,
                            fontSize = 10.5.sp,
                            fontWeight = if (focus > 0.5f) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}
