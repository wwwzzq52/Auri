package com.example.calmbuds.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.calmbuds.MainActivity
import com.example.calmbuds.audio.EqualizerManager
import com.example.calmbuds.audio.SafeVolumeGuard
import com.example.calmbuds.bluetooth.CompanionPresenceManager
import com.example.calmbuds.data.HeadsetUsageTracker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Ultra-lightweight connectedDevice foreground service (zero microphone, zero audio) so that
 * on aggressive OEM ROMs (ColorOS / realme UI on Android 17), Bluetooth headset open-case
 * connections reliably trigger the system-wide desktop popup even when CalmBuds is in background.
 */
class HeadsetPopupListenerService : Service() {

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            _isRunning.value = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        startForeground(NOTIFICATION_ID, buildNotification())
        SafeVolumeGuard.getInstance(applicationContext).start()
        EqualizerManager.getInstance(applicationContext)
        HeadsetUsageTracker.getInstance(applicationContext).start()
        CompanionPresenceManager.ensureObservingAll(applicationContext)
        _isRunning.value = true
        Log.i("CalmPopup", "HeadsetPopupListenerService started foreground")
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep system-level companion observation and usage tracking alive when swiped from Recents
        val prefs = applicationContext.getSharedPreferences("calmbuds_prefs", MODE_PRIVATE)
        if (prefs.getBoolean("connect_popup_enabled", true)) {
            CompanionPresenceManager.ensureObservingAll(applicationContext)
            HeadsetUsageTracker.getInstance(applicationContext).start()
            Log.i("CalmPopup", "onTaskRemoved: kept companion presence & popup guard armed")
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        _isRunning.value = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            11,
            Intent(this, HeadsetPopupListenerService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_headset)
            .setContentTitle("聆光 · 耳机弹窗与护耳守护运行中")
            .setContentText("开盒自动弹出电量卡片 · 实时防护蓝牙过高音量（不占用麦克风）")
            .setContentIntent(openIntent)
            .addAction(0, "关闭", stopIntent)
            .setSilent(true)
            .setOngoing(true)
            .build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "耳机开盒弹窗与安全音量守护",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setSound(null, null)
                enableVibration(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    companion object {
        const val ACTION_START = "com.example.calmbuds.POPUP_LISTENER_START"
        const val ACTION_STOP = "com.example.calmbuds.POPUP_LISTENER_STOP"
        private const val CHANNEL_ID = "calmbuds_popup_listener_v2"
        private const val NOTIFICATION_ID = 1002

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()
    }
}
