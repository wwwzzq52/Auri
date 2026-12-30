package com.example.calmbuds.audio

import android.content.Context
import android.media.AudioManager
import android.media.MediaCodecList
import android.media.Spatializer
import android.os.Build
import com.example.calmbuds.model.SpatialAudioMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class SpatialAudioUiState(
    val mode: SpatialAudioMode = SpatialAudioMode.OFF,
    val systemSpatialSupported: Boolean = false,
    val systemSpatialEnabled: Boolean = false,
    val headTrackerAvailable: Boolean = false,
    val iamfDecoderAvailable: Boolean = false,
    val globalStrategyText: String = "检测系统 Spatializer 状态中…"
)

/**
 * Global Static Spatial Audio Coordinator (Android 16/17 compliant — zero deprecated Virtualizer):
 * - Uses `AudioManager.getSpatializer()` + `OnSpatializerStateChangedListener` +
 *   `OnHeadTrackerAvailableListener` as the sole source of truth.
 * - Smart Avoidance: when System Spatializer is ON, instructs `EqualizerManager` to apply ONLY
 *   minimal tonal polish (zero double-reverb). When OFF/unsupported, applies RBJ-fitted Cinema /
 *   Concert Hall 64-band EQ stage curves via `DynamicsProcessing`.
 * - Probes Android 16 QPR2 / 17 Eclipsa Audio (`audio/iamf`) codec availability.
 */
class SpatialAudioController(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(AudioManager::class.java)

    private val _uiState = MutableStateFlow(SpatialAudioUiState())
    val uiState: StateFlow<SpatialAudioUiState> = _uiState.asStateFlow()

    private var spatializerStateListener: Any? = null
    private var headTrackerListener: Any? = null

    init {
        val initialMode = EqualizerManager.getInstance(appContext).uiState.value.spatialMode
        _uiState.update {
            it.copy(
                mode = initialMode,
                iamfDecoderAvailable = detectIamfCodec()
            )
        }
        registerSpatializerListeners()
        refreshSystemSpatializerState()
    }

    fun selectMode(mode: SpatialAudioMode) {
        val sysOn = _uiState.value.systemSpatialEnabled
        EqualizerManager.getInstance(appContext).setSpatialMode(mode, sysOn)
        _uiState.update {
            it.copy(
                mode = mode,
                globalStrategyText = buildStrategyText(
                    supported = it.systemSpatialSupported,
                    enabled = it.systemSpatialEnabled,
                    headTrack = it.headTrackerAvailable,
                    mode = mode
                )
            )
        }
    }

    fun refreshSystemSpatializerState() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S_V2) {
            _uiState.update {
                it.copy(
                    systemSpatialSupported = false,
                    systemSpatialEnabled = false,
                    headTrackerAvailable = false,
                    globalStrategyText = buildStrategyText(false, false, false, it.mode)
                )
            }
            return
        }

        val sp = runCatching { audioManager?.spatializer }.getOrNull()
        val level = runCatching { sp?.immersiveAudioLevel ?: Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE }
            .getOrDefault(Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE)
        val avail = runCatching { sp?.isAvailable == true }.getOrDefault(false)
        val enabled = runCatching { sp?.isEnabled == true }.getOrDefault(false)
        val headTrack = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { sp?.isHeadTrackerAvailable == true }.getOrDefault(false)
        } else {
            false
        }
        val supported = level != Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE && avail
        val active = supported && enabled

        EqualizerManager.getInstance(appContext).updateSystemSpatialActive(active)
        _uiState.update {
            it.copy(
                systemSpatialSupported = supported,
                systemSpatialEnabled = active,
                headTrackerAvailable = headTrack,
                globalStrategyText = buildStrategyText(supported, active, headTrack, it.mode)
            )
        }
    }

    fun release() {
        unregisterSpatializerListeners()
    }

    private fun registerSpatializerListeners() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S_V2) return
        val sp = runCatching { audioManager?.spatializer }.getOrNull() ?: return
        val exec = appContext.mainExecutor

        val stListener = object : Spatializer.OnSpatializerStateChangedListener {
            override fun onSpatializerEnabledChanged(spat: Spatializer, enabled: Boolean) {
                refreshSystemSpatializerState()
            }

            override fun onSpatializerAvailableChanged(spat: Spatializer, available: Boolean) {
                refreshSystemSpatializerState()
            }
        }
        runCatching {
            sp.addOnSpatializerStateChangedListener(exec, stListener)
            spatializerStateListener = stListener
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val htListener = Spatializer.OnHeadTrackerAvailableListener { _, _ ->
                refreshSystemSpatializerState()
            }
            runCatching {
                sp.addOnHeadTrackerAvailableListener(exec, htListener)
                headTrackerListener = htListener
            }
        }
    }

    private fun unregisterSpatializerListeners() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S_V2) return
        val sp = runCatching { audioManager?.spatializer }.getOrNull() ?: return
        (spatializerStateListener as? Spatializer.OnSpatializerStateChangedListener)?.let {
            runCatching { sp.removeOnSpatializerStateChangedListener(it) }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            (headTrackerListener as? Spatializer.OnHeadTrackerAvailableListener)?.let {
                runCatching { sp.removeOnHeadTrackerAvailableListener(it) }
            }
        }
    }

    private fun detectIamfCodec(): Boolean {
        return runCatching {
            val list = MediaCodecList(MediaCodecList.ALL_CODECS)
            list.codecInfos.any { info ->
                !info.isEncoder && info.supportedTypes.any { it.equals("audio/iamf", ignoreCase = true) }
            }
        }.getOrDefault(false)
    }

    private fun buildStrategyText(
        supported: Boolean,
        enabled: Boolean,
        headTrack: Boolean,
        mode: SpatialAudioMode
    ): String {
        val ht = if (headTrack) "（含头部追踪）" else ""
        return when {
            enabled && mode == SpatialAudioMode.OFF ->
                "系统 Spatializer 已开启$ht · 全局空间由系统原生接管"
            enabled ->
                "智能避让生效中：系统 Spatializer 已开启$ht，全局仅叠轻量「${mode.label}」音色修饰，杜绝双重混响"
            mode == SpatialAudioMode.OFF && supported ->
                "当前耳机支持系统空间音频$ht（系统开关未启用）"
            mode == SpatialAudioMode.OFF ->
                "当前耳机不支持系统空间音频 · 开启后将启用 64 段 RBJ 声场 EQ 方案（不调用废弃 Virtualizer）"
            else ->
                "全局已启用 64 段 RBJ「${mode.label}」声场频响替代方案（安全避开已废弃 Virtualizer）"
        }
    }
}
