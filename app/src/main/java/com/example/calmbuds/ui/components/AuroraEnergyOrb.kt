package com.example.calmbuds.ui.components

import android.graphics.BlurMaskFilter
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.example.calmbuds.ui.theme.CalmColors
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Interactive Aurora Energy Plasma Orb Shader (Android 13–17 / API 33+ AGSL RuntimeShader),
 * faithfully modeling the user's reference video:
 * - Deep quiet inner core void framing crisp typography cleanly.
 * - 4 intertwined organic undulating plasma ribbons (cobalt blue, electric violet, orchid magenta,
 *   luminous white-lavender core filament).
 * - Volumetric sapphire-blue lower inner crescent bloom.
 * - On touch / drag / card-swipe surge: strands separate with warm amber-coral-gold highlights
 *   and pull smoothly toward the touch angle while golden/ice-white stardust sparks emerge!
 */
private const val AURORA_ORB_AGSL = """
    uniform float2 resolution;
    uniform float time;
    uniform float surge;
    uniform float touchActive;
    uniform float2 touchDir;
    uniform float isDark;

    half4 main(float2 fragCoord) {
        float minDim = max(min(resolution.x, resolution.y), 1.0);
        float2 p = (fragCoord - resolution * 0.5) / (minDim * 0.5);
        float r = length(p);
        float ang = atan(p.y, p.x);

        // Gentle attraction toward touch direction when user presses/drags the orb
        float touchAlign = touchActive * max(0.0, dot(normalize(p + float2(0.0001)), touchDir));
        float baseR = 0.675 + 0.014 * sin(time * 1.15) + touchAlign * 0.045;

        // Harmonic modulation increases organically during energy surge
        float amp = 1.0 + surge * 1.45 + touchActive * 0.55;

        // 4 intertwined sinusoidal silk plasma strands
        float r1 = baseR + amp * (0.026 * sin(2.0 * ang + time * 1.35) + 0.014 * cos(3.0 * ang - time * 1.05));
        float r2 = baseR + amp * (0.028 * cos(2.0 * ang - time * 1.15 + 1.1) + 0.015 * sin(4.0 * ang + time * 1.50));
        float r3 = baseR + amp * (0.024 * sin(3.0 * ang + time * 1.75 + 2.3) + 0.012 * cos(5.0 * ang - time * 1.25));
        float r4 = baseR + amp * (0.032 * cos(3.0 * ang - time * 1.40 + 4.1) + 0.016 * sin(2.0 * ang + time * 0.90));

        float d1 = abs(r - r1);
        float d2 = abs(r - r2);
        float d3 = abs(r - r3);
        float d4 = abs(r - r4);

        // Silky multi-scale Lorentzian glow (crisp bright core + lush neon halo)
        float wCore = 0.013 + surge * 0.005;
        float wHalo = 0.056 + surge * 0.024;

        float g1 = (wCore * wCore) / (d1 * d1 + wCore * wCore) + 0.44 * (wHalo * wHalo) / (d1 * d1 + wHalo * wHalo);
        float g2 = (wCore * wCore) / (d2 * d2 + wCore * wCore) + 0.42 * (wHalo * wHalo) / (d2 * d2 + wHalo * wHalo);
        float g3 = (wCore * wCore) / (d3 * d3 + wCore * wCore) + 0.36 * (wHalo * wHalo) / (d3 * d3 + wHalo * wHalo);
        float g4 = (wCore * wCore) / (d4 * d4 + wCore * wCore) + 0.32 * (wHalo * wHalo) / (d4 * d4 + wHalo * wHalo);

        // Strand colors matching the reference video: Cobalt Blue, Electric Violet, Orchid Pink, Surge Amber-Gold
        float3 colCobalt = float3(0.16, 0.44, 1.00);
        float3 colViolet = float3(0.56, 0.28, 1.00);
        float3 colOrchid = float3(0.95, 0.48, 0.88);
        float3 colAmber  = float3(1.00, 0.62, 0.24);
        float3 colCore   = float3(0.94, 0.90, 1.00);

        float3 rgb = colCobalt * g1 * 0.88
                   + colViolet * g2 * 0.92
                   + colOrchid * g3 * 0.82
                   + mix(colViolet, colAmber, clamp(surge * 1.15 + touchActive * 0.4, 0.0, 1.0)) * g4 * (0.45 + 0.72 * surge);

        // Bright silky filament where strands peak/cross
        float peak = max(max(g1, g2), max(g3, g4));
        rgb += colCore * pow(clamp(peak * 0.66, 0.0, 1.0), 3.0) * 0.78;

        // Volumetric deep sapphire-blue inner lower crescent bloom (exact video signature!)
        float lowerMask = smoothstep(-0.18, 0.78, p.y);
        float innerCrescent = smoothstep(baseR + 0.04, baseR - 0.03, r)
                            * smoothstep(0.24, baseR - 0.05, r)
                            * lowerMask;
        float crescentStrength = (isDark > 0.5 ? 0.62 : 0.42) + surge * 0.30;
        rgb += float3(0.11, 0.32, 0.96) * innerCrescent * crescentStrength;

        // Keep center typography zone completely calm and uncluttered
        float centerClear = smoothstep(0.22, 0.44, r);
        rgb *= mix(0.08, 1.0, centerClear);

        // Soft outer radial vignette so it blends seamlessly with zero bounding-box edge
        float outerFade = 1.0 - smoothstep(0.84, 0.99, r);
        rgb *= outerFade;

        // Filmic soft shoulder tone-map
        rgb = rgb / (1.0 + rgb * 0.42);

        float lum = max(rgb.r, max(rgb.g, rgb.b));
        float alpha = clamp(lum * (isDark > 0.5 ? 1.18 : 1.08) * outerFade, 0.0, 1.0);

        // Slightly deepen saturation on Light Mode so plasma ribbons pop cleanly over #F2F2F7
        if (isDark < 0.5) {
            rgb = mix(rgb, rgb * float3(0.86, 0.84, 1.00), 0.22);
        }

        // Premultiplied alpha output required by Android RuntimeShader
        return half4(half3(rgb * alpha), half(alpha));
    }
"""

private data class OrbSpark(
    val baseAngleRad: Float,
    val radiusFrac: Float,
    val sizeDp: Float,
    val phase: Float,
    val speed: Float,
    val isGold: Boolean
)

/**
 * Interactive Aurora Energy Plasma Ring Hero directly modeled after the user's reference video:
 * - Touch, press, drag on the orb OR swipe a device card to trigger an organic plasma surge +
 *   swirling golden/ice-white stardust sparks along the sapphire inner crescent!
 */
@Composable
fun AuroraEnergyOrbContainer(
    surgeTrigger: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val isDark = CalmColors.isDark
    val view = LocalView.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isTouching by remember { mutableStateOf(false) }
    var touchDir by remember { mutableStateOf(Offset(0f, 1f)) }

    // Reactive surge Animatable (0 = serene equilibrium, 1 = vibrant golden-violet energy flare!)
    val manualSurge = remember { Animatable(0f) }

    // Continuous smooth time clock
    val infinite = rememberInfiniteTransition(label = "aurora_orb_clock")
    val phaseRad by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (PI * 2.0 * 4.0).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 36_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "aurora_time"
    )
    // Periodic gentle autonomous flare cycle (mimicking the video's 00:03~00:06 burst)
    val autoFlare by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 9200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "aurora_auto_flare"
    )
    val touchBlend = remember { Animatable(0f) }

    // Surge on device card fling/switch
    LaunchedEffect(surgeTrigger) {
        if (surgeTrigger > 0) {
            manualSurge.snapTo(manualSurge.value.coerceAtLeast(0.2f))
            manualSurge.animateTo(1f, animationSpec = tween(220, easing = FastOutSlowInEasing))
            manualSurge.animateTo(0f, animationSpec = spring(dampingRatio = 0.72f, stiffness = 110f))
        }
    }

    LaunchedEffect(isTouching) {
        if (isTouching) {
            touchBlend.animateTo(1f, animationSpec = tween(180))
            manualSurge.animateTo(0.95f, animationSpec = tween(260, easing = FastOutSlowInEasing))
        } else {
            touchBlend.animateTo(0f, animationSpec = spring(dampingRatio = 0.68f, stiffness = 180f))
            manualSurge.animateTo(0f, animationSpec = spring(dampingRatio = 0.74f, stiffness = 105f))
        }
    }

    // Autonomous subtle wave only peaks briefly near top of autoFlare cycle
    val periodicSurge = ((autoFlare - 0.68f) / 0.32f).coerceIn(0f, 1f) * 0.52f
    val effectiveSurge = maxOf(manualSurge.value, periodicSurge).coerceIn(0f, 1f)

    // Twinkling stardust sparks clustered along the lower sapphire crescent (exact video 00:03~00:05.5)
    val sparks = remember {
        val rng = Random(4207)
        List(18) { i ->
            // Lower half arc angles: 20 deg to 160 deg
            val deg = 18f + rng.nextFloat() * 144f
            OrbSpark(
                baseAngleRad = Math.toRadians(deg.toDouble()).toFloat(),
                radiusFrac = 0.44f + rng.nextFloat() * 0.24f,
                sizeDp = 1.2f + rng.nextFloat() * 1.9f,
                phase = rng.nextFloat() * 6.28f,
                speed = 0.25f + rng.nextFloat() * 0.45f,
                isGold = i % 3 != 0
            )
        }
    }

    val agslShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(AURORA_ORB_AGSL) }.getOrNull()
        } else {
            null
        }
    }
    val glowPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }

    Box(
        modifier = modifier
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    fun updateDir(pos: Offset) {
                        val dx = pos.x - cx
                        val dy = pos.y - cy
                        val len = kotlin.math.hypot(dx, dy).coerceAtLeast(1f)
                        touchDir = Offset(dx / len, dy / len)
                    }
                    updateDir(down.position)
                    isTouching = true
                    performButtonHaptic(view, context, strong = false)
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            updateDir(change.position)
                        }
                    } finally {
                        isTouching = false
                        // Release ripple burst
                        scope.launch {
                            manualSurge.animateTo(1f, animationSpec = tween(140))
                            manualSurge.animateTo(0f, animationSpec = spring(dampingRatio = 0.72f, stiffness = 110f))
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 4f || h <= 4f) return@Canvas
            val minDim = minOf(w, h)
            val center = Offset(w / 2f, h / 2f)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && agslShader != null) {
                agslShader.setFloatUniform("resolution", w, h)
                agslShader.setFloatUniform("time", phaseRad)
                agslShader.setFloatUniform("surge", effectiveSurge)
                agslShader.setFloatUniform("touchActive", touchBlend.value)
                agslShader.setFloatUniform("touchDir", touchDir.x, touchDir.y)
                agslShader.setFloatUniform("isDark", if (isDark) 1f else 0f)
                drawRect(brush = ShaderBrush(agslShader))
            } else {
                // High-craft multi-pass glowing fallback for Android 9–12 (API 28–32)
                val baseR = minDim * 0.34f
                val amp = 1f + effectiveSurge * 1.3f

                // Lower sapphire inner crescent glow
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF2563EB).copy(alpha = 0.42f + 0.20f * effectiveSurge), Color.Transparent),
                        center = Offset(center.x, center.y + baseR * 0.48f),
                        radius = baseR * 0.92f
                    ),
                    radius = baseR * 0.92f,
                    center = Offset(center.x, center.y + baseR * 0.48f)
                )

                val strandColors = listOf(
                    Color(0xFF3B82F6),
                    Color(0xFF8B5CF6),
                    Color(0xFFE879F9),
                    if (effectiveSurge > 0.3f) Color(0xFFFB923C) else Color(0xFFA855F7)
                )
                strandColors.forEachIndexed { idx, col ->
                    val path = Path()
                    val steps = 72
                    for (s in 0..steps) {
                        val theta = (s.toFloat() / steps) * (2f * PI.toFloat())
                        val wave = amp * (0.028f * sin(2f * theta + phaseRad + idx * 1.4f) +
                            0.015f * cos(3f * theta - phaseRad * 0.8f + idx))
                        val rr = baseR * (1f + wave)
                        val px = center.x + cos(theta) * rr
                        val py = center.y + sin(theta) * rr
                        if (s == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    }
                    path.close()
                    drawPath(
                        path = path,
                        color = col.copy(alpha = 0.30f),
                        style = Stroke(width = 11.dp.toPx(), cap = StrokeCap.Round)
                    )
                    drawPath(
                        path = path,
                        color = col.copy(alpha = 0.85f),
                        style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
            }

            // Swirling golden & ice-white stardust sparks during energy surge (exact video 00:03~00:05.5!)
            if (effectiveSurge > 0.08f) {
                val sparkVis = ((effectiveSurge - 0.08f) / 0.92f).coerceIn(0f, 1f)
                val halfR = minDim * 0.5f
                sparks.forEach { sp ->
                    val driftAng = sp.baseAngleRad + sin(phaseRad * sp.speed + sp.phase) * 0.22f
                    val driftR = halfR * (sp.radiusFrac + 0.04f * cos(phaseRad * 1.4f + sp.phase))
                    val sx = center.x + cos(driftAng) * driftR
                    val sy = center.y + sin(driftAng) * driftR
                    val twinkle = (0.45f + 0.55f * sin(phaseRad * 3.8f + sp.phase)).coerceIn(0f, 1f)
                    val a = (sparkVis * twinkle * 0.92f).coerceIn(0f, 1f)
                    if (a > 0.05f) {
                        val sparkCol = if (sp.isGold) Color(0xFFFFD88A) else Color(0xFFD6EEFF)
                        val radPx = sp.sizeDp.dp.toPx() * (0.75f + 0.45f * sparkVis)
                        drawIntoCanvas { canvas ->
                            glowPaint.color = sparkCol.copy(alpha = a * 0.65f).toArgb()
                            glowPaint.maskFilter = BlurMaskFilter((radPx * 2.4f).coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
                            canvas.nativeCanvas.drawCircle(sx, sy, radPx * 1.4f, glowPaint)
                        }
                        drawCircle(
                            color = Color.White.copy(alpha = a),
                            radius = radPx * 0.7f,
                            center = Offset(sx, sy)
                        )
                    }
                }
            }
        }

        content()
    }
}
