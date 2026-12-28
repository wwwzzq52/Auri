package com.example.calmbuds.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.calmbuds.data.WeatherIconKind
import com.example.calmbuds.data.WeatherUiState
import com.example.calmbuds.ui.theme.CalmColors
import kotlin.math.cos
import kotlin.math.sin

/**
 * Apple-minimalist compact live weather header placed in the top-left of the Today screen.
 */
@Composable
fun TopLeftWeatherHeader(
    weather: WeatherUiState,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val context = LocalContext.current

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                performButtonHaptic(view, context, strong = false)
                onRefresh()
            }
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        WeatherSymbolIcon(kind = weather.iconKind, size = 28.dp)

        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            if (weather.hasData) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "${weather.temperatureC}°",
                        color = CalmColors.TextPrimary,
                        fontSize = 23.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.5).sp
                    )
                    Text(
                        text = weather.conditionText,
                        color = CalmColors.TextPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(bottom = 2.dp)
                    )
                }
                Text(
                    text = buildString {
                        if (weather.isApproximateLocation) {
                            if (weather.city.isNotBlank()) {
                                append(weather.city)
                                append(" · 点此精准定位")
                            } else {
                                append("点此开启精准定位")
                            }
                        } else {
                            if (weather.city.isNotBlank()) {
                                append(weather.city)
                                append(" · ")
                            }
                            append("${weather.minTempC}° / ${weather.maxTempC}°")
                        }
                    },
                    color = CalmColors.TextSecondary,
                    fontSize = 11.5.sp
                )
            } else {
                Text(
                    text = if (weather.isLoading) "正在获取天气…" else weather.conditionText,
                    color = CalmColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "轻点刷新今日天气",
                    color = CalmColors.TextSecondary,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
fun WeatherSymbolIcon(
    kind: WeatherIconKind,
    size: Dp = 28.dp
) {
    val sunColor = Color(0xFFFFA726)
    val cloudColor = if (CalmColors.isDark) Color(0xFFDDE5F0) else Color(0xFF7B8FA8)
    val rainColor = CalmColors.AccentBlue

    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height

        fun drawSun(cx: Float, cy: Float, r: Float) {
            drawCircle(color = sunColor, radius = r, center = Offset(cx, cy))
            for (i in 0 until 8) {
                val rad = Math.toRadians(i * 45.0)
                val p1 = Offset(cx + (r * 1.38f * cos(rad)).toFloat(), cy + (r * 1.38f * sin(rad)).toFloat())
                val p2 = Offset(cx + (r * 1.85f * cos(rad)).toFloat(), cy + (r * 1.85f * sin(rad)).toFloat())
                drawLine(sunColor, p1, p2, strokeWidth = 1.6.dp.toPx(), cap = StrokeCap.Round)
            }
        }

        fun drawCloud(cx: Float, cy: Float, scale: Float) {
            val baseR = w * 0.21f * scale
            drawCircle(cloudColor, radius = baseR, center = Offset(cx - baseR * 0.72f, cy + baseR * 0.16f))
            drawCircle(cloudColor, radius = baseR * 1.18f, center = Offset(cx, cy - baseR * 0.12f))
            drawCircle(cloudColor, radius = baseR * 0.90f, center = Offset(cx + baseR * 0.85f, cy + baseR * 0.18f))
            drawLine(
                color = cloudColor,
                start = Offset(cx - baseR * 0.78f, cy + baseR * 0.76f),
                end = Offset(cx + baseR * 0.90f, cy + baseR * 0.76f),
                strokeWidth = baseR * 0.82f,
                cap = StrokeCap.Round
            )
        }

        when (kind) {
            WeatherIconKind.SUNNY -> drawSun(w * 0.5f, h * 0.5f, w * 0.22f)
            WeatherIconKind.PARTLY_CLOUDY -> {
                drawSun(w * 0.62f, h * 0.36f, w * 0.16f)
                drawCloud(w * 0.45f, h * 0.60f, 0.95f)
            }
            WeatherIconKind.CLOUDY -> drawCloud(w * 0.50f, h * 0.54f, 1.08f)
            WeatherIconKind.FOG -> {
                drawCloud(w * 0.50f, h * 0.44f, 0.90f)
                val sw = 1.8.dp.toPx()
                drawLine(cloudColor.copy(alpha = 0.7f), Offset(w * 0.20f, h * 0.74f), Offset(w * 0.80f, h * 0.74f), sw, StrokeCap.Round)
                drawLine(cloudColor.copy(alpha = 0.5f), Offset(w * 0.28f, h * 0.88f), Offset(w * 0.72f, h * 0.88f), sw, StrokeCap.Round)
            }
            WeatherIconKind.RAIN -> {
                drawCloud(w * 0.50f, h * 0.40f, 0.94f)
                val sw = 1.8.dp.toPx()
                for (dx in listOf(0.32f, 0.50f, 0.68f)) {
                    drawLine(rainColor, Offset(w * dx, h * 0.68f), Offset(w * (dx - 0.05f), h * 0.88f), sw, StrokeCap.Round)
                }
            }
            WeatherIconKind.STORM -> {
                drawCloud(w * 0.50f, h * 0.38f, 0.94f)
                val bolt = Path().apply {
                    moveTo(w * 0.53f, h * 0.58f)
                    lineTo(w * 0.42f, h * 0.76f)
                    lineTo(w * 0.52f, h * 0.76f)
                    lineTo(w * 0.46f, h * 0.94f)
                }
                drawPath(bolt, color = sunColor, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
            }
            WeatherIconKind.SNOW -> {
                drawCloud(w * 0.50f, h * 0.40f, 0.94f)
                for (dx in listOf(0.33f, 0.50f, 0.67f)) {
                    drawCircle(rainColor, radius = 2.dp.toPx(), center = Offset(w * dx, h * 0.80f))
                }
            }
        }
    }
}
