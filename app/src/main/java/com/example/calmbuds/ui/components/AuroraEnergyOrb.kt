package com.example.calmbuds.ui.components

import android.content.Context
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.Build
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.calmbuds.service.DeviceOrbMediaStore
import com.example.calmbuds.ui.theme.CalmColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Curated Devices tab hero nature light-art styles:
 * - 极光 (AURORA): 极地极光之幻 — crisp frameless triple sinusoidal emerald-cyan-violet aurora curtains + ray filaments
 * - 星轨 (STAR_TRAIL): 深空星轨之慢 — frameless diagonal Milky Way nebula + 68 concentric star-trail arcs + shooting star
 * - 自定义 (CUSTOM): user-selected muted <=12s video or EXIF-oriented image inside a sleek glass portal
 */
enum class DeviceOrbStyle(val label: String, val tagline: String) {
    AURORA("极光", "极地极光之幻"),
    STAR_TRAIL("星轨", "深空星轨之慢"),
    CUSTOM("自定义", "自定义光效动画")
}

object DeviceOrbStyleStore {
    private const val PREFS = "calmbuds_prefs"
    private const val KEY = "device_orb_style"

    private val _style = MutableStateFlow(DeviceOrbStyle.AURORA)
    val style: StateFlow<DeviceOrbStyle> = _style.asStateFlow()

    fun init(context: Context) {
        val saved = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, DeviceOrbStyle.AURORA.name)
        _style.value = when (saved) {
            "PORCELAIN_RIPPLE", "RIPPLE", "AURORA_SILK", "AURORA" -> DeviceOrbStyle.AURORA
            "ACOUSTIC_ORBIT", "STAR_TRAIL" -> DeviceOrbStyle.STAR_TRAIL
            "LIQUID_PRISM", "CUSTOM" -> DeviceOrbStyle.CUSTOM
            else -> DeviceOrbStyle.AURORA
        }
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
 * Frameless atmospheric nature light art for the Devices tab hero region, smoothly coupled
 * to both live horizontal card drag (`dragFraction`) and continuous inertia (`worldDrift`).
 */
@Composable
fun AuroraEnergyOrbContainer(
    surgeTrigger: Int,
    style: DeviceOrbStyle = DeviceOrbStyle.AURORA,
    dragFraction: Float = 0f,
    worldDrift: Float = 0f,
    onPickCustomMedia: () -> Unit = {},
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val customState by DeviceOrbMediaStore.state.collectAsState()
    val customBitmap = remember(customState.hasCustom, customState.isVideo, customState.version) {
        if (customState.hasCustom && !customState.isVideo) {
            DeviceOrbMediaStore.loadBitmap(context)?.asImageBitmap()
        } else null
    }
    val customVideoFile: File? = remember(customState.hasCustom, customState.isVideo, customState.version) {
        if (customState.hasCustom && customState.isVideo) {
            DeviceOrbMediaStore.getVideoFile(context)
        } else null
    }

    val clampedDrag = dragFraction.coerceIn(-1.4f, 1.4f)
    val isDark = CalmColors.isDark

    var timeSec by remember { mutableFloatStateOf(0f) }
    var lastSurgeTime by remember { mutableFloatStateOf(-10f) }
    var initialSurgeSeen by remember { mutableStateOf(false) }

    LaunchedEffect(style) {
        if (style == DeviceOrbStyle.CUSTOM) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            withFrameNanos { now ->
                if (lastNanos != 0L) {
                    val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    timeSec += dt
                }
                lastNanos = now
            }
        }
    }

    LaunchedEffect(surgeTrigger) {
        if (initialSurgeSeen) {
            lastSurgeTime = timeSec
        } else {
            initialSurgeSeen = true
        }
    }

    if (style != DeviceOrbStyle.CUSTOM) {
        Box(
            modifier = modifier,
            contentAlignment = Alignment.Center
        ) {
            NatureLightCanvas(
                style = style,
                isDark = isDark,
                timeSec = timeSec,
                surgeAge = (timeSec - lastSurgeTime).coerceAtLeast(0f),
                dragFraction = clampedDrag,
                worldDrift = worldDrift,
                modifier = Modifier.fillMaxSize()
            )
            content()
        }
    } else {
        val portalShape = RoundedCornerShape(30.dp)
        val hasCustomMedia = customState.hasCustom
        Box(
            modifier = modifier
                .padding(horizontal = 22.dp, vertical = 6.dp)
                .graphicsLayer {
                    translationX = clampedDrag * 38.dp.toPx()
                    rotationZ = clampedDrag * 3.2f
                    val s = (1f - abs(clampedDrag) * 0.032f).coerceIn(0.92f, 1f)
                    scaleX = s
                    scaleY = s
                }
                .shadow(
                    elevation = if (isDark) 20.dp else 14.dp,
                    shape = portalShape,
                    ambientColor = if (isDark) Color.Black else Color(0xFF1E293B).copy(alpha = 0.25f),
                    spotColor = if (isDark) Color.Black else Color(0xFF1E293B).copy(alpha = 0.22f)
                )
                .clip(portalShape)
                .background(if (hasCustomMedia) Color(0xFF0A0D14) else CalmColors.CardSurface)
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        0.0f to Color.White.copy(alpha = if (hasCustomMedia) 0.34f else 0.72f),
                        0.5f to Color.White.copy(alpha = if (hasCustomMedia) 0.12f else 0.24f),
                        1.0f to Color.White.copy(alpha = if (hasCustomMedia) 0.22f else 0.12f)
                    ),
                    shape = portalShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (customVideoFile != null) {
                key("custom_vid_${customState.version}") {
                    HeroSilentVideoView(
                        filePath = customVideoFile.absolutePath,
                        dragFraction = clampedDrag,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            } else if (customBitmap != null) {
                Image(
                    bitmap = customBitmap,
                    contentDescription = "自定义光效动画",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = 1.18f
                            scaleY = 1.18f
                            translationX = clampedDrag * 26.dp.toPx()
                        }
                )
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 18.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(CalmColors.AccentSoft)
                            .border(0.8.dp, CalmColors.AccentBlue.copy(alpha = 0.3f), RoundedCornerShape(50))
                            .clickable(onClick = onPickCustomMedia)
                            .padding(horizontal = 16.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = "选择自定义视频 / 图片",
                            color = CalmColors.AccentBlue,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (hasCustomMedia) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.radialGradient(
                                0.0f to Color.Black.copy(alpha = 0.42f),
                                0.55f to Color.Black.copy(alpha = 0.22f),
                                1.0f to Color.Black.copy(alpha = 0.32f)
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.44f))
                        .border(0.75.dp, Color.White.copy(alpha = 0.26f), RoundedCornerShape(50))
                        .clickable(onClick = onPickCustomMedia)
                        .padding(horizontal = 11.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "更换",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            content()
        }
    }
}

// ---------------------------------------------------------------------------
// Crisp High-Definition AGSL Shaders (API 33+)
// ---------------------------------------------------------------------------

private const val STAR_TRAIL_NEBULA_AGSL = """
uniform float2 uRes;
uniform float uTime;
uniform float uDrift;
uniform float uIsDark;

float hash21(float2 p) {
    p = fract(p * float2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float vnoise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + float2(1.0, 0.0));
    float c = hash21(i + float2(0.0, 1.0));
    float d = hash21(i + float2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

float fbm(float2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 3; i++) {
        v += a * vnoise(p);
        p = p * 2.03 + float2(1.7, 9.2);
        a *= 0.5;
    }
    return v;
}

half4 main(float2 fragCoord) {
    float minDim = max(min(uRes.x, uRes.y), 1.0);
    float2 uv = (fragCoord - uRes * 0.5) / minDim;

    float2 en = (fragCoord - uRes * 0.5) / max(uRes * 0.49, float2(1.0));
    float vig = 1.0 - smoothstep(0.40, 1.0, length(en));
    if (vig <= 0.001) return half4(0.0);

    float ang = -0.558;
    float ca = cos(ang);
    float sa = sin(ang);
    float2 ruv = float2(uv.x * ca - uv.y * sa, uv.x * sa + uv.y * ca);
    ruv.x -= uDrift * 0.14 + uTime * 0.008;

    float band = exp(-ruv.y * ruv.y * 5.2);
    float n1 = fbm(ruv * 3.1 + float2(0.0, uTime * 0.015));
    float n2 = fbm(ruv * 5.4 - float2(uTime * 0.012, 1.8));
    float nebula = band * smoothstep(0.24, 0.82, n1 * 0.65 + n2 * 0.35);

    float dustLane = smoothstep(0.32, 0.68, n2) * exp(-ruv.y * ruv.y * 18.0) * 0.35;
    float glow = max(nebula - dustLane * 0.45, 0.0);

    float centerDist = length(uv * float2(0.80, 1.15));
    float centerClear = mix(0.65, 1.0, smoothstep(0.10, 0.46, centerDist));

    if (uIsDark > 0.5) {
        float3 indigo = float3(0.220, 0.285, 0.640);
        float3 lavender = float3(0.495, 0.415, 0.820);
        float3 iceBlue = float3(0.510, 0.745, 0.960);
        float3 col = mix(indigo, lavender, n1);
        col = mix(col, iceBlue, clamp(n2 * 0.65, 0.0, 0.7));
        float a = clamp((glow * 0.46 + band * 0.09) * vig * centerClear, 0.0, 0.50);
        return half4(half3(col * a * 1.15), half(a));
    } else {
        float3 sapphire = float3(0.175, 0.255, 0.580);
        float3 orchid = float3(0.440, 0.305, 0.640);
        float3 col = mix(sapphire, orchid, n1);
        float a = clamp((glow * 0.24 + band * 0.05) * vig * centerClear, 0.0, 0.24);
        return half4(half3(col * a), half(a));
    }
}
"""

private const val AURORA_BOREALIS_AGSL = """
uniform float2 uRes;
uniform float uTime;
uniform float uWind;
uniform float uIsDark;
uniform float uPulseAge;

float2 curtainLayer(float2 uv, float phase, float baseY, float amp, float freq, float height, float t) {
    float fold = sin(uv.x * freq + phase + t * 0.30) * amp
               + sin(uv.x * (freq * 1.92) - t * 0.22 + phase * 1.45) * (amp * 0.42);
    float dy = baseY + fold - uv.y;

    // Crisp magnetic lower horizon edge + razor-bright ribbon core
    float lowerEdge = smoothstep(-0.018, 0.010, dy);
    float core = exp(-pow(abs(dy - 0.012) * 30.0, 2.0));
    float upperFade = exp(-max(dy, 0.0) * (1.0 / max(height, 0.05)));

    // Sharp multi-octave vertical magnetic silk filaments
    float rayBase = 0.5 + 0.5 * sin(uv.x * 22.0 + fold * 5.5 + t * 0.85 + phase * 2.1);
    float rayFine = 0.5 + 0.5 * sin(uv.x * 46.0 - fold * 3.8 - t * 0.55 + phase * 1.3);
    float filaments = 0.42 + 0.58 * pow(max(rayBase, 0.0001), 2.2)
                    + 0.34 * pow(max(rayFine, 0.0001), 3.0);

    float body = lowerEdge * upperFade * filaments;
    float edgeGlow = core * (0.58 + 0.42 * pow(max(rayBase, 0.0001), 1.8));
    return float2(body, edgeGlow);
}

half4 main(float2 fragCoord) {
    float minDim = max(min(uRes.x, uRes.y), 1.0);
    float2 uv = (fragCoord - uRes * 0.5) / minDim;

    float2 en = (fragCoord - uRes * 0.5) / max(uRes * 0.495, float2(1.0));
    float vig = 1.0 - smoothstep(0.46, 1.0, length(en));
    if (vig <= 0.001) return half4(0.0);

    float2 p = uv + float2(-uWind * 0.24, 0.0);
    float t = uTime;

    float2 l1 = curtainLayer(p, 0.35,  0.16, 0.095, 2.95, 0.34, t);
    float2 l2 = curtainLayer(p, 2.55,  0.05, 0.112, 2.35, 0.39, t * 0.88 + 1.2);
    float2 l3 = curtainLayer(p, 4.85, -0.05, 0.088, 3.65, 0.31, t * 1.12 + 3.1);

    float pulse = 1.0;
    if (uPulseAge < 1.8) {
        pulse += exp(-uPulseAge * 1.9) * 0.28;
    }

    float heightMix1 = smoothstep(0.18, -0.32, p.y);
    float heightMix2 = smoothstep(0.08, -0.36, p.y);

    // Subtle central breathing room so headline stays crisp without washing out aurora clarity
    float centerDist = length(uv * float2(0.76, 1.22));
    float centerClear = mix(0.72, 1.0, smoothstep(0.09, 0.40, centerDist));

    if (uIsDark > 0.5) {
        float3 emerald = float3(0.133, 1.000, 0.620);    // #22FF9E
        float3 cyan = float3(0.102, 0.878, 0.961);       // #1AE0F5
        float3 violet = float3(0.608, 0.482, 1.000);     // #9B7BFF
        float3 edgePearl = float3(0.720, 1.000, 0.900);

        float3 col1 = mix(emerald, cyan, clamp(heightMix1 * 1.15, 0.0, 1.0));
        col1 = mix(col1, violet, smoothstep(0.42, 0.95, heightMix1));
        float3 col2 = mix(float3(0.160, 0.960, 0.680), violet, smoothstep(0.24, 0.90, heightMix2));
        float3 col3 = mix(cyan, violet, smoothstep(0.16, 0.86, heightMix2));

        float3 col = col1 * (l1.x * 0.78) + col2 * (l2.x * 0.62) + col3 * (l3.x * 0.48);
        col += mix(emerald, edgePearl, 0.45) * l1.y * 0.95;
        col += mix(cyan, edgePearl, 0.40) * l2.y * 0.75;
        col += mix(cyan, violet, 0.35) * l3.y * 0.58;

        float energy = (l1.x * 0.54 + l2.x * 0.40 + l3.x * 0.32 + l1.y * 0.58 + l2.y * 0.44 + l3.y * 0.34) * pulse;
        float a = clamp(energy * vig * centerClear * 0.92, 0.0, 0.90);
        return half4(half3(col * pulse * vig * centerClear), half(a));
    } else {
        // Vivid yet refined crisp emerald-cyan-violet aurora silk on Light #F2F2F7
        float3 glacialEmerald = float3(0.059, 0.663, 0.471);  // #0FA978
        float3 arcticCyan = float3(0.055, 0.584, 0.722);      // #0E95B8
        float3 deepIris = float3(0.388, 0.337, 0.784);        // #6356C8

        float3 col1 = mix(glacialEmerald, arcticCyan, clamp(heightMix1 * 1.15, 0.0, 1.0));
        col1 = mix(col1, deepIris, smoothstep(0.44, 0.95, heightMix1));
        float3 col2 = mix(arcticCyan, deepIris, smoothstep(0.24, 0.90, heightMix2));

        float w1 = l1.x * 0.72 + l1.y * 0.85;
        float w2 = l2.x * 0.56 + l2.y * 0.68;
        float w3 = l3.x * 0.40 + l3.y * 0.52;
        float wsum = max(w1 + w2 + w3, 0.0001);
        float3 col = (col1 * w1 + col2 * w2 + deepIris * w3) / wsum;

        // Slight crisp highlight lift along the razor lower magnetic core
        float edgeLift = clamp((l1.y + l2.y * 0.8 + l3.y * 0.6) * 0.25, 0.0, 0.32);
        col = mix(col, float3(0.84, 1.0, 0.96), edgeLift);

        float energy = (l1.x * 0.48 + l2.x * 0.36 + l3.x * 0.28 + l1.y * 0.62 + l2.y * 0.48 + l3.y * 0.36) * pulse;
        float a = clamp(energy * vig * centerClear * 0.64, 0.0, 0.62);
        return half4(half3(col * a), half(a));
    }
}
"""

private data class StarTrailArc(
    val radiusFrac: Float,
    val baseAngleDeg: Float,
    val arcSweepDeg: Float,
    val angularSpeedDeg: Float,
    val strokeDp: Float,
    val colorIndex: Int,
    val alpha: Float
)

private data class PolarStar(
    val xFrac: Float,
    val yFrac: Float,
    val radiusDp: Float,
    val phase: Float,
    val freq: Float
)

@Composable
private fun NatureLightCanvas(
    style: DeviceOrbStyle,
    isDark: Boolean,
    timeSec: Float,
    surgeAge: Float,
    dragFraction: Float,
    worldDrift: Float,
    modifier: Modifier = Modifier
) {
    val starTrails = remember {
        List(68) { i ->
            val h1 = fracHash(i * 1.73f + 0.29f)
            val h2 = fracHash(i * 3.17f + 0.53f)
            val h3 = fracHash(i * 5.41f + 0.17f)
            StarTrailArc(
                radiusFrac = 0.18f + (i / 68f) * 1.28f + (h1 - 0.5f) * 0.04f,
                baseAngleDeg = -95f + h2 * 135f,
                arcSweepDeg = 10f + h3 * 24f,
                angularSpeedDeg = 1.15f + (1f - h1) * 1.15f,
                strokeDp = 0.8f + h3 * 1.35f,
                colorIndex = i % 5,
                alpha = 0.34f + h2 * 0.56f
            )
        }
    }

    val polarStars = remember {
        List(34) { i ->
            val h1 = fracHash(i * 2.11f + 0.31f)
            val h2 = fracHash(i * 3.83f + 0.67f)
            val h3 = fracHash(i * 6.07f + 0.11f)
            PolarStar(
                xFrac = 0.06f + h1 * 0.88f,
                yFrac = 0.06f + h2 * 0.72f,
                radiusDp = 0.7f + h3 * 1.35f,
                phase = h1 * 6.283f,
                freq = 0.9f + h2 * 1.8f
            )
        }
    }

    val starNebulaShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(STAR_TRAIL_NEBULA_AGSL) }.getOrNull()
        } else null
    }
    val auroraShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(AURORA_BOREALIS_AGSL) }.getOrNull()
        } else null
    }
    val nativePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f) return@Canvas

        when (style) {
            DeviceOrbStyle.AURORA -> {
                val wind = dragFraction * 0.85f + worldDrift * 0.45f
                if (isDark) {
                    drawPolarStars(polarStars, timeSec, wind)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && auroraShader != null) {
                    auroraShader.setFloatUniform("uRes", w, h)
                    auroraShader.setFloatUniform("uTime", timeSec)
                    auroraShader.setFloatUniform("uWind", wind)
                    auroraShader.setFloatUniform("uIsDark", if (isDark) 1f else 0f)
                    auroraShader.setFloatUniform("uPulseAge", surgeAge)
                    drawIntoCanvas { canvas ->
                        nativePaint.shader = auroraShader
                        canvas.nativeCanvas.drawRect(0f, 0f, w, h, nativePaint)
                        nativePaint.shader = null
                    }
                } else {
                    drawAuroraFallback(isDark, timeSec, wind, surgeAge)
                }
            }

            DeviceOrbStyle.STAR_TRAIL -> {
                val arcShift = dragFraction * 0.35f + worldDrift * 0.22f
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && starNebulaShader != null) {
                    starNebulaShader.setFloatUniform("uRes", w, h)
                    starNebulaShader.setFloatUniform("uTime", timeSec)
                    starNebulaShader.setFloatUniform("uDrift", arcShift)
                    starNebulaShader.setFloatUniform("uIsDark", if (isDark) 1f else 0f)
                    drawIntoCanvas { canvas ->
                        nativePaint.shader = starNebulaShader
                        canvas.nativeCanvas.drawRect(0f, 0f, w, h, nativePaint)
                        nativePaint.shader = null
                    }
                } else {
                    drawStarNebulaFallback(isDark, timeSec, arcShift)
                }
                drawStarTrailVault(starTrails, isDark, timeSec, arcShift, surgeAge)
            }

            DeviceOrbStyle.CUSTOM -> Unit
        }
    }
}

private fun DrawScope.drawStarTrailVault(
    trails: List<StarTrailArc>,
    isDark: Boolean,
    timeSec: Float,
    arcShift: Float,
    surgeAge: Float
) {
    val w = size.width
    val h = size.height
    val minDim = min(w, h)
    val pole = Offset(w * 0.10f, h * 1.06f)

    val darkPalette = listOf(
        Color(0xFFBCE3FF),
        Color(0xFFD2C4FF),
        Color(0xFFFFD0DC),
        Color(0xFFFFE4A8),
        Color(0xFFF4F8FF)
    )
    val lightPalette = listOf(
        Color(0xFF285EA8),
        Color(0xFF5A4BA8),
        Color(0xFF9E4E74),
        Color(0xFFA6782D),
        Color(0xFF3E4E6E)
    )
    val palette = if (isDark) darkPalette else lightPalette
    val rotOffset = timeSec * 1.05f + arcShift * 14f

    trails.forEach { trail ->
        val r = minDim * trail.radiusFrac
        val topLeft = Offset(pole.x - r, pole.y - r)
        val arcSize = Size(r * 2f, r * 2f)

        val sweep = trail.arcSweepDeg
        val start = (trail.baseAngleDeg + rotOffset * (0.45f + trail.angularSpeedDeg * 0.3f)) % 360f
        val endRad = ((start + sweep) * PI / 180.0)
        val headX = pole.x + (cos(endRad) * r).toFloat()
        val headY = pole.y + (sin(endRad) * r).toFloat()

        if (headX < -r * 0.2f && headX + r * 0.6f < 0f) return@forEach
        if (headY < -minDim * 0.35f && headY > h + minDim * 0.25f) return@forEach

        val nx = (headX - w * 0.5f) / max(w * 0.52f, 1f)
        val ny = (headY - h * 0.5f) / max(h * 0.52f, 1f)
        val edgeFade = (1f - (sqrt(nx * nx + ny * ny) - 0.58f) / 0.52f).coerceIn(0f, 1f)
        if (edgeFade <= 0.03f) return@forEach

        val baseColor = palette[trail.colorIndex]
        val alpha = trail.alpha * edgeFade * if (isDark) 0.88f else 0.48f
        val strokePx = trail.strokeDp.dp.toPx()

        drawArc(
            color = baseColor.copy(alpha = alpha * 0.24f),
            startAngle = start,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokePx * 0.85f, cap = StrokeCap.Round)
        )
        drawArc(
            color = baseColor.copy(alpha = alpha * 0.62f),
            startAngle = start + sweep * 0.45f,
            sweepAngle = sweep * 0.55f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokePx, cap = StrokeCap.Round)
        )

        if (headX in 0f..w && headY in 0f..h) {
            val headColor = if (isDark) Color.White else baseColor
            drawCircle(
                color = headColor.copy(alpha = (alpha * 1.15f).coerceIn(0f, 0.95f)),
                radius = strokePx * 0.95f,
                center = Offset(headX, headY)
            )
            if (isDark) {
                drawCircle(
                    color = baseColor.copy(alpha = alpha * 0.38f),
                    radius = strokePx * 2.5f,
                    center = Offset(headX, headY)
                )
            }
        }
    }

    if (surgeAge in 0f..1.4f) {
        val p = surgeAge / 1.4f
        val ease = 1f - (1f - p) * (1f - p)
        val sx = w * (0.86f - ease * 0.68f)
        val sy = h * (0.14f + ease * 0.42f)
        val tailLen = minDim * 0.26f * (1f - p * 0.55f)
        val fade = sin(p * PI).toFloat().coerceIn(0f, 1f)
        val head = Offset(sx, sy)
        val tail = Offset(sx + tailLen * 0.84f, sy - tailLen * 0.54f)
        val meteorColor = if (isDark) Color(0xFFD9F0FF) else Color(0xFF3366A8)
        drawLine(
            brush = Brush.linearGradient(
                0f to meteorColor.copy(alpha = fade * if (isDark) 0.92f else 0.55f),
                1f to Color.Transparent,
                start = head,
                end = tail
            ),
            start = head,
            end = tail,
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawCircle(
            color = (if (isDark) Color.White else meteorColor).copy(alpha = fade * 0.9f),
            radius = 2.6.dp.toPx(),
            center = head
        )
    }
}

private fun DrawScope.drawPolarStars(
    stars: List<PolarStar>,
    timeSec: Float,
    wind: Float
) {
    val w = size.width
    val h = size.height
    stars.forEach { s ->
        val px = ((s.xFrac - wind * 0.03f) % 1f + 1f) % 1f
        val py = s.yFrac
        val nx = (px - 0.5f) * 2f
        val ny = (py - 0.5f) * 2f
        val vig = (1f - sqrt(nx * nx + ny * ny) * 0.92f).coerceIn(0f, 1f)
        if (vig <= 0.05f) return@forEach
        val twinkle = 0.35f + 0.65f * (0.5f + 0.5f * sin(timeSec * s.freq + s.phase))
        drawCircle(
            color = Color(0xFFE6F4FF).copy(alpha = vig * twinkle * 0.72f),
            radius = s.radiusDp.dp.toPx(),
            center = Offset(px * w, py * h)
        )
    }
}

// ---------------------------------------------------------------------------
// API 28–32 Pure Canvas Fallbacks (Crisp Layered Ribbons)
// ---------------------------------------------------------------------------

private fun DrawScope.drawStarNebulaFallback(
    isDark: Boolean,
    timeSec: Float,
    arcShift: Float
) {
    val w = size.width
    val h = size.height
    val c1 = if (isDark) Color(0xFF4E5DC4) else Color(0xFF2D4194)
    val c2 = if (isDark) Color(0xFF7E69D1) else Color(0xFF704EA3)
    val shiftX = -arcShift * w * 0.10f + sin(timeSec * 0.18f) * w * 0.03f
    drawCircle(
        brush = Brush.radialGradient(
            0f to c1.copy(alpha = if (isDark) 0.24f else 0.12f),
            1f to Color.Transparent,
            center = Offset(w * 0.38f + shiftX, h * 0.62f),
            radius = min(w, h) * 0.58f
        ),
        radius = min(w, h) * 0.58f,
        center = Offset(w * 0.38f + shiftX, h * 0.62f)
    )
    drawCircle(
        brush = Brush.radialGradient(
            0f to c2.copy(alpha = if (isDark) 0.20f else 0.10f),
            1f to Color.Transparent,
            center = Offset(w * 0.66f + shiftX, h * 0.36f),
            radius = min(w, h) * 0.52f
        ),
        radius = min(w, h) * 0.52f,
        center = Offset(w * 0.66f + shiftX, h * 0.36f)
    )
}

private fun DrawScope.drawAuroraFallback(
    isDark: Boolean,
    timeSec: Float,
    wind: Float,
    surgeAge: Float
) {
    val w = size.width
    val h = size.height
    val emerald = if (isDark) Color(0xFF22FF9E) else Color(0xFF0FA978)
    val cyan = if (isDark) Color(0xFF1AE0F5) else Color(0xFF0E95B8)
    val violet = if (isDark) Color(0xFF9B7BFF) else Color(0xFF6356C8)
    val pulse = if (surgeAge in 0f..1.8f) 1f + exp(-surgeAge * 1.9f) * 0.25f else 1f
    val alphaScale = (if (isDark) 0.52f else 0.34f) * pulse

    val layers = listOf(
        Triple(0.64f, emerald, 0.35f),
        Triple(0.54f, cyan, 2.55f),
        Triple(0.45f, violet, 4.85f)
    )
    val steps = 28
    layers.forEachIndexed { idx, (baseYFrac, color, phase) ->
        val path = Path()
        val ridgePath = Path()
        for (i in 0..steps) {
            val u = i.toFloat() / steps
            val x = u * w
            val nx = (u - 0.5f) * 2f
            val env = (1f - nx * nx * 0.85f).coerceIn(0f, 1f)
            val fold = sin(u * 6.2f + phase + timeSec * 0.30f - wind * 0.8f) * 0.09f +
                sin(u * 12.1f - timeSec * 0.22f + phase) * 0.035f
            val y = (baseYFrac + fold) * h
            if (i == 0) {
                ridgePath.moveTo(x, y)
                path.moveTo(x, y)
            } else {
                ridgePath.lineTo(x, y)
                path.lineTo(x, y)
            }
            if (i in 2 until steps && i % 2 == 0 && env > 0.2f) {
                val rayH = h * (0.20f + 0.14f * (0.5f + 0.5f * sin(u * 19f + timeSec * 0.9f + phase))) * env
                drawLine(
                    brush = Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.78f to color.copy(alpha = alphaScale * 0.48f * env),
                        1f to color.copy(alpha = alphaScale * 0.82f * env),
                        startY = y - rayH,
                        endY = y
                    ),
                    start = Offset(x, y - rayH),
                    end = Offset(x, y),
                    strokeWidth = (2.2f + (2 - idx) * 0.7f).dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
        drawPath(
            path = ridgePath,
            color = color.copy(alpha = (alphaScale * 0.95f).coerceIn(0f, 0.88f)),
            style = Stroke(width = (3.2f - idx * 0.4f).dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

private fun fracHash(seed: Float): Float {
    val s = sin(seed * 12.9898f) * 43758.5453f
    return s - floor(s)
}

// ---------------------------------------------------------------------------
// Custom Silent Video Player (Only used by DeviceOrbStyle.CUSTOM)
// ---------------------------------------------------------------------------

@Composable
private fun HeroSilentVideoView(
    filePath: String,
    dragFraction: Float,
    modifier: Modifier = Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var textureRef by remember { mutableStateOf<TextureView?>(null) }
    var playerRef by remember { mutableStateOf<MediaPlayer?>(null) }
    var surfaceRef by remember { mutableStateOf<Surface?>(null) }
    var videoW by remember { mutableStateOf(0) }
    var videoH by remember { mutableStateOf(0) }

    fun applyParallaxCrop(tv: TextureView, vw: Int, vh: Int, drag: Float) {
        val viewW = tv.width
        val viewH = tv.height
        if (viewW <= 0 || viewH <= 0 || vw <= 0 || vh <= 0) return

        val viewRatio = viewW.toFloat() / viewH.toFloat()
        val videoRatio = vw.toFloat() / vh.toFloat()
        val baseZoom = 1.24f
        val scaleX = (if (videoRatio > viewRatio) videoRatio / viewRatio else 1f) * baseZoom
        val scaleY = (if (videoRatio < viewRatio) viewRatio / videoRatio else 1f) * baseZoom
        val panX = drag * viewW * 0.09f

        val m = Matrix()
        m.setScale(scaleX, scaleY, viewW / 2f, viewH / 2f)
        m.postTranslate(panX, 0f)
        tv.setTransform(m)
    }

    fun releasePlayer() {
        runCatching { playerRef?.stop() }
        runCatching { playerRef?.release() }
        playerRef = null
        runCatching { surfaceRef?.release() }
        surfaceRef = null
    }

    textureRef?.let { tv ->
        applyParallaxCrop(tv, videoW, videoH, dragFraction)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> runCatching { playerRef?.pause() }
                Lifecycle.Event.ON_RESUME -> runCatching {
                    val p = playerRef
                    if (p != null && !p.isPlaying) p.start()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            releasePlayer()
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            TextureView(ctx).apply {
                isOpaque = false
                textureRef = this
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                        releasePlayer()
                        val surf = Surface(st)
                        surfaceRef = surf
                        val mp = MediaPlayer()
                        playerRef = mp
                        runCatching {
                            mp.setDataSource(filePath)
                            mp.setSurface(surf)
                            mp.isLooping = true
                            mp.setVolume(0f, 0f)
                            mp.setOnVideoSizeChangedListener { _, vw, vh ->
                                videoW = vw
                                videoH = vh
                                applyParallaxCrop(this@apply, vw, vh, dragFraction)
                            }
                            mp.setOnPreparedListener { player ->
                                videoW = player.videoWidth
                                videoH = player.videoHeight
                                applyParallaxCrop(this@apply, videoW, videoH, dragFraction)
                                player.start()
                            }
                            mp.prepareAsync()
                        }.onFailure {
                            releasePlayer()
                        }
                    }

                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                        applyParallaxCrop(this@apply, videoW, videoH, dragFraction)
                    }

                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                        releasePlayer()
                        return true
                    }

                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                }
            }
        },
        update = { tv ->
            textureRef = tv
            applyParallaxCrop(tv, videoW, videoH, dragFraction)
        }
    )
}
