package com.example.calmbuds.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.calmbuds.model.DailyVolumePoint
import com.example.calmbuds.model.DeviceUsageStat
import com.example.calmbuds.model.StatsPeriod
import com.example.calmbuds.model.StatsSnapshot
import com.example.calmbuds.model.formatSharePercent
import com.example.calmbuds.ui.components.CalendarIcon
import com.example.calmbuds.ui.components.CardBadgeHeader
import com.example.calmbuds.ui.components.ClockIcon
import com.example.calmbuds.ui.components.DeviceArtwork
import com.example.calmbuds.ui.components.DurationHeadline
import com.example.calmbuds.ui.components.GlassCard
import com.example.calmbuds.ui.components.GlassCircleButton
import com.example.calmbuds.ui.components.HeadphoneMiniIcon
import com.example.calmbuds.ui.components.IosInsetDivider
import com.example.calmbuds.ui.components.IosSquircleBadge
import com.example.calmbuds.ui.components.PeriodSegmentedControl
import com.example.calmbuds.ui.components.SettingsGearIcon
import com.example.calmbuds.ui.components.SunIcon
import com.example.calmbuds.ui.components.WaveformIcon
import com.example.calmbuds.ui.theme.CalmColors
import kotlin.math.roundToInt

@Composable
fun StatsTab(
    stats: StatsSnapshot,
    onSelectPeriod: (StatsPeriod) -> Unit,
    onOpenSettings: () -> Unit,
    onDeviceClick: (DeviceUsageStat) -> Unit
) {
    val records = stats.personalRecords

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(
            start = 18.dp,
            end = 18.dp,
            top = 12.dp,
            bottom = 112.dp
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Apple iOS Large Title header + floating glass gear circle button
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "统计",
                    color = CalmColors.TextPrimary,
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.8).sp
                )
                GlassCircleButton(onClick = onOpenSettings, size = 40.dp) {
                    SettingsGearIcon(tint = CalmColors.palette.circleBtnIcon, size = 19.dp)
                }
            }
        }

        // Apple Health style section heading
        item {
            Text(
                text = "个人纪录",
                color = CalmColors.TextPrimary,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp
            )
        }

        // 2x2 Apple Health Personal Records Grid with colored category badges
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    GlassCard(modifier = Modifier.weight(1f).height(142.dp)) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(15.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                IosSquircleBadge(backgroundColor = CalmColors.WarnAmber, size = 24.dp) {
                                    SunIcon(Color.White, size = 13.dp)
                                }
                                Text("单日佩戴最长", color = CalmColors.WarnAmber, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                            }
                            DurationHeadline(
                                seconds = records.longestDaySec,
                                numberSize = 27.sp,
                                unitSize = 13.sp
                            )
                            Text(
                                text = records.longestDayLabel,
                                color = CalmColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }

                    GlassCard(modifier = Modifier.weight(1f).height(142.dp)) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(15.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                IosSquircleBadge(backgroundColor = CalmColors.AccentBlue, size = 24.dp) {
                                    ClockIcon(Color.White, size = 13.dp)
                                }
                                Text("单次佩戴最长", color = CalmColors.AccentBlue, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                            }
                            DurationHeadline(
                                seconds = records.longestSessionSec,
                                numberSize = 27.sp,
                                unitSize = 13.sp
                            )
                            Text(
                                text = records.longestSessionRange,
                                color = CalmColors.TextSecondary,
                                fontSize = 10.sp,
                                lineHeight = 13.sp
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    GlassCard(modifier = Modifier.weight(1f).height(142.dp)) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(15.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                IosSquircleBadge(backgroundColor = CalmColors.SafeGreen, size = 24.dp) {
                                    CalendarIcon(Color.White, size = 13.dp)
                                }
                                Text("连续记录最长", color = CalmColors.SafeGreen, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                            }
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = "${records.longestStreakDays}",
                                    color = CalmColors.TextPrimary,
                                    fontSize = 28.sp,
                                    fontWeight = FontWeight.Bold,
                                    style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
                                )
                                Text(
                                    text = " 天",
                                    color = CalmColors.TextSecondary,
                                    fontSize = 14.sp,
                                    modifier = Modifier.padding(bottom = 3.dp)
                                )
                            }
                            Text(
                                text = records.longestStreakRange,
                                color = CalmColors.TextSecondary,
                                fontSize = 10.sp,
                                lineHeight = 13.sp
                            )
                        }
                    }

                    GlassCard(modifier = Modifier.weight(1f).height(142.dp)) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(15.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                IosSquircleBadge(backgroundColor = CalmColors.Indigo, size = 24.dp) {
                                    CalendarIcon(Color.White, size = 13.dp)
                                }
                                Text("单月佩戴最长", color = CalmColors.Indigo, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                            }
                            DurationHeadline(
                                seconds = records.longestMonthSec,
                                numberSize = 26.sp,
                                unitSize = 13.sp
                            )
                            Text(
                                text = records.longestMonthLabel,
                                color = CalmColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
        }

        // Most used device card (matches Image 2)
        item {
            val mostUsed = records.mostUsedDevice
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                onClick = mostUsed?.let { d -> { onDeviceClick(d) } }
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CardBadgeHeader("戴的最久的耳机", icon = { HeadphoneMiniIcon(CalmColors.TextPrimary) })
                    if (mostUsed != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            DeviceArtwork(type = mostUsed.device.iconType, size = 60.dp)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = mostUsed.device.displayName,
                                    color = CalmColors.TextPrimary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                DurationHeadline(
                                    seconds = mostUsed.totalSec,
                                    numberSize = 30.sp,
                                    unitSize = 14.sp
                                )
                            }
                        }
                    } else {
                        Text(
                            text = "暂无佩戴记录，连接耳机后将自动开始累计时长。",
                            color = CalmColors.TextSecondary,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }

        // Period segmented control + date range
        item {
            Column(
                modifier = Modifier.padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                PeriodSegmentedControl(
                    selected = stats.period,
                    onSelect = onSelectPeriod
                )
                Text(
                    text = stats.dateRangeLabel,
                    color = CalmColors.TextPrimary.copy(alpha = 0.85f),
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )
            }
        }

        // Total duration card
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CardBadgeHeader("累计佩戴时长", icon = { ClockIcon(CalmColors.TextPrimary) })
                    DurationHeadline(
                        seconds = stats.periodTotalSec,
                        numberSize = 38.sp,
                        unitSize = 16.sp
                    )
                    Text(
                        text = if (stats.period == StatsPeriod.ALL) "已记录历史总佩戴时长" else "当前「${stats.period.label}」累计佩戴时长",
                        color = CalmColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        }

        // 2-column mini sparkline & active-day tick cards (top of Image 1)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                GlassCard(modifier = Modifier.weight(1f).height(152.dp)) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(15.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("日均佩戴时长", color = CalmColors.TextSecondary, fontSize = 12.sp)
                            DurationHeadline(
                                seconds = stats.dailyAvgSec,
                                numberSize = 24.sp,
                                unitSize = 12.sp
                            )
                            Text(
                                text = "基于 ${stats.recordedDaysCount} 个有记录日",
                                color = CalmColors.TextSecondary,
                                fontSize = 10.sp
                            )
                        }
                        MiniSparklineBars(values = stats.dailySparkline)
                    }
                }

                GlassCard(modifier = Modifier.weight(1f).height(152.dp)) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(15.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("有记录天数", color = CalmColors.TextSecondary, fontSize = 12.sp)
                            Text(
                                text = "${stats.recordedDaysCount}",
                                color = CalmColors.TextPrimary,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "截至今天 ${stats.spanDaysCount} 天",
                                color = CalmColors.TextSecondary,
                                fontSize = 10.sp
                            )
                        }
                        ActiveDayTickStrip(ticks = stats.activeDayTicks)
                    }
                }
            }
        }

        // Device usage ranking card (matches Image 1)
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    CardBadgeHeader("耳机使用情况", icon = { HeadphoneMiniIcon(CalmColors.TextPrimary) })
                    if (stats.deviceRanking.isEmpty()) {
                        Text("暂无设备记录", color = CalmColors.TextSecondary, fontSize = 13.sp)
                    } else {
                        stats.deviceRanking.forEachIndexed { idx, item ->
                            DeviceUsageRankRow(
                                rank = idx + 1,
                                stat = item,
                                onClick = { onDeviceClick(item) }
                            )
                            if (idx < stats.deviceRanking.lastIndex) {
                                IosInsetDivider(indentStart = 62.dp)
                            }
                        }
                    }
                }
            }
        }

        // Interactive volume trend card (bottom of Image 1)
        item {
            VolumeTrendCard(
                points = stats.volumeTrend,
                overallAvgDb = stats.avgVolumeDb,
                safeThreshold = stats.safeDbThreshold
            )
        }

        item {
            Spacer(modifier = Modifier.navigationBarsPadding())
        }
    }
}

@Composable
private fun DeviceUsageRankRow(
    rank: Int,
    stat: DeviceUsageStat,
    onClick: () -> Unit
) {
    val fraction = (stat.sharePercent / 100f).coerceIn(0f, 1f)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .pointerInput(Unit) {
                detectTapGestures(onTap = { onClick() })
            }
            .padding(vertical = 3.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "$rank",
                color = CalmColors.TextSecondary,
                fontSize = 13.sp,
                modifier = Modifier.width(14.dp),
                textAlign = TextAlign.Center
            )
            DeviceArtwork(type = stat.device.iconType, size = 38.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stat.device.displayName,
                    color = CalmColors.TextPrimary,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    DurationHeadline(
                        seconds = stat.totalSec,
                        numberSize = 22.sp,
                        unitSize = 11.sp
                    )
                    Text(
                        text = formatSharePercent(stat.sharePercent),
                        color = CalmColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        }
        // Slim rounded progress bar aligned under text
        Box(
            modifier = Modifier
                .padding(start = 62.dp)
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(50))
                .background(CalmColors.BarTrack)
        ) {
            val barFraction = if (stat.totalSec > 0L) fraction.coerceAtLeast(0.02f) else 0f
            Box(
                modifier = Modifier
                    .fillMaxWidth(barFraction)
                    .height(4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(CalmColors.BarFill)
            )
        }
    }
}

@Composable
private fun MiniSparklineBars(values: List<Long>) {
    val maxVal = (values.maxOrNull() ?: 0L).coerceAtLeast(1L)
    val barFill = CalmColors.BarFill
    val barTrack = CalmColors.BarTrack
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(34.dp)
    ) {
        if (values.isEmpty()) return@Canvas
        val gap = 1.6.dp.toPx()
        val barW = ((size.width - gap * (values.size - 1)) / values.size).coerceAtLeast(1.2f)
        values.forEachIndexed { idx, v ->
            val ratio = if (v > 0L) (v.toFloat() / maxVal).coerceIn(0.12f, 1f) else 0.08f
            val h = size.height * ratio
            drawRoundRect(
                color = if (v > 0L) barFill.copy(alpha = 0.85f) else barTrack,
                topLeft = Offset(idx * (barW + gap), size.height - h),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f)
            )
        }
    }
}

@Composable
private fun ActiveDayTickStrip(ticks: List<Boolean>) {
    val barFill = CalmColors.BarFill
    val barTrack = CalmColors.BarTrack
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(22.dp)
    ) {
        if (ticks.isEmpty()) return@Canvas
        val gap = 1.5.dp.toPx()
        val barW = ((size.width - gap * (ticks.size - 1)) / ticks.size).coerceAtLeast(1.2f)
        ticks.forEachIndexed { idx, active ->
            drawRoundRect(
                color = if (active) barFill.copy(alpha = 0.88f) else barTrack,
                topLeft = Offset(idx * (barW + gap), if (active) 0f else size.height * 0.45f),
                size = Size(barW, if (active) size.height else size.height * 0.55f),
                cornerRadius = CornerRadius(barW / 2f)
            )
        }
    }
}

@Composable
private fun VolumeTrendCard(
    points: List<DailyVolumePoint>,
    overallAvgDb: Float,
    safeThreshold: Int
) {
    var selectedIdx by remember(points) { mutableStateOf<Int?>(null) }
    val activePoint = selectedIdx?.let { points.getOrNull(it) }
    val displayDb = activePoint?.avgDb ?: overallAvgDb
    val isHigh = displayDb >= safeThreshold

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CardBadgeHeader(
                title = "音量趋势",
                icon = { WaveformIcon(CalmColors.TextPrimary) },
                trailing = {
                    activePoint?.let {
                        Text(it.label, color = CalmColors.AccentBlue, fontSize = 12.sp)
                    }
                }
            )
            Text(
                text = if (activePoint != null) "${activePoint.label} 平均音量" else "平均音量",
                color = CalmColors.TextSecondary,
                fontSize = 12.sp
            )
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = if (displayDb > 0f) "${displayDb.roundToInt()}" else "--",
                    color = if (isHigh && displayDb > 0f) CalmColors.WarnAmber else CalmColors.TextPrimary,
                    fontSize = 36.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = " dB(A)",
                    color = CalmColors.TextSecondary,
                    fontSize = 15.sp,
                    modifier = Modifier.padding(bottom = 5.dp)
                )
            }

            if (points.isNotEmpty()) {
                val warnAmber = CalmColors.WarnAmber
                val accentBar = CalmColors.AccentBlue
                val selectedBar = CalmColors.TextPrimary
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(110.dp)
                        .pointerInput(points) {
                            detectTapGestures { offset ->
                                val idx = ((offset.x / size.width) * points.size).toInt()
                                    .coerceIn(0, points.lastIndex)
                                selectedIdx = idx
                            }
                        }
                        .pointerInput(points) {
                            detectHorizontalDragGestures(
                                onDragEnd = { selectedIdx = null },
                                onDragCancel = { selectedIdx = null }
                            ) { change, _ ->
                                change.consume()
                                val idx = ((change.position.x / size.width) * points.size).toInt()
                                    .coerceIn(0, points.lastIndex)
                                selectedIdx = idx
                            }
                        }
                ) {
                    val minDb = 40f
                    val maxDb = 96f
                    // Threshold dashed-style guide line
                    val threshRatio = ((safeThreshold - minDb) / (maxDb - minDb)).coerceIn(0f, 1f)
                    val threshY = size.height * (1f - threshRatio)
                    drawLine(
                        color = warnAmber.copy(alpha = 0.45f),
                        start = Offset(0f, threshY),
                        end = Offset(size.width, threshY),
                        strokeWidth = 1.dp.toPx()
                    )

                    val gap = 4.dp.toPx()
                    val barW = ((size.width - gap * (points.size - 1)) / points.size).coerceAtLeast(3f)
                    points.forEachIndexed { idx, p ->
                        val ratio = ((p.avgDb - minDb) / (maxDb - minDb)).coerceIn(0.08f, 1f)
                        val bh = size.height * ratio
                        val isSelected = idx == selectedIdx
                        val barColor = when {
                            isSelected -> selectedBar
                            p.avgDb >= safeThreshold -> warnAmber.copy(alpha = 0.85f)
                            else -> accentBar.copy(alpha = if (selectedIdx == null) 0.78f else 0.40f)
                        }
                        drawRoundRect(
                            color = barColor,
                            topLeft = Offset(idx * (barW + gap), size.height - bh),
                            size = Size(barW, bh),
                            cornerRadius = CornerRadius(barW / 2f)
                        )
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("连接耳机播放音频后，这里将绘制每日平均音量趋势", color = CalmColors.TextMuted, fontSize = 12.sp)
                }
            }

            Text(
                text = "按住图表并滑动查看平均音量",
                color = CalmColors.TextMuted,
                fontSize = 11.sp,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center
            )
        }
    }
}
