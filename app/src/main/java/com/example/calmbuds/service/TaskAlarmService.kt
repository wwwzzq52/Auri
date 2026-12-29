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
import com.example.calmbuds.MainActivity
import com.example.calmbuds.data.CalendarScheduleRepository

/**
 * Foreground alarm playback service for schedule reminders configured in "闹铃提醒" mode.
 *
 * Uses USAGE_ALARM + looping MediaPlayer so it sounds reliably on the system alarm stream
 * (bypassing media mute), vibrates in a repeating pattern, displays an ongoing notification
 * with Dismiss / Snooze actions, and auto-stops after 60 seconds.
 */
class TaskAlarmService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var mediaPlayer: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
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
        val title = intent?.getStringExtra(TaskReminderReceiver.EXTRA_TITLE)
            ?.takeIf { it.isNotBlank() } ?: "日程闹铃"
        val note = intent?.getStringExtra(TaskReminderReceiver.EXTRA_NOTE).orEmpty()
        val ringtoneUri = intent?.getStringExtra(TaskReminderReceiver.EXTRA_RINGTONE_URI)
        currentReminderId = reminderId

        stopPreview()
        acquireWakeLock()
        createAlarmChannel(this)

        val notification = buildAlarmNotification(reminderId, title, note)
        val notifId = notifIdFor(reminderId)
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

        startLoopingRingtone(ringtoneUri)
        startRepeatingVibration()

        if (Settings.canDrawOverlays(this)) {
            val isTest = reminderId == TaskReminderScheduler.TEST_REMINDER_ID
            HeadsetPopupWindowManager.showWearReminderBanner(
                context = this,
                title = title,
                message = note.ifBlank { "你设定的闹铃时间到了" },
                accentEmoji = "⏰",
                onAcknowledge = {
                    if (reminderId > 0L && !isTest) {
                        CalendarScheduleRepository.getInstance(applicationContext)
                            .setTaskCompleted(reminderId, true)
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
        releaseWakeLock()
        if (currentReminderId != -1L) {
            runCatching {
                getSystemService(NotificationManager::class.java)?.cancel(notifIdFor(currentReminderId))
            }
        }
        super.onDestroy()
    }

    private fun buildAlarmNotification(reminderId: Long, title: String, note: String): Notification {
        val body = note.ifBlank { "你设定的闹铃时间到了" }
        val notifId = notifIdFor(reminderId)
        val openIntent = PendingIntent.getActivity(
            this,
            notifId,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
            },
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
            .setContentIntent(openIntent)
            .setDeleteIntent(dismissIntent)
            .addAction(0, "关闭闹铃", dismissIntent)

        if (reminderId != TaskReminderScheduler.TEST_REMINDER_ID) {
            builder.addAction(0, "10分钟后再响", snoozeIntent)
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

    private fun startRepeatingVibration() {
        runCatching {
            val v = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Vibrator::class.java)
            } ?: return
            if (!v.hasVibrator()) return
            vibrator = v
            val pattern = longArrayOf(0L, 450L, 350L, 450L, 750L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createWaveform(pattern, 0))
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

    private fun acquireWakeLock() {
        runCatching {
            val pm = getSystemService(PowerManager::class.java) ?: return
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Auri:TaskAlarmWake").apply {
                setReferenceCounted(false)
                acquire(AUTO_STOP_MS + 5_000L)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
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
        private const val ACTION_START = "com.example.calmbuds.ACTION_ALARM_START"
        private const val ACTION_STOP = "com.example.calmbuds.ACTION_ALARM_STOP"
        private const val AUTO_STOP_MS = 60_000L
        private const val PREVIEW_STOP_MS = 3_500L

        private val previewHandler = Handler(Looper.getMainLooper())
        private var previewPlayer: MediaPlayer? = null
        private val stopPreviewRunnable = Runnable { stopPreview() }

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

        fun previewRingtone(context: Context, ringtoneUri: String?) {
            val appCtx = context.applicationContext
            stopPreview()
            val candidates = buildList {
                ringtoneUri?.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull()?.let(::add) }
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)?.let(::add)
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)?.let(::add)
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)?.let(::add)
            }.distinct()

            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            for (uri in candidates) {
                val ok = runCatching {
                    val mp = MediaPlayer()
                    mp.setAudioAttributes(attrs)
                    mp.setDataSource(appCtx, uri)
                    mp.isLooping = false
                    mp.setOnCompletionListener { stopPreview() }
                    mp.prepare()
                    mp.start()
                    previewPlayer = mp
                    true
                }.getOrDefault(false)
                if (ok) {
                    previewHandler.removeCallbacks(stopPreviewRunnable)
                    previewHandler.postDelayed(stopPreviewRunnable, PREVIEW_STOP_MS)
                    return
                }
            }
        }

        fun stopPreview() {
            previewHandler.removeCallbacks(stopPreviewRunnable)
            runCatching { previewPlayer?.stop() }
            runCatching { previewPlayer?.release() }
            previewPlayer = null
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
                    // Sound is played directly via MediaPlayer on USAGE_ALARM to prevent double playback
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
