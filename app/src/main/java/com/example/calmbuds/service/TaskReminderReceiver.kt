package com.example.calmbuds.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.calmbuds.MainActivity
import com.example.calmbuds.data.CalendarScheduleRepository

/**
 * Delivers user-scheduled calendar/task reminders via high-priority notification, gentle
 * vibration, and (when overlay permission is granted) Auri's floating glass top banner.
 */
class TaskReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val appCtx = context.applicationContext
        val reminderId = intent.getLongExtra(EXTRA_REMINDER_ID, -1L)
        val title = intent.getStringExtra(EXTRA_TITLE)?.takeIf { it.isNotBlank() } ?: "日程提醒"
        val note = intent.getStringExtra(EXTRA_NOTE).orEmpty()

        when (intent.action) {
            ACTION_COMPLETE_REMINDER -> {
                if (reminderId > 0L) {
                    CalendarScheduleRepository.getInstance(appCtx).setTaskCompleted(reminderId, true)
                    cancelNotification(appCtx, reminderId)
                }
            }
            ACTION_SNOOZE_REMINDER -> {
                if (reminderId > 0L) {
                    CalendarScheduleRepository.getInstance(appCtx).snoozeTaskReminder(reminderId, 10)
                    cancelNotification(appCtx, reminderId)
                }
            }
            ACTION_TRIGGER_REMINDER -> {
                if (reminderId > 0L) {
                    val repo = CalendarScheduleRepository.getInstance(appCtx)
                    val stored = repo.state.value.taskReminders.firstOrNull { it.id == reminderId }
                    if (stored != null && stored.isCompleted) return
                }
                deliverAlert(appCtx, reminderId, title, note)
            }
        }
    }

    private fun deliverAlert(appCtx: Context, reminderId: Long, title: String, note: String) {
        createChannel(appCtx)
        triggerGentleVibration(appCtx)

        val body = note.ifBlank { "你设定的提醒时间到了" }
        val notifId = notifIdFor(reminderId)

        val canNotify = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                appCtx,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

        if (canNotify) {
            val openIntent = PendingIntent.getActivity(
                appCtx,
                notifId,
                Intent(appCtx, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val completeIntent = PendingIntent.getBroadcast(
                appCtx,
                notifId + 1,
                Intent(appCtx, TaskReminderReceiver::class.java).apply {
                    action = ACTION_COMPLETE_REMINDER
                    putExtra(EXTRA_REMINDER_ID, reminderId)
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val snoozeIntent = PendingIntent.getBroadcast(
                appCtx,
                notifId + 2,
                Intent(appCtx, TaskReminderReceiver::class.java).apply {
                    action = ACTION_SNOOZE_REMINDER
                    putExtra(EXTRA_REMINDER_ID, reminderId)
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            val notification = NotificationCompat.Builder(appCtx, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .setContentIntent(openIntent)
                .addAction(0, "已完成", completeIntent)
                .addAction(0, "10分钟后再提醒", snoozeIntent)
                .build()

            runCatching {
                appCtx.getSystemService(NotificationManager::class.java)?.notify(notifId, notification)
            }
        }

        if (Settings.canDrawOverlays(appCtx)) {
            HeadsetPopupWindowManager.showWearReminderBanner(
                context = appCtx,
                title = title,
                message = body,
                accentEmoji = "🗓️",
                onAcknowledge = {
                    if (reminderId > 0L) {
                        CalendarScheduleRepository.getInstance(appCtx).setTaskCompleted(reminderId, true)
                        cancelNotification(appCtx, reminderId)
                    }
                }
            )
        }
    }

    private fun cancelNotification(appCtx: Context, reminderId: Long) {
        runCatching {
            appCtx.getSystemService(NotificationManager::class.java)?.cancel(notifIdFor(reminderId))
        }
    }

    private fun notifIdFor(reminderId: Long): Int = 4000 + ((reminderId and 0x7FFF).toInt())

    private fun triggerGentleVibration(appCtx: Context) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                appCtx.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appCtx.getSystemService(Vibrator::class.java)
            } ?: return
            if (!vibrator.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(
                    VibrationEffect.createWaveform(
                        longArrayOf(0L, 100L, 80L, 140L),
                        intArrayOf(0, 150, 0, 190),
                        -1
                    )
                )
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(longArrayOf(0L, 100L, 80L, 140L), -1)
            }
        }
    }

    private fun createChannel(appCtx: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = appCtx.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "日程与待办提醒",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "用户新建的日程安排与系统日历事件到点提醒"
                enableVibration(true)
            }
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        const val ACTION_TRIGGER_REMINDER = "com.example.calmbuds.ACTION_TRIGGER_TASK_REMINDER"
        const val ACTION_COMPLETE_REMINDER = "com.example.calmbuds.ACTION_COMPLETE_TASK_REMINDER"
        const val ACTION_SNOOZE_REMINDER = "com.example.calmbuds.ACTION_SNOOZE_TASK_REMINDER"
        const val EXTRA_REMINDER_ID = "extra_reminder_id"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_NOTE = "extra_note"
        private const val CHANNEL_ID = "calmbuds_task_reminder_v1"
    }
}
