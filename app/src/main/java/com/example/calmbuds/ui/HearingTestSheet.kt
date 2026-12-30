package com.example.calmbuds.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import com.example.calmbuds.audio.HearingTestEngine
import com.example.calmbuds.audio.HearingTestUiState
import com.example.calmbuds.audio.TestEar
import com.example.calmbuds.model.EqUiState
import com.example.calmbuds.model.HearingProfile
import com.example.calmbuds.ui.components.GlassButton
import com.example.calmbuds.ui.components.GlassButtonTone
import com.example.calmbuds.ui.components.GlassCard
import com.example.calmbuds.ui.components.GlassSlidingSegmentedControl
import com.example.calmbuds.ui.components.RubberBandBottomSheet
import com.example.calmbuds.ui.theme.CalmColors
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Plain-language Personalized Sound & Left/Right Balance sheet.
 * Strictly binds pure-tone playback to ON_PAUSE / ON_STOP lifecycle under the hood
 * and unlocks full volume range during testing.
 */
@Composable
fun HearingTestSheet(
    eqState: EqUiState,
    testState: HearingTestUiState,
    onStartOrResumeTest: () -> Unit,
    onPauseTest: () -> Unit,
    onAdjustToneDb: (Float) -> Unit,
    onSetToneDb: (Float) -> Unit,
    onSelectStep: (TestEar, Int) -> Unit,
    onConfirmThreshold: () -> Unit,
    onResetTest: () -> Unit,
    onUpdateHearingProfile: (HearingProfile) -> Unit,
    onChannelBalanceChange: (Float) -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                onPauseTest()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            onPauseTest()
        }
    }

    val profile = eqState.hearingProfile
    val pitchLabels = listOf("极低", "低音", "中低", "中音", "高音", "极高")

    RubberBandBottomSheet(
        onDismiss = {
            onPauseTest()
            onDismiss()
        },
        initialFraction = 0.85f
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
                    text = "个性听感与平衡",
                    color = CalmColors.TextPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "按左右耳听力习惯微调音质，对所有音乐软件生效",
                    color = CalmColors.TextSecondary,
                    fontSize = 12.sp
                )
            }

            if (eqState.systemMonoEnabled || abs(eqState.systemBalanceOffset) > 0.05f) {
                GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "请先检查手机系统音频设置",
                            color = CalmColors.WarnAmber,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (eqState.systemMonoEnabled) {
                                "手机已开启「单声道音频」，会导致左右耳无法分开调节。"
                            } else {
                                "手机系统的「音频平衡」未居中，可能导致单边声音过小。"
                            },
                            color = CalmColors.TextSecondary,
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                        GlassButton(
                            text = "去系统设置调整",
                            onClick = onOpenAccessibilitySettings,
                            tone = GlassButtonTone.NEUTRAL,
                            compact = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // 1. Personalized sound master switch — moved to the VERY TOP!
            GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DarkToggleRow(
                        label = "开启专属听感优化",
                        checked = profile.compensationEnabled && profile.isCalibrated,
                        onCheckedChange = { enabled ->
                            if (profile.isCalibrated) {
                                onUpdateHearingProfile(profile.copy(compensationEnabled = enabled))
                            }
                        }
                    )
                    if (profile.isCalibrated) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("优化强度", color = CalmColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text("${profile.strengthPercent}%", color = CalmColors.AccentBlue, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Slider(
                            value = profile.strengthPercent.toFloat(),
                            onValueChange = { v ->
                                onUpdateHearingProfile(profile.copy(strengthPercent = v.roundToInt().coerceIn(0, 100)))
                            },
                            valueRange = 0f..100f,
                            colors = SliderDefaults.colors(
                                thumbColor = CalmColors.AccentBlue,
                                activeTrackColor = CalmColors.AccentBlue,
                                inactiveTrackColor = CalmColors.BarTrack
                            )
                        )
                        GlassButton(
                            text = "重新测试",
                            onClick = onResetTest,
                            tone = GlassButtonTone.NEUTRAL,
                            compact = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Text(
                            text = "完成下方左右耳测试后即可开启专属听感。",
                            color = CalmColors.TextMuted,
                            fontSize = 11.5.sp
                        )
                    }
                }
            }

            // 2. Left / Right Channel Balance
            GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("左右声道平衡", color = CalmColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        val balPct = (eqState.channelBalance * 100f).roundToInt()
                        Text(
                            text = when {
                                balPct == 0 -> "居中"
                                balPct < 0 -> "偏左 ${-balPct}%"
                                else -> "偏右 $balPct%"
                            },
                            color = CalmColors.AccentBlue,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Slider(
                        value = eqState.channelBalance,
                        onValueChange = onChannelBalanceChange,
                        valueRange = -1f..1f,
                        colors = SliderDefaults.colors(
                            thumbColor = CalmColors.AccentBlue,
                            activeTrackColor = CalmColors.AccentBlue,
                            inactiveTrackColor = CalmColors.BarTrack
                        )
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("左耳", color = CalmColors.TextMuted, fontSize = 11.sp)
                        Text("居中", color = CalmColors.TextMuted, fontSize = 11.sp)
                        Text("右耳", color = CalmColors.TextMuted, fontSize = 11.sp)
                    }
                }
            }

            // 3. Simple Guided Hearing Test (clean, unrestricted max volume, no horizontal-line chart!)
            GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("听力测试", color = CalmColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "已完成 ${testState.completedSteps} / ${testState.totalSteps}",
                                color = CalmColors.TextSecondary,
                                fontSize = 11.5.sp
                            )
                        }
                        Text(
                            text = "${testState.currentEar.label} · ${pitchLabels.getOrElse(testState.freqIndex) { "中音" }}",
                            color = CalmColors.AccentBlue,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    GlassSlidingSegmentedControl(
                        items = listOf("测左耳", "测右耳"),
                        selectedIndex = if (testState.currentEar == TestEar.LEFT) 0 else 1,
                        onSelectIndex = { idx ->
                            onSelectStep(if (idx == 0) TestEar.LEFT else TestEar.RIGHT, testState.freqIndex)
                        },
                        height = 38.dp,
                        fontSize = 12.5.sp
                    )

                    GlassSlidingSegmentedControl(
                        items = pitchLabels,
                        selectedIndex = testState.freqIndex,
                        onSelectIndex = { idx -> onSelectStep(testState.currentEar, idx) },
                        height = 36.dp,
                        fontSize = 11.5.sp
                    )

                    val levelPct = (((testState.toneLevelDbFs - HearingTestEngine.MIN_DBFS) /
                        (HearingTestEngine.MAX_DBFS - HearingTestEngine.MIN_DBFS)) * 100f).roundToInt().coerceIn(0, 100)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("提示音大小（安全全动态范围）", color = CalmColors.TextSecondary, fontSize = 12.sp)
                        Text("$levelPct%", color = CalmColors.TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Slider(
                        value = testState.toneLevelDbFs,
                        onValueChange = onSetToneDb,
                        valueRange = HearingTestEngine.MIN_DBFS..HearingTestEngine.MAX_DBFS,
                        colors = SliderDefaults.colors(
                            thumbColor = CalmColors.AccentBlue,
                            activeTrackColor = CalmColors.AccentBlue,
                            inactiveTrackColor = CalmColors.BarTrack
                        )
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        GlassButton(
                            text = "小一点",
                            onClick = { onAdjustToneDb(-3f) },
                            tone = GlassButtonTone.NEUTRAL,
                            compact = true,
                            modifier = Modifier.weight(1f)
                        )
                        GlassButton(
                            text = "大一点",
                            onClick = { onAdjustToneDb(3f) },
                            tone = GlassButtonTone.NEUTRAL,
                            compact = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        GlassButton(
                            text = if (testState.isTesting) "暂停提示音" else "播放提示音",
                            onClick = { if (testState.isTesting) onPauseTest() else onStartOrResumeTest() },
                            tone = if (testState.isTesting) GlassButtonTone.DANGER else GlassButtonTone.NEUTRAL,
                            compact = true,
                            modifier = Modifier.weight(1f)
                        )
                        GlassButton(
                            text = "听见了，下一个",
                            onClick = onConfirmThreshold,
                            tone = GlassButtonTone.NEUTRAL,
                            compact = true,
                            modifier = Modifier.weight(1.2f)
                        )
                    }

                    Text(
                        text = "在安静处佩戴耳机，测试上限已设在 -6 dBFS 安全水位；请先将手机音量调至适中，调到刚好能听见提示音即可点击「听见了，下一个」。",
                        color = CalmColors.TextMuted,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp
                    )
                }
            }
        }
    }
}
