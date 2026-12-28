package com.example.calmbuds.ui.components

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Holds a live GPU-recorded GraphicsLayer of the scrollable page backdrop so sibling floating
 * capsules (like the bottom navigation dock) can perform true real-time 28dp Gaussian Backdrop
 * Blur + color Vibrancy enhancement on Android 12-17 without any third-party library.
 */
@Stable
class FrostedBackdropState(val layer: GraphicsLayer) {
    var sourcePositionInRoot by mutableStateOf(Offset.Zero)
    var hasRecorded by mutableStateOf(false)
}

val LocalFrostedBackdrop = staticCompositionLocalOf<FrostedBackdropState?> { null }

@Composable
fun rememberFrostedBackdropState(): FrostedBackdropState {
    val layer = rememberGraphicsLayer()
    return remember(layer) { FrostedBackdropState(layer) }
}

/**
 * Attach to the scrollable page root behind floating frosted glass chrome.
 */
fun Modifier.frostedBackdropSource(state: FrostedBackdropState): Modifier =
    this
        .onGloballyPositioned { coords ->
            state.sourcePositionInRoot = coords.positionInRoot()
        }
        .drawWithContent {
            state.layer.record {
                this@drawWithContent.drawContent()
            }
            state.hasRecorded = true
            drawLayer(state.layer)
        }

/**
 * Real-time Frosted Glassmorphism surface:
 * 1. Live GPU Gaussian backdrop blur (28dp) + 1.30x saturation Vibrancy (Android 12+ / API 31+).
 * 2. High-luminance milky-white mist veil (~70% alpha) preserving razor-sharp black foreground contrast.
 * 3. Luminous 0.9dp beveled linear-gradient glass rim (top-left bright white -> bottom-right soft gray).
 */
@Composable
fun RealTimeFrostedGlassLayer(
    shape: Shape,
    isDark: Boolean,
    blurRadius: Dp = 28.dp,
    milkyOverlayAlpha: Float = if (isDark) 0.72f else 0.70f,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val backdrop = LocalFrostedBackdrop.current
    val density = LocalDensity.current
    var myPositionInRoot by remember { mutableStateOf(Offset.Zero) }

    val blurPx = with(density) { blurRadius.toPx() }
    val composeRenderEffect = remember(blurPx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val blur = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
            val satMatrix = ColorMatrix().apply { setSaturation(1.30f) }
            val vibrancy = RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(satMatrix))
            RenderEffect.createChainEffect(blur, vibrancy).asComposeRenderEffect()
        } else {
            null
        }
    }

    Box(
        modifier = modifier
            .onGloballyPositioned { coords ->
                myPositionInRoot = coords.positionInRoot()
            }
            .clip(shape)
    ) {
        // Layer 1: Live GPU-blurred scrolling backdrop behind this floating capsule
        if (backdrop != null && backdrop.hasRecorded && composeRenderEffect != null) {
            Canvas(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        renderEffect = composeRenderEffect
                        clip = true
                        this.shape = shape
                    }
            ) {
                val dx = backdrop.sourcePositionInRoot.x - myPositionInRoot.x
                val dy = backdrop.sourcePositionInRoot.y - myPositionInRoot.y
                translate(left = dx, top = dy) {
                    drawLayer(backdrop.layer)
                }
            }
        }

        // Layer 2: Milky frosted mist veil + subtle top glass sheen
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    if (isDark) {
                        Brush.verticalGradient(
                            0.0f to Color(0xFF252A34).copy(alpha = milkyOverlayAlpha),
                            0.55f to Color(0xFF1B1F27).copy(alpha = milkyOverlayAlpha),
                            1.0f to Color(0xFF14171D).copy(alpha = (milkyOverlayAlpha + 0.06f).coerceAtMost(0.92f))
                        )
                    } else {
                        Brush.verticalGradient(
                            0.0f to Color.White.copy(alpha = (milkyOverlayAlpha + 0.06f).coerceAtMost(0.84f)),
                            0.55f to Color.White.copy(alpha = milkyOverlayAlpha),
                            1.0f to Color(0xFFF6F8FC).copy(alpha = (milkyOverlayAlpha - 0.02f).coerceAtLeast(0.62f))
                        )
                    }
                )
        )

        // Layer 3: Crisp luminous beveled edge highlight (top-left bright white -> bottom-right faint gray)
        Box(
            modifier = Modifier
                .matchParentSize()
                .border(
                    width = 0.9.dp,
                    brush = if (isDark) {
                        Brush.linearGradient(
                            0.0f to Color.White.copy(alpha = 0.24f),
                            0.5f to Color.White.copy(alpha = 0.10f),
                            1.0f to Color.White.copy(alpha = 0.04f)
                        )
                    } else {
                        Brush.linearGradient(
                            0.0f to Color.White.copy(alpha = 0.86f),
                            0.48f to Color.White.copy(alpha = 0.45f),
                            1.0f to Color(0xFFAEB6C4).copy(alpha = 0.22f)
                        )
                    },
                    shape = shape
                )
        )

        content()
    }
}
