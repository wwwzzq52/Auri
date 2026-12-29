package com.example.calmbuds.ui.components

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.calmbuds.R
import com.example.calmbuds.service.DeviceOrbMediaStore
import com.example.calmbuds.ui.theme.CalmColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import kotlin.math.abs

/**
 * Curated Devices tab hero animation styles strictly powered by the user's 3 silent reference
 * videos (zero audio track!) plus a user-customizable video/image slot:
 * - 涟漪 (R.raw.orb_ripple)
 * - 星轨 (R.raw.orb_star_trail)
 * - 极光 (R.raw.orb_aurora)
 * - 自定义 (DeviceOrbMediaStore: muted <=12s video or EXIF-oriented image)
 */
enum class DeviceOrbStyle(val label: String, val tagline: String) {
    RIPPLE("涟漪", "林间水滴涟漪"),
    STAR_TRAIL("星轨", "深空银河星轨"),
    AURORA("极光", "极地翡翠极光"),
    CUSTOM("自定义", "自定义光效动画")
}

object DeviceOrbStyleStore {
    private const val PREFS = "calmbuds_prefs"
    private const val KEY = "device_orb_style"

    private val _style = MutableStateFlow(DeviceOrbStyle.RIPPLE)
    val style: StateFlow<DeviceOrbStyle> = _style.asStateFlow()

    fun init(context: Context) {
        val saved = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, DeviceOrbStyle.RIPPLE.name)
        _style.value = when (saved) {
            "PORCELAIN_RIPPLE", "RIPPLE" -> DeviceOrbStyle.RIPPLE
            "ACOUSTIC_ORBIT", "STAR_TRAIL" -> DeviceOrbStyle.STAR_TRAIL
            "AURORA_SILK", "AURORA" -> DeviceOrbStyle.AURORA
            "LIQUID_PRISM", "CUSTOM" -> DeviceOrbStyle.CUSTOM
            else -> DeviceOrbStyle.RIPPLE
        }
    }

    fun select(context: Context, style: DeviceOrbStyle) {
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, style.name)
            .apply()
        _style.value = style
    }
}

/**
 * Interactive Hero Light Portal linked smoothly to the horizontal drag fraction of the device
 * card stack underneath:
 * - Entire portal glides, tilts & breathes subtly in sync with the card drag!
 * - Video/image inside pans with smooth horizontal parallax for rich 3D depth.
 * - All 3 embedded reference videos are 100% silent (audio track stripped at container level AND
 *   volume set to 0f), pausing cleanly in background.
 */
@Composable
fun AuroraEnergyOrbContainer(
    surgeTrigger: Int,
    style: DeviceOrbStyle = DeviceOrbStyle.RIPPLE,
    dragFraction: Float = 0f,
    onPickCustomMedia: () -> Unit = {},
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val customState by DeviceOrbMediaStore.state.collectAsState()
    val customBitmap = remember(customState.hasCustom, customState.isVideo, customState.version) {
        if (customState.hasCustom && !customState.isVideo) {
            DeviceOrbMediaStore.loadBitmap(context)?.asImageBitmap()
        } else null
    }
    val customVideoFile: File? = remember(customState.hasCustom, customState.isVideo, customState.version) {
        if (customState.hasCustom && customState.isVideo) {
            DeviceOrbMediaStore.getVideoFile(context)
        } else null
    }

    val clampedDrag = dragFraction.coerceIn(-1.4f, 1.4f)
    val portalShape = RoundedCornerShape(30.dp)
    val hasVisualMedia = style != DeviceOrbStyle.CUSTOM || customState.hasCustom
    val isDark = CalmColors.isDark

    Box(
        modifier = modifier
            .padding(horizontal = 22.dp, vertical = 6.dp)
            .graphicsLayer {
                translationX = clampedDrag * 38.dp.toPx()
                rotationZ = clampedDrag * 3.2f
                val s = (1f - abs(clampedDrag) * 0.032f).coerceIn(0.92f, 1f)
                scaleX = s
                scaleY = s
            }
            .shadow(
                elevation = if (isDark) 20.dp else 14.dp,
                shape = portalShape,
                ambientColor = if (isDark) Color.Black else Color(0xFF1E293B).copy(alpha = 0.25f),
                spotColor = if (isDark) Color.Black else Color(0xFF1E293B).copy(alpha = 0.22f)
            )
            .clip(portalShape)
            .background(
                if (hasVisualMedia) Color(0xFF0A0D14)
                else CalmColors.CardSurface
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    0.0f to Color.White.copy(alpha = if (hasVisualMedia) 0.34f else 0.7f),
                    0.5f to Color.White.copy(alpha = if (hasVisualMedia) 0.12f else 0.2f),
                    1.0f to Color.White.copy(alpha = if (hasVisualMedia) 0.22f else 0.1f)
                ),
                shape = portalShape
            ),
        contentAlignment = Alignment.Center
    ) {
        when (style) {
            DeviceOrbStyle.RIPPLE -> {
                key("raw_ripple") {
                    HeroSilentVideoView(
                        rawResId = R.raw.orb_ripple,
                        filePath = null,
                        dragFraction = clampedDrag,
                        // Crop slightly downward so top-left TikTok watermark stays 100% out of frame!
                        focusYOffsetFrac = 0.10f,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            DeviceOrbStyle.STAR_TRAIL -> {
                key("raw_star_trail") {
                    HeroSilentVideoView(
                        rawResId = R.raw.orb_star_trail,
                        filePath = null,
                        dragFraction = clampedDrag,
                        focusYOffsetFrac = 0f,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            DeviceOrbStyle.AURORA -> {
                key("raw_aurora") {
                    HeroSilentVideoView(
                        rawResId = R.raw.orb_aurora,
                        filePath = null,
                        dragFraction = clampedDrag,
                        focusYOffsetFrac = -0.04f,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            DeviceOrbStyle.CUSTOM -> {
                if (customVideoFile != null) {
                    key("custom_vid_${customState.version}") {
                        HeroSilentVideoView(
                            rawResId = null,
                            filePath = customVideoFile.absolutePath,
                            dragFraction = clampedDrag,
                            focusYOffsetFrac = 0f,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                } else if (customBitmap != null) {
                    Image(
                        bitmap = customBitmap,
                        contentDescription = "自定义光效动画",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = 1.18f
                                scaleY = 1.18f
                                translationX = clampedDrag * 26.dp.toPx()
                            }
                    )
                } else {
                    // Empty custom state: sleek prompt inside the card
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 18.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(CalmColors.AccentSoft)
                                .border(0.8.dp, CalmColors.AccentBlue.copy(alpha = 0.3f), RoundedCornerShape(50))
                                .clickable(onClick = onPickCustomMedia)
                                .padding(horizontal = 16.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = "选择自定义视频 / 图片",
                                color = CalmColors.AccentBlue,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }

        // Soft centered scrim so duration headline stays crisp over bright highlights in videos
        if (hasVisualMedia) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            0.0f to Color.Black.copy(alpha = 0.42f),
                            0.55f to Color.Black.copy(alpha = 0.22f),
                            1.0f to Color.Black.copy(alpha = 0.32f)
                        )
                    )
            )
        }

        // Subtle "更换" pill when user has custom media configured
        if (style == DeviceOrbStyle.CUSTOM && customState.hasCustom) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.44f))
                    .border(0.75.dp, Color.White.copy(alpha = 0.26f), RoundedCornerShape(50))
                    .clickable(onClick = onPickCustomMedia)
                    .padding(horizontal = 11.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "更换",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        content()
    }
}

@Composable
private fun HeroSilentVideoView(
    rawResId: Int?,
    filePath: String?,
    dragFraction: Float,
    focusYOffsetFrac: Float,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var textureRef by remember { mutableStateOf<TextureView?>(null) }
    var playerRef by remember { mutableStateOf<MediaPlayer?>(null) }
    var surfaceRef by remember { mutableStateOf<Surface?>(null) }
    var videoW by remember { mutableStateOf(0) }
    var videoH by remember { mutableStateOf(0) }

    fun applyParallaxCrop(tv: TextureView, vw: Int, vh: Int, drag: Float) {
        val viewW = tv.width
        val viewH = tv.height
        if (viewW <= 0 || viewH <= 0 || vw <= 0 || vh <= 0) return

        val viewRatio = viewW.toFloat() / viewH.toFloat()
        val videoRatio = vw.toFloat() / vh.toFloat()
        // Extra zoom gives clean horizontal parallax room & crops out corner watermarks seamlessly
        val baseZoom = if (focusYOffsetFrac > 0.01f) 1.38f else 1.24f
        val scaleX = (if (videoRatio > viewRatio) videoRatio / viewRatio else 1f) * baseZoom
        val scaleY = (if (videoRatio < viewRatio) viewRatio / videoRatio else 1f) * baseZoom
        val panX = drag * viewW * 0.09f
        val panY = -focusYOffsetFrac * viewH * 0.95f

        val m = Matrix()
        m.setScale(scaleX, scaleY, viewW / 2f, viewH / 2f)
        m.postTranslate(panX, panY)
        tv.setTransform(m)
    }

    fun releasePlayer() {
        runCatching { playerRef?.stop() }
        runCatching { playerRef?.release() }
        playerRef = null
        runCatching { surfaceRef?.release() }
        surfaceRef = null
    }

    // Update parallax transform reactively on every frame while dragging/springing the device card!
    textureRef?.let { tv ->
        applyParallaxCrop(tv, videoW, videoH, dragFraction)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> runCatching { playerRef?.pause() }
                Lifecycle.Event.ON_RESUME -> runCatching {
                    val p = playerRef
                    if (p != null && !p.isPlaying) p.start()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            releasePlayer()
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            TextureView(ctx).apply {
                isOpaque = false
                textureRef = this
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                        releasePlayer()
                        val surf = Surface(st)
                        surfaceRef = surf
                        val mp = MediaPlayer()
                        playerRef = mp
                        runCatching {
                            if (rawResId != null) {
                                ctx.resources.openRawResourceFd(rawResId).use { afd ->
                                    mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                                }
                            } else if (!filePath.isNullOrBlank()) {
                                mp.setDataSource(filePath)
                            } else {
                                releasePlayer()
                                return
                            }
                            mp.setSurface(surf)
                            mp.isLooping = true
                            mp.setVolume(0f, 0f)
                            mp.setOnVideoSizeChangedListener { _, vw, vh ->
                                videoW = vw
                                videoH = vh
                                applyParallaxCrop(this@apply, vw, vh, dragFraction)
                            }
                            mp.setOnPreparedListener { player ->
                                videoW = player.videoWidth
                                videoH = player.videoHeight
                                applyParallaxCrop(this@apply, videoW, videoH, dragFraction)
                                player.start()
                            }
                            mp.prepareAsync()
                        }.onFailure {
                            releasePlayer()
                        }
                    }

                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                        applyParallaxCrop(this@apply, videoW, videoH, dragFraction)
                    }

                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                        releasePlayer()
                        return true
                    }

                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                }
            }
        },
        update = { tv ->
            textureRef = tv
            applyParallaxCrop(tv, videoW, videoH, dragFraction)
        }
    )
}
