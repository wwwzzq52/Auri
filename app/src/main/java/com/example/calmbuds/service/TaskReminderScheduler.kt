package com.example.calmbuds.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.example.calmbuds.data.CalendarScheduleRepository
import com.example.calmbuds.model.UserTaskReminder

/**
 * Schedules and cancels local AlarmManager triggers for user calendar/task reminders.
 * Gracefully falls back to setAndAllowWhileIdle when exact-alarm privilege is unavailable
 * on Android 12–17 so scheduling never throws SecurityException.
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
        if (reminder.triggerAtMs <= now + 1000L) return

        val am = appCtx.getSystemService(AlarmManager::class.java) ?: return
        val pi = buildPendingIntent(appCtx, reminder)

        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            runCatching { am.canScheduleExactAlarms() }.getOrDefault(false)

        val scheduled = runCatching {
            if (canExact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.triggerAtMs, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.triggerAtMs, pi)
            }
            true
        }.onFailure { err ->
            Log.w(TAG, "Exact alarm fallback failed for id=${reminder.id}", err)
            runCatching {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.triggerAtMs, pi)
            }
        }.getOrDefault(false)

        Log.i(TAG, "Scheduled reminder id=${reminder.id} at=${reminder.triggerAtMs} exact=$canExact ok=$scheduled")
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

    private fun buildPendingIntent(context: Context, reminder: UserTaskReminder): PendingIntent {
        val intent = Intent(context, TaskReminderReceiver::class.java).apply {
            action = TaskReminderReceiver.ACTION_TRIGGER_REMINDER
            putExtra(TaskReminderReceiver.EXTRA_REMINDER_ID, reminder.id)
            putExtra(TaskReminderReceiver.EXTRA_TITLE, reminder.title)
            putExtra(TaskReminderReceiver.EXTRA_NOTE, reminder.note)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCodeFor(reminder.id),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun requestCodeFor(reminderId: Long): Int = ((reminderId xor (reminderId ushr 32)).toInt() and 0x0FFFFFFF) + 30000
}
