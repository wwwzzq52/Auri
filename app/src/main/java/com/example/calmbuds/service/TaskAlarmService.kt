package com.example.calmbuds.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.calmbuds.data.CalendarScheduleRepository
import com.example.calmbuds.model.AlarmRepeatMode
import com.example.calmbuds.model.AlarmVibrationMode
import com.example.calmbuds.ui.TaskAlarmActivity

/**
 * Foreground alarm playback service invoked directly by AlarmManager via
 * PendingIntent.getForegroundService(...) so ColorOS/MIUI/OriginOS cannot drop the trigger
 * when the app is swiped away or the screen is off.
 */
class TaskAlarmService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var mediaPlayer: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var screenWakeLock: PowerManager.WakeLock? = null
    private var currentReminderId: Long = -1L
    private val autoStopRunnable = Runnable {
        Log.i(TAG, "Auto-stopping alarm id=$currentReminderId after ${AUTO_STOP_MS}ms")
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        val reminderId = intent?.getLongExtra(TaskReminderReceiver.EXTRA_REMINDER_ID, -1L) ?: -1L
        val extraTitle = intent?.getStringExtra(TaskReminderReceiver.EXTRA_TITLE)
            ?.takeIf { it.isNotBlank() } ?: "闹钟"
        val extraNote = intent?.getStringExtra(TaskReminderReceiver.EXTRA_NOTE).orEmpty()
        val extraRingtoneUri = intent?.getStringExtra(TaskReminderReceiver.EXTRA_RINGTONE_URI)
        currentReminderId = reminderId

        createAlarmChannel(this)
        val repo = CalendarScheduleRepository.getInstance(applicationContext)
        val stored = if (reminderId > 0L) {
            repo.state.value.taskReminders.firstOrNull { it.id == reminderId }
        } else null

        // Always enter foreground immediately to honor Android 8+ startForegroundService contract
        val notifId = notifIdFor(reminderId)
        val shouldAbort = stored != null && (stored.isCompleted || !stored.isEnabled)
        if (shouldAbort) {
            val stub = buildMinimalForegroundNotification(extraTitle)
            promoteForeground(notifId, stub)
            stopSelf()
            return START_NOT_STICKY
        }

        val title = stored?.title?.takeIf { it.isNotBlank() } ?: extraTitle
        val note = stored?.note?.takeIf { it.isNotBlank() } ?: extraNote
        val ringtoneUri = stored?.ringtoneUri ?: extraRingtoneUri
        val vibrationMode = stored?.vibrationMode ?: AlarmVibrationMode.DEFAULT
        val repeatMode = stored?.repeatMode ?: AlarmRepeatMode.ONCE
        val snoozeIntervalMin = stored?.snoozeIntervalMin ?: 5
        val snoozeMaxCount = stored?.snoozeMaxCount ?: 3
        val snoozeUsedCount = stored?.snoozeUsedCount ?: 0
        val snoozeAvailable = (stored?.snoozeEnabled ?: true) && snoozeUsedCount < snoozeMaxCount

        acquireWakeLocks()

        val notification = buildAlarmNotification(
            reminderId = reminderId,
            title = title,
            note = note,
            repeatMode = repeatMode,
            snoozeAvailable = snoozeAvailable,
            snoozeIntervalMin = snoozeIntervalMin
        )
        promoteForeground(notifId, notification)

        // Ensure repeating weekday/custom-day alarms arm their next future day immediately
        if (stored != null && (repeatMode == AlarmRepeatMode.WEEKDAYS || repeatMode == AlarmRepeatMode.CUSTOM_DAYS)) {
            repo.rescheduleNextIfRepeating(stored.id)
        }

        startLoopingRingtone(ringtoneUri)
        startRepeatingVibration(vibrationMode)

        // Also open full-screen lockscreen alarm activity if overlay/activity launch is permitted
        runCatching {
            val activityIntent = buildAlarmActivityIntent(
                reminderId = reminderId,
                title = title,
                note = note,
                repeatMode = repeatMode,
                snoozeAvailable = snoozeAvailable,
                snoozeIntervalMin = snoozeIntervalMin
            )
            startActivity(activityIntent)
        }

        if (Settings.canDrawOverlays(this)) {
            HeadsetPopupWindowManager.showWearReminderBanner(
                context = this,
                title = title,
                message = note.ifBlank { "闹铃时间到了" },
                accentEmoji = "⏰",
                onAcknowledge = {
                    if (reminderId > 0L) {
                        repo.onAlarmDismissed(reminderId)
                    }
                    stopAlarm(applicationContext)
                }
            )
        }

        handler.removeCallbacks(autoStopRunnable)
        handler.postDelayed(autoStopRunnable, AUTO_STOP_MS)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(autoStopRunnable)
        stopRingtonePlayer()
        stopVibration()
        releaseWakeLocks()
        if (currentReminderId != -1L) {
            runCatching {
                getSystemService(NotificationManager::class.java)?.cancel(notifIdFor(currentReminderId))
            }
        }
        onAlarmStopped?.invoke()
        super.onDestroy()
    }

    private fun promoteForeground(notifId: Int, notification: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(notifId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(notifId, notification)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Failed startForeground for alarm", t)
            runCatching { getSystemService(NotificationManager::class.java)?.notify(notifId, notification) }
        }
    }

    private fun buildMinimalForegroundNotification(title: String): Notification {
        return NotificationCompat.Builder(this, ALARM_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSound(null)
            .build()
    }

    private fun buildAlarmActivityIntent(
        reminderId: Long,
        title: String,
        note: String,
        repeatMode: AlarmRepeatMode,
        snoozeAvailable: Boolean,
        snoozeIntervalMin: Int
    ): Intent = Intent(this, TaskAlarmActivity::class.java).apply {
        addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
        )
        putExtra(TaskReminderReceiver.EXTRA_REMINDER_ID, reminderId)
        putExtra(TaskReminderReceiver.EXTRA_TITLE, title)
        putExtra(TaskReminderReceiver.EXTRA_NOTE, note)
        putExtra(TaskAlarmActivity.EXTRA_REPEAT_MODE, repeatMode.name)
        putExtra(TaskAlarmActivity.EXTRA_SNOOZE_AVAILABLE, snoozeAvailable)
        putExtra(TaskAlarmActivity.EXTRA_SNOOZE_INTERVAL_MIN, snoozeIntervalMin)
    }

    private fun buildAlarmNotification(
        reminderId: Long,
        title: String,
        note: String,
        repeatMode: AlarmRepeatMode,
        snoozeAvailable: Boolean,
        snoozeIntervalMin: Int
    ): Notification {
        val body = note.ifBlank { "闹铃时间到了" }
        val notifId = notifIdFor(reminderId)
        val fullScreenPi = PendingIntent.getActivity(
            this,
            notifId,
            buildAlarmActivityIntent(reminderId, title, note, repeatMode, snoozeAvailable, snoozeIntervalMin),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val dismissIntent = PendingIntent.getBroadcast(
            this,
            notifId + 11,
            Intent(this, TaskReminderReceiver::class.java).apply {
                action = TaskReminderReceiver.ACTION_DISMISS_ALARM
                putExtra(TaskReminderReceiver.EXTRA_REMINDER_ID, reminderId)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val snoozeIntent = PendingIntent.getBroadcast(
            this,
            notifId + 12,
            Intent(this, TaskReminderReceiver::class.java).apply {
                action = TaskReminderReceiver.ACTION_SNOOZE_REMINDER
                putExtra(TaskReminderReceiver.EXTRA_REMINDER_ID, reminderId)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val builder = NotificationCompat.Builder(this, ALARM_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setSound(null)
            .setContentIntent(fullScreenPi)
            .setFullScreenIntent(fullScreenPi, true)
            .setDeleteIntent(dismissIntent)
            .addAction(0, "关闭闹铃", dismissIntent)

        if (snoozeAvailable) {
            builder.addAction(0, "稍后提醒（${snoozeIntervalMin}分钟）", snoozeIntent)
        }
        return builder.build()
    }

    private fun startLoopingRingtone(ringtoneUriStr: String?) {
        stopRingtonePlayer()
        val candidates = buildRingtoneCandidates(ringtoneUriStr)
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        for (uri in candidates) {
            val started = runCatching {
                val mp = MediaPlayer()
                mp.setAudioAttributes(attrs)
                mp.setDataSource(this, uri)
                mp.isLooping = true
                mp.prepare()
                mp.start()
                mediaPlayer = mp
                Log.i(TAG, "Alarm playing uri=$uri")
                true
            }.onFailure { err ->
                Log.w(TAG, "Failed playing alarm uri=$uri", err)
            }.getOrDefault(false)
            if (started) return
        }
    }

    private fun stopRingtonePlayer() {
        runCatching { mediaPlayer?.stop() }
        runCatching { mediaPlayer?.release() }
        mediaPlayer = null
    }

    private fun startRepeatingVibration(mode: AlarmVibrationMode) {
        if (mode == AlarmVibrationMode.OFF) return
        runCatching {
            val v = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Vibrator::class.java)
            } ?: return
            if (!v.hasVibrator()) return
            vibrator = v

            val (pattern, amps) = when (mode) {
                AlarmVibrationMode.DEFAULT ->
                    longArrayOf(0L, 450L, 350L, 450L, 750L) to intArrayOf(0, 200, 0, 200, 0)
                AlarmVibrationMode.STRONG ->
                    longArrayOf(0L, 650L, 180L, 650L, 180L) to intArrayOf(0, 255, 0, 255, 0)
                AlarmVibrationMode.HEARTBEAT ->
                    longArrayOf(0L, 140L, 120L, 220L, 680L) to intArrayOf(0, 220, 0, 255, 0)
                AlarmVibrationMode.GENTLE ->
                    longArrayOf(0L, 240L, 320L, 360L, 720L) to intArrayOf(0, 80, 0, 150, 0)
                AlarmVibrationMode.OFF -> return
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createWaveform(pattern, amps, 0))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(pattern, 0)
            }
        }
    }

    private fun stopVibration() {
        runCatching { vibrator?.cancel() }
        vibrator = null
    }

    @Suppress("DEPRECATION")
    private fun acquireWakeLocks() {
        val pm = getSystemService(PowerManager::class.java) ?: return
        runCatching {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Auri:TaskAlarmWake").apply {
                setReferenceCounted(false)
                acquire(AUTO_STOP_MS + 5_000L)
            }
        }
        runCatching {
            screenWakeLock = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "Auri:TaskAlarmScreenWake"
            ).apply {
                setReferenceCounted(false)
                acquire(6_000L)
            }
        }
    }

    private fun releaseWakeLocks() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
        runCatching { if (screenWakeLock?.isHeld == true) screenWakeLock?.release() }
        screenWakeLock = null
    }

    private fun buildRingtoneCandidates(rawUri: String?): List<Uri> = buildList {
        rawUri?.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull()?.let(::add) }
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)?.let(::add)
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)?.let(::add)
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)?.let(::add)
    }.distinct()

    companion object {
        private const val TAG = "AuriTaskAlarm"
        const val ALARM_CHANNEL_ID = "calmbuds_task_alarm_v1"
        const val ACTION_ALARM_TRIGGER = "com.example.calmbuds.ACTION_ALARM_TRIGGER"
        private const val ACTION_START = "com.example.calmbuds.ACTION_ALARM_START"
        private const val ACTION_STOP = "com.example.calmbuds.ACTION_ALARM_STOP"
        private const val AUTO_STOP_MS = 60_000L

        @Volatile
        var onAlarmStopped: (() -> Unit)? = null

        fun notifIdFor(reminderId: Long): Int = 5000 + ((reminderId and 0x7FFF).toInt())

        fun startAlarm(
            context: Context,
            reminderId: Long,
            title: String,
            note: String,
            ringtoneUri: String?
        ): Boolean {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, TaskAlarmService::class.java).apply {
                action = ACTION_START
                putExtra(TaskReminderReceiver.EXTRA_REMINDER_ID, reminderId)
                putExtra(TaskReminderReceiver.EXTRA_TITLE, title)
                putExtra(TaskReminderReceiver.EXTRA_NOTE, note)
                if (!ringtoneUri.isNullOrBlank()) {
                    putExtra(TaskReminderReceiver.EXTRA_RINGTONE_URI, ringtoneUri)
                }
            }
            return runCatching {
                ContextCompat.startForegroundService(appCtx, intent)
                true
            }.onFailure { err ->
                Log.e(TAG, "Unable to start TaskAlarmService", err)
            }.getOrDefault(false)
        }

        fun stopAlarm(context: Context) {
            val appCtx = context.applicationContext
            runCatching {
                appCtx.stopService(Intent(appCtx, TaskAlarmService::class.java))
            }
        }

        private fun createAlarmChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(NotificationManager::class.java) ?: return
                val channel = NotificationChannel(
                    ALARM_CHANNEL_ID,
                    "日程闹铃（强提醒）",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "以系统闹铃音量循环响铃与震动的强提醒通道"
                    setSound(null, null)
                    enableVibration(false)
                    enableLights(true)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
                nm.createNotificationChannel(channel)
            }
        }
    }
}
