package com.example.calmbuds.model

import android.bluetooth.BluetoothClass

enum class MainTab(val label: String) {
    DEVICES("设备"),
    TODAY("今天"),
    STATS("统计")
}

enum class StatsPeriod(val label: String) {
    WEEK("周"),
    MONTH("月"),
    YEAR("年"),
    ALL("总共")
}

enum class DeviceIconType(val label: String) {
    TWS_CASE("盒装无线"),
    OVER_EAR("头戴式"),
    EARBUDS("双耳塞"),
    GENERIC("通用耳机"),
    SPEAKER("音响")
}

enum class DeviceSortMode(val label: String) {
    BY_DURATION("按时长"),
    BY_RECENT("按最近使用"),
    BY_NAME("按名称"),
    CUSTOM("自定义排序")
}

data class TrackedDevice(
    val id: String,
    val bluetoothName: String,
    val customName: String?,
    val iconType: DeviceIconType,
    val mergedIntoId: String?,
    val sortOrder: Int,
    val lastSeenMs: Long,
    val isDemo: Boolean = false
) {
    val displayName: String
        get() = customName?.takeIf { it.isNotBlank() } ?: bluetoothName
}

data class ListeningSession(
    val id: Long,
    val deviceId: String,
    val startMs: Long,
    val endMs: Long,
    val durationSec: Long,
    val avgVolumeDb: Float,
    val sampleCount: Int,
    val isActive: Boolean,
    val isDemo: Boolean = false
)

data class DeviceUsageStat(
    val device: TrackedDevice,
    val totalSec: Long,
    val sharePercent: Float,
    val avgVolumeDb: Float,
    val sessionCount: Int,
    val mergedChildren: List<TrackedDevice> = emptyList()
)

data class PersonalRecords(
    val longestDaySec: Long = 0L,
    val longestDayLabel: String = "--",
    val longestSessionSec: Long = 0L,
    val longestSessionRange: String = "--",
    val longestStreakDays: Int = 0,
    val longestStreakRange: String = "--",
    val longestMonthSec: Long = 0L,
    val longestMonthLabel: String = "--",
    val mostUsedDevice: DeviceUsageStat? = null
)

data class DailyVolumePoint(
    val dateKey: String,
    val label: String,
    val avgDb: Float,
    val durationSec: Long
)

data class StatsSnapshot(
    val period: StatsPeriod = StatsPeriod.ALL,
    val dateRangeLabel: String = "--",
    val personalRecords: PersonalRecords = PersonalRecords(),
    val periodTotalSec: Long = 0L,
    val allTimeTotalSec: Long = 0L,
    val dailyAvgSec: Long = 0L,
    val recordedDaysCount: Int = 0,
    val spanDaysCount: Int = 0,
    val dailySparkline: List<Long> = emptyList(),
    val activeDayTicks: List<Boolean> = emptyList(),
    val deviceRanking: List<DeviceUsageStat> = emptyList(),
    val devicesSorted: List<DeviceUsageStat> = emptyList(),
    val volumeTrend: List<DailyVolumePoint> = emptyList(),
    val avgVolumeDb: Float = 0f,
    val todayTotalSec: Long = 0L,
    val todayAvgVolumeDb: Float = 0f,
    val todayHourlyMinutes: List<Int> = List(24) { 0 },
    val weeklyDailySeconds: List<Long> = List(7) { 0L },
    val todayDayOfWeekIndex: Int = 0,
    val activeSessionStartMs: Long? = null,
    val allDevices: List<TrackedDevice> = emptyList(),
    val mergedDevices: List<TrackedDevice> = emptyList(),
    val sortMode: DeviceSortMode = DeviceSortMode.BY_DURATION,
    val demoDataEnabled: Boolean = false,
    val countOnlyWhenPlaying: Boolean = false,
    val safeDbThreshold: Int = 80,
    val connectSafeGuardEnabled: Boolean = true,
    val connectSafeVolumePercent: Int = 40,
    val connectPopupEnabled: Boolean = true
)

fun guessDeviceIconType(name: String, deviceClass: Int? = null): DeviceIconType {
    if (deviceClass != null) {
        when (deviceClass) {
            BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER,
            BluetoothClass.Device.AUDIO_VIDEO_PORTABLE_AUDIO,
            BluetoothClass.Device.AUDIO_VIDEO_HIFI_AUDIO -> return DeviceIconType.SPEAKER
            BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES -> return DeviceIconType.OVER_EAR
        }
    }
    val n = name.lowercase()
    return when {
        "speaker" in n || "soundbar" in n || "homepod" in n || "soundlink" in n ||
            "revolve" in n || "marshall" in n || "sonos" in n || "beosound" in n ||
            "harman" in n || "srs-" in n || "flip" in n || "charge" in n ||
            "pulse" in n || "clip" in n || "xtreme" in n || "motion" in n ||
            "boom" in n || "小爱" in n || "天猫精灵" in n || "小度" in n ||
            "音响" in n || "音箱" in n || "低音炮" in n -> DeviceIconType.SPEAKER
        "max" in n || "wh-" in n || "qc" in n || "studio" in n || "major" in n || "头戴" in n -> DeviceIconType.OVER_EAR
        "pro" in n || "buds" in n || "freebuds" in n || "wf-" in n || "fanbiya" in n || "tws" in n -> DeviceIconType.TWS_CASE
        "airpods" in n || "earpods" in n || "ear" in n -> DeviceIconType.EARBUDS
        "neckband" in n || "bullets" in n || "wi-" in n || "颈挂" in n || "挂脖" in n -> DeviceIconType.GENERIC
        else -> DeviceIconType.GENERIC
    }
}

fun formatDurationParts(seconds: Long): Triple<String, String, String> {
    val clamped = seconds.coerceAtLeast(0L)
    if (clamped in 1L..59L) {
        return Triple("0", "h", "<1")
    }
    val hours = clamped / 3600L
    val minutes = (clamped % 3600L) / 60L
    return Triple(hours.toString(), "h", minutes.toString())
}

fun formatDurationCompact(seconds: Long): String {
    val (h, _, m) = formatDurationParts(seconds)
    return "${h}h ${m}min"
}

fun formatSharePercent(percent: Float): String {
    return when {
        percent <= 0f -> "0%"
        percent >= 99.95f -> "100%"
        else -> "${"%.1f".format(percent)}%"
    }
}
