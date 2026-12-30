package com.example.calmbuds.ui

import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.calmbuds.data.HeadsetStatsRepository
import com.example.calmbuds.model.HeadsetInfo
import com.example.calmbuds.model.guessDeviceIconType
import com.example.calmbuds.service.PopupWallpaperMediaType
import com.example.calmbuds.service.PopupWallpaperStore
import com.example.calmbuds.ui.components.GlassButton
import com.example.calmbuds.ui.components.GlassButtonTone
import com.example.calmbuds.ui.components.GlassCard
import com.example.calmbuds.ui.components.Headset3DRenderer
import com.example.calmbuds.ui.components.ProvideLiquidLight
import com.example.calmbuds.ui.theme.CalmColors
import java.io.File

/**
 * In-app Apple AirPods-style connect popup modal supporting both still image and max-8s looping
 * video wallpapers alongside the volumetric 3D rotating headset renderer.
 */
@Composable
fun HeadsetConnectPopupDialog(
    headset: HeadsetInfo,
    onFindEarbuds: () -> Unit,
    onDismiss: () -> Unit
) {
    val slideY = remember { Animatable(420f) }
    val alpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        slideY.animateTo(
            targetValue = 0f,
            animationSpec = spring(dampingRatio = 0.62f, stiffness = 360f)
        )
    }
    LaunchedEffect(Unit) {
        alpha.animateTo(1f, animationSpec = tween(220))
    }

    val spin = rememberInfiniteTransition(label = "popup_spin")
    val rotateY by spin.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "popup_rotate_y"
    )
    val floatY by spin.animateFloat(
        initialValue = -4f,
        targetValue = 4f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "popup_float_y"
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        ProvideLiquidLight {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.50f * alpha.value))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    ),
                contentAlignment = Alignment.BottomCenter
            ) {
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 18.dp)
                        .graphicsLayer {
                            translationY = slideY.value
                            this.alpha = alpha.value
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        ),
                    shape = RoundedCornerShape(30.dp),
                    alphaTop = 0.88f,
                    alphaBottom = 0.94f
                ) {
                    val context = LocalContext.current
                    val wpState by PopupWallpaperStore.state.collectAsState()
                    val wpBitmap = remember(wpState.hasWallpaper, wpState.version) {
                        if (wpState.hasWallpaper) PopupWallpaperStore.loadBitmap(context)?.asImageBitmap() else null
                    }
                    val wpVideoFile = remember(wpState.hasWallpaper, wpState.mediaType, wpState.version) {
                        if (wpState.hasWallpaper && wpState.mediaType == PopupWallpaperMediaType.VIDEO) {
                            PopupWallpaperStore.getVideoFile(context)
                        } else {
                            null
                        }
                    }

                    // Instant image or video first-frame fallback
                    if (wpBitmap != null) {
                        Image(
                            bitmap = wpBitmap,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize()
                        )
                    }
                    // Muted center-cropped looping video wallpaper (capped strictly at <= 8 seconds!)
                    if (wpVideoFile != null) {
                        PopupVideoBackdrop(
                            videoFile = wpVideoFile,
                            modifier = Modifier.matchParentSize()
                        )
                    }
                    if (wpBitmap != null || wpVideoFile != null) {
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            Color(0xFF0A1018).copy(alpha = wpState.dimAlpha * 0.85f),
                                            Color(0xFF080C12).copy(alpha = (wpState.dimAlpha + 0.22f).coerceAtMost(0.92f))
                                        )
                                    )
                                )
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        val hasCustomBg = wpBitmap != null || wpVideoFile != null
                        val titleColor = if (hasCustomBg) Color(0xFFF5F2EC) else CalmColors.TextPrimary
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = headset.deviceName ?: "蓝牙耳机",
                                    color = titleColor,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "● 已连接 · 准备就绪",
                                    color = CalmColors.SafeGreen,
                                    fontSize = 12.sp
                                )
                            }
                            Text(
                                text = "完成",
                                color = CalmColors.AccentBlue,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clickable(onClick = onDismiss)
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                            )
                        }

                        val isDarkSurface = hasCustomBg || CalmColors.isDark
                        val iconType = remember(headset.deviceAddress, headset.deviceName) {
                            HeadsetStatsRepository.getInstance(context)
                                .getDeviceIconType(headset.deviceAddress, headset.deviceName.orEmpty())
                        }
                        val renderer = remember(iconType, isDarkSurface) { Headset3DRenderer(iconType, isDarkSurface) }
                        var dragYawOffset by remember { mutableFloatStateOf(0f) }

                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(152.dp)
                                .pointerInput(Unit) {
                                    detectHorizontalDragGestures { change, dragAmount ->
                                        change.consume()
                                        dragYawOffset = (dragYawOffset + dragAmount * 0.55f) % 360f
                                    }
                                }
                        ) {
                            Canvas(
                                modifier = Modifier
                                    .width(196.dp)
                                    .height(152.dp)
                            ) {
                                drawIntoCanvas { canvas ->
                                    renderer.draw(
                                        canvas = canvas.nativeCanvas,
                                        width = size.width,
                                        height = size.height,
                                        yawDeg = (rotateY + dragYawOffset) % 360f,
                                        pitchDeg = 14f,
                                        bobOffsetPx = floatY
                                    )
                                }
                            }
                        }

                        SplitBatteryRow(headset = headset)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            GlassButton(
                                text = "查找耳机",
                                onClick = {
                                    onDismiss()
                                    onFindEarbuds()
                                },
                                tone = GlassButtonTone.NEUTRAL,
                                compact = true,
                                modifier = Modifier.weight(1f)
                            )
                            GlassButton(
                                text = "知道了",
                                onClick = onDismiss,
                                tone = GlassButtonTone.NEUTRAL,
                                compact = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PopupVideoBackdrop(
    videoFile: File,
    modifier: Modifier = Modifier
) {
    val handler = remember { Handler(Looper.getMainLooper()) }
    var mediaPlayerRef: MediaPlayer? = remember { null }
    var surfaceRef: Surface? = remember { null }
    var loopGuard: Runnable? = remember { null }

    fun releasePlayer() {
        loopGuard?.let { handler.removeCallbacks(it) }
        loopGuard = null
        runCatching { mediaPlayerRef?.stop() }
        runCatching { mediaPlayerRef?.release() }
        mediaPlayerRef = null
        runCatching { surfaceRef?.release() }
        surfaceRef = null
    }

    DisposableEffect(videoFile.absolutePath) {
        onDispose { releasePlayer() }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            TextureView(ctx).apply {
                isOpaque = false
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
                    setTransform(m)
                }
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                        releasePlayer()
                        val surf = Surface(st)
                        surfaceRef = surf
                        val mp = MediaPlayer()
                        mediaPlayerRef = mp
                        runCatching {
                            mp.setDataSource(videoFile.absolutePath)
                            mp.setSurface(surf)
                            mp.isLooping = true
                            mp.setVolume(0f, 0f)
                            mp.setOnVideoSizeChangedListener { _, vw, vh ->
                                videoW = vw; videoH = vh
                                applyCenterCrop(this@apply.width, this@apply.height)
                            }
                            mp.setOnPreparedListener { player ->
                                videoW = player.videoWidth
                                videoH = player.videoHeight
                                applyCenterCrop(this@apply.width, this@apply.height)
                                player.start()
                                val guard = object : Runnable {
                                    override fun run() {
                                        runCatching {
                                            if (player.isPlaying && player.currentPosition >= PopupWallpaperStore.MAX_VIDEO_DURATION_MS) {
                                                player.seekTo(0)
                                            }
                                            handler.postDelayed(this, 180L)
                                        }
                                    }
                                }
                                loopGuard = guard
                                handler.postDelayed(guard, 180L)
                            }
                            mp.prepareAsync()
                        }
                    }
                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                        applyCenterCrop(width, height)
                    }
                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                        releasePlayer()
                        return true
                    }
                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                }
            }
        }
    )
}
