package com.example.calmbuds.ui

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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.calmbuds.model.HeadsetInfo
import com.example.calmbuds.model.guessDeviceIconType
import com.example.calmbuds.service.PopupWallpaperStore
import com.example.calmbuds.ui.components.GlassButton
import com.example.calmbuds.ui.components.GlassButtonTone
import com.example.calmbuds.ui.components.GlassCard
import com.example.calmbuds.ui.components.Headset3DRenderer
import com.example.calmbuds.ui.components.ProvideLiquidLight
import com.example.calmbuds.ui.theme.CalmColors

/**
 * In-app Apple AirPods-style connect popup modal (also used for 1-tap preview even before
 * system overlay permission is granted).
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
                    if (wpBitmap != null) {
                        Image(
                            bitmap = wpBitmap,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize()
                        )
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
                        val titleColor = if (wpBitmap != null) Color(0xFFF5F2EC) else CalmColors.TextPrimary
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

                        // Real volumetric 3D turntable headset (supports finger drag-to-spin too!)
                        val isDarkSurface = wpBitmap != null || CalmColors.isDark
                        val iconType = remember(headset.deviceName) { guessDeviceIconType(headset.deviceName.orEmpty()) }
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
