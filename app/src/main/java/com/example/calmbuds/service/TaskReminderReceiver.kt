package com.example.calmbuds.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.calmbuds.MainActivity
import com.example.calmbuds.data.CalendarScheduleRepository

/**
 * Delivers user-scheduled calendar/task reminders reliably even when the app is backgrounded or
 * the screen is locked:
 * - Acquires a brief PARTIAL_WAKE_LOCK during notification dispatch.
 * - Uses IMPORTANCE_HIGH channel v2 with audible notification tone + vibration + public lockscreen.
 * - Posts a floating glass banner if overlay permission is granted.
 */
class TaskReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val appCtx = context.applicationContext
        val reminderId = intent.getLongExtra(EXTRA_REMINDER_ID, -1L)
        val title = intent.getStringExtra(EXTRA_TITLE)?.takeIf { it.isNotBlank() } ?: "日程提醒"
        val note = intent.getStringExtra(EXTRA_NOTE).orEmpty()
        val isAlarm = intent.getBooleanExtra(EXTRA_IS_ALARM, false)
        val ringtoneUri = intent.getStringExtra(EXTRA_RINGTONE_URI)

        when (intent.action) {
            ACTION_DISMISS_ALARM -> {
                TaskAlarmService.stopAlarm(appCtx)
                cancelNotification(appCtx, reminderId)
            }
            ACTION_COMPLETE_REMINDER -> {
                TaskAlarmService.stopAlarm(appCtx)
                if (reminderId > 0L && reminderId != TaskReminderScheduler.TEST_REMINDER_ID) {
                    CalendarScheduleRepository.getInstance(appCtx).setTaskCompleted(reminderId, true)
                }
                cancelNotification(appCtx, reminderId)
            }
            ACTION_SNOOZE_REMINDER -> {
                TaskAlarmService.stopAlarm(appCtx)
                if (reminderId > 0L && reminderId != TaskReminderScheduler.TEST_REMINDER_ID) {
                    CalendarScheduleRepository.getInstance(appCtx).snoozeTaskReminder(reminderId, 10)
                }
                cancelNotification(appCtx, reminderId)
            }
            ACTION_TRIGGER_REMINDER -> {
                var effectiveAlarm = isAlarm
                var effectiveRingtone = ringtoneUri
                if (reminderId > 0L && reminderId != TaskReminderScheduler.TEST_REMINDER_ID) {
                    val repo = CalendarScheduleRepository.getInstance(appCtx)
                    val stored = repo.state.value.taskReminders.firstOrNull { it.id == reminderId }
                    if (stored != null && stored.isCompleted) return
                    if (stored != null) {
                        effectiveAlarm = stored.isAlarm
                        effectiveRingtone = stored.ringtoneUri ?: ringtoneUri
                    }
                }
                if (effectiveAlarm) {
                    val started = TaskAlarmService.startAlarm(appCtx, reminderId, title, note, effectiveRingtone)
                    if (!started) {
                        deliverAlert(appCtx, reminderId, title, note)
                    }
                } else {
                    deliverAlert(appCtx, reminderId, title, note)
                }
            }
        }
    }

    private fun deliverAlert(appCtx: Context, reminderId: Long, title: String, note: String) {
        val pm = appCtx.getSystemService(PowerManager::class.java)
        val wl = runCatching {
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Auri:TaskReminderWake")?.apply {
                setReferenceCounted(false)
                acquire(5000L)
            }
        }.getOrNull()

        try {
            createChannel(appCtx)
            triggerGentleVibration(appCtx)

            val body = note.ifBlank { "你设定的提醒时间到了" }
            val notifId = notifIdFor(reminderId)
            val isTest = reminderId == TaskReminderScheduler.TEST_REMINDER_ID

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

                val builder = NotificationCompat.Builder(appCtx, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_popup_reminder)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                    .setDefaults(NotificationCompat.DEFAULT_ALL)
                    .setPriority(NotificationCompat.PRIORITY_MAX)
                    .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                    .setCategory(NotificationCompat.CATEGORY_ALARM)
                    .setAutoCancel(true)
                    .setContentIntent(openIntent)

                if (!isTest) {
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
                    builder.addAction(0, "已完成", completeIntent)
                    builder.addAction(0, "10分钟后再提醒", snoozeIntent)
                }

                runCatching {
                    appCtx.getSystemService(NotificationManager::class.java)?.notify(notifId, builder.build())
                }.onFailure { err ->
                    Log.w(TAG, "Failed to post task reminder notification", err)
                }
            }

            if (Settings.canDrawOverlays(appCtx)) {
                HeadsetPopupWindowManager.showWearReminderBanner(
                    context = appCtx,
                    title = title,
                    message = body,
                    accentEmoji = "🗓️",
                    onAcknowledge = {
                        if (reminderId > 0L && !isTest) {
                            CalendarScheduleRepository.getInstance(appCtx).setTaskCompleted(reminderId, true)
                        }
                        cancelNotification(appCtx, reminderId)
                    }
                )
            }
            Log.i(TAG, "Delivered reminder alert id=$reminderId title=$title canNotify=$canNotify")
        } finally {
            runCatching { if (wl?.isHeld == true) wl.release() }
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
                        longArrayOf(0L, 120L, 80L, 180L),
                        intArrayOf(0, 180, 0, 220),
                        -1
                    )
                )
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(longArrayOf(0L, 120L, 80L, 180L), -1)
            }
        }
    }

    private fun createChannel(appCtx: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = appCtx.getSystemService(NotificationManager::class.java) ?: return
            val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val channel = NotificationChannel(
                CHANNEL_ID,
                "日程与待办提醒（高优先级）",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "用户新建的日程安排与系统日历事件到点响铃震动提醒"
                enableVibration(true)
                enableLights(true)
                setSound(soundUri, attrs)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val TAG = "AuriTaskReminder"
        const val ACTION_TRIGGER_REMINDER = "com.example.calmbuds.ACTION_TRIGGER_TASK_REMINDER"
        const val ACTION_COMPLETE_REMINDER = "com.example.calmbuds.ACTION_COMPLETE_TASK_REMINDER"
        const val ACTION_SNOOZE_REMINDER = "com.example.calmbuds.ACTION_SNOOZE_TASK_REMINDER"
        const val ACTION_DISMISS_ALARM = "com.example.calmbuds.ACTION_DISMISS_TASK_ALARM"
        const val EXTRA_REMINDER_ID = "extra_reminder_id"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_NOTE = "extra_note"
        const val EXTRA_IS_ALARM = "extra_is_alarm"
        const val EXTRA_RINGTONE_URI = "extra_ringtone_uri"
        private const val CHANNEL_ID = "calmbuds_task_reminder_v2"
    }
}
