package com.example.calmbuds.ui.components

import android.graphics.BitmapFactory
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.calmbuds.ui.theme.CalmColors
import com.example.calmbuds.util.CoordTransform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.tan

private object MapTileMemoryCache {
    private val cache = object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean {
            return size > 64
        }
    }

    @Synchronized
    fun get(key: String): ImageBitmap? = cache[key]

    @Synchronized
    fun put(key: String, bmp: ImageBitmap) {
        cache[key] = bmp
    }
}

/**
 * Embedded street map showing the headset's real GPS pin:
 * - Converts WGS-84 GPS coordinates to GCJ-02 for Amap (高德) tiles so China pins align accurately.
 * - Downloads the 3×3 tile viewport concurrently for fast startup.
 * - Falls back cleanly to OpenStreetMap (with matched WGS-84 projection) if Amap tiles are unreachable.
 */
@Composable
fun EarbudsMapCard(
    latitude: Double?,
    longitude: Double?,
    deviceName: String,
    isRinging: Boolean,
    modifier: Modifier = Modifier
) {
    var zoom by remember { mutableIntStateOf(16) }
    val loadedTiles = remember { mutableStateMapOf<String, ImageBitmap>() }
    var useGcj02Projection by remember { mutableStateOf(true) }

    val darkMapFilter = remember {
        ColorFilter.colorMatrix(
            ColorMatrix(
                floatArrayOf(
                    -0.78f, 0f, 0f, 0f, 220f,
                    0f, -0.74f, 0f, 0f, 224f,
                    0f, 0f, -0.64f, 0f, 232f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
    }

    val displayCoords = remember(latitude, longitude, useGcj02Projection) {
        if (latitude == null || longitude == null) {
            null
        } else if (useGcj02Projection) {
            CoordTransform.wgs84ToGcj02(latitude, longitude)
        } else {
            latitude to longitude
        }
    }

    LaunchedEffect(latitude, longitude, zoom) {
        val lat = latitude ?: return@LaunchedEffect
        val lng = longitude ?: return@LaunchedEffect
        val inChina = CoordTransform.isInChina(lat, lng)
        val (gcjLat, gcjLng) = CoordTransform.wgs84ToGcj02(lat, lng)

        // Primary: Amap (GCJ-02) inside China, OSM (WGS-84) outside China
        val preferAmap = inChina
        val (primaryLat, primaryLng) = if (preferAmap) gcjLat to gcjLng else lat to lng
        val primaryPrefix = if (preferAmap) "amap" else "osm"

        val primaryLoaded = loadViewportTiles(
            prefix = primaryPrefix,
            lat = primaryLat,
            lng = primaryLng,
            zoom = zoom,
            isAmap = preferAmap
        )

        if (primaryLoaded.isNotEmpty()) {
            useGcj02Projection = preferAmap
            primaryLoaded.forEach { (k, bmp) -> loadedTiles[k] = bmp }
        } else if (preferAmap) {
            // Secondary fallback: OpenStreetMap using native WGS-84 projection
            val osmLoaded = loadViewportTiles(
                prefix = "osm",
                lat = lat,
                lng = lng,
                zoom = zoom,
                isAmap = false
            )
            if (osmLoaded.isNotEmpty()) {
                useGcj02Projection = false
                osmLoaded.forEach { (k, bmp) -> loadedTiles[k] = bmp }
            }
        }
    }

    val transition = rememberInfiniteTransition(label = "map_pin_pulse")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pin_pulse"
    )

    val palette = CalmColors.palette
    val isDark = palette.isDark
    val pinAccent = if (isRinging) palette.safeGreen else palette.accentBlue
    val activePrefix = if (useGcj02Projection && latitude != null && longitude != null && CoordTransform.isInChina(latitude, longitude)) {
        "amap"
    } else {
        "osm"
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(210.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(if (isDark) Color(0xFF1C1B18) else Color(0xFFECE6DA))
            .border(1.dp, palette.cardBorderTop, RoundedCornerShape(22.dp))
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val tileSizePx = (256.dp.toPx() * 0.72f).roundToInt().coerceAtLeast(128)

            val step = 28.dp.toPx()
            val gridCol = palette.gridLine.copy(alpha = 0.08f)
            var gx = 0f
            while (gx < w) {
                drawLine(gridCol, Offset(gx, 0f), Offset(gx, h), 1f)
                gx += step
            }
            var gy = 0f
            while (gy < h) {
                drawLine(gridCol, Offset(0f, gy), Offset(w, gy), 1f)
                gy += step
            }

            if (displayCoords != null) {
                val (dLat, dLng) = displayCoords
                val (txFloat, tyFloat) = latLngToTileFloat(dLat, dLng, zoom)
                val cx = floor(txFloat).toInt()
                val cy = floor(tyFloat).toInt()
                val fracX = (txFloat - cx).toFloat()
                val fracY = (tyFloat - cy).toFloat()
                val maxTile = (1 shl zoom) - 1

                for (dx in -1..1) {
                    for (dy in -1..1) {
                        val tx = (cx + dx).coerceIn(0, maxTile)
                        val ty = (cy + dy).coerceIn(0, maxTile)
                        val bmp = loadedTiles["$activePrefix/$zoom/$tx/$ty"] ?: continue
                        val left = (w / 2f + (dx - fracX) * tileSizePx).roundToInt()
                        val top = (h / 2f + (dy - fracY) * tileSizePx).roundToInt()
                        drawImage(
                            image = bmp,
                            dstOffset = IntOffset(left, top),
                            dstSize = IntSize(tileSizePx, tileSizePx),
                            colorFilter = if (isDark) darkMapFilter else null
                        )
                    }
                }
            }

            val center = Offset(w / 2f, h / 2f)

            drawCircle(
                color = pinAccent.copy(alpha = (1f - pulse) * 0.45f),
                radius = 18.dp.toPx() + pulse * 48.dp.toPx(),
                center = center,
                style = Stroke(width = 2.dp.toPx())
            )
            drawCircle(
                color = pinAccent.copy(alpha = 0.18f),
                radius = 30.dp.toPx(),
                center = center
            )
            drawCircle(color = Color.White, radius = 11.dp.toPx(), center = center)
            drawCircle(color = pinAccent, radius = 8.dp.toPx(), center = center)
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(10.dp)
                .clip(RoundedCornerShape(50))
                .background(palette.cardSurface.copy(alpha = 0.90f))
                .border(0.8.dp, palette.cardBorderTop, RoundedCornerShape(50))
                .padding(horizontal = 10.dp, vertical = 4.dp)
        ) {
            Text(
                text = if (latitude != null && longitude != null) "📍 $deviceName" else "📍 等待定位",
                color = palette.textPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
        }

        if (latitude != null && longitude != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MapZoomButton("+") { zoom = (zoom + 1).coerceAtMost(18) }
                MapZoomButton("−") { zoom = (zoom - 1).coerceAtLeast(13) }
            }
        }
    }
}

private suspend fun loadViewportTiles(
    prefix: String,
    lat: Double,
    lng: Double,
    zoom: Int,
    isAmap: Boolean
): List<Pair<String, ImageBitmap>> = withContext(Dispatchers.IO) {
    val (centerTx, centerTy) = latLngToTileFloat(lat, lng, zoom)
    val cx = floor(centerTx).toInt()
    val cy = floor(centerTy).toInt()
    val maxTile = (1 shl zoom) - 1

    val coords = buildList {
        for (dx in -1..1) {
            for (dy in -1..1) {
                add((cx + dx).coerceIn(0, maxTile) to (cy + dy).coerceIn(0, maxTile))
            }
        }
    }.distinct()

    coroutineScope {
        coords.map { (tx, ty) ->
            async(Dispatchers.IO) {
                val key = "$prefix/$zoom/$tx/$ty"
                val cached = MapTileMemoryCache.get(key)
                if (cached != null) return@async key to cached
                val url = if (isAmap) {
                    val server = 1 + ((tx + ty) and 3)
                    "https://webrd0$server.is.autonavi.com/appmaptile?lang=zh_cn&size=1&scale=1&style=8&x=$tx&y=$ty&z=$zoom"
                } else {
                    "https://tile.openstreetmap.org/$zoom/$tx/$ty.png"
                }
                val bmp = downloadMapTile(url) ?: return@async null
                MapTileMemoryCache.put(key, bmp)
                key to bmp
            }
        }.awaitAll().filterNotNull()
    }
}

@Composable
private fun MapZoomButton(label: String, onClick: () -> Unit) {
    val palette = CalmColors.palette
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(palette.cardSurface.copy(alpha = 0.92f))
            .border(0.8.dp, palette.cardBorderTop, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = palette.textPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

private fun latLngToTileFloat(lat: Double, lng: Double, zoom: Int): Pair<Double, Double> {
    val n = (1 shl zoom).toDouble()
    val x = (lng + 180.0) / 360.0 * n
    val latRad = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
    val y = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n
    return x to y
}

private fun downloadMapTile(url: String): ImageBitmap? {
    return runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 3500
            readTimeout = 3500
            setRequestProperty("User-Agent", "Auri/2.2 (Android Bluetooth Companion)")
        }
        try {
            if (conn.responseCode == 200) {
                conn.inputStream.use { stream ->
                    BitmapFactory.decodeStream(stream)?.asImageBitmap()
                }
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()
}
