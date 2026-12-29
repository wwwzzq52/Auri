package com.example.calmbuds.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.calmbuds.service.TaskAlarmService
import com.example.calmbuds.ui.components.GlassButton
import com.example.calmbuds.ui.components.GlassButtonTone
import com.example.calmbuds.ui.components.GlassCard
import com.example.calmbuds.ui.components.GlassChip
import com.example.calmbuds.ui.components.GlassSlidingSegmentedControl
import com.example.calmbuds.ui.components.RubberBandBottomSheet
import com.example.calmbuds.ui.theme.CalmColors
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Clean iOS 26 Liquid Glass creation sheet for scheduling a reminder and optionally syncing it
 * into Android's primary system calendar (CalendarContract).
 */
@Composable
fun CalendarReminderSheet(
    hasCalendarPermission: Boolean,
    defaultAlarmRingtoneUri: String?,
    defaultAlarmRingtoneTitle: String,
    onPickAlarmRingtone: () -> Unit,
    onRequestCalendarPermission: () -> Unit,
    onSave: (
        title: String,
        note: String,
        eventTimeMs: Long,
        remindBeforeMinutes: Int,
        syncToCalendar: Boolean,
        isAlarm: Boolean,
        ringtoneUri: String?,
        ringtoneTitle: String?
    ) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val nowTime = remember { LocalTime.now().plusMinutes(30) }
    var title by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var dayOffset by remember { mutableIntStateOf(0) } // 0=今天, 1=明天, 2=后天
    var hour by remember { mutableIntStateOf(nowTime.hour) }
    var minute by remember { mutableIntStateOf(nowTime.minute) }
    var remindBeforeMin by remember { mutableIntStateOf(0) }
    var remindModeIndex by remember { mutableIntStateOf(0) } // 0=普通通知, 1=闹铃提醒
    var syncToCalendar by remember(hasCalendarPermission) { mutableStateOf(hasCalendarPermission) }
    var showEmptyError by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { TaskAlarmService.stopPreview() }
    }

    val zone = remember { ZoneId.systemDefault() }
    val previewDate = remember(dayOffset) { LocalDate.now(zone).plusDays(dayOffset.toLong()) }
    val targetEpochMs = remember(previewDate, hour, minute) {
        previewDate.atTime(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
            .atZone(zone)
            .toInstant()
            .toEpochMilli()
    }
    val nowMs = System.currentTimeMillis()
    val effectiveEpochMs = if (dayOffset == 0 && targetEpochMs <= nowMs + 30_000L) {
        targetEpochMs + 86_400_000L
    } else {
        targetEpochMs
    }
    val autoRolledTomorrow = effectiveEpochMs != targetEpochMs
    val diffMinutes = ((effectiveEpochMs - remindBeforeMin * 60_000L - nowMs) / 60_000L).coerceAtLeast(0L)
    val countdownHint = when {
        autoRolledTomorrow -> "今天该时间已过，将自动设为明天"
        diffMinutes < 1L -> "保存后将立即安排提醒"
        diffMinutes < 60L -> "将在 ${diffMinutes} 分钟后提醒"
        else -> "将在 ${diffMinutes / 60} 小时 ${diffMinutes % 60} 分后提醒"
    }

    val dateLabel = remember(previewDate, dayOffset, autoRolledTomorrow) {
        when {
            autoRolledTomorrow -> "明天"
            dayOffset == 0 -> "今天"
            dayOffset == 1 -> "明天"
            dayOffset == 2 -> "后天"
            else -> previewDate.format(DateTimeFormatter.ofPattern("M月d日"))
        }
    }

    fun applyQuickPreset(targetMillis: Long) {
        val zdt = java.time.Instant.ofEpochMilli(targetMillis).atZone(zone)
        val today = LocalDate.now(zone)
        dayOffset = java.time.temporal.ChronoUnit.DAYS.between(today, zdt.toLocalDate()).toInt().coerceIn(0, 2)
        hour = zdt.hour
        minute = zdt.minute
    }

    RubberBandBottomSheet(
        onDismiss = onDismiss,
        initialFraction = 0.84f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "新建日程与提醒",
                    color = CalmColors.TextPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "到点通过系统通知、震动与悬浮卡片提醒你",
                    color = CalmColors.TextSecondary,
                    fontSize = 12.sp
                )
            }

            OutlinedTextField(
                value = title,
                onValueChange = {
                    title = it
                    if (showEmptyError && it.isNotBlank()) showEmptyError = false
                },
                label = { Text("要提醒你做什么？") },
                placeholder = { Text("例如：15:00 开会 / 摘耳机休息 / 拿快递") },
                singleLine = true,
                isError = showEmptyError,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = CalmColors.AccentBlue,
                    unfocusedBorderColor = CalmColors.CardBorderTop,
                    focusedTextColor = CalmColors.TextPrimary,
                    unfocusedTextColor = CalmColors.TextPrimary,
                    focusedLabelColor = CalmColors.AccentBlue,
                    unfocusedLabelColor = CalmColors.TextSecondary
                )
            )
            if (showEmptyError) {
                Text(
                    text = "请输入提醒事项标题",
                    color = CalmColors.DangerRed,
                    fontSize = 11.5.sp
                )
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("备注（可选）") },
                placeholder = { Text("地点、会议号或简短说明") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = CalmColors.AccentBlue,
                    unfocusedBorderColor = CalmColors.CardBorderTop,
                    focusedTextColor = CalmColors.TextPrimary,
                    unfocusedTextColor = CalmColors.TextPrimary,
                    focusedLabelColor = CalmColors.AccentBlue,
                    unfocusedLabelColor = CalmColors.TextSecondary
                )
            )

            // Quick time presets
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("快捷时间", color = CalmColors.TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GlassChip(label = "15分钟后", selected = false, onClick = {
                        applyQuickPreset(System.currentTimeMillis() + 15L * 60_000L)
                    })
                    GlassChip(label = "30分钟后", selected = false, onClick = {
                        applyQuickPreset(System.currentTimeMillis() + 30L * 60_000L)
                    })
                    GlassChip(label = "1小时后", selected = false, onClick = {
                        applyQuickPreset(System.currentTimeMillis() + 60L * 60_000L)
                    })
                }
            }

            // Precision day + hour/minute steppers
            GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("提醒时间", color = CalmColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = countdownHint,
                                color = if (autoRolledTomorrow) CalmColors.WarnAmber else CalmColors.TextMuted,
                                fontSize = 11.sp
                            )
                        }
                        Text(
                            text = "$dateLabel ${"%02d:%02d".format(hour, minute)}",
                            color = CalmColors.AccentBlue,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    GlassSlidingSegmentedControl(
                        items = listOf("今天", "明天", "后天"),
                        selectedIndex = dayOffset,
                        onSelectIndex = { dayOffset = it },
                        height = 38.dp,
                        fontSize = 12.5.sp
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TimeStepperColumn(
                            label = "时",
                            valueText = "%02d".format(hour),
                            onMinus = { hour = (hour + 23) % 24 },
                            onPlus = { hour = (hour + 1) % 24 }
                        )
                        Text(
                            text = ":",
                            color = CalmColors.TextSecondary,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold
                        )
                        TimeStepperColumn(
                            label = "分",
                            valueText = "%02d".format(minute),
                            onMinus = { minute = (minute + 59) % 60 },
                            onPlus = { minute = (minute + 1) % 60 }
                        )
                    }
                }
            }

            // Reminder delivery mode: Standard Notification vs. System Ringtone Alarm
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("提醒方式", color = CalmColors.TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                GlassSlidingSegmentedControl(
                    items = listOf("普通通知", "闹铃提醒"),
                    selectedIndex = remindModeIndex,
                    onSelectIndex = { idx ->
                        remindModeIndex = idx
                        if (idx == 0) TaskAlarmService.stopPreview()
                    },
                    height = 38.dp,
                    fontSize = 12.5.sp
                )
                if (remindModeIndex == 1) {
                    GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "闹铃铃声",
                                    color = CalmColors.TextSecondary,
                                    fontSize = 11.sp
                                )
                                Text(
                                    text = defaultAlarmRingtoneTitle,
                                    color = CalmColors.TextPrimary,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "试听",
                                color = CalmColors.SafeGreen,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(CalmColors.SafeGreen.copy(alpha = 0.14f))
                                    .clickable {
                                        TaskAlarmService.previewRingtone(context, defaultAlarmRingtoneUri)
                                    }
                                    .padding(horizontal = 11.dp, vertical = 6.dp)
                            )
                            Text(
                                text = "系统铃声 ›",
                                color = CalmColors.AccentBlue,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(CalmColors.AccentSoft)
                                    .clickable {
                                        TaskAlarmService.stopPreview()
                                        onPickAlarmRingtone()
                                    }
                                    .padding(horizontal = 11.dp, vertical = 6.dp)
                            )
                        }
                    }
                    Text(
                        text = "闹铃模式使用系统闹铃通道持续响铃与震动（60 秒自动停止），并支持选择手机系统铃声。",
                        color = CalmColors.TextMuted,
                        fontSize = 11.sp
                    )
                }
            }

            // Advance notice chips
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("提前提醒", color = CalmColors.TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                val beforeOptions = listOf(0 to "准点", 5 to "提前5分", 15 to "提前15分", 30 to "提前30分")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    beforeOptions.forEach { (mins, label) ->
                        GlassChip(
                            label = label,
                            selected = remindBeforeMin == mins,
                            onClick = { remindBeforeMin = mins },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Optional sync to Android System Calendar
            GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DarkToggleRow(
                        label = "同步写入手机系统日历",
                        checked = syncToCalendar && hasCalendarPermission,
                        onCheckedChange = { want ->
                            if (want && !hasCalendarPermission) {
                                onRequestCalendarPermission()
                            } else {
                                syncToCalendar = want
                            }
                        }
                    )
                    if (!hasCalendarPermission) {
                        Text(
                            text = "授权日历权限后，新建提醒将自动同步至手机自带日历。",
                            color = CalmColors.TextMuted,
                            fontSize = 11.5.sp
                        )
                    }
                }
            }

            GlassButton(
                text = "保存并开启提醒",
                onClick = {
                    if (title.isBlank()) {
                        showEmptyError = true
                    } else {
                        val isAlarm = remindModeIndex == 1
                        onSave(
                            title.trim(),
                            note.trim(),
                            effectiveEpochMs,
                            remindBeforeMin,
                            syncToCalendar,
                            isAlarm,
                            if (isAlarm) defaultAlarmRingtoneUri else null,
                            if (isAlarm) defaultAlarmRingtoneTitle else null
                        )
                        onDismiss()
                    }
                },
                tone = GlassButtonTone.ACCENT,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun TimeStepperColumn(
    label: String,
    valueText: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(CalmColors.AccentSoft)
                .clickable(onClick = onMinus),
            contentAlignment = Alignment.Center
        ) {
            Text("−", color = CalmColors.AccentBlue, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = valueText,
                color = CalmColors.TextPrimary,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Text(label, color = CalmColors.TextMuted, fontSize = 10.sp)
        }
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(CalmColors.AccentSoft)
                .clickable(onClick = onPlus),
            contentAlignment = Alignment.Center
        ) {
            Text("+", color = CalmColors.AccentBlue, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
    }
}
