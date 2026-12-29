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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Curated Devices tab hero nature light-art styles:
 * - 涟漪 (RIPPLE): 林间涟漪之静 — frameless capillary raindrop waves + dappled canopy sunlight + floating golden pollen
 * - 星轨 (STAR_TRAIL): 深空星轨之慢 — frameless diagonal Milky Way nebula + 68 concentric star-trail arcs + shooting star
 * - 极光 (AURORA): 极地极光之幻 — frameless triple sinusoidal emerald-cyan-violet silk curtains + ray striations
 * - 自定义 (CUSTOM): user-selected muted <=12s video or EXIF-oriented image inside a sleek glass portal
 */
enum class DeviceOrbStyle(val label: String, val tagline: String) {
    RIPPLE("涟漪", "林间涟漪之静"),
    STAR_TRAIL("星轨", "深空星轨之慢"),
    AURORA("极光", "极地极光之幻"),
    CUSTOM("自定义", "自定义光效动画")
}

object DeviceOrbStyleStore {
    private const val PREFS = "calmbuds_prefs"
    private const val KEY = "device_orb_style"

    private val _style = MutableStateFlow(DeviceOrbStyle.RIPPLE)
    val style: StateFlow<DeviceOrbStyle> = _style.asStateFlow()

    fun init(context: Context) {
        val saved = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, DeviceOrbStyle.RIPPLE.name)
        _style.value = when (saved) {
            "PORCELAIN_RIPPLE", "RIPPLE" -> DeviceOrbStyle.RIPPLE
            "ACOUSTIC_ORBIT", "STAR_TRAIL" -> DeviceOrbStyle.STAR_TRAIL
            "AURORA_SILK", "AURORA" -> DeviceOrbStyle.AURORA
            "LIQUID_PRISM", "CUSTOM" -> DeviceOrbStyle.CUSTOM
            else -> DeviceOrbStyle.RIPPLE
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
 *
 * Only `CUSTOM` (when the user supplies media) uses a glass rounded portal frame; the 3 nature
 * modes bleed seamlessly into Light (#F2F2F7) and Dark (#080A10) themes with elliptical edge
 * vignettes and a calm central clearing behind the duration headline.
 */
@Composable
fun AuroraEnergyOrbContainer(
    surgeTrigger: Int,
    style: DeviceOrbStyle = DeviceOrbStyle.RIPPLE,
    dragFraction: Float = 0f,
    worldDrift: Float = 0f,
    onPickCustomMedia: () -> Unit = {},
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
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

    // Shared smooth animation clock for the 3 procedural nature worlds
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
        // Frameless atmospheric canvas — NO dark box, NO shadow card, NO hard border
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
                // Empty custom state: refined frosted prompt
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
// Frameless AGSL (API 33+) + Procedural Canvas Fallbacks (API 28–32)
// ---------------------------------------------------------------------------

private const val RIPPLE_NATURE_AGSL = """
uniform float2 uRes;
uniform float uTime;
uniform float uPan;
uniform float uIsDark;
uniform float uBurstAge;

float wavePacket(float r, float age, float freq, float speed) {
    float front = age * speed;
    float env = exp(-pow(abs(r - front) * 3.1, 2.0));
    float fade = exp(-age * 0.44) * smoothstep(0.0, 0.22, age);
    return sin((r - front) * freq) * env * fade;
}

float waveSlope(float r, float age, float freq, float speed) {
    float front = age * speed;
    float d = r - front;
    float env = exp(-pow(abs(d) * 3.1, 2.0));
    float fade = exp(-age * 0.44) * smoothstep(0.0, 0.22, age);
    float cosTerm = cos(d * freq) * freq;
    float envDeriv = -2.0 * d * 9.61 * sin(d * freq);
    return (cosTerm + envDeriv * 0.28) * env * fade;
}

half4 main(float2 fragCoord) {
    float minDim = max(min(uRes.x, uRes.y), 1.0);
    float2 uv = (fragCoord - uRes * 0.5) / minDim;

    // Smooth elliptical edge vignette so light art melts into page background with zero hard border
    float2 en = (fragCoord - uRes * 0.5) / max(uRes * 0.49, float2(1.0));
    float vig = 1.0 - smoothstep(0.42, 1.0, length(en));
    if (vig <= 0.001) return half4(0.0);

    // Gentle drift from card stack swipe
    float2 p = uv + float2(-uPan * 0.30, 0.0);

    // Two gentle raindrop cycles staggered across a ~7.5s stillness rhythm
    float cycleA = mod(uTime, 7.5);
    float cycleB = mod(uTime + 3.85, 7.5);
    float2 cA = float2(-0.14 + sin(floor(uTime / 7.5) * 2.13) * 0.16, 0.04 + cos(floor(uTime / 7.5) * 1.47) * 0.09);
    float2 cB = float2(0.18 + cos(floor((uTime + 3.85) / 7.5) * 1.71) * 0.14, -0.06 + sin(floor((uTime + 3.85) / 7.5) * 2.29) * 0.08);

    float rA = length(p - cA) + 0.0005;
    float rB = length(p - cB) + 0.0005;

    float h = 0.0;
    float2 grad = float2(0.0);

    float sA = waveSlope(rA, cycleA, 32.0, 0.20);
    h += wavePacket(rA, cycleA, 32.0, 0.20);
    grad += ((p - cA) / rA) * sA;

    float sB = waveSlope(rB, cycleB, 28.0, 0.17) * 0.72;
    h += wavePacket(rB, cycleB, 28.0, 0.17) * 0.72;
    grad += ((p - cB) / rB) * sB;

    // Instant fresh drop ripple when switching device cards
    if (uBurstAge < 4.5) {
        float2 cC = float2(0.0, 0.02);
        float rC = length(p - cC) + 0.0005;
        float sC = waveSlope(rC, uBurstAge, 34.0, 0.26) * 0.85;
        h += wavePacket(rC, uBurstAge, 34.0, 0.26) * 0.85;
        grad += ((p - cC) / rC) * sC;
    }

    // Subtle harmonic water breathing
    float calm = sin(p.x * 5.2 + uTime * 0.42) * cos(p.y * 4.6 - uTime * 0.35) * 0.06;
    float3 normal = normalize(float3(-grad.x * 0.048, -grad.y * 0.048, 1.0));
    float3 lightDir = normalize(float3(0.55, -0.58, 0.60));
    float spec = pow(max(dot(normal, lightDir), 0.0), 18.0);
    float crest = smoothstep(0.04, 0.42, h + calm);
    float trough = smoothstep(0.05, 0.48, -h);

    // Dappled warm sunlight canopy bokeh in upper-right
    float dBokeh1 = length(p - float2(0.46 + sin(uTime * 0.23) * 0.05, -0.26 + cos(uTime * 0.19) * 0.03));
    float dBokeh2 = length(p - float2(0.24 + cos(uTime * 0.21) * 0.04, -0.34 + sin(uTime * 0.25) * 0.03));
    float canopy = exp(-dBokeh1 * dBokeh1 * 6.5) * 0.52 + exp(-dBokeh2 * dBokeh2 * 9.5) * 0.36;

    // Gentle calm central clearing for crisp duration headline readability
    float centerDist = length(uv * float2(0.78, 1.15));
    float centerClear = mix(0.62, 1.0, smoothstep(0.10, 0.48, centerDist));

    // Ambient pond halo
    float pondGlow = exp(-length(p * float2(0.78, 1.08)) * 1.9);

    if (uIsDark > 0.5) {
        float3 deepJade = float3(0.043, 0.365, 0.290);     // #0B5D4A
        float3 emeraldMid = float3(0.085, 0.540, 0.455);
        float3 silverMint = float3(0.620, 0.941, 0.847);   // #9EF0D8
        float3 warmSun = float3(1.000, 0.878, 0.541);      // #FFE08A

        float3 col = deepJade * (0.48 * pondGlow + trough * 0.42);
        col += emeraldMid * (crest * 0.58 + 0.14 * pondGlow);
        col += silverMint * (spec * 0.72 + crest * 0.18);
        col += warmSun * canopy * 0.28;

        float alpha = clamp((pondGlow * 0.36 + crest * 0.32 + trough * 0.20 + spec * 0.42 + canopy * 0.22) * vig * centerClear, 0.0, 0.84);
        return half4(half3(col * vig * centerClear), half(alpha));
    } else {
        // Soft Song-celadon watercolor jade/aqua on Light #F2F2F7
        float3 celadon = float3(0.118, 0.525, 0.459);      // refined muted jade
        float3 mistAqua = float3(0.240, 0.695, 0.640);
        float3 pearlRim = float3(0.950, 0.990, 0.975);
        float3 amberMist = float3(0.945, 0.795, 0.440);

        float3 col = celadon * (0.42 * pondGlow + trough * 0.36);
        col = mix(col, mistAqua, clamp(crest * 0.78, 0.0, 1.0));
        col = mix(col, pearlRim, clamp(spec * 0.65, 0.0, 0.72));
        col = mix(col, amberMist, clamp(canopy * 0.42, 0.0, 0.40));

        float alpha = clamp((pondGlow * 0.20 + crest * 0.26 + trough * 0.18 + spec * 0.24 + canopy * 0.16) * vig * centerClear, 0.0, 0.44);
        return half4(half3(col * alpha), half(alpha));
    }
}
"""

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

    // ~32 deg tilted diagonal Milky Way band drifting slowly with swipe inertia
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

    // Calm center clearing behind typography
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

float curtain(float2 uv, float phase, float baseY, float amp, float freq, float height, float t) {
    float fold = sin(uv.x * freq + phase + t * 0.28) * amp
               + sin(uv.x * (freq * 1.85) - t * 0.19 + phase * 1.4) * (amp * 0.38);
    float dy = baseY + fold - uv.y;
    // Sharp luminous lower magnetic edge, long ethereal upward plume fade
    float lowerEdge = smoothstep(-0.045, 0.025, dy);
    float upperFade = exp(-max(dy, 0.0) * (1.0 / max(height, 0.05)));
    // Vertical magnetic ray striations
    float rays = 0.65 + 0.35 * sin(uv.x * 16.0 + fold * 4.0 + t * 0.9 + phase * 2.1);
    float fineRays = 0.80 + 0.20 * sin(uv.x * 34.0 - t * 0.6 + phase);
    return lowerEdge * upperFade * rays * fineRays;
}

half4 main(float2 fragCoord) {
    float minDim = max(min(uRes.x, uRes.y), 1.0);
    float2 uv = (fragCoord - uRes * 0.5) / minDim;

    float2 en = (fragCoord - uRes * 0.5) / max(uRes * 0.49, float2(1.0));
    float vig = 1.0 - smoothstep(0.42, 1.0, length(en));
    if (vig <= 0.001) return half4(0.0);

    // Apply horizontal swipe wind drift smoothly
    float2 p = uv + float2(-uWind * 0.24, 0.0);
    float t = uTime;

    float c1 = curtain(p, 0.4,  0.14, 0.095, 2.9, 0.34, t);
    float c2 = curtain(p, 2.6,  0.04, 0.115, 2.3, 0.40, t * 0.86 + 1.2);
    float c3 = curtain(p, 4.9, -0.05, 0.085, 3.6, 0.32, t * 1.08 + 3.1);

    // Gentle card-switch shimmer wave
    float pulse = 1.0;
    if (uPulseAge < 1.8) {
        pulse += exp(-uPulseAge * 1.9) * 0.26;
    }

    float heightMix1 = smoothstep(0.20, -0.34, p.y);
    float heightMix2 = smoothstep(0.10, -0.38, p.y);

    // Calm center clearing behind typography
    float centerDist = length(uv * float2(0.76, 1.18));
    float centerClear = mix(0.66, 1.0, smoothstep(0.10, 0.44, centerDist));

    if (uIsDark > 0.5) {
        float3 emerald = float3(0.063, 0.910, 0.541);    // #10E88A
        float3 cyan = float3(0.133, 0.827, 0.933);       // #22D3EE
        float3 violet = float3(0.506, 0.549, 0.973);     // #818CF8

        float3 col1 = mix(emerald, cyan, clamp(heightMix1 * 1.1, 0.0, 1.0));
        col1 = mix(col1, violet, smoothstep(0.42, 0.95, heightMix1));
        float3 col2 = mix(float3(0.133, 0.898, 0.608), violet, smoothstep(0.25, 0.92, heightMix2));
        float3 col3 = mix(cyan, violet, smoothstep(0.18, 0.88, heightMix2));

        float3 col = col1 * c1 * 0.72 + col2 * c2 * 0.56 + col3 * c3 * 0.44;
        float energy = clamp((c1 * 0.56 + c2 * 0.42 + c3 * 0.34) * pulse, 0.0, 1.0);
        float a = clamp(energy * vig * centerClear * 0.86, 0.0, 0.82);
        return half4(half3(col * pulse * vig * centerClear), half(a));
    } else {
        // Translucent glacial emerald-mint & sky-aquamarine watercolor silk on Light #F2F2F7
        float3 glacialMint = float3(0.086, 0.680, 0.515);
        float3 skyAqua = float3(0.115, 0.610, 0.745);
        float3 irisMist = float3(0.435, 0.420, 0.785);

        float3 col1 = mix(glacialMint, skyAqua, clamp(heightMix1 * 1.1, 0.0, 1.0));
        col1 = mix(col1, irisMist, smoothstep(0.48, 0.95, heightMix1));
        float3 col2 = mix(skyAqua, irisMist, smoothstep(0.28, 0.92, heightMix2));

        float wsum = max(c1 * 0.65 + c2 * 0.50 + c3 * 0.35, 0.0001);
        float3 col = (col1 * c1 * 0.65 + col2 * c2 * 0.50 + irisMist * c3 * 0.35) / wsum;
        float energy = clamp((c1 * 0.46 + c2 * 0.34 + c3 * 0.28) * pulse, 0.0, 1.0);
        float a = clamp(energy * vig * centerClear * 0.50, 0.0, 0.46);
        return half4(half3(col * a), half(a));
    }
}
"""

private data class PollenMote(
    val xFrac: Float,
    val yFrac: Float,
    val radiusDp: Float,
    val speedX: Float,
    val speedY: Float,
    val phase: Float,
    val alpha: Float
)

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
    // Deterministic particle/star sets so frames stay silky & zero-allocation
    val pollenMotes = remember {
        List(14) { i ->
            val s1 = fracHash(i * 1.37f + 0.13f)
            val s2 = fracHash(i * 2.91f + 0.71f)
            val s3 = fracHash(i * 4.13f + 0.47f)
            PollenMote(
                xFrac = 0.14f + s1 * 0.74f,
                yFrac = 0.12f + s2 * 0.72f,
                radiusDp = 1.4f + s3 * 2.1f,
                speedX = (s2 - 0.45f) * 0.018f,
                speedY = -0.008f - s3 * 0.012f,
                phase = s1 * 6.283f,
                alpha = 0.25f + s3 * 0.45f
            )
        }
    }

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
        List(32) { i ->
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

    val rippleShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(RIPPLE_NATURE_AGSL) }.getOrNull()
        } else null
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
            DeviceOrbStyle.RIPPLE -> {
                val pan = dragFraction * 0.48f + worldDrift * 0.25f
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && rippleShader != null) {
                    rippleShader.setFloatUniform("uRes", w, h)
                    rippleShader.setFloatUniform("uTime", timeSec)
                    rippleShader.setFloatUniform("uPan", pan)
                    rippleShader.setFloatUniform("uIsDark", if (isDark) 1f else 0f)
                    rippleShader.setFloatUniform("uBurstAge", surgeAge)
                    drawIntoCanvas { canvas ->
                        nativePaint.shader = rippleShader
                        canvas.nativeCanvas.drawRect(0f, 0f, w, h, nativePaint)
                        nativePaint.shader = null
                    }
                } else {
                    drawRippleFallback(isDark, timeSec, surgeAge, pan)
                }
                drawGoldenPollen(pollenMotes, isDark, timeSec, pan)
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

            DeviceOrbStyle.CUSTOM -> Unit
        }
    }
}

private fun DrawScope.drawGoldenPollen(
    motes: List<PollenMote>,
    isDark: Boolean,
    timeSec: Float,
    pan: Float
) {
    val w = size.width
    val h = size.height
    val baseColor = if (isDark) Color(0xFFFFE08A) else Color(0xFFB88628)
    motes.forEach { m ->
        val px = ((m.xFrac + timeSec * m.speedX - pan * 0.14f) % 1f + 1f) % 1f
        val py = ((m.yFrac + timeSec * m.speedY + sin(timeSec * 0.5f + m.phase) * 0.018f) % 1f + 1f) % 1f
        val dx = (px - 0.5f) * 2f
        val dy = (py - 0.5f) * 2f
        val vig = (1f - sqrt(dx * dx + dy * dy)).coerceIn(0f, 1f)
        if (vig <= 0.05f) return@forEach
        val twinkle = 0.55f + 0.45f * sin(timeSec * 1.15f + m.phase)
        val a = (m.alpha * vig * twinkle * if (isDark) 0.72f else 0.34f).coerceIn(0f, 0.75f)
        val r = m.radiusDp.dp.toPx()
        val pos = Offset(px * w, py * h)
        drawCircle(
            brush = Brush.radialGradient(
                0f to baseColor.copy(alpha = a),
                0.55f to baseColor.copy(alpha = a * 0.35f),
                1f to Color.Transparent,
                center = pos,
                radius = r * 2.8f
            ),
            radius = r * 2.8f,
            center = pos
        )
        drawCircle(
            color = (if (isDark) Color(0xFFFFF7D6) else Color(0xFFD9A441)).copy(alpha = a * 0.85f),
            radius = r * 0.75f,
            center = pos
        )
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
    // Off-center bottom-left celestial pole matching dramatic deep-sky curvature
    val pole = Offset(w * 0.10f, h * 1.06f)

    val darkPalette = listOf(
        Color(0xFFBCE3FF), // ice-blue
        Color(0xFFD2C4FF), // lavender-violet
        Color(0xFFFFD0DC), // pale rose
        Color(0xFFFFE4A8), // warm gold
        Color(0xFFF4F8FF)  // crisp starlight white
    )
    val lightPalette = listOf(
        Color(0xFF285EA8), // deep sapphire ink
        Color(0xFF5A4BA8), // soft indigo ink
        Color(0xFF9E4E74), // dusty orchid ink
        Color(0xFFA6782D), // warm amber ink
        Color(0xFF3E4E6E)  // slate twilight ink
    )
    val palette = if (isDark) darkPalette else lightPalette

    val rotOffset = timeSec * 1.05f + arcShift * 14f

    trails.forEach { trail ->
        val r = minDim * trail.radiusFrac
        val topLeft = Offset(pole.x - r, pole.y - r)
        val arcSize = Size(r * 2f, r * 2f)

        val sweep = trail.arcSweepDeg
        val start = (trail.baseAngleDeg + rotOffset * (0.45f + trail.angularSpeedDeg * 0.3f)) % 360f
        // Normalize head angle onto [0, 360) for smooth endpoint glint
        val endRad = ((start + sweep) * PI / 180.0)
        val headX = pole.x + (cos(endRad) * r).toFloat()
        val headY = pole.y + (sin(endRad) * r).toFloat()

        // Skip arcs whose leading star is far outside viewport bounds
        if (headX < -r * 0.2f && headX + r * 0.6f < 0f) return@forEach
        if (headY < -minDim * 0.35f && headY > h + minDim * 0.25f) return@forEach

        // Soft elliptical vignette fade near top/side edges
        val nx = (headX - w * 0.5f) / max(w * 0.52f, 1f)
        val ny = (headY - h * 0.5f) / max(h * 0.52f, 1f)
        val edgeFade = (1f - (sqrt(nx * nx + ny * ny) - 0.58f) / 0.52f).coerceIn(0f, 1f)
        if (edgeFade <= 0.03f) return@forEach

        val baseColor = palette[trail.colorIndex]
        val alpha = trail.alpha * edgeFade * if (isDark) 0.88f else 0.48f
        val strokePx = trail.strokeDp.dp.toPx()

        // Approximate graceful fading tail with 2 layered arcs (zero SweepGradient rotation artifacts)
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

        // Crisp luminous star pinpoint at arc head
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

    // Delicate silver-blue shooting star gliding diagonally across on card switch (`surgeTrigger`)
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
            color = Color(0xFFE6F4FF).copy(alpha = vig * twinkle * 0.68f),
            radius = s.radiusDp.dp.toPx(),
            center = Offset(px * w, py * h)
        )
    }
}

// ---------------------------------------------------------------------------
// API 28–32 Pure Canvas Fallbacks (Matching Palette & Frameless Aesthetic)
// ---------------------------------------------------------------------------

private fun DrawScope.drawRippleFallback(
    isDark: Boolean,
    timeSec: Float,
    surgeAge: Float,
    pan: Float
) {
    val w = size.width
    val h = size.height
    val minDim = min(w, h)
    val base = if (isDark) Color(0xFF0B5D4A) else Color(0xFF1E8675)
    val crest = if (isDark) Color(0xFF9EF0D8) else Color(0xFF3DB1A3)
    val sun = if (isDark) Color(0xFFFFE08A) else Color(0xFFF1CB70)

    val center = Offset(w * 0.5f - pan * minDim * 0.22f, h * 0.5f)
    drawCircle(
        brush = Brush.radialGradient(
            0f to base.copy(alpha = if (isDark) 0.32f else 0.16f),
            1f to Color.Transparent,
            center = center,
            radius = minDim * 0.62f
        ),
        radius = minDim * 0.62f,
        center = center
    )

    // Warm upper-right dappled canopy glow
    val bokehPos = Offset(w * 0.72f - pan * minDim * 0.12f, h * 0.24f)
    drawCircle(
        brush = Brush.radialGradient(
            0f to sun.copy(alpha = if (isDark) 0.18f else 0.14f),
            1f to Color.Transparent,
            center = bokehPos,
            radius = minDim * 0.36f
        ),
        radius = minDim * 0.36f,
        center = bokehPos
    )

    // Concentric fading raindrop rings
    repeat(3) { i ->
        val cycle = ((timeSec + i * 2.5f) % 7.5f) / 7.5f
        val r = minDim * (0.08f + cycle * 0.52f)
        val a = (1f - cycle) * sin(cycle * PI).toFloat().coerceIn(0f, 1f) * if (isDark) 0.45f else 0.30f
        drawCircle(
            color = crest.copy(alpha = a),
            radius = r,
            center = center,
            style = Stroke(width = 1.6.dp.toPx())
        )
    }

    if (surgeAge in 0f..3.2f) {
        val p = surgeAge / 3.2f
        drawCircle(
            color = crest.copy(alpha = (1f - p) * if (isDark) 0.55f else 0.35f),
            radius = minDim * (0.06f + p * 0.48f),
            center = Offset(w * 0.5f, h * 0.5f),
            style = Stroke(width = 2.dp.toPx())
        )
    }
}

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
    val emerald = if (isDark) Color(0xFF10E88A) else Color(0xFF16AD83)
    val cyan = if (isDark) Color(0xFF22D3EE) else Color(0xFF1D9CBE)
    val violet = if (isDark) Color(0xFF818CF8) else Color(0xFF6F6BC8)
    val pulse = if (surgeAge in 0f..1.8f) 1f + exp(-surgeAge * 1.9f) * 0.25f else 1f
    val alphaScale = (if (isDark) 0.34f else 0.20f) * pulse

    listOf(
        Triple(0.30f, emerald, 0.0f),
        Triple(0.52f, cyan, 1.9f),
        Triple(0.72f, violet, 3.6f)
    ).forEach { (baseX, color, phase) ->
        val cx = (baseX + sin(timeSec * 0.32f + phase) * 0.07f - wind * 0.14f) * w
        val cy = (0.44f + cos(timeSec * 0.27f + phase) * 0.06f) * h
        drawOval(
            brush = Brush.radialGradient(
                0f to color.copy(alpha = alphaScale),
                1f to Color.Transparent,
                center = Offset(cx, cy),
                radius = min(w, h) * 0.44f
            ),
            topLeft = Offset(cx - min(w, h) * 0.30f, cy - min(w, h) * 0.48f),
            size = Size(min(w, h) * 0.60f, min(w, h) * 0.96f)
        )
    }
}

private fun fracHash(seed: Float): Float {
    val s = sin(seed * 12.9898f) * 43758.5453f
    return s - kotlin.math.floor(s)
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
