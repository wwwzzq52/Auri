package com.example.calmbuds.ui.components

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/**
 * Holds a live GPU-recorded GraphicsLayer of the scrollable page backdrop so sibling floating
 * iOS 26 Liquid Glass controls can perform true real-time Gaussian Backdrop Blur + Vibrancy +
 * AGSL optical lens refraction (API 33+) without any third-party dependency.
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
 * Attach to the scrollable page root behind floating iOS 26 Liquid Glass chrome.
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
 * iOS 26 Optical Liquid Glass AGSL shader (inspired by Kyant0/AndroidLiquidGlass):
 * Computes a rounded-capsule Signed Distance Function (SDF) so pixels near the curved glass edge
 * refract subtly along the outward normal with a delicate chromatic dispersion & specular rim,
 * while keeping the center flat and crisp for razor-sharp label legibility.
 */
private const val LIQUID_GLASS_AGSL = """
    uniform shader content;
    uniform float2 resolution;
    uniform float cornerRadius;
    uniform float refractStrength;
    uniform float isDark;

    float sdRoundedBox(float2 p, float2 b, float r) {
        float2 q = abs(p) - b + r;
        return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
    }

    half4 main(float2 fragCoord) {
        float2 halfSize = max(resolution * 0.5, float2(1.0, 1.0));
        float r = min(cornerRadius, min(halfSize.x, halfSize.y));
        float2 p = fragCoord - halfSize;

        float dist = sdRoundedBox(p, halfSize, r);
        // Active optical bezel band within 14px of the curved glass rim
        float bezelWidth = min(14.0, r * 0.55);
        float edgeFactor = smoothstep(-bezelWidth, 0.0, dist);

        // Analytical gradient approximation for outward surface normal
        float eps = 1.5;
        float nx = sdRoundedBox(p + float2(eps, 0.0), halfSize, r) - sdRoundedBox(p - float2(eps, 0.0), halfSize, r);
        float ny = sdRoundedBox(p + float2(0.0, eps), halfSize, r) - sdRoundedBox(p - float2(0.0, eps), halfSize, r);
        float2 normal = normalize(float2(nx, ny) + float2(0.0001, 0.0001));

        // Gentle concave lens refraction near rim + micro chromatic dispersion
        float bend = edgeFactor * edgeFactor * refractStrength;
        float2 samplePos = clamp(fragCoord - normal * bend, float2(0.0), resolution);
        float2 dispOffset = normal * (bend * 0.14);

        half rCh = content.eval(clamp(samplePos + dispOffset, float2(0.0), resolution)).r;
        half4 centerCol = content.eval(samplePos);
        half bCh = content.eval(clamp(samplePos - dispOffset, float2(0.0), resolution)).b;
        half4 refracted = half4(rCh, centerCol.g, bCh, centerCol.a);

        // Directional top-left specular glass edge glint
        float lightDot = clamp(dot(normal, normalize(float2(-0.55, -0.83))), 0.0, 1.0);
        float rimMask = smoothstep(-3.0, -0.5, dist) * (1.0 - smoothstep(-0.5, 0.5, dist));
        float spec = rimMask * (0.14 + 0.24 * lightDot) * (isDark > 0.5 ? 0.55 : 0.85);

        return half4(clamp(refracted.rgb + half3(spec), 0.0, 1.0), refracted.a);
    }
"""

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun buildLiquidGlassRenderEffect(
    blurPx: Float,
    widthPx: Float,
    heightPx: Float,
    isDark: Boolean
): RenderEffect {
    val blur = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
    val satMatrix = ColorMatrix().apply { setSaturation(if (isDark) 1.38f else 1.28f) }
    val vibrancy = RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(satMatrix))
    val blurredVibrant = RenderEffect.createChainEffect(vibrancy, blur)

    if (widthPx < 8f || heightPx < 8f) return blurredVibrant
    return runCatching {
        val shader = RuntimeShader(LIQUID_GLASS_AGSL).apply {
            setFloatUniform("resolution", widthPx, heightPx)
            setFloatUniform("cornerRadius", heightPx * 0.5f)
            setFloatUniform("refractStrength", if (isDark) 7.5f else 6.0f)
            setFloatUniform("isDark", if (isDark) 1f else 0f)
        }
        val lens = RenderEffect.createRuntimeShaderEffect(shader, "content")
        RenderEffect.createChainEffect(lens, blurredVibrant)
    }.getOrDefault(blurredVibrant)
}

/**
 * Authentic Apple iOS 26 Real-time Liquid Glass material layer:
 * 1. Android 13–17 (API 33+): Live GPU Gaussian blur + Vibrancy + AGSL SDF optical lens refraction!
 * 2. Android 12 (API 31–32): Live GPU Gaussian blur + Vibrancy.
 * 3. Milky / Dark obsidian translucent mist veil preserving high-contrast legibility.
 * 4. Single crisp beveled glass specular rim (zero double borders!).
 */
@Composable
fun RealTimeFrostedGlassLayer(
    shape: Shape,
    isDark: Boolean,
    blurRadius: Dp = 26.dp,
    milkyOverlayAlpha: Float = if (isDark) 0.72f else 0.74f,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val backdrop = LocalFrostedBackdrop.current
    val density = LocalDensity.current
    var myPositionInRoot by remember { mutableStateOf(Offset.Zero) }
    var layerSize by remember { mutableStateOf(IntSize.Zero) }

    val blurPx = with(density) { blurRadius.toPx() }
    val composeRenderEffect = remember(blurPx, layerSize, isDark) {
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                buildLiquidGlassRenderEffect(
                    blurPx = blurPx,
                    widthPx = layerSize.width.toFloat(),
                    heightPx = layerSize.height.toFloat(),
                    isDark = isDark
                ).asComposeRenderEffect()
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                val blur = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
                val satMatrix = ColorMatrix().apply { setSaturation(1.30f) }
                val vibrancy = RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(satMatrix))
                RenderEffect.createChainEffect(vibrancy, blur).asComposeRenderEffect()
            }
            else -> null
        }
    }

    Box(
        modifier = modifier
            .onSizeChanged { layerSize = it }
            .onGloballyPositioned { coords ->
                myPositionInRoot = coords.positionInRoot()
            }
            .clip(shape)
    ) {
        // Layer 1: Live GPU-blurred & optically refracted backdrop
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

        // Layer 2: Translucent iOS 26 glass veil
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    if (isDark) {
                        Brush.verticalGradient(
                            0.0f to Color(0xFF1F2430).copy(alpha = milkyOverlayAlpha),
                            0.55f to Color(0xFF161A23).copy(alpha = milkyOverlayAlpha),
                            1.0f to Color(0xFF10131B).copy(alpha = (milkyOverlayAlpha + 0.06f).coerceAtMost(0.88f))
                        )
                    } else {
                        Brush.verticalGradient(
                            0.0f to Color.White.copy(alpha = (milkyOverlayAlpha + 0.08f).coerceAtMost(0.86f)),
                            0.55f to Color.White.copy(alpha = milkyOverlayAlpha),
                            1.0f to Color(0xFFF5F7FB).copy(alpha = (milkyOverlayAlpha - 0.02f).coerceAtLeast(0.66f))
                        )
                    }
                )
        )

        // Layer 3: Single crisp beveled specular edge highlight (top-left bright -> bottom-right subtle)
        Box(
            modifier = Modifier
                .matchParentSize()
                .border(
                    width = 0.85.dp,
                    brush = if (isDark) {
                        Brush.linearGradient(
                            0.0f to Color(0xFFDCEBFF).copy(alpha = 0.24f),
                            0.48f to Color.White.copy(alpha = 0.08f),
                            1.0f to Color.White.copy(alpha = 0.03f)
                        )
                    } else {
                        Brush.linearGradient(
                            0.0f to Color.White.copy(alpha = 0.92f),
                            0.45f to Color.White.copy(alpha = 0.45f),
                            1.0f to Color(0xFFA8B3C5).copy(alpha = 0.26f)
                        )
                    },
                    shape = shape
                )
        )

        content()
    }
}
