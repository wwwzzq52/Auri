package com.example.calmbuds.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.roundToInt

enum class WeatherIconKind {
    SUNNY,
    PARTLY_CLOUDY,
    CLOUDY,
    FOG,
    RAIN,
    STORM,
    SNOW
}

data class WeatherUiState(
    val isLoading: Boolean = false,
    val hasData: Boolean = false,
    val city: String = "",
    val temperatureC: Int = 0,
    val minTempC: Int = 0,
    val maxTempC: Int = 0,
    val conditionText: String = "获取天气中",
    val iconKind: WeatherIconKind = WeatherIconKind.PARTLY_CLOUDY,
    val lastUpdatedMs: Long = 0L,
    val errorNote: String? = null
)

/**
 * Lightweight, zero-API-key live weather repository powered by Open-Meteo.
 * Uses GPS/Network location when permitted, and falls back gracefully to IP geolocation so
 * today's weather renders automatically on first launch. Caches results for instant cold starts.
 */
class WeatherRepository private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(loadCached())
    val state: StateFlow<WeatherUiState> = _state.asStateFlow()

    @Volatile
    private var fetchInFlight = false

    fun refreshIfStale(force: Boolean = false) {
        val cur = _state.value
        val ageMs = System.currentTimeMillis() - cur.lastUpdatedMs
        if (!force && cur.hasData && ageMs < CACHE_TTL_MS) return
        if (fetchInFlight) return
        fetchInFlight = true
        _state.update { it.copy(isLoading = true, errorNote = null) }

        scope.launch {
            try {
                val locInfo = resolveCoordinates()
                if (locInfo == null) {
                    _state.update {
                        it.copy(
                            isLoading = false,
                            conditionText = if (it.hasData) it.conditionText else "点击刷新天气",
                            errorNote = "定位或网络不可用"
                        )
                    }
                    return@launch
                }

                val (lat, lng, cityName) = locInfo
                val urlStr =
                    "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lng" +
                        "&current=temperature_2m,weather_code" +
                        "&daily=temperature_2m_max,temperature_2m_min" +
                        "&timezone=auto&forecast_days=1"
                val body = httpGetString(urlStr)
                if (body == null) {
                    _state.update {
                        it.copy(
                            isLoading = false,
                            conditionText = if (it.hasData) it.conditionText else "天气暂不可用",
                            errorNote = "网络请求失败"
                        )
                    }
                    return@launch
                }

                val root = JSONObject(body)
                val current = root.optJSONObject("current")
                val daily = root.optJSONObject("daily")
                val temp = current?.optDouble("temperature_2m", Double.NaN)
                val wmoCode = current?.optInt("weather_code", 0) ?: 0
                val maxArr = daily?.optJSONArray("temperature_2m_max")
                val minArr = daily?.optJSONArray("temperature_2m_min")
                val maxT = if (maxArr != null && maxArr.length() > 0) maxArr.optDouble(0, temp ?: 20.0) else (temp ?: 20.0)
                val minT = if (minArr != null && minArr.length() > 0) minArr.optDouble(0, temp ?: 15.0) else (temp ?: 15.0)

                if (temp == null || temp.isNaN()) {
                    _state.update { it.copy(isLoading = false, errorNote = "解析天气失败") }
                    return@launch
                }

                val (desc, kind) = mapWmoCode(wmoCode)
                val now = System.currentTimeMillis()
                val next = WeatherUiState(
                    isLoading = false,
                    hasData = true,
                    city = cityName,
                    temperatureC = temp.roundToInt(),
                    minTempC = minT.roundToInt(),
                    maxTempC = maxT.roundToInt(),
                    conditionText = desc,
                    iconKind = kind,
                    lastUpdatedMs = now,
                    errorNote = null
                )
                saveCache(next)
                _state.value = next
            } catch (_: Throwable) {
                _state.update {
                    it.copy(
                        isLoading = false,
                        conditionText = if (it.hasData) it.conditionText else "轻点刷新天气",
                        errorNote = "获取失败"
                    )
                }
            } finally {
                fetchInFlight = false
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun resolveCoordinates(): Triple<Double, Double, String>? {
        val hasPerm = ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (hasPerm) {
            val lm = appContext.getSystemService(LocationManager::class.java)
            if (lm != null) {
                val providers = buildList {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && lm.allProviders.contains(LocationManager.FUSED_PROVIDER)) {
                        add(LocationManager.FUSED_PROVIDER)
                    }
                    if (lm.allProviders.contains(LocationManager.GPS_PROVIDER)) add(LocationManager.GPS_PROVIDER)
                    if (lm.allProviders.contains(LocationManager.NETWORK_PROVIDER)) add(LocationManager.NETWORK_PROVIDER)
                }
                val best: Location? = providers.mapNotNull { p ->
                    runCatching { lm.getLastKnownLocation(p) }.getOrNull()
                }.maxByOrNull { it.time }

                if (best != null) {
                    val city = resolveCityName(best.latitude, best.longitude) ?: "本地"
                    return Triple(best.latitude, best.longitude, city)
                }
            }
        }

        // Seamless IP-based fallback when location permission isn't granted yet
        val geoJs = httpGetString("https://get.geojs.io/v1/ip/geo.json")
        if (geoJs != null) {
            runCatching {
                val j = JSONObject(geoJs)
                val lat = j.optString("latitude").toDoubleOrNull()
                val lng = j.optString("longitude").toDoubleOrNull()
                val city = j.optString("city").ifBlank { j.optString("region") }.ifBlank { "当地" }
                if (lat != null && lng != null) {
                    val localizedCity = resolveCityName(lat, lng) ?: city
                    return Triple(lat, lng, localizedCity)
                }
            }
        }

        val ipWho = httpGetString("https://ipwho.is/")
        if (ipWho != null) {
            runCatching {
                val j = JSONObject(ipWho)
                if (j.optBoolean("success", false)) {
                    val lat = j.optDouble("latitude", Double.NaN)
                    val lng = j.optDouble("longitude", Double.NaN)
                    val city = j.optString("city").ifBlank { "当地" }
                    if (!lat.isNaN() && !lng.isNaN()) {
                        val localizedCity = resolveCityName(lat, lng) ?: city
                        return Triple(lat, lng, localizedCity)
                    }
                }
            }
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun resolveCityName(lat: Double, lng: Double): String? {
        return runCatching {
            val geocoder = Geocoder(appContext, Locale.CHINA)
            val addr = geocoder.getFromLocation(lat, lng, 1)?.firstOrNull() ?: return@runCatching null
            (addr.subLocality ?: addr.locality ?: addr.adminArea)
                ?.removeSuffix("市")
                ?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun httpGetString(urlStr: String): String? {
        return runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 6000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "CalmBuds/1.2")
            }
            try {
                if (conn.responseCode in 200..299) {
                    conn.inputStream.bufferedReader().use { it.readText() }
                } else {
                    null
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    private fun mapWmoCode(code: Int): Pair<String, WeatherIconKind> = when (code) {
        0 -> "晴" to WeatherIconKind.SUNNY
        1 -> "大部晴朗" to WeatherIconKind.SUNNY
        2 -> "多云" to WeatherIconKind.PARTLY_CLOUDY
        3 -> "阴" to WeatherIconKind.CLOUDY
        45, 48 -> "雾" to WeatherIconKind.FOG
        51, 53, 55, 56, 57 -> "毛毛雨" to WeatherIconKind.RAIN
        61, 63, 65, 66, 67 -> "雨" to WeatherIconKind.RAIN
        71, 73, 75, 77, 85, 86 -> "雪" to WeatherIconKind.SNOW
        80, 81, 82 -> "阵雨" to WeatherIconKind.RAIN
        95, 96, 99 -> "雷阵雨" to WeatherIconKind.STORM
        else -> "多云" to WeatherIconKind.PARTLY_CLOUDY
    }

    private fun loadCached(): WeatherUiState {
        val has = prefs.getBoolean("has_data", false)
        if (!has) return WeatherUiState(isLoading = true)
        val kindName = prefs.getString("icon_kind", WeatherIconKind.PARTLY_CLOUDY.name)
        val kind = runCatching { WeatherIconKind.valueOf(kindName ?: "") }.getOrDefault(WeatherIconKind.PARTLY_CLOUDY)
        return WeatherUiState(
            isLoading = false,
            hasData = true,
            city = prefs.getString("city", "").orEmpty(),
            temperatureC = prefs.getInt("temp", 22),
            minTempC = prefs.getInt("min_t", 18),
            maxTempC = prefs.getInt("max_t", 26),
            conditionText = prefs.getString("cond", "晴").orEmpty(),
            iconKind = kind,
            lastUpdatedMs = prefs.getLong("ts", 0L)
        )
    }

    private fun saveCache(s: WeatherUiState) {
        prefs.edit()
            .putBoolean("has_data", s.hasData)
            .putString("city", s.city)
            .putInt("temp", s.temperatureC)
            .putInt("min_t", s.minTempC)
            .putInt("max_t", s.maxTempC)
            .putString("cond", s.conditionText)
            .putString("icon_kind", s.iconKind.name)
            .putLong("ts", s.lastUpdatedMs)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "calmbuds_weather_cache"
        private const val CACHE_TTL_MS = 20L * 60L * 1000L

        @Volatile
        private var instance: WeatherRepository? = null

        fun getInstance(context: Context): WeatherRepository {
            return instance ?: synchronized(this) {
                instance ?: WeatherRepository(context.applicationContext).also { instance = it }
            }
        }
    }
}
