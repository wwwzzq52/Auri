package com.example.calmbuds.service

import android.Manifest
import android.animation.ValueAnimator
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.calmbuds.MainActivity
import com.example.calmbuds.data.HeadsetStatsRepository
import com.example.calmbuds.data.HeadsetUsageTracker
import com.example.calmbuds.model.DeviceIconType
import com.example.calmbuds.model.guessDeviceIconType
import com.example.calmbuds.ui.components.Headset3DRenderer
import com.example.calmbuds.ui.theme.ThemePreferenceStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * Displays the Apple-style headset connection popup directly via WindowManager
 * (TYPE_APPLICATION_OVERLAY) without calling startService(), avoiding Android 12-17
 * BackgroundServiceStartNotAllowedException so it reliably pops up on the Home Screen
 * and over any other app!
 */
object HeadsetPopupWindowManager {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var windowManager: WindowManager? = null
    private var rootView: View? = null
    private var liveUpdateJob: Job? = null
    private var headsetSpinAnimator: ValueAnimator? = null
    private var videoMediaPlayer: MediaPlayer? = null
    private var videoSurface: Surface? = null
    private var videoLoopGuardRunnable: Runnable? = null
    private var lastShownMs: Long = 0L
    private var lastSessionAddress: String? = null
    private var lastSessionName: String? = null
    private var lastSessionTriggerMs: Long = 0L
    private var popupGeneration: Long = 0L

    private const val PREFS_NAME = "calmbuds_prefs"
    private const val KEY_POPUP_SHOWN_SESSION = "popup_shown_session_key"
    private const val KEY_POPUP_SHOWN_NAME = "popup_shown_session_name"
    private const val FALLBACK_CHANNEL_ID = "calmbuds_connect_alert_v1"
    private const val FALLBACK_NOTIF_ID = 2048

    private var titleTextView: TextView? = null
    private var leftRingView: RingBatteryView? = null
    private var rightRingView: RingBatteryView? = null
    private var caseRingView: RingBatteryView? = null
    private var leftPctView: TextView? = null
    private var rightPctView: TextView? = null
    private var casePctView: TextView? = null
    private var batterySourceNoteView: TextView? = null

    private val autoDismissRunnable = Runnable { dismissAnimated() }
    private var delayedPreviewRunnable: Runnable? = null
    private var bannerView: View? = null
    private var bannerWindowManager: WindowManager? = null
    private val autoDismissBannerRunnable = Runnable { dismissBannerImmediately() }

    /**
     * Shows a sleek top floating glass banner for prolonged-wearing health reminders when
     * overlay permission is granted.
     */
    fun showWearReminderBanner(
        context: Context,
        title: String,
        message: String,
        accentEmoji: String = "🎧",
        onAcknowledge: () -> Unit
    ) {
        val appCtx = context.applicationContext
        if (!Settings.canDrawOverlays(appCtx)) return
        mainHandler.post {
            dismissBannerImmediately()

            val overlayCtx = createOverlayContext(appCtx)
            val wm = overlayCtx.getSystemService(WindowManager::class.java) ?: return@post
            bannerWindowManager = wm

            val density = overlayCtx.resources.displayMetrics.density
            fun dp(v: Int): Int = (v * density).toInt()

            val container = FrameLayout(overlayCtx).apply {
                setPadding(dp(16), dp(36), dp(16), dp(8))
            }

            val isDark = ThemePreferenceStore.isDarkNow(appCtx)
            val card = LinearLayout(overlayCtx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(18), dp(16), dp(18), dp(14))
                elevation = dp(18).toFloat()
                background = GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    if (isDark) {
                        intArrayOf(Color.parseColor("#F524272D"), Color.parseColor("#F716181C"))
                    } else {
                        intArrayOf(Color.parseColor("#FFFFFFFF"), Color.parseColor("#FFF9FAFB"))
                    }
                ).apply {
                    cornerRadius = dp(22).toFloat()
                    setStroke(dp(1), Color.parseColor(if (isDark) "#554B91FF" else "#FFE2E5EB"))
                }
            }

            val topRow = LinearLayout(overlayCtx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            topRow.addView(
                TextView(overlayCtx).apply {
                    text = "$accentEmoji $title"
                    setTextColor(Color.parseColor(if (isDark) "#4B91FF" else "#2574EA"))
                    textSize = 15.5f
                    setTypeface(typeface, Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
            )
            topRow.addView(
                TextView(overlayCtx).apply {
                    text = "关闭"
                    setTextColor(Color.parseColor(if (isDark) "#9CA3AF" else "#5F656F"))
                    textSize = 13f
                    setPadding(dp(8), dp(4), dp(2), dp(4))
                    setOnClickListener { dismissBannerImmediately() }
                }
            )
            card.addView(topRow)

            card.addView(
                TextView(overlayCtx).apply {
                    text = message
                    setTextColor(Color.parseColor(if (isDark) "#F3F4F6" else "#111315"))
                    textSize = 12.5f
                    setPadding(0, dp(6), 0, dp(12))
                }
            )

            val actions = LinearLayout(overlayCtx).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            fun makeBannerBtnBg(): GradientDrawable = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                if (isDark) {
                    intArrayOf(Color.parseColor("#EE393E48"), Color.parseColor("#EE252830"))
                } else {
                    intArrayOf(Color.parseColor("#FFE7ECF5"), Color.parseColor("#FFD3DCE9"))
                }
            ).apply {
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.parseColor(if (isDark) "#30FFFFFF" else "#FFA5B2C5"))
            }
            val btnTxtColor = Color.parseColor(if (isDark) "#F3F4F6" else "#111315")

            val ackBtn = TextView(overlayCtx).apply {
                text = "知道了"
                setTextColor(btnTxtColor)
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                background = makeBannerBtnBg()
                layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(6) }
                setOnClickListener {
                    onAcknowledge()
                    dismissBannerImmediately()
                }
            }
            val openAuriBtn = TextView(overlayCtx).apply {
                text = "打开 Auri"
                setTextColor(btnTxtColor)
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                background = makeBannerBtnBg()
                layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginStart = dp(6) }
                setOnClickListener {
                    val launch = Intent(appCtx, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                    runCatching { appCtx.startActivity(launch) }
                    dismissBannerImmediately()
                }
            }
            actions.addView(ackBtn)
            actions.addView(openAuriBtn)
            card.addView(actions)

            container.addView(
                card,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
            )

            val windowType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                windowType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            }

            val added = runCatching {
                wm.addView(container, params)
                true
            }.getOrElse {
                val fb = appCtx.getSystemService(WindowManager::class.java)
                bannerWindowManager = fb
                runCatching { fb?.addView(container, params); fb != null }.getOrDefault(false)
            }
            if (added) {
                bannerView = container
                card.translationY = -dp(160).toFloat()
                card.alpha = 0f
                card.animate()
                    .translationY(0f)
                    .alpha(1f)
                    .setDuration(360L)
                    .setInterpolator(OvershootInterpolator(0.75f))
                    .start()
                mainHandler.removeCallbacks(autoDismissBannerRunnable)
                mainHandler.postDelayed(autoDismissBannerRunnable, 9000L)
            }
        }
    }

    private fun dismissBannerImmediately() {
        mainHandler.removeCallbacks(autoDismissBannerRunnable)
        bannerView?.let { v ->
            runCatching { bannerWindowManager?.removeViewImmediate(v) }
        }
        bannerView = null
    }

    private fun buildSessionKey(address: String?, deviceName: String?): String? {
        return address?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
            ?: deviceName?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun hasShownForCurrentSession(context: Context, address: String?, deviceName: String? = null): Boolean {
        val normAddr = address?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val normName = deviceName?.trim()?.takeIf { it.isNotEmpty() && it != "蓝牙耳机" }
        if (normAddr != null && lastSessionAddress != null && normAddr.equals(lastSessionAddress, ignoreCase = true)) {
            return true
        }
        if (normName != null && lastSessionName != null && normName.equals(lastSessionName, ignoreCase = true)) {
            return true
        }
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedAddr = prefs.getString(KEY_POPUP_SHOWN_SESSION, null)
        val savedName = prefs.getString(KEY_POPUP_SHOWN_NAME, null)
        if (normAddr != null && savedAddr != null && normAddr.equals(savedAddr, ignoreCase = true)) {
            return true
        }
        if (normName != null && savedName != null && normName.equals(savedName, ignoreCase = true)) {
            return true
        }
        val fallbackKey = buildSessionKey(address, deviceName)
        return fallbackKey != null && savedAddr != null && fallbackKey.equals(savedAddr, ignoreCase = true)
    }

    fun markSessionAlreadyShown(context: Context, address: String?, deviceName: String? = null) {
        val normAddr = address?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val normName = deviceName?.trim()?.takeIf { it.isNotEmpty() && it != "蓝牙耳机" }
        val key = buildSessionKey(address, deviceName) ?: return
        lastSessionAddress = normAddr ?: key
        if (normName != null) lastSessionName = normName
        lastSessionTriggerMs = System.currentTimeMillis()
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_POPUP_SHOWN_SESSION, normAddr ?: key)
            .apply {
                if (normName != null) putString(KEY_POPUP_SHOWN_NAME, normName)
            }
            .apply()
    }

    fun onHeadsetDisconnected(address: String?, context: Context? = null) {
        if (context != null) {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val saved = prefs.getString(KEY_POPUP_SHOWN_SESSION, null)
            val isSavedMac = saved != null && saved.contains(":")
            if (address == null || saved == null || !isSavedMac || address.equals(saved, ignoreCase = true)) {
                prefs.edit()
                    .remove(KEY_POPUP_SHOWN_SESSION)
                    .remove(KEY_POPUP_SHOWN_NAME)
                    .apply()
            }
        }
        mainHandler.post {
            val isLastMac = lastSessionAddress != null && lastSessionAddress!!.contains(":")
            if (address == null || lastSessionAddress == null || !isLastMac ||
                address.equals(lastSessionAddress, ignoreCase = true)
            ) {
                lastSessionAddress = null
                lastSessionName = null
                lastSessionTriggerMs = 0L
            }
        }
    }

    fun showDelayedPreview(
        context: Context,
        deviceName: String,
        leftBattery: Int,
        rightBattery: Int,
        caseBattery: Int,
        delayMs: Long = 3000L
    ) {
        val appCtx = context.applicationContext
        mainHandler.post {
            delayedPreviewRunnable?.let { mainHandler.removeCallbacks(it) }
            val r = Runnable {
                show(
                    context = appCtx,
                    deviceName = deviceName,
                    leftBattery = leftBattery,
                    rightBattery = rightBattery,
                    caseBattery = caseBattery,
                    forceShow = true
                )
            }
            delayedPreviewRunnable = r
            mainHandler.postDelayed(r, delayMs)
        }
    }

    fun show(
        context: Context,
        deviceName: String,
        leftBattery: Int,
        rightBattery: Int,
        caseBattery: Int,
        forceShow: Boolean = false,
        deviceAddress: String? = null
    ) {
        val appCtx = context.applicationContext
        val canOverlay = Settings.canDrawOverlays(appCtx)
        Log.i(
            "CalmPopup",
            "show() requested: name=$deviceName addr=$deviceAddress L=$leftBattery R=$rightBattery canOverlay=$canOverlay force=$forceShow"
        )

        mainHandler.post {
            val now = System.currentTimeMillis()
            val alreadyShownThisSession = !forceShow && hasShownForCurrentSession(appCtx, deviceAddress, deviceName)

            if (alreadyShownThisSession) {
                if (rootView != null) {
                    updateDisplayedValues(deviceName, leftBattery, rightBattery, caseBattery, null)
                }
                return@post
            }

            if (!forceShow) {
                markSessionAlreadyShown(appCtx, deviceAddress, deviceName)
            }
            lastShownMs = now

            if (!canOverlay) {
                showFallbackConnectNotification(appCtx, deviceName, leftBattery, rightBattery, caseBattery)
                return@post
            }
            showOnMainThread(appCtx, deviceName, leftBattery, rightBattery, caseBattery, deviceAddress)
        }
    }

    private fun showOnMainThread(
        appCtx: Context,
        deviceName: String,
        leftBattery: Int,
        rightBattery: Int,
        caseBattery: Int,
        deviceAddress: String? = null
    ) {
        popupGeneration++
        removeImmediately()

        val overlayCtx = createOverlayContext(appCtx)
        val wm = overlayCtx.getSystemService(WindowManager::class.java)
        if (wm == null) {
            showFallbackConnectNotification(appCtx, deviceName, leftBattery, rightBattery, caseBattery)
            return
        }
        windowManager = wm

        val density = overlayCtx.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val container = FrameLayout(overlayCtx).apply {
            setPadding(dp(16), dp(12), dp(16), dp(22))
        }

        val customVideoFile: File? = PopupWallpaperStore.getVideoFile(appCtx)
        val customWallpaper = PopupWallpaperStore.loadBitmap(appCtx)
        val dimAlpha = PopupWallpaperStore.getDimAlpha(appCtx)
        val cornerRadiusPx = dp(30).toFloat()
        val isDarkSurface = customVideoFile != null || customWallpaper != null || ThemePreferenceStore.isDarkNow(appCtx)
        popupIsDarkSurface = isDarkSurface

        val topScrimColor = Color.argb((dimAlpha * 0.85f * 255).toInt().coerceIn(0, 255), 10, 14, 20)
        val botScrimColor = Color.argb(((dimAlpha + 0.22f).coerceAtMost(0.92f) * 255).toInt().coerceIn(0, 255), 8, 11, 16)

        val cardBg: Drawable = if (customWallpaper != null) {
            WallpaperCardDrawable(
                bitmap = customWallpaper,
                cornerRadiusPx = cornerRadiusPx,
                topScrimColor = topScrimColor,
                bottomScrimColor = botScrimColor,
                strokeWidthPx = dp(1).toFloat(),
                strokeColor = Color.parseColor("#55DCEBFF")
            )
        } else {
            GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                if (isDarkSurface) {
                    intArrayOf(Color.parseColor("#F524272D"), Color.parseColor("#F716181C"))
                } else {
                    intArrayOf(Color.parseColor("#FFFFFFFF"), Color.parseColor("#FFF8F9FB"))
                }
            ).apply {
                cornerRadius = cornerRadiusPx
                setStroke(dp(1), Color.parseColor(if (isDarkSurface) "#38DCEBFF" else "#FFE2E5EB"))
            }
        }

        // Wrapper FrameLayout clips cleanly while card alone dictates exact compact popup dimensions
        val cardFrame = FrameLayout(overlayCtx).apply {
            background = cardBg
            elevation = dp(20).toFloat()
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, cornerRadiusPx)
                }
            }
        }

        // Optional muted <=8s looping video wallpaper behind foreground card (synced strictly to card size!)
        var videoTextureView: TextureView? = null
        var videoScrimView: View? = null
        if (customVideoFile != null) {
            val tv = TextureView(overlayCtx).apply {
                isOpaque = false
                layoutParams = FrameLayout.LayoutParams(0, 0)
            }
            val scrim = View(overlayCtx).apply {
                background = GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(topScrimColor, botScrimColor)
                ).apply {
                    cornerRadius = cornerRadiusPx
                    setStroke(dp(1), Color.parseColor("#55DCEBFF"))
                }
                layoutParams = FrameLayout.LayoutParams(0, 0)
            }
            attachLoopingVideoWallpaper(tv, customVideoFile)
            cardFrame.addView(tv)
            cardFrame.addView(scrim)
            videoTextureView = tv
            videoScrimView = scrim
        }

        val card = LinearLayout(overlayCtx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(20), dp(22), dp(20))
        }

        // Header: Device Name + Connected status + 完成
        val header = LinearLayout(overlayCtx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val titleCol = LinearLayout(overlayCtx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val primaryTxtColor = Color.parseColor(if (isDarkSurface) "#F3F4F6" else "#111315")
        val secondaryTxtColor = Color.parseColor(if (isDarkSurface) "#9CA3AF" else "#5F656F")
        val accentTxtColor = Color.parseColor(if (isDarkSurface) "#4B91FF" else "#2574EA")
        val greenTxtColor = Color.parseColor(if (isDarkSurface) "#4ADE80" else "#189A58")

        val titleTv = TextView(overlayCtx).apply {
            text = deviceName
            setTextColor(primaryTxtColor)
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
        }
        titleTextView = titleTv
        titleCol.addView(titleTv)
        titleCol.addView(TextView(overlayCtx).apply {
            text = "● 已连接 · 准备就绪"
            setTextColor(greenTxtColor)
            textSize = 12f
        })
        header.addView(titleCol)

        val doneBtn = TextView(overlayCtx).apply {
            text = "完成"
            setTextColor(accentTxtColor)
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(10), dp(6), dp(4), dp(6))
            setOnClickListener { dismissAnimated() }
        }
        header.addView(doneBtn)
        card.addView(header)

        // Centered real volumetric 3D turntable headset view (solid mesh + Blinn-Phong lighting!)
        val iconType = HeadsetStatsRepository.getInstance(overlayCtx)
            .getDeviceIconType(deviceAddress, deviceName)
        val artView = Headset3DOverlayView(overlayCtx, iconType, isDarkSurface).apply {
            layoutParams = LinearLayout.LayoutParams(dp(188), dp(138)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(4)
                bottomMargin = dp(6)
            }
        }
        card.addView(artView)

        headsetSpinAnimator = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 7600L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                val yaw = anim.animatedValue as Float
                val bob = kotlin.math.sin(Math.toRadians((yaw * 2f).toDouble())).toFloat() * dp(3)
                artView.updatePose(yaw, bob)
            }
            start()
        }

        // L / R / Case 3-pod circular ring row
        val batteryRow = LinearLayout(overlayCtx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(10))
        }

        fun makePod(badge: String, label: String, pct: Int): Triple<LinearLayout, RingBatteryView, TextView> {
            val podBg = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                if (isDarkSurface) {
                    intArrayOf(Color.parseColor("#8832363F"), Color.parseColor("#9920232A"))
                } else {
                    intArrayOf(Color.parseColor("#FFF2F3F5"), Color.parseColor("#FFECEEF2"))
                }
            ).apply {
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.parseColor(if (isDarkSurface) "#28FFFFFF" else "#FFE2E5EB"))
            }
            val ring = RingBatteryView(overlayCtx, badge, pct, isDarkSurface).apply {
                layoutParams = LinearLayout.LayoutParams(dp(46), dp(46)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                }
            }
            val pctTv = TextView(overlayCtx).apply {
                text = if (pct in 0..100) "$pct%" else "--"
                setTextColor(if (pct in 0..100) primaryTxtColor else secondaryTxtColor)
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0, dp(6), 0, dp(2))
            }
            val pod = LinearLayout(overlayCtx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                background = podBg
                setPadding(dp(8), dp(12), dp(8), dp(10))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(4)
                    marginEnd = dp(4)
                }
                addView(ring)
                addView(pctTv)
                addView(TextView(overlayCtx).apply {
                    text = label
                    setTextColor(secondaryTxtColor)
                    textSize = 10.5f
                    gravity = Gravity.CENTER
                })
            }
            return Triple(pod, ring, pctTv)
        }

        val (leftPod, lRing, lTv) = makePod("L", "左耳", leftBattery)
        val (rightPod, rRing, rTv) = makePod("R", "右耳", rightBattery)
        val (casePod, cRing, cTv) = makePod("盒", "充电盒", caseBattery)
        leftRingView = lRing; leftPctView = lTv
        rightRingView = rRing; rightPctView = rTv
        caseRingView = cRing; casePctView = cTv

        batteryRow.addView(leftPod)
        batteryRow.addView(rightPod)
        batteryRow.addView(casePod)
        card.addView(batteryRow)

        val noteTv = TextView(overlayCtx).apply {
            text = if (leftBattery in 0..100) "已读取实时电量 · 聆光 Auri" else "正在同步耳机电量…"
            setTextColor(secondaryTxtColor)
            textSize = 11f
            setPadding(dp(4), 0, dp(4), dp(12))
        }
        batterySourceNoteView = noteTv
        card.addView(noteTv)

        // Action buttons row: 知道了 (left) | 打开 Auri (right) — both matching neutral style!
        val btnRow = LinearLayout(overlayCtx).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        fun makeActionBtnBg(): GradientDrawable = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            if (isDarkSurface) {
                intArrayOf(Color.parseColor("#EE393E48"), Color.parseColor("#EE252830"))
            } else {
                intArrayOf(Color.parseColor("#FFE7ECF5"), Color.parseColor("#FFD3DCE9"))
            }
        ).apply {
            cornerRadius = dp(22).toFloat()
            setStroke(dp(1), Color.parseColor(if (isDarkSurface) "#30FFFFFF" else "#FFA5B2C5"))
        }

        val actionBtnTextColor = Color.parseColor(if (isDarkSurface) "#F3F4F6" else "#111315")

        val okBtn = TextView(overlayCtx).apply {
            text = "知道了"
            setTextColor(actionBtnTextColor)
            textSize = 13.5f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = makeActionBtnBg()
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(6) }
            setOnClickListener { dismissAnimated() }
        }

        val openAppBtn = TextView(overlayCtx).apply {
            text = "打开 Auri"
            setTextColor(actionBtnTextColor)
            textSize = 13.5f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = makeActionBtnBg()
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(6) }
            setOnClickListener {
                val launch = Intent(appCtx, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                runCatching { appCtx.startActivity(launch) }
                dismissAnimated()
            }
        }

        btnRow.addView(okBtn)
        btnRow.addView(openAppBtn)
        card.addView(btnRow)

        cardFrame.addView(
            card,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )

        if (videoTextureView != null && videoScrimView != null) {
            val tv = videoTextureView
            val sv = videoScrimView
            card.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
                val cw = (right - left).coerceAtLeast(0)
                val ch = (bottom - top).coerceAtLeast(0)
                if (cw > 0 && ch > 0) {
                    val tvLp = tv.layoutParams
                    if (tvLp.width != cw || tvLp.height != ch) {
                        tvLp.width = cw
                        tvLp.height = ch
                        tv.layoutParams = tvLp
                    }
                    val svLp = sv.layoutParams
                    if (svLp.width != cw || svLp.height != ch) {
                        svLp.width = cw
                        svLp.height = ch
                        sv.layoutParams = svLp
                    }
                }
            }
        }

        container.addView(
            cardFrame,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val windowType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(18)
        }

        val added = runCatching {
            wm.addView(container, params)
            true
        }.onFailure { err ->
            Log.e("CalmPopup", "addView with overlayCtx failed, retrying with appCtx", err)
        }.getOrElse {
            val fallbackWm = appCtx.getSystemService(WindowManager::class.java)
            windowManager = fallbackWm
            runCatching {
                fallbackWm?.addView(container, params)
                fallbackWm != null
            }.onFailure { err2 ->
                Log.e("CalmPopup", "addView with fallback appCtx failed", err2)
            }.getOrDefault(false)
        }

        if (added) {
            Log.i("CalmPopup", "Overlay popup added successfully!")
            rootView = container

            cardFrame.translationY = dp(280).toFloat()
            cardFrame.alpha = 0f
            cardFrame.animate()
                .translationY(0f)
                .alpha(1f)
                .setDuration(420L)
                .setInterpolator(OvershootInterpolator(0.85f))
                .start()

            // Live-refresh battery while popup is visible (catches delayed HFP/GATT battery updates!)
            val tracker = HeadsetUsageTracker.getInstance(appCtx)
            tracker.refreshHeadset()
            liveUpdateJob?.cancel()
            liveUpdateJob = scope.launch {
                tracker.headsetInfo.collect { info ->
                    if (info.isConnected) {
                        val l = info.displayLeftBattery ?: leftBattery
                        val r = info.displayRightBattery ?: rightBattery
                        val c = info.caseBatteryPercent ?: caseBattery
                        val note = when {
                            info.isSplitBatteryIndependent -> "左右耳独立电量"
                            info.batteryPercent != null -> "耳机电量已同步"
                            else -> null
                        }
                        updateDisplayedValues(info.deviceName ?: deviceName, l, r, c, note)
                    }
                }
            }

            mainHandler.removeCallbacks(autoDismissRunnable)
            mainHandler.postDelayed(
                autoDismissRunnable,
                if (customVideoFile != null) 9500L else 7500L
            )
        } else {
            removeImmediately()
            showFallbackConnectNotification(appCtx, deviceName, leftBattery, rightBattery, caseBattery)
        }
    }

    private fun attachLoopingVideoWallpaper(textureView: TextureView, videoFile: File) {
        var videoW = 0
        var videoH = 0
        fun applyCenterCrop(viewW: Int, viewH: Int) {
            if (viewW <= 0 || viewH <= 0 || videoW <= 0 || videoH <= 0) return
            val viewRatio = viewW.toFloat() / viewH.toFloat()
            val videoRatio = videoW.toFloat() / videoH.toFloat()
            val scaleX = if (videoRatio > viewRatio) videoRatio / viewRatio else 1f
            val scaleY = if (videoRatio < viewRatio) viewRatio / videoRatio else 1f
            val m = Matrix()
            m.setScale(scaleX, scaleY, viewW / 2f, viewH / 2f)
            textureView.setTransform(m)
        }

        textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                releaseVideoPlayerOnly()
                val surf = Surface(st)
                videoSurface = surf
                val mp = MediaPlayer()
                videoMediaPlayer = mp
                runCatching {
                    mp.setDataSource(videoFile.absolutePath)
                    mp.setSurface(surf)
                    mp.isLooping = true
                    mp.setVolume(0f, 0f)
                    mp.setOnVideoSizeChangedListener { _, vw, vh ->
                        videoW = vw
                        videoH = vh
                        applyCenterCrop(textureView.width, textureView.height)
                    }
                    mp.setOnPreparedListener { player ->
                        videoW = player.videoWidth
                        videoH = player.videoHeight
                        applyCenterCrop(textureView.width, textureView.height)
                        player.start()
                        val guard = object : Runnable {
                            override fun run() {
                                runCatching {
                                    if (player === videoMediaPlayer &&
                                        player.isPlaying &&
                                        player.currentPosition >= PopupWallpaperStore.MAX_VIDEO_DURATION_MS
                                    ) {
                                        player.seekTo(0)
                                    }
                                    if (player === videoMediaPlayer) {
                                        mainHandler.postDelayed(this, 180L)
                                    }
                                }
                            }
                        }
                        videoLoopGuardRunnable = guard
                        mainHandler.postDelayed(guard, 180L)
                    }
                    mp.prepareAsync()
                }.onFailure { err ->
                    Log.w("CalmPopup", "Overlay video wallpaper prepare failed", err)
                    releaseVideoPlayerOnly()
                }
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                applyCenterCrop(width, height)
            }

            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                releaseVideoPlayerOnly()
                return true
            }

            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
    }

    private fun releaseVideoPlayerOnly() {
        videoLoopGuardRunnable?.let { mainHandler.removeCallbacks(it) }
        videoLoopGuardRunnable = null
        runCatching { videoMediaPlayer?.stop() }
        runCatching { videoMediaPlayer?.release() }
        videoMediaPlayer = null
        runCatching { videoSurface?.release() }
        videoSurface = null
    }

    /**
     * Universal OEM fallback: when overlay permission is missing or blocked by vendor background
     * popup rules (e.g. Xiaomi HyperOS / vivo OriginOS), post a crisp high-priority heads-up
     * connection banner so the user still sees instant headset connection & battery on any phone.
     */
    private fun showFallbackConnectNotification(
        appCtx: Context,
        deviceName: String,
        leftBattery: Int,
        rightBattery: Int,
        caseBattery: Int
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                appCtx,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val nm = appCtx.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                FALLBACK_CHANNEL_ID,
                "耳机连接提醒卡片",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "悬浮窗未开启或被厂商拦截时，自动以顶部横幅提示耳机电量"
                enableVibration(false)
                setSound(null, null)
            }
            nm.createNotificationChannel(ch)
        }

        val batteryText = buildString {
            val hasL = leftBattery in 0..100
            val hasR = rightBattery in 0..100
            val hasC = caseBattery in 0..100
            if (hasL || hasR) {
                append("左耳 ${if (hasL) "$leftBattery%" else "--"} · 右耳 ${if (hasR) "$rightBattery%" else "--"}")
                if (hasC) append(" · 充电盒 $caseBattery%")
            } else {
                append("已连接 · 轻点打开聆光查看实时电量与音效")
            }
        }

        val openIntent = PendingIntent.getActivity(
            appCtx,
            2048,
            Intent(appCtx, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notif = NotificationCompat.Builder(appCtx, FALLBACK_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_headset)
            .setContentTitle("🎧 $deviceName 已连接")
            .setContentText(batteryText)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setTimeoutAfter(8000L)
            .setContentIntent(openIntent)
            .build()

        runCatching { nm.notify(FALLBACK_NOTIF_ID, notif) }
    }

    private var popupIsDarkSurface: Boolean = true

    private fun updateDisplayedValues(
        name: String,
        left: Int,
        right: Int,
        caseBat: Int,
        note: String?
    ) {
        val activeColor = Color.parseColor(if (popupIsDarkSurface) "#F3F4F6" else "#111315")
        val mutedColor = Color.parseColor(if (popupIsDarkSurface) "#6B7280" else "#8C929D")
        titleTextView?.text = name
        leftRingView?.setPercent(left)
        rightRingView?.setPercent(right)
        caseRingView?.setPercent(caseBat)
        leftPctView?.apply {
            text = if (left in 0..100) "$left%" else "--"
            setTextColor(if (left in 0..100) activeColor else mutedColor)
        }
        rightPctView?.apply {
            text = if (right in 0..100) "$right%" else "--"
            setTextColor(if (right in 0..100) activeColor else mutedColor)
        }
        casePctView?.apply {
            text = if (caseBat in 0..100) "$caseBat%" else "--"
            setTextColor(if (caseBat in 0..100) activeColor else mutedColor)
        }
        if (note != null) {
            batterySourceNoteView?.text = note
        }
    }

    fun dismissAnimated() {
        mainHandler.removeCallbacks(autoDismissRunnable)
        liveUpdateJob?.cancel()
        liveUpdateJob = null
        val view = rootView ?: return
        val gen = popupGeneration
        view.animate()
            .translationY(view.height.toFloat().coerceAtLeast(320f))
            .alpha(0f)
            .setDuration(240L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                if (gen == popupGeneration) {
                    removeImmediately()
                }
            }
            .start()
    }

    private fun removeImmediately() {
        liveUpdateJob?.cancel()
        liveUpdateJob = null
        headsetSpinAnimator?.cancel()
        headsetSpinAnimator = null
        releaseVideoPlayerOnly()
        rootView?.let { v ->
            v.animate().cancel()
            runCatching { windowManager?.removeViewImmediate(v) }
        }
        rootView = null
        titleTextView = null
        leftRingView = null
        rightRingView = null
        caseRingView = null
        leftPctView = null
        rightPctView = null
        casePctView = null
        batterySourceNoteView = null
    }

    private fun createOverlayContext(appCtx: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val dm = appCtx.getSystemService(DisplayManager::class.java)
            val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
            if (display != null) {
                return runCatching {
                    appCtx.createDisplayContext(display)
                        .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
                }.getOrDefault(appCtx)
            }
        }
        return appCtx
    }

    /**
     * Center-crops a custom wallpaper directly inside the card's exact measured bounds with a
     * dark readability scrim and rounded border — reporting intrinsic size -1 so it can NEVER
     * expand or stretch the popup beyond its original compact height.
     */
    private class WallpaperCardDrawable(
        private val bitmap: Bitmap,
        private val cornerRadiusPx: Float,
        private val topScrimColor: Int,
        private val bottomScrimColor: Int,
        private val strokeWidthPx: Float,
        private val strokeColor: Int
    ) : Drawable() {

        private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = strokeWidthPx
            color = strokeColor
        }
        private val clipPath = Path()
        private val srcRect = Rect()
        private val dstRect = RectF()
        private var lastScrimH = -1f

        override fun getIntrinsicWidth(): Int = -1
        override fun getIntrinsicHeight(): Int = -1

        override fun draw(canvas: Canvas) {
            val w = bounds.width().toFloat()
            val h = bounds.height().toFloat()
            if (w <= 0f || h <= 0f || bitmap.isRecycled) return

            dstRect.set(0f, 0f, w, h)
            clipPath.reset()
            clipPath.addRoundRect(dstRect, cornerRadiusPx, cornerRadiusPx, Path.Direction.CW)

            val save = canvas.save()
            canvas.clipPath(clipPath)

            // Exact center-crop preserving aspect ratio to fill the compact popup bounds
            val bw = bitmap.width.toFloat().coerceAtLeast(1f)
            val bh = bitmap.height.toFloat().coerceAtLeast(1f)
            val scale = maxOf(w / bw, h / bh)
            val cropW = w / scale
            val cropH = h / scale
            val srcLeft = ((bw - cropW) / 2f).toInt().coerceIn(0, bitmap.width - 1)
            val srcTop = ((bh - cropH) / 2f).toInt().coerceIn(0, bitmap.height - 1)
            val srcRight = (srcLeft + cropW.toInt()).coerceIn(srcLeft + 1, bitmap.width)
            val srcBottom = (srcTop + cropH.toInt()).coerceIn(srcTop + 1, bitmap.height)
            srcRect.set(srcLeft, srcTop, srcRight, srcBottom)
            canvas.drawBitmap(bitmap, srcRect, dstRect, bitmapPaint)

            if (lastScrimH != h) {
                lastScrimH = h
                scrimPaint.shader = LinearGradient(
                    0f,
                    0f,
                    0f,
                    h,
                    topScrimColor,
                    bottomScrimColor,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(dstRect, scrimPaint)
            canvas.restoreToCount(save)

            val inset = strokeWidthPx / 2f
            dstRect.set(inset, inset, w - inset, h - inset)
            canvas.drawRoundRect(dstRect, cornerRadiusPx - inset, cornerRadiusPx - inset, strokePaint)
        }

        override fun setAlpha(alpha: Int) {
            bitmapPaint.alpha = alpha
            scrimPaint.alpha = alpha
            strokePaint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            bitmapPaint.colorFilter = colorFilter
        }

        @Suppress("OVERRIDE_DEPRECATION")
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private class RingBatteryView(
        context: Context,
        private val badge: String,
        private var percent: Int,
        private val darkSurface: Boolean
    ) : View(context) {

        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.parseColor(if (darkSurface) "#2B2F37" else "#DCE0E6")
        }
        private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(if (darkSurface) "#F3F4F6" else "#111315")
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }
        private val rect = RectF()

        fun setPercent(newPercent: Int) {
            if (percent == newPercent) return
            percent = newPercent
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val sw = 4f * resources.displayMetrics.density
            trackPaint.strokeWidth = sw
            arcPaint.strokeWidth = sw
            val inset = sw / 2f
            rect.set(inset, inset, width - inset, height - inset)
            canvas.drawArc(rect, 0f, 360f, false, trackPaint)
            if (percent in 0..100) {
                arcPaint.color = if (percent <= 20) {
                    Color.parseColor(if (darkSurface) "#F0B056" else "#C47312")
                } else {
                    Color.parseColor(if (darkSurface) "#5DC994" else "#268253")
                }
                canvas.drawArc(rect, -90f, (percent / 100f) * 360f, false, arcPaint)
            }
            textPaint.textSize = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP,
                13f,
                resources.displayMetrics
            )
            val fm = textPaint.fontMetrics
            val baseline = height / 2f - (fm.ascent + fm.descent) / 2f
            canvas.drawText(badge, width / 2f, baseline, textPaint)
        }
    }

    private class Headset3DOverlayView(
        context: Context,
        type: DeviceIconType,
        darkSurface: Boolean
    ) : View(context) {
        private val renderer = Headset3DRenderer(type, darkSurface)
        private var yawDeg: Float = 24f
        private var bobPx: Float = 0f

        fun updatePose(yaw: Float, bob: Float) {
            yawDeg = yaw
            bobPx = bob
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            renderer.draw(
                canvas = canvas,
                width = width.toFloat(),
                height = height.toFloat(),
                yawDeg = yawDeg,
                pitchDeg = 14f,
                bobOffsetPx = bobPx
            )
        }
    }
}
