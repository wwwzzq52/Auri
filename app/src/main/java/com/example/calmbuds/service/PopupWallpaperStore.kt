package com.example.calmbuds.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.FileOutputStream

data class PopupWallpaperState(
    val hasWallpaper: Boolean = false,
    val version: Long = 0L,
    val dimAlpha: Float = 0.45f
)

/**
 * Persists a user-selected custom popup wallpaper inside app-private filesDir so that
 * both the system-wide desktop overlay and in-app popup can load it instantaneously
 * without URI permission expiry or storage permissions.
 */
object PopupWallpaperStore {

    private const val PREFS = "calmbuds_prefs"
    private const val KEY_DIM_ALPHA = "popup_wallpaper_dim"
    private const val FILE_NAME = "popup_wallpaper.jpg"

    private val _state = MutableStateFlow(PopupWallpaperState())
    val state: StateFlow<PopupWallpaperState> = _state.asStateFlow()

    @Volatile
    private var cachedBitmap: Bitmap? = null

    fun init(context: Context) {
        val appCtx = context.applicationContext
        val file = wallpaperFile(appCtx)
        val prefs = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val dim = prefs.getFloat(KEY_DIM_ALPHA, 0.45f).coerceIn(0.15f, 0.78f)
        _state.value = PopupWallpaperState(
            hasWallpaper = file.exists() && file.length() > 0L,
            version = file.lastModified(),
            dimAlpha = dim
        )
    }

    fun saveFromUri(context: Context, uri: Uri): Boolean {
        val appCtx = context.applicationContext
        return runCatching {
            // Decode bounds first to prevent OOM on high-MP phone photos
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            appCtx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            val maxDim = 1080
            var sample = 1
            while (opts.outWidth / sample > maxDim * 2 || opts.outHeight / sample > maxDim * 2) {
                sample *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = appCtx.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            } ?: return false

            val scaled = if (decoded.width > maxDim || decoded.height > maxDim) {
                val ratio = maxDim.toFloat() / maxOf(decoded.width, decoded.height).toFloat()
                val nw = (decoded.width * ratio).toInt().coerceAtLeast(1)
                val nh = (decoded.height * ratio).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(decoded, nw, nh, true).also {
                    if (it !== decoded) decoded.recycle()
                }
            } else {
                decoded
            }

            val outFile = wallpaperFile(appCtx)
            FileOutputStream(outFile).use { fos ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 88, fos)
            }
            cachedBitmap = scaled
            _state.update {
                it.copy(
                    hasWallpaper = true,
                    version = System.currentTimeMillis()
                )
            }
            true
        }.getOrDefault(false)
    }

    fun loadBitmap(context: Context): Bitmap? {
        val existing = cachedBitmap
        if (existing != null && !existing.isRecycled) return existing
        val file = wallpaperFile(context.applicationContext)
        if (!file.exists() || file.length() <= 0L) return null
        val bmp = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
        cachedBitmap = bmp
        return bmp
    }

    fun clear(context: Context) {
        val file = wallpaperFile(context.applicationContext)
        runCatching { if (file.exists()) file.delete() }
        cachedBitmap = null
        _state.update { it.copy(hasWallpaper = false, version = System.currentTimeMillis()) }
    }

    fun getDimAlpha(context: Context): Float {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getFloat(KEY_DIM_ALPHA, 0.45f).coerceIn(0.15f, 0.78f)
    }

    fun setDimAlpha(context: Context, alpha: Float) {
        val clamped = alpha.coerceIn(0.15f, 0.78f)
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putFloat(KEY_DIM_ALPHA, clamped)
            .apply()
        _state.update { it.copy(dimAlpha = clamped) }
    }

    private fun wallpaperFile(appCtx: Context): File = File(appCtx.filesDir, FILE_NAME)
}
