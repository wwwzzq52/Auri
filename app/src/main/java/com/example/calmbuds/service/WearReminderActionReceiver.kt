package com.example.calmbuds.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Handles notification action buttons ("15分钟后再提醒" / "重新计时") directly from the
 * notification shade without needing to launch MainActivity.
 */
class WearReminderActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val reminder = WearDurationReminder.getInstance(context)
        when (intent.action) {
            ACTION_SNOOZE -> reminder.snooze(15)
            ACTION_RESET -> reminder.resetSession()
        }
    }

    companion object {
        const val ACTION_SNOOZE = "com.example.calmbuds.WEAR_REMINDER_SNOOZE"
        const val ACTION_RESET = "com.example.calmbuds.WEAR_REMINDER_RESET"
    }
}
