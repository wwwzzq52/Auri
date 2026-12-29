package com.example.calmbuds.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.example.calmbuds.MainActivity
import com.example.calmbuds.data.CalendarScheduleRepository
import com.example.calmbuds.model.UserTaskReminder

/**
 * Schedules and cancels exact AlarmManager triggers for user calendar/task reminders.
 * Prefers AlarmManager.setAlarmClock(...) when exact alarms are allowed because it reliably
 * punches through ColorOS O-Freeze, Doze, and screen-off throttling while the app is closed.
 */
object TaskReminderScheduler {

    private const val TAG = "AuriTaskReminder"

    fun schedule(context: Context, reminder: UserTaskReminder) {
        val appCtx = context.applicationContext
        if (reminder.isCompleted) {
            cancel(appCtx, reminder.id)
            return
        }
        val now = System.currentTimeMillis()
        if (reminder.triggerAtMs <= now + 500L) return

        scheduleRaw(
            appCtx = appCtx,
            reminderId = reminder.id,
            title = reminder.title,
            note = reminder.note,
            triggerAtMs = reminder.triggerAtMs,
            isAlarm = reminder.isAlarm,
            ringtoneUri = reminder.ringtoneUri
        )
    }

    /**
     * Fires a real background alarm in [delaySeconds] seconds so the user can press Home or lock
     * the screen and immediately verify system notification + sound + vibration + banner delivery.
     */
    fun scheduleQuickTest(context: Context, delaySeconds: Int = 8) {
        val appCtx = context.applicationContext
        val triggerAt = System.currentTimeMillis() + delaySeconds.coerceAtLeast(3) * 1000L
        scheduleRaw(
            appCtx = appCtx,
            reminderId = TEST_REMINDER_ID,
            title = "聆光 · 后台提醒测试成功",
            note = "即使你已回到桌面或锁屏，也能准时收到日程与待办提醒！",
            triggerAtMs = triggerAt,
            isAlarm = false,
            ringtoneUri = null
        )
    }

    private fun scheduleRaw(
        appCtx: Context,
        reminderId: Long,
        title: String,
        note: String,
        triggerAtMs: Long,
        isAlarm: Boolean,
        ringtoneUri: String?
    ) {
        val am = appCtx.getSystemService(AlarmManager::class.java) ?: return
        val pi = buildPendingIntent(appCtx, reminderId, title, note, isAlarm, ringtoneUri)
        val showPi = PendingIntent.getActivity(
            appCtx,
            requestCodeFor(reminderId) + 10000,
            Intent(appCtx, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            runCatching { am.canScheduleExactAlarms() }.getOrDefault(false)

        var method = "inexact"
        val ok = if (canExact) {
            runCatching {
                am.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAtMs, showPi), pi)
                method = "setAlarmClock"
                true
            }.recoverCatching {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
                method = "setExactAndAllowWhileIdle"
                true
            }.recoverCatching {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
                method = "setAndAllowWhileIdle"
                true
            }.getOrDefault(false)
        } else {
            runCatching {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
                method = "setAndAllowWhileIdle"
                true
            }.getOrDefault(false)
        }

        Log.i(TAG, "Scheduled reminder id=$reminderId at=$triggerAtMs via=$method ok=$ok")
    }

    fun cancel(context: Context, reminderId: Long) {
        val appCtx = context.applicationContext
        val am = appCtx.getSystemService(AlarmManager::class.java) ?: return
        val intent = Intent(appCtx, TaskReminderReceiver::class.java).apply {
            action = TaskReminderReceiver.ACTION_TRIGGER_REMINDER
        }
        val pi = PendingIntent.getBroadcast(
            appCtx,
            requestCodeFor(reminderId),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        ) ?: return
        runCatching { am.cancel(pi) }
        pi.cancel()
    }

    fun rescheduleAllPending(context: Context) {
        val appCtx = context.applicationContext
        val repo = CalendarScheduleRepository.getInstance(appCtx)
        val now = System.currentTimeMillis()
        repo.state.value.taskReminders
            .filter { !it.isCompleted && it.triggerAtMs > now + 1000L }
            .forEach { schedule(appCtx, it) }
    }

    private fun buildPendingIntent(
        context: Context,
        reminderId: Long,
        title: String,
        note: String,
        isAlarm: Boolean,
        ringtoneUri: String?
    ): PendingIntent {
        val intent = Intent(context, TaskReminderReceiver::class.java).apply {
            action = TaskReminderReceiver.ACTION_TRIGGER_REMINDER
            putExtra(TaskReminderReceiver.EXTRA_REMINDER_ID, reminderId)
            putExtra(TaskReminderReceiver.EXTRA_TITLE, title)
            putExtra(TaskReminderReceiver.EXTRA_NOTE, note)
            putExtra(TaskReminderReceiver.EXTRA_IS_ALARM, isAlarm)
            if (!ringtoneUri.isNullOrBlank()) {
                putExtra(TaskReminderReceiver.EXTRA_RINGTONE_URI, ringtoneUri)
            }
        }
        return PendingIntent.getBroadcast(
            context,
            requestCodeFor(reminderId),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun requestCodeFor(reminderId: Long): Int =
        ((reminderId xor (reminderId ushr 32)).toInt() and 0x0FFFFFFF) + 30000

    const val TEST_REMINDER_ID = 9_999_991L
}
