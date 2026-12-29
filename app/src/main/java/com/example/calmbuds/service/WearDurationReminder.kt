package com.example.calmbuds.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.calmbuds.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class WearReminderState(
    val enabled: Boolean = true,
    val thresholdSec: Long = 3600L,
    val repeatEnabled: Boolean = true,
    val continuousWearSec: Long = 0L,
    val isConnected: Boolean = false,
    val remindersSentThisSession: Int = 0,
    val snoozedUntilMs: Long = 0L,
    val lastAlertMs: Long = 0L
) {
    val thresholdMinutes: Int get() = (thresholdSec / 60L).toInt().coerceAtLeast(1)
    val remainingSec: Long get() = (thresholdSec - continuousWearSec).coerceAtLeast(0L)
    val progress: Float get() = (continuousWearSec.toFloat() / thresholdSec.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
    val isOverLimit: Boolean get() = isConnected && continuousWearSec >= thresholdSec
}

/**
 * Tracks continuous Bluetooth headset wearing duration and delivers customizable prolonged-wearing
 * health reminders (Heads-Up Notification + gentle vibration + optional overlay banner fallback),
 * with 15-minute snooze and automatic reset after taking earbuds off for >= 3 minutes.
 */
class WearDurationReminder private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private var continuousWearSec: Long = 0L
    private var disconnectedSinceMs: Long = 0L
    private var remindersSent: Int = 0
    private var nextReminderAtSec: Long = Long.MAX_VALUE
    private var snoozedUntilMs: Long = 0L
    private var lastAlertMs: Long = 0L
    private var currentlyConnected: Boolean = false
    private var lastDeviceName: String = "蓝牙耳机"

    private val _state = MutableStateFlow(buildState())
    val state: StateFlow<WearReminderState> = _state.asStateFlow()

    init {
        createChannel()
        restorePersistedWearSession()
        recomputeNextTrigger()
        publishState()
    }

    private fun restorePersistedWearSession() {
        val lastTick = prefs.getLong(KEY_LAST_TICK_MS, 0L)
        val savedSec = prefs.getLong(KEY_SAVED_WEAR_SEC, 0L)
        if (lastTick > 0L && savedSec > 0L && (System.currentTimeMillis() - lastTick) < REST_RESET_MS) {
            continuousWearSec = savedSec
            disconnectedSinceMs = lastTick
        }
    }

    private fun persistWearSession(nowMs: Long) {
        prefs.edit()
            .putLong(KEY_SAVED_WEAR_SEC, continuousWearSec)
            .putLong(KEY_LAST_TICK_MS, nowMs)
            .apply()
    }

    fun isEnabled(): Boolean = prefs.getBoolean(KEY_ENABLED, true)

    fun getThresholdSeconds(): Long {
        val savedSec = prefs.getLong(KEY_SECONDS, -1L)
        if (savedSec > 0L) return savedSec.coerceIn(MIN_SECONDS, MAX_SECONDS)
        val legacyMin = prefs.getInt(KEY_MINUTES, DEFAULT_MINUTES).coerceIn(1, 360)
        return (legacyMin * 60L).coerceIn(MIN_SECONDS, MAX_SECONDS)
    }

    fun getThresholdMinutes(): Int = (getThresholdSeconds() / 60L).toInt().coerceAtLeast(1)

    fun isRepeatEnabled(): Boolean = prefs.getBoolean(KEY_REPEAT, true)

    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
        if (!enabled) {
            cancelNotification()
        } else {
            recomputeNextTrigger()
        }
        publishState()
    }

    fun setThresholdSeconds(seconds: Long) {
        val clamped = seconds.coerceIn(MIN_SECONDS, MAX_SECONDS)
        prefs.edit()
            .putLong(KEY_SECONDS, clamped)
            .putInt(KEY_MINUTES, (clamped / 60L).toInt().coerceAtLeast(1))
            .apply()
        recomputeNextTrigger()
        publishState()
    }

    fun setThresholdMinutes(minutes: Int) {
        setThresholdSeconds(minutes.toLong() * 60L)
    }

    fun setRepeatEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_REPEAT, enabled).apply()
        recomputeNextTrigger()
        publishState()
    }

    fun onConnected(deviceName: String?, nowMs: Long = System.currentTimeMillis()) {
        if (!deviceName.isNullOrBlank()) {
            lastDeviceName = deviceName
        }
        if (!currentlyConnected) {
            currentlyConnected = true
            // Only reset the continuous timer if earbuds were off for >= 3 minutes (true ear rest)
            if (disconnectedSinceMs > 0L && nowMs - disconnectedSinceMs >= REST_RESET_MS) {
                resetSessionInternal()
            }
            disconnectedSinceMs = 0L
            recomputeNextTrigger()
            publishState()
        }
    }

    fun onDisconnected(nowMs: Long = System.currentTimeMillis()) {
        if (currentlyConnected) {
            currentlyConnected = false
            disconnectedSinceMs = nowMs
            persistWearSession(nowMs)
            publishState()
        }
    }

    fun onConnectedTick(stepSec: Long, deviceName: String?, nowMs: Long = System.currentTimeMillis()) {
        if (!deviceName.isNullOrBlank()) {
            lastDeviceName = deviceName
        }
        if (!currentlyConnected) {
            onConnected(deviceName, nowMs)
        }
        continuousWearSec += stepSec.coerceAtLeast(1L)
        if (continuousWearSec % 15L == 0L || continuousWearSec >= getThresholdSeconds()) {
            persistWearSession(nowMs)
        }

        val enabled = isEnabled()
        val thresholdSec = getThresholdSeconds()

        if (enabled &&
            nowMs >= snoozedUntilMs &&
            continuousWearSec >= thresholdSec &&
            continuousWearSec >= nextReminderAtSec
        ) {
            remindersSent++
            lastAlertMs = nowMs
            nextReminderAtSec = if (isRepeatEnabled()) {
                continuousWearSec + thresholdSec.coerceAtMost(REPEAT_INTERVAL_SEC)
            } else {
                Long.MAX_VALUE
            }
            sendReminderAlert(
                wearSeconds = continuousWearSec,
                deviceName = lastDeviceName,
                isTest = false
            )
        }
        publishState()
    }

    fun snooze(minutes: Int = SNOOZE_MINUTES) {
        val now = System.currentTimeMillis()
        snoozedUntilMs = now + minutes * 60_000L
        nextReminderAtSec = continuousWearSec + minutes * 60L
        cancelNotification()
        publishState()
        Log.i(TAG, "Wear reminder snoozed for ${minutes}min")
    }

    fun resetSession() {
        resetSessionInternal()
        cancelNotification()
        publishState()
        Log.i(TAG, "Wear reminder session timer reset by user")
    }

    fun sendTestReminder(deviceName: String?) {
        val name = deviceName?.takeIf { it.isNotBlank() } ?: lastDeviceName
        sendReminderAlert(
            wearSeconds = getThresholdSeconds(),
            deviceName = name,
            isTest = true
        )
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun resetSessionInternal() {
        continuousWearSec = 0L
        remindersSent = 0
        snoozedUntilMs = 0L
        nextReminderAtSec = getThresholdSeconds()
        prefs.edit()
            .remove(KEY_SAVED_WEAR_SEC)
            .remove(KEY_LAST_TICK_MS)
            .apply()
    }

    private fun recomputeNextTrigger() {
        val thresholdSec = getThresholdSeconds()
        nextReminderAtSec = when {
            remindersSent == 0 -> thresholdSec
            isRepeatEnabled() -> maxOf(thresholdSec, continuousWearSec + REPEAT_INTERVAL_SEC)
            else -> Long.MAX_VALUE
        }
    }

    private fun sendReminderAlert(wearSeconds: Long, deviceName: String, isTest: Boolean) {
        createChannel()
        triggerGentleVibration()

        val durationLabel = formatDurationHuman(wearSeconds)
        val title = if (isTest) {
            "佩戴提醒测试 · 设定 $durationLabel"
        } else {
            "已连续佩戴耳机 $durationLabel"
        }
        val body = "建议摘下「$deviceName」让双耳休息几分钟，保护听力健康。"

        val postedNotification = if (hasNotificationPermission()) {
            val openIntent = PendingIntent.getActivity(
                appContext,
                200,
                Intent(appContext, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val resetIntent = PendingIntent.getBroadcast(
                appContext,
                202,
                Intent(appContext, WearReminderActionReceiver::class.java).apply {
                    action = WearReminderActionReceiver.ACTION_RESET
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_headset)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .setContentIntent(openIntent)
                .addAction(0, "知道了", resetIntent)
                .addAction(0, "打开 Auri", openIntent)
                .build()

            runCatching {
                appContext.getSystemService(NotificationManager::class.java)
                    ?.notify(NOTIFICATION_ID, notification)
                true
            }.getOrDefault(false)
        } else {
            false
        }

        // Also show sleek floating top glass banner if overlay permission is granted
        if (Settings.canDrawOverlays(appContext)) {
            HeadsetPopupWindowManager.showWearReminderBanner(
                context = appContext,
                title = title,
                message = body,
                onAcknowledge = { resetSession() }
            )
        }

        Log.i(TAG, "Sent wear reminder (isTest=$isTest, notified=$postedNotification): $title")
    }

    private fun cancelNotification() {
        runCatching {
            appContext.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        }
    }

    private fun triggerGentleVibration() {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                appContext.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appContext.getSystemService(Vibrator::class.java)
            } ?: return
            if (!vibrator.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(
                    VibrationEffect.createWaveform(
                        longArrayOf(0L, 120L, 90L, 160L),
                        intArrayOf(0, 140, 0, 180),
                        -1
                    )
                )
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(longArrayOf(0L, 120L, 90L, 160L), -1)
            }
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = appContext.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "长时间佩戴护耳提醒",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "连续佩戴耳机达到自定义时长时提醒休息双耳"
                enableVibration(true)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildState(): WearReminderState = WearReminderState(
        enabled = isEnabled(),
        thresholdSec = getThresholdSeconds(),
        repeatEnabled = isRepeatEnabled(),
        continuousWearSec = continuousWearSec,
        isConnected = currentlyConnected,
        remindersSentThisSession = remindersSent,
        snoozedUntilMs = snoozedUntilMs,
        lastAlertMs = lastAlertMs
    )

    private fun publishState() {
        _state.value = buildState()
    }

    companion object {
        private const val TAG = "CalmWearReminder"
        private const val PREFS_NAME = "calmbuds_prefs"
        private const val KEY_ENABLED = "wear_reminder_enabled"
        private const val KEY_MINUTES = "wear_reminder_minutes"
        private const val KEY_SECONDS = "wear_reminder_seconds"
        private const val KEY_REPEAT = "wear_reminder_repeat"
        private const val KEY_SAVED_WEAR_SEC = "wear_reminder_saved_sec"
        private const val KEY_LAST_TICK_MS = "wear_reminder_last_tick_ms"

        const val DEFAULT_MINUTES = 60
        const val MIN_SECONDS = 5L
        const val MAX_SECONDS = 24L * 3600L // up to 24 hours
        private const val SNOOZE_MINUTES = 15
        private const val REPEAT_INTERVAL_SEC = 15 * 60L
        private const val REST_RESET_MS = 3 * 60_000L

        fun formatDurationHuman(seconds: Long): String {
            val s = seconds.coerceAtLeast(1L)
            return when {
                s < 60L -> "${s} 秒"
                s % 3600L == 0L -> "${s / 3600L} 小时"
                s >= 3600L -> {
                    val h = s / 3600L
                    val m = (s % 3600L) / 60L
                    if (m > 0L) "${h} 小时 ${m} 分钟" else "${h} 小时"
                }
                s % 60L == 0L -> "${s / 60L} 分钟"
                else -> "${s / 60L} 分 ${s % 60L} 秒"
            }
        }

        private const val CHANNEL_ID = "calmbuds_wear_reminder"
        private const val NOTIFICATION_ID = 1003

        @Volatile
        private var instance: WearDurationReminder? = null

        fun getInstance(context: Context): WearDurationReminder {
            return instance ?: synchronized(this) {
                instance ?: WearDurationReminder(context.applicationContext).also { instance = it }
            }
        }
    }
}
