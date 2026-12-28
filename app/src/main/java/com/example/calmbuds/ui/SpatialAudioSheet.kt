package com.example.calmbuds.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.calmbuds.audio.SpatialAudioUiState
import com.example.calmbuds.model.SpatialAudioMode
import com.example.calmbuds.ui.components.GlassCard
import com.example.calmbuds.ui.components.GlassSlidingSegmentedControl
import com.example.calmbuds.ui.components.RubberBandBottomSheet
import com.example.calmbuds.ui.theme.CalmColors

/**
 * Clean, mass-market global Spatial Sound sheet (works across all music & video apps —
 * removes in-app-only demos and all technical jargon!).
 */
@Composable
fun SpatialAudioSheet(
    spatialState: SpatialAudioUiState,
    onSelectMode: (SpatialAudioMode) -> Unit,
    onRefreshSystemStatus: () -> Unit,
    onDismiss: () -> Unit
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        onRefreshSystemStatus()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onRefreshSystemStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    RubberBandBottomSheet(
        onDismiss = onDismiss,
        initialFraction = 0.50f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "空间音效",
                    color = CalmColors.TextPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "对网易云、B站、QQ音乐等所有软件全局生效",
                    color = CalmColors.TextSecondary,
                    fontSize = 12.sp
                )
            }

            val modes = SpatialAudioMode.entries
            GlassSlidingSegmentedControl(
                items = listOf("关闭", "音乐厅", "影院"),
                selectedIndex = modes.indexOf(spatialState.mode).coerceAtLeast(0),
                onSelectIndex = { idx -> modes.getOrNull(idx)?.let(onSelectMode) },
                height = 44.dp,
                fontSize = 13.5.sp
            )

            GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = when (spatialState.mode) {
                                SpatialAudioMode.OFF -> "原声输出"
                                SpatialAudioMode.MUSIC -> "音乐厅模式"
                                SpatialAudioMode.CINEMA -> "影院模式"
                            },
                            color = CalmColors.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (spatialState.systemSpatialEnabled) {
                            Text(
                                text = "已协同系统空间音频",
                                color = CalmColors.SafeGreen,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    Text(
                        text = when (spatialState.mode) {
                            SpatialAudioMode.OFF -> "保持耳机原本的立体声听感。"
                            SpatialAudioMode.MUSIC -> "开阔自然的音乐厅空间感，人声清透、乐器更有层次。"
                            SpatialAudioMode.CINEMA -> "影院环绕氛围，强化低音震撼感与电影对白清晰度。"
                        },
                        color = CalmColors.TextSecondary,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp
                    )
                }
            }
        }
    }
}
