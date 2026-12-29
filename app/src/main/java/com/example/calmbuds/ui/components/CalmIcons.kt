package com.example.calmbuds.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.calmbuds.model.DeviceIconType
import com.example.calmbuds.ui.theme.CalmColors
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun TodayGridIcon(tint: Color, size: Dp = 20.dp, filledProgress: Float = 0f) {
    Canvas(modifier = Modifier.size(size)) {
        val gap = this.size.width * 0.14f
        val cell = (this.size.width - gap * 3) / 2f
        val r = CornerRadius(cell * 0.28f)
        val stroke = Stroke(width = 1.65.dp.toPx())
        val fillAlpha = filledProgress.coerceIn(0f, 1f)
        for (row in 0..1) {
            for (col in 0..1) {
                val tl = Offset(gap + col * (cell + gap), gap + row * (cell + gap))
                if (fillAlpha > 0.05f) {
                    drawRoundRect(
                        color = tint.copy(alpha = tint.alpha * fillAlpha * 0.92f),
                        topLeft = tl,
                        size = Size(cell, cell),
                        cornerRadius = r
                    )
                }
                drawRoundRect(
                    color = tint,
                    topLeft = tl,
                    size = Size(cell, cell),
                    cornerRadius = r,
                    style = stroke
                )
            }
        }
    }
}

@Composable
fun StatsBarsIcon(tint: Color, size: Dp = 20.dp, filledProgress: Float = 0f) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val barW = w * 0.18f
        val baseY = h * 0.86f
        val heights = listOf(0.36f, 0.74f, 0.56f, 0.30f)
        val startX = w * 0.09f
        val step = (w - w * 0.18f - barW) / 3f
        val fillAlpha = filledProgress.coerceIn(0f, 1f)
        val stroke = Stroke(width = 1.4.dp.toPx())
        heights.forEachIndexed { i, f ->
            val bh = h * f
            val tl = Offset(startX + i * step, baseY - bh)
            val sz = Size(barW, bh)
            val cr = CornerRadius(barW * 0.45f)
            if (fillAlpha > 0.05f) {
                drawRoundRect(color = tint.copy(alpha = tint.alpha * (0.28f + 0.72f * fillAlpha)), topLeft = tl, size = sz, cornerRadius = cr)
            }
            drawRoundRect(color = tint, topLeft = tl, size = sz, cornerRadius = cr, style = stroke)
        }
    }
}

@Composable
fun DevicesEarbudsIcon(tint: Color, size: Dp = 20.dp, filledProgress: Float = 0f) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val fillAlpha = filledProgress.coerceIn(0f, 1f)
        val stroke = Stroke(width = 1.55.dp.toPx())
        val leftHead = Offset(w * 0.28f, h * 0.34f)
        val rightHead = Offset(w * 0.72f, h * 0.34f)
        val r = w * 0.155f
        if (fillAlpha > 0.05f) {
            drawCircle(color = tint.copy(alpha = tint.alpha * fillAlpha), radius = r, center = leftHead)
            drawCircle(color = tint.copy(alpha = tint.alpha * fillAlpha), radius = r, center = rightHead)
        }
        drawCircle(color = tint, radius = r, center = leftHead, style = stroke)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.31f, h * 0.45f),
            size = Size(w * 0.095f, h * 0.39f),
            cornerRadius = CornerRadius(w * 0.05f)
        )
        drawCircle(color = tint, radius = r, center = rightHead, style = stroke)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.595f, h * 0.45f),
            size = Size(w * 0.095f, h * 0.39f),
            cornerRadius = CornerRadius(w * 0.05f)
        )
    }
}

@Composable
fun SlidersIcon(tint: Color, size: Dp = 20.dp) {
    val fillCenter = CalmColors.palette.circleBtnTop
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.5.dp.toPx()
        val knobR = 2.3.dp.toPx()
        val ys = listOf(h * 0.20f, h * 0.50f, h * 0.80f)
        val knobs = listOf(w * 0.34f, w * 0.68f, w * 0.42f)
        ys.forEachIndexed { idx, y ->
            drawLine(tint, Offset(w * 0.10f, y), Offset(w * 0.90f, y), strokeWidth = strokeW, cap = StrokeCap.Round)
            drawCircle(color = fillCenter, radius = knobR, center = Offset(knobs[idx], y))
            drawCircle(color = tint, radius = knobR, center = Offset(knobs[idx], y), style = Stroke(strokeW))
        }
    }
}

@Composable
fun SunIcon(tint: Color, size: Dp = 15.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.width * 0.20f
        drawCircle(tint, radius = r, center = c)
        for (i in 0 until 8) {
            val angle = Math.toRadians(i * 45.0)
            val p1 = Offset(c.x + (r * 1.45f * cos(angle)).toFloat(), c.y + (r * 1.45f * sin(angle)).toFloat())
            val p2 = Offset(c.x + (r * 2.1f * cos(angle)).toFloat(), c.y + (r * 2.1f * sin(angle)).toFloat())
            drawLine(tint, p1, p2, strokeWidth = 1.3.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}

@Composable
fun ClockIcon(tint: Color, size: Dp = 15.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.width * 0.42f
        drawCircle(tint, radius = r, center = c, style = Stroke(1.4.dp.toPx()))
        drawLine(tint, c, Offset(c.x, c.y - r * 0.56f), strokeWidth = 1.4.dp.toPx(), cap = StrokeCap.Round)
        drawLine(tint, c, Offset(c.x + r * 0.42f, c.y + r * 0.14f), strokeWidth = 1.4.dp.toPx(), cap = StrokeCap.Round)
    }
}

@Composable
fun CalendarIcon(tint: Color, size: Dp = 15.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.12f, h * 0.20f),
            size = Size(w * 0.76f, h * 0.68f),
            cornerRadius = CornerRadius(w * 0.14f),
            style = Stroke(1.3.dp.toPx())
        )
        drawLine(tint, Offset(w * 0.14f, h * 0.42f), Offset(w * 0.86f, h * 0.42f), strokeWidth = 1.2.dp.toPx())
        drawLine(tint, Offset(w * 0.34f, h * 0.10f), Offset(w * 0.34f, h * 0.27f), strokeWidth = 1.4.dp.toPx(), cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.66f, h * 0.10f), Offset(w * 0.66f, h * 0.27f), strokeWidth = 1.4.dp.toPx(), cap = StrokeCap.Round)
    }
}

@Composable
fun HeadphoneMiniIcon(tint: Color, size: Dp = 15.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        drawArc(
            color = tint,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.14f, h * 0.16f),
            size = Size(w * 0.72f, h * 0.66f),
            style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round)
        )
        drawRoundRect(tint, Offset(w * 0.12f, h * 0.48f), Size(w * 0.19f, h * 0.34f), CornerRadius(w * 0.08f))
        drawRoundRect(tint, Offset(w * 0.69f, h * 0.48f), Size(w * 0.19f, h * 0.34f), CornerRadius(w * 0.08f))
    }
}

@Composable
fun WaveformIcon(tint: Color, size: Dp = 15.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val mid = h / 2f
        val amps = listOf(0.18f, 0.42f, 0.78f, 0.50f, 0.24f)
        val step = w / (amps.size + 1)
        amps.forEachIndexed { idx, a ->
            val x = step * (idx + 1)
            val half = h * a / 2f
            drawLine(tint, Offset(x, mid - half), Offset(x, mid + half), strokeWidth = 1.5.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}

@Composable
fun PlusIcon(tint: Color, size: Dp = 28.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 2.2.dp.toPx()
        drawLine(tint, Offset(w * 0.5f, h * 0.16f), Offset(w * 0.5f, h * 0.84f), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.16f, h * 0.5f), Offset(w * 0.84f, h * 0.5f), strokeWidth = strokeW, cap = StrokeCap.Round)
    }
}

/**
 * Iconic Apple iOS Settings / Apple Health colored squircle icon container (30dp, 8.5dp radius).
 */
@Composable
fun IosSquircleBadge(
    backgroundColor: Color,
    size: Dp = 30.dp,
    icon: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.28f))
            .background(
                Brush.verticalGradient(
                    listOf(
                        backgroundColor,
                        backgroundColor.copy(alpha = 0.88f)
                    )
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        icon()
    }
}

@Composable
fun SettingsGearIcon(tint: Color, size: Dp = 20.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val sw = 1.65.dp.toPx()
        drawCircle(tint, radius = this.size.width * 0.17f, center = c, style = Stroke(sw))
        drawCircle(tint, radius = this.size.width * 0.31f, center = c, style = Stroke(sw * 0.88f))
        val innerR = this.size.width * 0.34f
        val outerR = this.size.width * 0.44f
        for (i in 0 until 8) {
            val rad = Math.toRadians(i * 45.0)
            val p1 = Offset(c.x + (innerR * cos(rad)).toFloat(), c.y + (innerR * sin(rad)).toFloat())
            val p2 = Offset(c.x + (outerR * cos(rad)).toFloat(), c.y + (outerR * sin(rad)).toFloat())
            drawLine(tint, p1, p2, strokeWidth = 1.9.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}

@Composable
fun ShieldCheckIcon(tint: Color, size: Dp = 16.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = 1.65.dp.toPx()
        val shield = Path().apply {
            moveTo(w * 0.50f, h * 0.10f)
            lineTo(w * 0.84f, h * 0.24f)
            lineTo(w * 0.84f, h * 0.50f)
            cubicTo(w * 0.84f, h * 0.72f, w * 0.68f, h * 0.85f, w * 0.50f, h * 0.92f)
            cubicTo(w * 0.32f, h * 0.85f, w * 0.16f, h * 0.72f, w * 0.16f, h * 0.50f)
            lineTo(w * 0.16f, h * 0.24f)
            close()
        }
        drawPath(shield, color = tint, style = Stroke(sw, join = StrokeJoin.Round))
        val check = Path().apply {
            moveTo(w * 0.35f, h * 0.52f)
            lineTo(w * 0.46f, h * 0.63f)
            lineTo(w * 0.67f, h * 0.40f)
        }
        drawPath(check, color = tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun EqualizerBarsIcon(tint: Color, size: Dp = 16.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = 2.0.dp.toPx()
        val xs = listOf(0.20f, 0.40f, 0.60f, 0.80f)
        val tops = listOf(0.52f, 0.22f, 0.40f, 0.18f)
        xs.forEachIndexed { idx, x ->
            drawLine(tint, Offset(w * x, h * tops[idx]), Offset(w * x, h * 0.82f), strokeWidth = sw, cap = StrokeCap.Round)
        }
    }
}

@Composable
fun SpatialWavesIcon(tint: Color, size: Dp = 16.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val c = Offset(w * 0.5f, h * 0.5f)
        val sw = 1.5.dp.toPx()
        drawCircle(tint, radius = w * 0.13f, center = c)
        for (radFrac in listOf(0.28f, 0.43f)) {
            val r = w * radFrac
            val tl = Offset(c.x - r, c.y - r)
            val sz = Size(r * 2f, r * 2f)
            drawArc(tint, -42f, 84f, false, tl, sz, style = Stroke(sw, cap = StrokeCap.Round))
            drawArc(tint, 138f, 84f, false, tl, sz, style = Stroke(sw, cap = StrokeCap.Round))
        }
    }
}

@Composable
fun ChevronRightIcon(tint: Color, size: Dp = 14.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.34f, h * 0.20f)
            lineTo(w * 0.68f, h * 0.50f)
            lineTo(w * 0.34f, h * 0.80f)
        }
        drawPath(path, color = tint, style = Stroke(1.9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/**
 * Stylized vector artwork for each headset category, matching the clean white/metallic look
 * from the reference screenshots without bundling large bitmap assets.
 */
@Composable
fun DeviceArtwork(
    type: DeviceIconType,
    size: Dp = 44.dp,
    modifier: Modifier = Modifier
) {
    val isDark = CalmColors.isDark
    val genericTop = if (isDark) Color(0xFFE5E7EB) else Color(0xFF4B5563)
    val genericBot = if (isDark) Color(0xFF9CA3AF) else Color(0xFF1F2937)
    val caseOutline = if (isDark) Color.Transparent else Color(0xFFD1D5DB)
    val accentLed = if (isDark) Color(0xFF4B91FF) else Color(0xFF2574EA)
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        when (type) {
            DeviceIconType.TWS_CASE -> {
                val lidBrush = Brush.verticalGradient(listOf(Color(0xFFFFFFFF), Color(0xFFE4DDD1)))
                drawRoundRect(
                    brush = lidBrush,
                    topLeft = Offset(w * 0.14f, h * 0.12f),
                    size = Size(w * 0.72f, h * 0.34f),
                    cornerRadius = CornerRadius(w * 0.16f)
                )
                if (!isDark) {
                    drawRoundRect(
                        color = caseOutline,
                        topLeft = Offset(w * 0.14f, h * 0.12f),
                        size = Size(w * 0.72f, h * 0.34f),
                        cornerRadius = CornerRadius(w * 0.16f),
                        style = Stroke(1.dp.toPx())
                    )
                }
                drawRoundRect(
                    color = Color(0xFFC5BCB0),
                    topLeft = Offset(w * 0.21f, h * 0.20f),
                    size = Size(w * 0.58f, h * 0.24f),
                    cornerRadius = CornerRadius(w * 0.11f)
                )
                listOf(w * 0.33f, w * 0.67f).forEachIndexed { idx, cx ->
                    val stemOffset = if (idx == 0) w * 0.02f else -w * 0.06f
                    drawOval(
                        color = Color(0xFFFAF8F4),
                        topLeft = Offset(cx - w * 0.11f, h * 0.26f),
                        size = Size(w * 0.22f, h * 0.16f)
                    )
                    drawCircle(
                        color = Color(0xFF2B2723),
                        radius = w * 0.028f,
                        center = Offset(cx + if (idx == 0) -w * 0.03f else w * 0.03f, h * 0.34f)
                    )
                    drawRoundRect(
                        color = Color(0xFFF0EBE3),
                        topLeft = Offset(cx + stemOffset, h * 0.38f),
                        size = Size(w * 0.05f, h * 0.12f),
                        cornerRadius = CornerRadius(w * 0.02f)
                    )
                }
                val bodyBrush = Brush.verticalGradient(listOf(Color(0xFFFCFBF8), Color(0xFFDAD2C5)))
                drawRoundRect(
                    brush = bodyBrush,
                    topLeft = Offset(w * 0.12f, h * 0.43f),
                    size = Size(w * 0.76f, h * 0.46f),
                    cornerRadius = CornerRadius(w * 0.18f)
                )
                if (!isDark) {
                    drawRoundRect(
                        color = caseOutline,
                        topLeft = Offset(w * 0.12f, h * 0.43f),
                        size = Size(w * 0.76f, h * 0.46f),
                        cornerRadius = CornerRadius(w * 0.18f),
                        style = Stroke(1.dp.toPx())
                    )
                }
                drawRoundRect(
                    color = Color(0xFFA89F92),
                    topLeft = Offset(w * 0.38f, h * 0.43f),
                    size = Size(w * 0.24f, h * 0.045f),
                    cornerRadius = CornerRadius(w * 0.02f)
                )
                drawCircle(
                    color = accentLed,
                    radius = w * 0.022f,
                    center = Offset(w * 0.50f, h * 0.62f)
                )
            }

            DeviceIconType.OVER_EAR -> {
                val bandBrush = Brush.horizontalGradient(listOf(Color(0xFFD6CEC2), Color(0xFFEDE7DD), Color(0xFFCBBFAD)))
                drawArc(
                    brush = bandBrush,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(w * 0.18f, h * 0.12f),
                    size = Size(w * 0.64f, h * 0.56f),
                    style = Stroke(width = w * 0.085f, cap = StrokeCap.Round)
                )
                drawLine(Color(0xFFB8AFA2), Offset(w * 0.19f, h * 0.40f), Offset(w * 0.24f, h * 0.56f), strokeWidth = w * 0.045f)
                drawLine(Color(0xFFB8AFA2), Offset(w * 0.81f, h * 0.40f), Offset(w * 0.76f, h * 0.56f), strokeWidth = w * 0.045f)
                val cupBrush = Brush.verticalGradient(listOf(Color(0xFFE7E1D6), Color(0xFFB3ABA0)))
                drawRoundRect(
                    brush = cupBrush,
                    topLeft = Offset(w * 0.17f, h * 0.46f),
                    size = Size(w * 0.20f, h * 0.38f),
                    cornerRadius = CornerRadius(w * 0.10f)
                )
                drawRoundRect(
                    brush = cupBrush,
                    topLeft = Offset(w * 0.63f, h * 0.46f),
                    size = Size(w * 0.20f, h * 0.38f),
                    cornerRadius = CornerRadius(w * 0.10f)
                )
                drawRoundRect(Color(0xFF5A534B), Offset(w * 0.29f, h * 0.50f), Size(w * 0.07f, h * 0.30f), CornerRadius(w * 0.04f))
                drawRoundRect(Color(0xFF5A534B), Offset(w * 0.64f, h * 0.50f), Size(w * 0.07f, h * 0.30f), CornerRadius(w * 0.04f))
            }

            DeviceIconType.EARBUDS -> {
                val budBrush = Brush.verticalGradient(listOf(genericTop, genericBot))
                drawOval(budBrush, Offset(w * 0.18f, h * 0.22f), Size(w * 0.26f, h * 0.23f))
                drawRoundRect(budBrush, Offset(w * 0.30f, h * 0.40f), Size(w * 0.10f, h * 0.42f), CornerRadius(w * 0.05f))
                drawCircle(accentLed, w * 0.028f, Offset(w * 0.27f, h * 0.33f))
                drawOval(budBrush, Offset(w * 0.56f, h * 0.22f), Size(w * 0.26f, h * 0.23f))
                drawRoundRect(budBrush, Offset(w * 0.60f, h * 0.40f), Size(w * 0.10f, h * 0.42f), CornerRadius(w * 0.05f))
                drawCircle(accentLed, w * 0.028f, Offset(w * 0.73f, h * 0.33f))
            }

            DeviceIconType.GENERIC -> {
                val tint = Brush.verticalGradient(listOf(genericTop, genericBot))
                drawArc(
                    brush = tint,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(w * 0.18f, h * 0.14f),
                    size = Size(w * 0.64f, h * 0.62f),
                    style = Stroke(width = w * 0.095f, cap = StrokeCap.Round)
                )
                drawRoundRect(tint, Offset(w * 0.15f, h * 0.48f), Size(w * 0.19f, h * 0.36f), CornerRadius(w * 0.09f))
                drawRoundRect(tint, Offset(w * 0.66f, h * 0.48f), Size(w * 0.19f, h * 0.36f), CornerRadius(w * 0.09f))
            }

            DeviceIconType.SPEAKER -> {
                val body = Brush.verticalGradient(listOf(genericTop, genericBot))
                drawRoundRect(body, Offset(w * 0.24f, h * 0.12f), Size(w * 0.52f, h * 0.76f), CornerRadius(w * 0.12f))
                drawCircle(Color(0xFF1F1D1A), w * 0.10f, Offset(w * 0.50f, h * 0.34f))
                drawCircle(Color(0xFF1F1D1A), w * 0.16f, Offset(w * 0.50f, h * 0.64f))
                drawCircle(accentLed, w * 0.06f, Offset(w * 0.50f, h * 0.64f))
            }
        }
    }
}
