package com.example.calmbuds.ui

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.calmbuds.model.AlarmRepeatMode
import com.example.calmbuds.service.TaskAlarmService
import com.example.calmbuds.service.TaskReminderReceiver
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Full-screen lockscreen-capable alarm activity launched via setFullScreenIntent when an alarm
 * triggers while the screen is off or the user is in another app.
 */
class TaskAlarmActivity : ComponentActivity() {

    private val stopCallback: () -> Unit = {
        runOnUiThread {
            if (!isFinishing) finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onCreate(savedInstanceState)

        TaskAlarmService.onAlarmStopped = stopCallback

        val reminderId = intent?.getLongExtra(TaskReminderReceiver.EXTRA_REMINDER_ID, -1L) ?: -1L
        val title = intent?.getStringExtra(TaskReminderReceiver.EXTRA_TITLE)
            ?.takeIf { it.isNotBlank() } ?: "闹钟"
        val note = intent?.getStringExtra(TaskReminderReceiver.EXTRA_NOTE).orEmpty()
        val repeatModeName = intent?.getStringExtra(EXTRA_REPEAT_MODE).orEmpty()
        val repeatMode = runCatching { AlarmRepeatMode.valueOf(repeatModeName) }
            .getOrDefault(AlarmRepeatMode.ONCE)
        val snoozeAvailable = intent?.getBooleanExtra(EXTRA_SNOOZE_AVAILABLE, false) ?: false
        val snoozeIntervalMin = intent?.getIntExtra(EXTRA_SNOOZE_INTERVAL_MIN, 5) ?: 5

        setContent {
            var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
            val zone = remember { ZoneId.systemDefault() }
            val fmt = remember(repeatMode) {
                DateTimeFormatter.ofPattern(
                    if (repeatMode == AlarmRepeatMode.FLASH_SALE) "HH:mm:ss" else "HH:mm"
                )
            }
            val dateFmt = remember { DateTimeFormatter.ofPattern("M月d日 EEEE") }

            LaunchedEffect(repeatMode) {
                while (true) {
                    nowMs = System.currentTimeMillis()
                    delay(if (repeatMode == AlarmRepeatMode.FLASH_SALE) 250L else 1000L)
                }
            }

            val zdt = Instant.ofEpochMilli(nowMs).atZone(zone)
            val timeText = zdt.format(fmt)
            val dateText = zdt.format(dateFmt)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color(0xFF07111F),
                            0.45f to Color(0xFF0B1C34),
                            1.0f to Color(0xFF05080F)
                        )
                    )
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 28.dp, vertical = 36.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(top = 56.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (repeatMode != AlarmRepeatMode.ONCE) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color(0x330A84FF))
                                .border(0.8.dp, Color(0x6664C5FF), RoundedCornerShape(50))
                                .padding(horizontal = 14.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = repeatMode.label,
                                color = Color(0xFF8FD0FF),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                    }

                    Text(
                        text = timeText,
                        color = Color.White,
                        fontSize = if (repeatMode == AlarmRepeatMode.FLASH_SALE) 60.sp else 72.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-2).sp
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = dateText,
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 15.sp
                    )
                    Spacer(modifier = Modifier.height(30.dp))
                    Text(
                        text = title,
                        color = Color.White,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                    if (note.isNotBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = note,
                            color = Color.White.copy(alpha = 0.70f),
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (snoozeAvailable) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .clip(RoundedCornerShape(50))
                                .background(Color.White.copy(alpha = 0.16f))
                                .border(0.8.dp, Color.White.copy(alpha = 0.30f), RoundedCornerShape(50))
                                .clickable {
                                    sendBroadcast(
                                        Intent(this@TaskAlarmActivity, TaskReminderReceiver::class.java).apply {
                                            action = TaskReminderReceiver.ACTION_SNOOZE_REMINDER
                                            putExtra(TaskReminderReceiver.EXTRA_REMINDER_ID, reminderId)
                                        }
                                    )
                                    finish()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "稍后提醒（${snoozeIntervalMin} 分钟）",
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(58.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xFF0A84FF))
                            .clickable {
                                sendBroadcast(
                                    Intent(this@TaskAlarmActivity, TaskReminderReceiver::class.java).apply {
                                        action = TaskReminderReceiver.ACTION_DISMISS_ALARM
                                        putExtra(TaskReminderReceiver.EXTRA_REMINDER_ID, reminderId)
                                    }
                                )
                                finish()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "关闭闹铃",
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        if (TaskAlarmService.onAlarmStopped === stopCallback) {
            TaskAlarmService.onAlarmStopped = null
        }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_REPEAT_MODE = "extra_repeat_mode"
        const val EXTRA_SNOOZE_AVAILABLE = "extra_snooze_available"
        const val EXTRA_SNOOZE_INTERVAL_MIN = "extra_snooze_interval_min"
    }
}
