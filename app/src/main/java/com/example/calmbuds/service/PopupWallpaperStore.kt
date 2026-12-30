package com.example.calmbuds.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer

enum class PopupWallpaperMediaType {
    NONE,
    IMAGE,
    VIDEO
}

data class PopupWallpaperState(
    val hasWallpaper: Boolean = false,
    val mediaType: PopupWallpaperMediaType = PopupWallpaperMediaType.NONE,
    val videoDurationMs: Long = 0L,
    val version: Long = 0L,
    val dimAlpha: Float = 0.45f
)

/**
 * Persists a user-selected custom popup wallpaper (still image OR up-to-8-second looping video)
 * inside app-private filesDir so both the system-wide desktop overlay and in-app popup play
 * instantaneously without URI permission expiry or external storage permissions.
 */
object PopupWallpaperStore {

    private const val TAG = "CalmPopup"
    private const val PREFS = "calmbuds_prefs"
    private const val KEY_DIM_ALPHA = "popup_wallpaper_dim"
    private const val KEY_MEDIA_TYPE = "popup_wallpaper_type"
    private const val KEY_VIDEO_DUR_MS = "popup_wallpaper_video_dur_ms"
    private const val IMAGE_FILE_NAME = "popup_wallpaper.jpg"
    private const val VIDEO_FILE_NAME = "popup_wallpaper.mp4"

    const val MAX_VIDEO_DURATION_MS = 8_000L

    private val _state = MutableStateFlow(PopupWallpaperState())
    val state: StateFlow<PopupWallpaperState> = _state.asStateFlow()

    @Volatile
    private var cachedBitmap: Bitmap? = null

    fun init(context: Context) {
        val appCtx = context.applicationContext
        val imgFile = imageFile(appCtx)
        val vidFile = videoFile(appCtx)
        val prefs = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val dim = prefs.getFloat(KEY_DIM_ALPHA, 0.45f).coerceIn(0.15f, 0.78f)
        val savedType = runCatching {
            PopupWallpaperMediaType.valueOf(prefs.getString(KEY_MEDIA_TYPE, "") ?: "")
        }.getOrNull()

        val hasVid = vidFile.exists() && vidFile.length() > 0L
        val hasImg = imgFile.exists() && imgFile.length() > 0L
        val mediaType = when {
            savedType == PopupWallpaperMediaType.VIDEO && hasVid -> PopupWallpaperMediaType.VIDEO
            savedType == PopupWallpaperMediaType.IMAGE && hasImg -> PopupWallpaperMediaType.IMAGE
            hasVid -> PopupWallpaperMediaType.VIDEO
            hasImg -> PopupWallpaperMediaType.IMAGE
            else -> PopupWallpaperMediaType.NONE
        }
        val durMs = if (mediaType == PopupWallpaperMediaType.VIDEO) {
            prefs.getLong(KEY_VIDEO_DUR_MS, MAX_VIDEO_DURATION_MS).coerceIn(500L, MAX_VIDEO_DURATION_MS)
        } else {
            0L
        }
        val stamp = when (mediaType) {
            PopupWallpaperMediaType.VIDEO -> vidFile.lastModified()
            PopupWallpaperMediaType.IMAGE -> imgFile.lastModified()
            PopupWallpaperMediaType.NONE -> 0L
        }
        _state.value = PopupWallpaperState(
            hasWallpaper = mediaType != PopupWallpaperMediaType.NONE,
            mediaType = mediaType,
            videoDurationMs = durMs,
            version = stamp,
            dimAlpha = dim
        )
    }

    /**
     * Automatically detects image vs video MIME type and persists either a scaled JPEG or a
     * muted, max-8-second MP4 clip + first-frame JPEG thumbnail for instant zero-flash preview.
     */
    fun saveFromUri(context: Context, uri: Uri): PopupWallpaperMediaType {
        val appCtx = context.applicationContext
        val mime = runCatching { appCtx.contentResolver.getType(uri) }.getOrNull().orEmpty().lowercase()
        val isVid = mime.startsWith("video/") ||
            uri.toString().lowercase().let { it.endsWith(".mp4") || it.endsWith(".mov") || it.endsWith(".mkv") || it.endsWith(".webm") }

        return if (isVid) {
            if (saveVideoFromUri(appCtx, uri)) PopupWallpaperMediaType.VIDEO else PopupWallpaperMediaType.NONE
        } else {
            if (saveImageFromUri(appCtx, uri)) PopupWallpaperMediaType.IMAGE else PopupWallpaperMediaType.NONE
        }
    }

    fun saveImageFromUri(context: Context, uri: Uri): Boolean {
        val appCtx = context.applicationContext
        return runCatching {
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

            // Respect EXIF orientation so vertical phone photos render upright
            val oriented = applyExifOrientation(appCtx, uri, scaled)

            // Delete old video file when switching to image
            val oldVid = videoFile(appCtx)
            if (oldVid.exists()) oldVid.delete()

            val outFile = imageFile(appCtx)
            FileOutputStream(outFile).use { fos ->
                oriented.compress(Bitmap.CompressFormat.JPEG, 88, fos)
            }
            cachedBitmap = oriented
            appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_MEDIA_TYPE, PopupWallpaperMediaType.IMAGE.name)
                .putLong(KEY_VIDEO_DUR_MS, 0L)
                .apply()

            _state.update {
                it.copy(
                    hasWallpaper = true,
                    mediaType = PopupWallpaperMediaType.IMAGE,
                    videoDurationMs = 0L,
                    version = System.currentTimeMillis()
                )
            }
            true
        }.getOrDefault(false)
    }

    fun saveVideoFromUri(context: Context, uri: Uri): Boolean {
        val appCtx = context.applicationContext
        val tempTrim = File(appCtx.cacheDir, "popup_vid_trim_tmp.mp4")
        return try {
            // 1. Inspect source duration & extract first frame directly from URI (zero full-file copy)
            var srcDurMs = MAX_VIDEO_DURATION_MS
            var thumbBmp: Bitmap? = null
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(appCtx, uri)
                srcDurMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull()
                    ?.coerceAtLeast(500L)
                    ?: MAX_VIDEO_DURATION_MS
                thumbBmp = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            } catch (e: Throwable) {
                Log.w(TAG, "MediaMetadataRetriever partial read", e)
            } finally {
                runCatching { retriever.release() }
            }

            // 2. Losslessly stream-trim ONLY the video track (muted) to <= 8s directly from ContentResolver URI
            //    so arbitrarily large 4K gallery videos never get byte-truncated into corrupt MP4 files!
            val trimmedOk = trimVideoToMaxDuration(appCtx, uri, tempTrim, MAX_VIDEO_DURATION_MS)
            if (!trimmedOk || !tempTrim.exists() || tempTrim.length() <= 1024L) {
                Log.w(TAG, "Video trim failed — refusing to save broken MP4")
                return false
            }
            val outVid = videoFile(appCtx)
            tempTrim.copyTo(outVid, overwrite = true)

            // 3. Save instant first-frame JPEG thumbnail for Settings card & zero-flash initial render
            if (thumbBmp != null) {
                val maxDim = 960
                val scaled = if (thumbBmp.width > maxDim || thumbBmp.height > maxDim) {
                    val ratio = maxDim.toFloat() / maxOf(thumbBmp.width, thumbBmp.height).toFloat()
                    Bitmap.createScaledBitmap(
                        thumbBmp,
                        (thumbBmp.width * ratio).toInt().coerceAtLeast(1),
                        (thumbBmp.height * ratio).toInt().coerceAtLeast(1),
                        true
                    ).also { if (it !== thumbBmp) thumbBmp.recycle() }
                } else {
                    thumbBmp
                }
                FileOutputStream(imageFile(appCtx)).use { fos ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, 86, fos)
                }
                cachedBitmap = scaled
            }

            val effectiveDurMs = srcDurMs.coerceAtMost(MAX_VIDEO_DURATION_MS)
            appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_MEDIA_TYPE, PopupWallpaperMediaType.VIDEO.name)
                .putLong(KEY_VIDEO_DUR_MS, effectiveDurMs)
                .apply()

            _state.update {
                it.copy(
                    hasWallpaper = true,
                    mediaType = PopupWallpaperMediaType.VIDEO,
                    videoDurationMs = effectiveDurMs,
                    version = System.currentTimeMillis()
                )
            }
            Log.i(TAG, "Saved video popup wallpaper: dur=${effectiveDurMs}ms size=${outVid.length()}")
            true
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to save video wallpaper", e)
            false
        } finally {
            runCatching { tempTrim.delete() }
        }
    }

    /**
     * Lossless container remux of ONLY the video track (muted) capped at [maxDurationMs] (8s).
     */
    private fun trimVideoToMaxDuration(
        appCtx: Context,
        srcUri: Uri,
        dstFile: File,
        maxDurationMs: Long
    ): Boolean {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        return try {
            extractor.setDataSource(appCtx, srcUri, null)
            var videoTrackIndex = -1
            var videoFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) {
                    videoTrackIndex = i
                    videoFormat = fmt
                    break
                }
            }
            if (videoTrackIndex < 0 || videoFormat == null) return false

            extractor.selectTrack(videoTrackIndex)
            muxer = MediaMuxer(dstFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            // Preserve source rotation metadata so portrait videos render upright
            if (videoFormat.containsKey(MediaFormat.KEY_ROTATION)) {
                runCatching { muxer.setOrientationHint(videoFormat.getInteger(MediaFormat.KEY_ROTATION)) }
            }
            val dstTrack = muxer.addTrack(videoFormat)
            muxer.start()

            val maxUs = maxDurationMs * 1000L
            val maxInput = if (videoFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                videoFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceIn(256 * 1024, 4 * 1024 * 1024)
            } else {
                1024 * 1024
            }
            val buffer = ByteBuffer.allocate(maxInput)
            val info = MediaCodec.BufferInfo()
            var firstPtsUs = -1L

            while (true) {
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                val ptsUs = extractor.sampleTime
                if (firstPtsUs < 0L) firstPtsUs = ptsUs
                val relUs = (ptsUs - firstPtsUs).coerceAtLeast(0L)
                if (relUs > maxUs) break

                info.offset = 0
                info.size = size
                info.presentationTimeUs = relUs
                info.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    MediaCodec.BUFFER_FLAG_KEY_FRAME
                } else {
                    0
                }
                muxer.writeSampleData(dstTrack, buffer, info)
                if (!extractor.advance()) break
            }
            true
        } catch (e: Throwable) {
            Log.w(TAG, "Lossless 8s video trim fallback to raw copy", e)
            false
        } finally {
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    fun isVideo(context: Context): Boolean {
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_MEDIA_TYPE, null)
        val vid = videoFile(appCtx)
        return saved == PopupWallpaperMediaType.VIDEO.name && vid.exists() && vid.length() > 0L
    }

    fun getVideoFile(context: Context): File? {
        if (!isVideo(context)) return null
        val f = videoFile(context.applicationContext)
        return if (f.exists() && f.length() > 0L) f else null
    }

    fun loadBitmap(context: Context): Bitmap? {
        val existing = cachedBitmap
        if (existing != null && !existing.isRecycled) return existing
        val file = imageFile(context.applicationContext)
        if (!file.exists() || file.length() <= 0L) return null
        val bmp = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
        cachedBitmap = bmp
        return bmp
    }

    fun clear(context: Context) {
        val appCtx = context.applicationContext
        runCatching { if (imageFile(appCtx).exists()) imageFile(appCtx).delete() }
        runCatching { if (videoFile(appCtx).exists()) videoFile(appCtx).delete() }
        cachedBitmap = null
        appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_MEDIA_TYPE, PopupWallpaperMediaType.NONE.name)
            .putLong(KEY_VIDEO_DUR_MS, 0L)
            .apply()
        _state.update {
            it.copy(
                hasWallpaper = false,
                mediaType = PopupWallpaperMediaType.NONE,
                videoDurationMs = 0L,
                version = System.currentTimeMillis()
            )
        }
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

    private fun applyExifOrientation(appCtx: Context, uri: Uri, src: Bitmap): Bitmap {
        val orientation = runCatching {
            appCtx.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270f); matrix.postScale(-1f, 1f) }
            else -> return src
        }
        return runCatching {
            Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true).also { rotated ->
                if (rotated !== src) src.recycle()
            }
        }.getOrDefault(src)
    }

    private fun imageFile(appCtx: Context): File = File(appCtx.filesDir, IMAGE_FILE_NAME)
    private fun videoFile(appCtx: Context): File = File(appCtx.filesDir, VIDEO_FILE_NAME)
}
