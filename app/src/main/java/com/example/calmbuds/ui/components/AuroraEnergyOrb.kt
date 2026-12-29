package com.example.calmbuds.ui.components

import android.content.Context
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.example.calmbuds.ui.theme.CalmColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/**
 * Curated gallery of 4 interactive hero orb animations for the Devices tab —
 * every style is individually calibrated for BOTH iOS Light porcelain (#F2F2F7) and Dark obsidian.
 */
enum class DeviceOrbStyle(val label: String, val tagline: String) {
    PORCELAIN_RIPPLE("水波", "澄澈声学涟漪"),
    LIQUID_PRISM("棱镜", "液态光学折光"),
    ACOUSTIC_ORBIT("星轨", "精密声学日晷"),
    AURORA_SILK("极光", "柔雾丝绸星云")
}

object DeviceOrbStyleStore {
    private const val PREFS = "calmbuds_prefs"
    private const val KEY = "device_orb_style"

    private val _style = MutableStateFlow(DeviceOrbStyle.PORCELAIN_RIPPLE)
    val style: StateFlow<DeviceOrbStyle> = _style.asStateFlow()

    fun init(context: Context) {
        val saved = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, DeviceOrbStyle.PORCELAIN_RIPPLE.name)
        _style.value = runCatching { DeviceOrbStyle.valueOf(saved ?: "") }
            .getOrDefault(DeviceOrbStyle.PORCELAIN_RIPPLE)
    }

    fun select(context: Context, style: DeviceOrbStyle) {
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, style.name)
            .apply()
        _style.value = style
    }
}

/**
 * Style 1 (Default): Porcelain Acoustic Ripple — serene glacier-tinted concentric harmonic waves
 * that harmonize naturally with Light Mode #F2F2F7 and glow cleanly as deep sonar on Dark Mode.
 */
private const val PORCELAIN_RIPPLE_AGSL = """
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

        float pull = touchActive * dot(normalize(p + float2(0.0001)), touchDir) * 0.032;
        float breathing = 0.016 * sin(time * 0.95);

        // 3 airy concentric harmonic rings + soft outer ripple wave on surge
        float rA = 0.61 + breathing + pull + 0.012 * sin(3.0 * ang + time * 0.85);
        float rB = 0.72 - breathing * 0.7 + pull * 0.65 + 0.010 * cos(2.0 * ang - time * 0.65);
        float rC = 0.82 + 0.055 * fract(time * 0.14 + surge * 0.25);

        float wA = 0.020 + surge * 0.008;
        float wB = 0.028 + surge * 0.010;
        float wC = 0.035;

        float gA = exp(-(r - rA) * (r - rA) / (wA * wA));
        float gB = exp(-(r - rB) * (r - rB) / (wB * wB));
        float gC = exp(-(r - rC) * (r - rC) / (wC * wC)) * (1.0 - smoothstep(0.80, 0.96, rC));

        // Subtle luminous disc veil framing typography cleanly
        float softFill = smoothstep(0.66, 0.30, r) * (0.28 + 0.14 * surge);

        float3 col;
        float alpha;
        if (isDark > 0.5) {
            float3 cDeep = float3(0.08, 0.42, 0.98);
            float3 cCyan = float3(0.32, 0.76, 1.00);
            float3 cMist = float3(0.55, 0.84, 1.00);
            col = cDeep * softFill * 0.55 + cDeep * gB * 0.52 + cCyan * gA * 0.85 + cMist * gC * 0.40;
            alpha = clamp((softFill * 0.28 + gA * 0.62 + gB * 0.38 + gC * 0.24), 0.0, 0.92);
        } else {
            // Whisper-light porcelain sky palette: never muddy or neon against #F2F2F7!
            float3 cSky  = float3(0.18, 0.52, 0.98);
            float3 cIce  = float3(0.28, 0.72, 0.98);
            float3 cGlow = float3(0.66, 0.85, 1.00);
            col = cGlow * softFill * 0.48 + cSky * gA * 0.70 + cIce * gB * 0.46 + cSky * gC * 0.28;
            alpha = clamp((softFill * 0.18 + gA * 0.34 + gB * 0.22 + gC * 0.14), 0.0, 0.62);
        }

        // Clear central typography zone + soft outer vignette
        float centerClear = smoothstep(0.22, 0.48, r);
        float outerFade = 1.0 - smoothstep(0.84, 0.99, r);
        alpha *= mix(0.25, 1.0, centerClear) * outerFade;
        return half4(half3(col * alpha), half(alpha));
    }
"""

/**
 * Style 2: Liquid Prism — optical glass caustics ring inspired by iOS 26 Liquid Glass.
 * Light Mode uses airy pastel sunlight dispersion; Dark Mode renders crisp crystalline refraction.
 */
private const val LIQUID_PRISM_AGSL = """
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

        float pull = touchActive * max(0.0, dot(normalize(p + float2(0.0001)), touchDir)) * 0.04;
        float warp = (0.018 + surge * 0.028) * sin(3.0 * ang + time * 1.1)
                   + (0.012 + surge * 0.018) * cos(2.0 * ang - time * 0.75);
        float ringR = 0.665 + warp + pull;

        // Chromatic RGB radial offsets simulate optical glass lens dispersion
        float disp = 0.016 + surge * 0.016;
        float w = 0.030 + surge * 0.012;
        float cR = exp(-(r - (ringR + disp)) * (r - (ringR + disp)) / (w * w));
        float cG = exp(-(r - ringR) * (r - ringR) / (w * w));
        float cB = exp(-(r - (ringR - disp)) * (r - (ringR - disp)) / (w * w));

        float rimSpec = exp(-(r - ringR) * (r - ringR) / (0.008 * 0.008)) * (0.45 + 0.55 * sin(ang - time * 0.7));
        float phase = 0.5 + 0.5 * sin(ang + time * 0.55);

        float3 rgb;
        float alpha;
        if (isDark > 0.5) {
            float3 colA = float3(0.32, 0.78, 1.00);
            float3 colB = float3(0.68, 0.60, 1.00);
            float3 colC = float3(1.00, 0.76, 0.58);
            rgb = mix(colA, colB, phase) * cG + colC * cR * 0.58 + float3(0.18, 0.62, 1.00) * cB * 0.65;
            rgb += float3(0.95, 0.98, 1.00) * rimSpec * 0.65;
            alpha = clamp(max(max(cR, cG), cB) * 0.78 + rimSpec * 0.45, 0.0, 0.95);
        } else {
            // Airy frosted-glass pastel caustics over #F2F2F7
            float3 colSky  = float3(0.28, 0.62, 0.98);
            float3 colMint = float3(0.30, 0.80, 0.76);
            float3 colLilac = float3(0.64, 0.56, 0.96);
            float3 colWarm = float3(0.96, 0.76, 0.54);
            rgb = mix(colSky, colMint, phase) * cG * 0.82
                + colWarm * cR * 0.48
                + colLilac * cB * 0.58
                + float3(1.0, 1.0, 1.0) * rimSpec * 0.75;
            alpha = clamp(max(max(cR, cG), cB) * 0.34 + rimSpec * 0.25, 0.0, 0.52);
        }

        float centerClear = smoothstep(0.26, 0.48, r);
        float outerFade = 1.0 - smoothstep(0.84, 0.99, r);
        alpha *= mix(0.08, 1.0, centerClear) * outerFade;
        return half4(half3(rgb * alpha), half(alpha));
    }
"""

/**
 * Style 4: Upgraded Aurora Silk —
 * Dark Mode keeps the signature cobalt/violet/orchid/amber-gold plasma ribbons;
 * Light Mode switches to a soft watercolor cerulean + pale lavender + champagne-rose silk veil
 * with zero heavy dark lower crescent muddying the light background!
 */
private const val AURORA_SILK_AGSL = """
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

        float touchAlign = touchActive * max(0.0, dot(normalize(p + float2(0.0001)), touchDir));
        float baseR = 0.675 + 0.014 * sin(time * 1.15) + touchAlign * 0.045;
        float amp = 1.0 + surge * 1.35 + touchActive * 0.50;

        float r1 = baseR + amp * (0.025 * sin(2.0 * ang + time * 1.30) + 0.013 * cos(3.0 * ang - time * 1.00));
        float r2 = baseR + amp * (0.027 * cos(2.0 * ang - time * 1.10 + 1.1) + 0.014 * sin(4.0 * ang + time * 1.45));
        float r3 = baseR + amp * (0.023 * sin(3.0 * ang + time * 1.70 + 2.3) + 0.012 * cos(5.0 * ang - time * 1.20));
        float r4 = baseR + amp * (0.030 * cos(3.0 * ang - time * 1.35 + 4.1) + 0.015 * sin(2.0 * ang + time * 0.85));

        float d1 = abs(r - r1);
        float d2 = abs(r - r2);
        float d3 = abs(r - r3);
        float d4 = abs(r - r4);

        float wCore = isDark > 0.5 ? (0.013 + surge * 0.005) : (0.022 + surge * 0.006);
        float wHalo = isDark > 0.5 ? (0.056 + surge * 0.024) : (0.070 + surge * 0.022);

        float g1 = (wCore * wCore) / (d1 * d1 + wCore * wCore) + 0.42 * (wHalo * wHalo) / (d1 * d1 + wHalo * wHalo);
        float g2 = (wCore * wCore) / (d2 * d2 + wCore * wCore) + 0.40 * (wHalo * wHalo) / (d2 * d2 + wHalo * wHalo);
        float g3 = (wCore * wCore) / (d3 * d3 + wCore * wCore) + 0.34 * (wHalo * wHalo) / (d3 * d3 + wHalo * wHalo);
        float g4 = (wCore * wCore) / (d4 * d4 + wCore * wCore) + 0.30 * (wHalo * wHalo) / (d4 * d4 + wHalo * wHalo);

        float3 rgb;
        float alpha;
        if (isDark > 0.5) {
            float3 colCobalt = float3(0.16, 0.44, 1.00);
            float3 colViolet = float3(0.56, 0.28, 1.00);
            float3 colOrchid = float3(0.95, 0.48, 0.88);
            float3 colAmber  = float3(1.00, 0.62, 0.24);
            float3 colCore   = float3(0.94, 0.90, 1.00);

            rgb = colCobalt * g1 * 0.88
                + colViolet * g2 * 0.92
                + colOrchid * g3 * 0.82
                + mix(colViolet, colAmber, clamp(surge * 1.15 + touchActive * 0.4, 0.0, 1.0)) * g4 * (0.45 + 0.72 * surge);

            float peak = max(max(g1, g2), max(g3, g4));
            rgb += colCore * pow(clamp(peak * 0.66, 0.0, 1.0), 3.0) * 0.78;

            float lowerMask = smoothstep(-0.18, 0.78, p.y);
            float innerCrescent = smoothstep(baseR + 0.04, baseR - 0.03, r)
                                * smoothstep(0.24, baseR - 0.05, r)
                                * lowerMask;
            rgb += float3(0.11, 0.32, 0.96) * innerCrescent * (0.58 + surge * 0.28);

            rgb = rgb / (1.0 + rgb * 0.42);
            alpha = clamp(max(rgb.r, max(rgb.g, rgb.b)) * 1.14, 0.0, 1.0);
        } else {
            // Soft silk watercolor ribbons for Light Mode (no muddy dark crescent!)
            float3 colCerulean = float3(0.24, 0.56, 0.98);
            float3 colLavender = float3(0.58, 0.48, 0.96);
            float3 colRose     = float3(0.90, 0.58, 0.82);
            float3 colChamp    = float3(0.98, 0.72, 0.46);

            rgb = colCerulean * g1 * 0.62
                + colLavender * g2 * 0.56
                + colRose * g3 * 0.48
                + mix(colLavender, colChamp, clamp(surge * 0.9 + touchActive * 0.35, 0.0, 1.0)) * g4 * (0.28 + 0.44 * surge);

            rgb = rgb / (1.0 + rgb * 0.65);
            alpha = clamp(max(rgb.r, max(rgb.g, rgb.b)) * 0.54, 0.0, 0.56);
        }

        float centerClear = smoothstep(0.24, 0.46, r);
        float outerFade = 1.0 - smoothstep(0.84, 0.99, r);
        alpha *= mix(0.08, 1.0, centerClear) * outerFade;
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
 * Interactive multi-style hero orb container for the Devices tab.
 * Supports touch/drag directional pull + card-swipe surge bursts across all 4 curated styles.
 */
@Composable
fun AuroraEnergyOrbContainer(
    surgeTrigger: Int,
    style: DeviceOrbStyle = DeviceOrbStyle.PORCELAIN_RIPPLE,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val isDark = CalmColors.isDark
    val view = LocalView.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isTouching by remember { mutableStateOf(false) }
    var touchDir by remember { mutableStateOf(Offset(0f, 1f)) }
    val manualSurge = remember { Animatable(0f) }

    val infinite = rememberInfiniteTransition(label = "device_orb_clock")
    val phaseRad by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (PI * 2.0 * 4.0).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 36_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_time"
    )
    val autoFlare by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 9200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_auto_flare"
    )
    val touchBlend = remember { Animatable(0f) }

    LaunchedEffect(surgeTrigger) {
        if (surgeTrigger > 0) {
            manualSurge.snapTo(manualSurge.value.coerceAtLeast(0.22f))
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

    val periodicSurge = ((autoFlare - 0.68f) / 0.32f).coerceIn(0f, 1f) * 0.45f
    val effectiveSurge = maxOf(manualSurge.value, periodicSurge).coerceIn(0f, 1f)

    val sparks = remember {
        val rng = Random(4207)
        List(18) { i ->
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

    val rippleShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(PORCELAIN_RIPPLE_AGSL) }.getOrNull()
        } else null
    }
    val prismShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(LIQUID_PRISM_AGSL) }.getOrNull()
        } else null
    }
    val auroraShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(AURORA_SILK_AGSL) }.getOrNull()
        } else null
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
                        val len = hypot(dx, dy).coerceAtLeast(1f)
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

            when (style) {
                DeviceOrbStyle.ACOUSTIC_ORBIT -> {
                    drawAcousticOrbitDial(center, minDim, phaseRad, effectiveSurge, isDark)
                }

                DeviceOrbStyle.PORCELAIN_RIPPLE -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && rippleShader != null) {
                        rippleShader.setFloatUniform("resolution", w, h)
                        rippleShader.setFloatUniform("time", phaseRad)
                        rippleShader.setFloatUniform("surge", effectiveSurge)
                        rippleShader.setFloatUniform("touchActive", touchBlend.value)
                        rippleShader.setFloatUniform("touchDir", touchDir.x, touchDir.y)
                        rippleShader.setFloatUniform("isDark", if (isDark) 1f else 0f)
                        drawRect(brush = ShaderBrush(rippleShader))
                    } else {
                        drawRippleFallback(center, minDim, phaseRad, effectiveSurge, isDark)
                    }
                }

                DeviceOrbStyle.LIQUID_PRISM -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && prismShader != null) {
                        prismShader.setFloatUniform("resolution", w, h)
                        prismShader.setFloatUniform("time", phaseRad)
                        prismShader.setFloatUniform("surge", effectiveSurge)
                        prismShader.setFloatUniform("touchActive", touchBlend.value)
                        prismShader.setFloatUniform("touchDir", touchDir.x, touchDir.y)
                        prismShader.setFloatUniform("isDark", if (isDark) 1f else 0f)
                        drawRect(brush = ShaderBrush(prismShader))
                    } else {
                        drawPrismFallback(center, minDim, phaseRad, effectiveSurge, isDark)
                    }
                }

                DeviceOrbStyle.AURORA_SILK -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && auroraShader != null) {
                        auroraShader.setFloatUniform("resolution", w, h)
                        auroraShader.setFloatUniform("time", phaseRad)
                        auroraShader.setFloatUniform("surge", effectiveSurge)
                        auroraShader.setFloatUniform("touchActive", touchBlend.value)
                        auroraShader.setFloatUniform("touchDir", touchDir.x, touchDir.y)
                        auroraShader.setFloatUniform("isDark", if (isDark) 1f else 0f)
                        drawRect(brush = ShaderBrush(auroraShader))
                    } else {
                        drawAuroraFallback(center, minDim, phaseRad, effectiveSurge, isDark)
                    }

                    // Swirling stardust sparks on surge (softened on Light Mode so they whisper cleanly)
                    if (effectiveSurge > 0.08f) {
                        val sparkVis = ((effectiveSurge - 0.08f) / 0.92f).coerceIn(0f, 1f)
                        val halfR = minDim * 0.5f
                        val modeMul = if (isDark) 0.92f else 0.42f
                        sparks.forEach { sp ->
                            val driftAng = sp.baseAngleRad + sin(phaseRad * sp.speed + sp.phase) * 0.22f
                            val driftR = halfR * (sp.radiusFrac + 0.04f * cos(phaseRad * 1.4f + sp.phase))
                            val sx = center.x + cos(driftAng) * driftR
                            val sy = center.y + sin(driftAng) * driftR
                            val twinkle = (0.45f + 0.55f * sin(phaseRad * 3.8f + sp.phase)).coerceIn(0f, 1f)
                            val a = (sparkVis * twinkle * modeMul).coerceIn(0f, 1f)
                            if (a > 0.05f) {
                                val sparkCol = when {
                                    isDark && sp.isGold -> Color(0xFFFFD88A)
                                    isDark -> Color(0xFFD6EEFF)
                                    sp.isGold -> Color(0xFFF59E0B)
                                    else -> Color(0xFF3B82F6)
                                }
                                val radPx = sp.sizeDp.dp.toPx() * (0.75f + 0.45f * sparkVis)
                                drawIntoCanvas { canvas ->
                                    glowPaint.color = sparkCol.copy(alpha = a * 0.65f).toArgb()
                                    glowPaint.maskFilter = BlurMaskFilter(
                                        (radPx * 2.4f).coerceAtLeast(1f),
                                        BlurMaskFilter.Blur.NORMAL
                                    )
                                    canvas.nativeCanvas.drawCircle(sx, sy, radPx * 1.4f, glowPaint)
                                }
                                drawCircle(
                                    color = if (isDark) Color.White.copy(alpha = a) else sparkCol.copy(alpha = a),
                                    radius = radPx * 0.65f,
                                    center = Offset(sx, sy)
                                )
                            }
                        }
                    }
                }
            }
        }

        content()
    }
}

/**
 * Style 3: Minimalist watchmaker / Braun astrolabe dial — crisp vector ticks & phase satellites.
 */
private fun DrawScope.drawAcousticOrbitDial(
    center: Offset,
    minDim: Float,
    phaseRad: Float,
    surge: Float,
    isDark: Boolean
) {
    val outerR = minDim * (0.37f + surge * 0.015f)
    val midR = minDim * (0.315f - surge * 0.006f)
    val accent = if (isDark) Color(0xFF64C5FF) else Color(0xFF007AFF)
    val accentSoft = if (isDark) Color(0xFF3B82F6) else Color(0xFF60A5FA)
    val tickBase = if (isDark) Color.White else Color(0xFF1C1C1E)

    // Subtle radial cushion wash behind typography
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                accent.copy(alpha = (if (isDark) 0.14f else 0.08f) + surge * 0.07f),
                Color.Transparent
            ),
            center = center,
            radius = outerR * 1.15f
        ),
        radius = outerR * 1.15f,
        center = center
    )

    // Outer hairline ring + inner breathing ring
    drawCircle(
        color = tickBase.copy(alpha = if (isDark) 0.16f else 0.10f),
        radius = outerR,
        center = center,
        style = Stroke(width = 1.dp.toPx())
    )
    drawCircle(
        color = accentSoft.copy(alpha = (if (isDark) 0.30f else 0.22f) + surge * 0.18f),
        radius = midR,
        center = center,
        style = Stroke(width = 1.3.dp.toPx())
    )

    // 60 precision acoustic dial ticks (every 5th tick elongated)
    val ticks = 60
    val tickOuter = outerR + 6.dp.toPx()
    for (i in 0 until ticks) {
        val major = i % 5 == 0
        val ang = (i.toFloat() / ticks) * (2f * PI.toFloat()) - PI.toFloat() * 0.5f + phaseRad * 0.04f
        val inner = tickOuter - (if (major) 9.dp.toPx() else 4.5.dp.toPx())
        val wave = 0.5f + 0.5f * sin(ang * 2f - phaseRad * 0.9f)
        val alpha = if (major) {
            (if (isDark) 0.42f else 0.28f) + wave * 0.26f + surge * 0.16f
        } else {
            (if (isDark) 0.16f else 0.10f) + wave * 0.10f
        }
        drawLine(
            color = if (major && wave > 0.72f) accent.copy(alpha = alpha) else tickBase.copy(alpha = alpha),
            start = Offset(center.x + cos(ang) * inner, center.y + sin(ang) * inner),
            end = Offset(center.x + cos(ang) * tickOuter, center.y + sin(ang) * tickOuter),
            strokeWidth = (if (major) 1.6f else 1.0f).dp.toPx(),
            cap = StrokeCap.Round
        )
    }

    // Two smoothly orbiting luminous phase satellites
    val sat1Ang = phaseRad * 0.65f - PI.toFloat() * 0.25f
    val sat1 = Offset(center.x + cos(sat1Ang) * outerR, center.y + sin(sat1Ang) * outerR)
    drawCircle(accent.copy(alpha = if (isDark) 0.30f else 0.18f), radius = (12f + surge * 5f).dp.toPx(), center = sat1)
    drawCircle(accent, radius = 3.8.dp.toPx(), center = sat1)

    val sat2Ang = -phaseRad * 0.48f + PI.toFloat() * 0.65f
    val sat2 = Offset(center.x + cos(sat2Ang) * midR, center.y + sin(sat2Ang) * midR)
    drawCircle(accentSoft.copy(alpha = if (isDark) 0.28f else 0.16f), radius = (9f + surge * 4f).dp.toPx(), center = sat2)
    drawCircle(accentSoft, radius = 2.8.dp.toPx(), center = sat2)
}

private fun DrawScope.drawRippleFallback(
    center: Offset,
    minDim: Float,
    phaseRad: Float,
    surge: Float,
    isDark: Boolean
) {
    val accent = if (isDark) Color(0xFF4BA3FF) else Color(0xFF2563EB)
    val cyan = if (isDark) Color(0xFF64C5FF) else Color(0xFF38BDF8)
    val alphaBase = if (isDark) 0.45f else 0.22f
    listOf(0.30f, 0.36f, 0.42f).forEachIndexed { idx, frac ->
        val breathe = 0.014f * sin(phaseRad * 0.9f + idx * 1.4f)
        drawCircle(
            color = (if (idx % 2 == 0) accent else cyan).copy(alpha = alphaBase - idx * 0.05f + surge * 0.10f),
            radius = minDim * (frac + breathe),
            center = center,
            style = Stroke(width = (3.6f - idx * 0.9f).dp.toPx())
        )
    }
}

private fun DrawScope.drawPrismFallback(
    center: Offset,
    minDim: Float,
    phaseRad: Float,
    surge: Float,
    isDark: Boolean
) {
    val baseR = minDim * 0.335f
    val alphaMul = if (isDark) 0.55f else 0.28f
    val colors = listOf(Color(0xFF38BDF8), Color(0xFF818CF8), Color(0xFFFBBF24))
    colors.forEachIndexed { idx, col ->
        val off = (idx - 1) * (2.5f + surge * 2.5f).dp.toPx()
        val dx = cos(phaseRad * 0.5f + idx) * off
        val dy = sin(phaseRad * 0.5f + idx) * off
        drawCircle(
            color = col.copy(alpha = alphaMul),
            radius = baseR,
            center = Offset(center.x + dx, center.y + dy),
            style = Stroke(width = (4.5f).dp.toPx())
        )
    }
}

private fun DrawScope.drawAuroraFallback(
    center: Offset,
    minDim: Float,
    phaseRad: Float,
    surge: Float,
    isDark: Boolean
) {
    val baseR = minDim * 0.34f
    val amp = 1f + surge * 1.2f
    val strandColors = if (isDark) {
        listOf(Color(0xFF3B82F6), Color(0xFF8B5CF6), Color(0xFFE879F9), Color(0xFFFB923C))
    } else {
        listOf(Color(0xFF60A5FA), Color(0xFFA78BFA), Color(0xFFF0ABFC), Color(0xFFFCD34D))
    }
    val haloAlpha = if (isDark) 0.28f else 0.14f
    val coreAlpha = if (isDark) 0.82f else 0.42f
    strandColors.forEachIndexed { idx, col ->
        val path = Path()
        val steps = 72
        for (s in 0..steps) {
            val theta = (s.toFloat() / steps) * (2f * PI.toFloat())
            val wave = amp * (0.026f * sin(2f * theta + phaseRad + idx * 1.4f) +
                0.014f * cos(3f * theta - phaseRad * 0.8f + idx))
            val rr = baseR * (1f + wave)
            val px = center.x + cos(theta) * rr
            val py = center.y + sin(theta) * rr
            if (s == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        drawPath(path, col.copy(alpha = haloAlpha), style = Stroke(10.dp.toPx(), cap = StrokeCap.Round))
        drawPath(path, col.copy(alpha = coreAlpha), style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round))
    }
}
