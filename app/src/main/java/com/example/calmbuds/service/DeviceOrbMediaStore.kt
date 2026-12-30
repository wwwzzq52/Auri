package com.example.calmbuds.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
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

data class DeviceOrbCustomMediaState(
    val hasCustom: Boolean = false,
    val isVideo: Boolean = false,
    val version: Long = 0L
)

/**
 * Persists a user-selected custom hero animation for the Devices tab:
 * - Video (MP4/MOV/WebM): stream-trimmed losslessly to <= 12 seconds with ZERO audio track
 *   so looping playback never interrupts music or plays stray sound.
 * - Image (JPEG/PNG/WebP): scaled & EXIF-oriented for crisp rendering.
 */
object DeviceOrbMediaStore {

    private const val TAG = "AuriOrbMedia"
    private const val PREFS = "calmbuds_prefs"
    private const val KEY_IS_VIDEO = "device_orb_custom_is_video"
    private const val VIDEO_FILE_NAME = "device_orb_custom.mp4"
    private const val IMAGE_FILE_NAME = "device_orb_custom.jpg"
    private const val MAX_VIDEO_DURATION_MS = 12_000L

    private val _state = MutableStateFlow(DeviceOrbCustomMediaState())
    val state: StateFlow<DeviceOrbCustomMediaState> = _state.asStateFlow()

    @Volatile
    private var cachedBitmap: Bitmap? = null

    fun init(context: Context) {
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val preferVideo = prefs.getBoolean(KEY_IS_VIDEO, false)
        val vid = videoFile(appCtx)
        val img = imageFile(appCtx)
        val hasVid = vid.exists() && vid.length() > 1024L
        val hasImg = img.exists() && img.length() > 0L

        val useVid = (preferVideo && hasVid) || (hasVid && !hasImg)
        val hasAny = useVid || hasImg
        val stamp = when {
            useVid -> vid.lastModified()
            hasImg -> img.lastModified()
            else -> 0L
        }
        _state.value = DeviceOrbCustomMediaState(
            hasCustom = hasAny,
            isVideo = useVid,
            version = stamp
        )
    }

    fun saveFromUri(context: Context, uri: Uri): Boolean {
        val appCtx = context.applicationContext
        val mime = runCatching { appCtx.contentResolver.getType(uri) }.getOrNull().orEmpty().lowercase()
        val isVid = mime.startsWith("video/") ||
            uri.toString().lowercase().let {
                it.endsWith(".mp4") || it.endsWith(".mov") || it.endsWith(".mkv") || it.endsWith(".webm")
            }
        return if (isVid) saveVideoFromUri(appCtx, uri) else saveImageFromUri(appCtx, uri)
    }

    private fun saveVideoFromUri(appCtx: Context, uri: Uri): Boolean {
        val tempTrim = File(appCtx.cacheDir, "orb_custom_trim_tmp.mp4")
        return try {
            val ok = trimVideoMuted(appCtx, uri, tempTrim, MAX_VIDEO_DURATION_MS)
            if (!ok || !tempTrim.exists() || tempTrim.length() <= 1024L) {
                return false
            }
            val outVid = videoFile(appCtx)
            tempTrim.copyTo(outVid, overwrite = true)
            val oldImg = imageFile(appCtx)
            if (oldImg.exists()) oldImg.delete()
            cachedBitmap = null

            appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_IS_VIDEO, true)
                .apply()

            _state.update {
                it.copy(
                    hasCustom = true,
                    isVideo = true,
                    version = System.currentTimeMillis()
                )
            }
            true
        } catch (t: Throwable) {
            Log.e(TAG, "Failed saving custom orb video", t)
            false
        } finally {
            runCatching { tempTrim.delete() }
        }
    }

    private fun saveImageFromUri(appCtx: Context, uri: Uri): Boolean {
        return runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            appCtx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            val maxDim = 1200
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
                Bitmap.createScaledBitmap(
                    decoded,
                    (decoded.width * ratio).toInt().coerceAtLeast(1),
                    (decoded.height * ratio).toInt().coerceAtLeast(1),
                    true
                ).also { if (it !== decoded) decoded.recycle() }
            } else decoded

            val oriented = applyExifOrientation(appCtx, uri, scaled)
            val oldVid = videoFile(appCtx)
            if (oldVid.exists()) oldVid.delete()

            FileOutputStream(imageFile(appCtx)).use { fos ->
                oriented.compress(Bitmap.CompressFormat.JPEG, 90, fos)
            }
            cachedBitmap = oriented

            appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_IS_VIDEO, false)
                .apply()

            _state.update {
                it.copy(
                    hasCustom = true,
                    isVideo = false,
                    version = System.currentTimeMillis()
                )
            }
            true
        }.getOrDefault(false)
    }

    private fun trimVideoMuted(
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
            if (videoFormat.containsKey(MediaFormat.KEY_ROTATION)) {
                runCatching { muxer.setOrientationHint(videoFormat.getInteger(MediaFormat.KEY_ROTATION)) }
            }
            val dstTrack = muxer.addTrack(videoFormat)
            muxer.start()

            val maxUs = maxDurationMs * 1000L
            val maxInput = if (videoFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                videoFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceIn(256 * 1024, 4 * 1024 * 1024)
            } else 1024 * 1024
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
                } else 0
                muxer.writeSampleData(dstTrack, buffer, info)
                if (!extractor.advance()) break
            }
            true
        } catch (t: Throwable) {
            Log.w(TAG, "trimVideoMuted failed", t)
            false
        } finally {
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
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
            else -> return src
        }
        return runCatching {
            Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true).also {
                if (it !== src) src.recycle()
            }
        }.getOrDefault(src)
    }

    fun getVideoFile(context: Context): File? {
        val f = videoFile(context.applicationContext)
        return if (f.exists() && f.length() > 1024L) f else null
    }

    fun loadBitmap(context: Context): Bitmap? {
        val existing = cachedBitmap
        if (existing != null && !existing.isRecycled) return existing
        val f = imageFile(context.applicationContext)
        if (!f.exists() || f.length() <= 0L) return null
        val bmp = runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
        cachedBitmap = bmp
        return bmp
    }

    fun clear(context: Context) {
        val appCtx = context.applicationContext
        runCatching { videoFile(appCtx).delete() }
        runCatching { imageFile(appCtx).delete() }
        cachedBitmap = null
        appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_IS_VIDEO, false)
            .apply()
        _state.value = DeviceOrbCustomMediaState(hasCustom = false, isVideo = false, version = System.currentTimeMillis())
    }

    private fun videoFile(appCtx: Context): File = File(appCtx.filesDir, VIDEO_FILE_NAME)
    private fun imageFile(appCtx: Context): File = File(appCtx.filesDir, IMAGE_FILE_NAME)
}
