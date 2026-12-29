package com.example.calmbuds.data

import android.content.ContentValues
import android.content.Context
import com.example.calmbuds.audio.SafeVolumeGuard
import com.example.calmbuds.data.HeadsetStatsDatabase.Companion.COL_DEV_CUSTOM_NAME
import com.example.calmbuds.data.HeadsetStatsDatabase.Companion.COL_DEV_ICON
import com.example.calmbuds.data.HeadsetStatsDatabase.Companion.COL_DEV_ID
import com.example.calmbuds.data.HeadsetStatsDatabase.Companion.COL_DEV_IS_DEMO
import com.example.calmbuds.data.HeadsetStatsDatabase.Companion.COL_DEV_LAST_SEEN
import com.example.calmbuds.data.HeadsetStatsDatabase.Companion.COL_DEV_MERGED_INTO
import com.example.calmbuds.data.HeadsetStatsDatabase.Companion.COL_DEV_NAME
import com.example.calmbuds.data.HeadsetStatsDatabase.Companion.COL_DEV_SORT_ORDER
import com.example.calmbuds.data.HeadsetStatsDatabase.Companion.COL_SES_ACTIVE
import com.example.calmbuds.data.HeadsetStatsDatabase.Companion.COL_SES_AVG_DB
import com.example.calmbuds.data.HeadsetStatsDatabase.Companion.COL_SES_DEVICE_ID
import com.example.calmbuds.data.HeadsetStatsDatabase.Companion.COL_SES_DURATION
import com.example.calmbuds.data.HeadsetStatsDatabase.Companion.COL_SES_END
import com.example.calmbuds.data.HeadsetStatsDatabase.Companion.COL_SES_ID
import com.example.calmbuds.data.HeadsetStatsDatabase.Companion.COL_SES_IS_DEMO
import com.example.calmbuds.data.HeadsetStatsDatabase.Companion.COL_SES_SAMPLES
import com.example.calmbuds.data.HeadsetStatsDatabase.Companion.COL_SES_START
import com.example.calmbuds.data.HeadsetStatsDatabase.Companion.TABLE_DEVICES
import com.example.calmbuds.data.HeadsetStatsDatabase.Companion.TABLE_SESSIONS
import com.example.calmbuds.model.DailyVolumePoint
import com.example.calmbuds.model.DeviceIconType
import com.example.calmbuds.model.DeviceSortMode
import com.example.calmbuds.model.DeviceUsageStat
import com.example.calmbuds.model.DiscoveredHeadset
import com.example.calmbuds.model.ListeningSession
import com.example.calmbuds.model.PersonalRecords
import com.example.calmbuds.model.StatsPeriod
import com.example.calmbuds.model.StatsSnapshot
import com.example.calmbuds.model.TrackedDevice
import com.example.calmbuds.model.guessDeviceIconType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.random.Random

class HeadsetStatsRepository private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val dbHelper = HeadsetStatsDatabase(appContext)
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dbLock = Any()

    @Volatile
    private var isUiForeground: Boolean = true
    @Volatile
    private var lastFullRecomputeMs: Long = 0L

    private val _statsPeriod = MutableStateFlow(StatsPeriod.ALL)
    val statsPeriod: StateFlow<StatsPeriod> = _statsPeriod.asStateFlow()

    private val _devicesPeriod = MutableStateFlow(StatsPeriod.ALL)
    val devicesPeriod: StateFlow<StatsPeriod> = _devicesPeriod.asStateFlow()

    private val _statsSnapshot = MutableStateFlow(StatsSnapshot())
    val statsSnapshot: StateFlow<StatsSnapshot> = _statsSnapshot.asStateFlow()

    private val _devicesSnapshot = MutableStateFlow(StatsSnapshot())
    val devicesSnapshot: StateFlow<StatsSnapshot> = _devicesSnapshot.asStateFlow()

    private val dayFormatter = DateTimeFormatter.ofPattern("yyyy/M/d")
    private val shortDayFormatter = DateTimeFormatter.ofPattern("M/d")
    private val dateTimeFormatter = DateTimeFormatter.ofPattern("yyyy/M/d HH:mm")
    private val monthFormatter = DateTimeFormatter.ofPattern("yyyy年M月")

    init {
        scope.launch {
            synchronized(dbLock) {
                // Ensure release UI only displays genuine user records
                if (prefs.getBoolean(KEY_DEMO_ENABLED, false)) {
                    prefs.edit().putBoolean(KEY_DEMO_ENABLED, false).apply()
                    clearDemoDataLocked()
                }
                recomputeLocked()
            }
        }
    }

    fun setStatsPeriod(period: StatsPeriod) {
        if (_statsPeriod.value == period) return
        _statsPeriod.value = period
        refreshAsync()
    }

    fun setDevicesPeriod(period: StatsPeriod) {
        if (_devicesPeriod.value == period) return
        _devicesPeriod.value = period
        refreshAsync()
    }

    fun setUiForeground(foreground: Boolean) {
        val wasBg = !isUiForeground
        isUiForeground = foreground
        if (foreground && wasBg) {
            refreshAsync()
        }
    }

    fun refreshAsync() {
        scope.launch {
            synchronized(dbLock) {
                recomputeLocked()
            }
        }
    }

    fun ensureDevice(id: String, name: String, isDemo: Boolean = false) {
        scope.launch {
            synchronized(dbLock) {
                ensureDeviceLocked(id, name, System.currentTimeMillis(), isDemo)
                recomputeLocked()
            }
        }
    }

    fun syncBondedDevices(bonded: List<DiscoveredHeadset>) {
        if (bonded.isEmpty()) return
        scope.launch {
            synchronized(dbLock) {
                val now = System.currentTimeMillis()
                bonded.forEach { d ->
                    ensureDeviceLocked(
                        id = d.address,
                        name = d.name?.takeIf { it.isNotBlank() } ?: d.address,
                        nowMs = 0L,
                        isDemo = false,
                        defaultLastSeen = now,
                        deviceClass = d.deviceClass
                    )
                }
                recomputeLocked()
            }
        }
    }

    fun tickConnectedDevice(
        deviceId: String,
        deviceName: String,
        nowMs: Long,
        estimatedDb: Float,
        isAudioPlaying: Boolean,
        stepSeconds: Long,
        deviceClass: Int? = null
    ) {
        scope.launch {
            synchronized(dbLock) {
                ensureDeviceLocked(deviceId, deviceName, nowMs, isDemo = false, deviceClass = deviceClass)
                val onlyPlaying = prefs.getBoolean(KEY_ONLY_PLAYING, false)
                if (onlyPlaying && !isAudioPlaying) {
                    finalizeActiveSessionsLocked(nowMs)
                    recomputeLocked()
                    return@synchronized
                }

                val db = dbHelper.writableDatabase
                val zone = ZoneId.systemDefault()
                val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()

                // Close active sessions belonging to other devices.
                db.execSQL(
                    "UPDATE $TABLE_SESSIONS SET $COL_SES_ACTIVE = 0 WHERE $COL_SES_ACTIVE = 1 AND $COL_SES_DEVICE_ID != ?",
                    arrayOf(deviceId)
                )

                val active = queryActiveSessionLocked(deviceId)
                val shouldSplit = active == null ||
                    (nowMs - active.endMs) > SESSION_GAP_SPLIT_MS ||
                    Instant.ofEpochMilli(active.startMs).atZone(zone).toLocalDate() != today

                if (shouldSplit) {
                    if (active != null) {
                        val cvClose = ContentValues().apply { put(COL_SES_ACTIVE, 0) }
                        db.update(TABLE_SESSIONS, cvClose, "$COL_SES_ID = ?", arrayOf(active.id.toString()))
                    }
                    val startMs = (nowMs - stepSeconds * 1000L).coerceAtMost(nowMs)
                    val cv = ContentValues().apply {
                        put(COL_SES_DEVICE_ID, deviceId)
                        put(COL_SES_START, startMs)
                        put(COL_SES_END, nowMs)
                        put(COL_SES_DURATION, stepSeconds.coerceAtLeast(1L))
                        put(COL_SES_AVG_DB, estimatedDb)
                        put(COL_SES_SAMPLES, 1)
                        put(COL_SES_ACTIVE, 1)
                        put(COL_SES_IS_DEMO, 0)
                    }
                    db.insert(TABLE_SESSIONS, null, cv)
                } else {
                    val deltaSec = ((nowMs - active.endMs) / 1000L).coerceIn(1L, 60L)
                    val newDuration = active.durationSec + deltaSec
                    val newSamples = active.sampleCount + 1
                    val newAvgDb = ((active.avgVolumeDb * active.sampleCount) + estimatedDb) / newSamples
                    val cv = ContentValues().apply {
                        put(COL_SES_END, nowMs)
                        put(COL_SES_DURATION, newDuration)
                        put(COL_SES_AVG_DB, newAvgDb)
                        put(COL_SES_SAMPLES, newSamples)
                        put(COL_SES_ACTIVE, 1)
                    }
                    db.update(TABLE_SESSIONS, cv, "$COL_SES_ID = ?", arrayOf(active.id.toString()))
                }

                if (isUiForeground || (nowMs - lastFullRecomputeMs) >= BACKGROUND_RECOMPUTE_INTERVAL_MS) {
                    recomputeLocked()
                }
            }
        }
    }

    fun finalizeActiveSessions(nowMs: Long = System.currentTimeMillis()) {
        scope.launch {
            synchronized(dbLock) {
                finalizeActiveSessionsLocked(nowMs)
                recomputeLocked()
            }
        }
    }

    fun renameDevice(deviceId: String, newName: String) {
        scope.launch {
            synchronized(dbLock) {
                val cv = ContentValues().apply {
                    val trimmed = newName.trim()
                    if (trimmed.isEmpty()) putNull(COL_DEV_CUSTOM_NAME) else put(COL_DEV_CUSTOM_NAME, trimmed)
                }
                dbHelper.writableDatabase.update(TABLE_DEVICES, cv, "$COL_DEV_ID = ?", arrayOf(deviceId))
                recomputeLocked()
            }
        }
    }

    fun setDeviceIcon(deviceId: String, iconType: DeviceIconType) {
        scope.launch {
            synchronized(dbLock) {
                val cv = ContentValues().apply { put(COL_DEV_ICON, iconType.name) }
                dbHelper.writableDatabase.update(TABLE_DEVICES, cv, "$COL_DEV_ID = ?", arrayOf(deviceId))
                recomputeLocked()
            }
        }
    }

    fun mergeDevice(sourceId: String, targetId: String) {
        if (sourceId == targetId) return
        scope.launch {
            synchronized(dbLock) {
                val devices = readAllDevicesLocked().associateBy { it.id }
                val finalTarget = resolveRootId(targetId, devices)
                if (finalTarget == sourceId) return@synchronized

                val db = dbHelper.writableDatabase
                // Flatten any device previously merged into sourceId so chains never form
                val cvChain = ContentValues().apply { put(COL_DEV_MERGED_INTO, finalTarget) }
                db.update(TABLE_DEVICES, cvChain, "$COL_DEV_MERGED_INTO = ?", arrayOf(sourceId))
                db.update(TABLE_DEVICES, cvChain, "$COL_DEV_ID = ?", arrayOf(sourceId))
                recomputeLocked()
            }
        }
    }

    fun unmergeDevice(sourceId: String) {
        scope.launch {
            synchronized(dbLock) {
                val cv = ContentValues().apply { putNull(COL_DEV_MERGED_INTO) }
                dbHelper.writableDatabase.update(TABLE_DEVICES, cv, "$COL_DEV_ID = ?", arrayOf(sourceId))
                recomputeLocked()
            }
        }
    }

    fun setSortMode(mode: DeviceSortMode) {
        prefs.edit().putString(KEY_SORT_MODE, mode.name).apply()
        refreshAsync()
    }

    fun moveDeviceOrder(deviceId: String, moveUp: Boolean) {
        scope.launch {
            synchronized(dbLock) {
                val currentList = _devicesSnapshot.value.devicesSorted.map { it.device }.toMutableList()
                val index = currentList.indexOfFirst { it.id == deviceId }
                if (index == -1) return@synchronized
                val targetIndex = if (moveUp) index - 1 else index + 1
                if (targetIndex !in currentList.indices) return@synchronized

                val item = currentList.removeAt(index)
                currentList.add(targetIndex, item)

                val db = dbHelper.writableDatabase
                db.beginTransaction()
                try {
                    currentList.forEachIndexed { idx, device ->
                        val cv = ContentValues().apply { put(COL_DEV_SORT_ORDER, idx) }
                        db.update(TABLE_DEVICES, cv, "$COL_DEV_ID = ?", arrayOf(device.id))
                    }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
                prefs.edit().putString(KEY_SORT_MODE, DeviceSortMode.CUSTOM.name).apply()
                recomputeLocked()
            }
        }
    }

    fun deleteDevice(deviceId: String) {
        deleteDevices(setOf(deviceId))
    }

    fun deleteDevices(deviceIds: Set<String>) {
        if (deviceIds.isEmpty()) return
        scope.launch {
            synchronized(dbLock) {
                val db = dbHelper.writableDatabase
                db.beginTransaction()
                try {
                    val cvClear = ContentValues().apply { putNull(COL_DEV_MERGED_INTO) }
                    deviceIds.forEach { deviceId ->
                        db.update(TABLE_DEVICES, cvClear, "$COL_DEV_MERGED_INTO = ?", arrayOf(deviceId))
                        db.delete(TABLE_SESSIONS, "$COL_SES_DEVICE_ID = ?", arrayOf(deviceId))
                        db.delete(TABLE_DEVICES, "$COL_DEV_ID = ?", arrayOf(deviceId))
                    }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
                recomputeLocked()
            }
        }
    }

    fun setCountOnlyWhenPlaying(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ONLY_PLAYING, enabled).apply()
        refreshAsync()
    }

    fun setSafeDbThreshold(db: Int) {
        prefs.edit().putInt(KEY_SAFE_DB, db.coerceIn(65, 90)).apply()
        refreshAsync()
    }

    fun isConnectSafeGuardEnabled(): Boolean = prefs.getBoolean(KEY_CONNECT_SAFE_ENABLED, true)

    fun getConnectSafeVolumePercent(): Int = prefs.getInt(KEY_CONNECT_SAFE_PERCENT, 60)
        .coerceIn(SafeVolumeGuard.MIN_CAP_PERCENT, SafeVolumeGuard.MAX_CAP_PERCENT)

    fun setConnectSafeGuardEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CONNECT_SAFE_ENABLED, enabled).apply()
        SafeVolumeGuard.getInstance(appContext).setEnabled(enabled)
        refreshAsync()
    }

    fun setConnectSafeVolumePercent(percent: Int) {
        val clamped = percent.coerceIn(SafeVolumeGuard.MIN_CAP_PERCENT, SafeVolumeGuard.MAX_CAP_PERCENT)
        val changed = getConnectSafeVolumePercent() != clamped
        prefs.edit().putInt(KEY_CONNECT_SAFE_PERCENT, clamped).apply()
        SafeVolumeGuard.getInstance(appContext).setCapPercent(clamped)
        if (changed) refreshAsync()
    }

    fun isConnectPopupEnabled(): Boolean = prefs.getBoolean(KEY_CONNECT_POPUP_ENABLED, true)

    fun setConnectPopupEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CONNECT_POPUP_ENABLED, enabled).apply()
        refreshAsync()
    }

    fun setDemoDataEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DEMO_ENABLED, enabled).apply()
        scope.launch {
            synchronized(dbLock) {
                clearDemoDataLocked()
                if (enabled) {
                    insertDemoDataLocked()
                }
                recomputeLocked()
            }
        }
    }

    fun clearRealRecords() {
        scope.launch {
            synchronized(dbLock) {
                dbHelper.writableDatabase.delete(TABLE_SESSIONS, "$COL_SES_IS_DEMO = 0", null)
                recomputeLocked()
            }
        }
    }

    fun hasTrackedDevice(deviceId: String?): Boolean {
        val id = deviceId?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        return runCatching {
            synchronized(dbLock) {
                dbHelper.readableDatabase.rawQuery(
                    "SELECT 1 FROM $TABLE_DEVICES WHERE UPPER($COL_DEV_ID) = UPPER(?) LIMIT 1",
                    arrayOf(id)
                ).use { it.moveToFirst() }
            }
        }.getOrDefault(false)
    }

    fun getDeviceIconType(
        deviceId: String?,
        fallbackName: String,
        deviceClass: Int? = null
    ): DeviceIconType {
        val id = deviceId?.trim()?.takeIf { it.isNotEmpty() }
        if (id != null) {
            val savedIcon = runCatching {
                synchronized(dbLock) {
                    dbHelper.readableDatabase.rawQuery(
                        "SELECT $COL_DEV_ICON FROM $TABLE_DEVICES WHERE UPPER($COL_DEV_ID) = UPPER(?) LIMIT 1",
                        arrayOf(id)
                    ).use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    }
                }
            }.getOrNull()
            if (savedIcon != null) {
                runCatching { DeviceIconType.valueOf(savedIcon) }.getOrNull()?.let { return it }
            }
        }
        return guessDeviceIconType(fallbackName, deviceClass)
    }

    fun getSessionsForDevice(deviceId: String, limit: Int = 50): List<ListeningSession> {
        synchronized(dbLock) {
            val devices = readAllDevicesLocked().associateBy { it.id }
            val matchingIds = devices.values
                .filter { resolveRootId(it.id, devices) == deviceId }
                .map { it.id }
            if (matchingIds.isEmpty()) return emptyList()

            val placeholders = matchingIds.joinToString(",") { "?" }
            val args = matchingIds.toTypedArray() + limit.toString()
            val result = mutableListOf<ListeningSession>()
            val cursor = dbHelper.readableDatabase.rawQuery(
                "SELECT * FROM $TABLE_SESSIONS WHERE $COL_SES_DEVICE_ID IN ($placeholders) ORDER BY $COL_SES_START DESC LIMIT ?",
                args
            )
            cursor.use { c ->
                while (c.moveToNext()) {
                    result.add(c.toSession())
                }
            }
            return result
        }
    }

    // -------------------------------------------------------------------------

    private fun ensureDeviceLocked(
        id: String,
        name: String,
        nowMs: Long,
        isDemo: Boolean,
        defaultLastSeen: Long = nowMs,
        deviceClass: Int? = null
    ) {
        val db = dbHelper.writableDatabase
        val exists = db.rawQuery(
            "SELECT $COL_DEV_ID, $COL_DEV_LAST_SEEN FROM $TABLE_DEVICES WHERE $COL_DEV_ID = ?",
            arrayOf(id)
        ).use { c ->
            if (c.moveToFirst()) c.getLong(1) else null
        }

        if (exists == null) {
            val maxOrder = db.rawQuery("SELECT COALESCE(MAX($COL_DEV_SORT_ORDER), -1) FROM $TABLE_DEVICES", null)
                .use { if (it.moveToFirst()) it.getInt(0) else -1 }
            val cv = ContentValues().apply {
                put(COL_DEV_ID, id)
                put(COL_DEV_NAME, name)
                put(COL_DEV_ICON, guessDeviceIconType(name, deviceClass).name)
                put(COL_DEV_SORT_ORDER, maxOrder + 1)
                put(COL_DEV_LAST_SEEN, defaultLastSeen)
                put(COL_DEV_IS_DEMO, if (isDemo) 1 else 0)
            }
            db.insert(TABLE_DEVICES, null, cv)
        } else if (nowMs > 0L) {
            val cv = ContentValues().apply {
                if (name.isNotBlank() && name != id) put(COL_DEV_NAME, name)
                put(COL_DEV_LAST_SEEN, nowMs)
            }
            db.update(TABLE_DEVICES, cv, "$COL_DEV_ID = ?", arrayOf(id))
        }
    }

    private fun finalizeActiveSessionsLocked(nowMs: Long) {
        val db = dbHelper.writableDatabase
        val cv = ContentValues().apply { put(COL_SES_ACTIVE, 0) }
        db.update(TABLE_SESSIONS, cv, "$COL_SES_ACTIVE = 1", null)
    }

    private fun queryActiveSessionLocked(deviceId: String): ListeningSession? {
        return dbHelper.readableDatabase.rawQuery(
            "SELECT * FROM $TABLE_SESSIONS WHERE $COL_SES_DEVICE_ID = ? AND $COL_SES_ACTIVE = 1 ORDER BY $COL_SES_START DESC LIMIT 1",
            arrayOf(deviceId)
        ).use { c ->
            if (c.moveToFirst()) c.toSession() else null
        }
    }

    private fun readAllDevicesLocked(): List<TrackedDevice> {
        val list = mutableListOf<TrackedDevice>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT * FROM $TABLE_DEVICES ORDER BY $COL_DEV_SORT_ORDER ASC, $COL_DEV_LAST_SEEN DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val iconName = c.getString(c.getColumnIndexOrThrow(COL_DEV_ICON))
                val icon = runCatching { DeviceIconType.valueOf(iconName) }.getOrDefault(DeviceIconType.GENERIC)
                list.add(
                    TrackedDevice(
                        id = c.getString(c.getColumnIndexOrThrow(COL_DEV_ID)),
                        bluetoothName = c.getString(c.getColumnIndexOrThrow(COL_DEV_NAME)),
                        customName = c.getString(c.getColumnIndexOrThrow(COL_DEV_CUSTOM_NAME)),
                        iconType = icon,
                        mergedIntoId = c.getString(c.getColumnIndexOrThrow(COL_DEV_MERGED_INTO)),
                        sortOrder = c.getInt(c.getColumnIndexOrThrow(COL_DEV_SORT_ORDER)),
                        lastSeenMs = c.getLong(c.getColumnIndexOrThrow(COL_DEV_LAST_SEEN)),
                        isDemo = c.getInt(c.getColumnIndexOrThrow(COL_DEV_IS_DEMO)) == 1
                    )
                )
            }
        }
        return list
    }

    private fun readAllSessionsLocked(): List<ListeningSession> {
        val list = mutableListOf<ListeningSession>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT * FROM $TABLE_SESSIONS ORDER BY $COL_SES_START ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                list.add(c.toSession())
            }
        }
        return list
    }

    private fun android.database.Cursor.toSession(): ListeningSession = ListeningSession(
        id = getLong(getColumnIndexOrThrow(COL_SES_ID)),
        deviceId = getString(getColumnIndexOrThrow(COL_SES_DEVICE_ID)),
        startMs = getLong(getColumnIndexOrThrow(COL_SES_START)),
        endMs = getLong(getColumnIndexOrThrow(COL_SES_END)),
        durationSec = getLong(getColumnIndexOrThrow(COL_SES_DURATION)),
        avgVolumeDb = getFloat(getColumnIndexOrThrow(COL_SES_AVG_DB)),
        sampleCount = getInt(getColumnIndexOrThrow(COL_SES_SAMPLES)),
        isActive = getInt(getColumnIndexOrThrow(COL_SES_ACTIVE)) == 1,
        isDemo = getInt(getColumnIndexOrThrow(COL_SES_IS_DEMO)) == 1
    )

    private fun recomputeLocked() {
        lastFullRecomputeMs = System.currentTimeMillis()
        val devices = readAllDevicesLocked()
        val sessions = readAllSessionsLocked()
        val sortModeName = prefs.getString(KEY_SORT_MODE, DeviceSortMode.BY_DURATION.name)
        val sortMode = runCatching { DeviceSortMode.valueOf(sortModeName ?: "") }
            .getOrDefault(DeviceSortMode.BY_DURATION)
        val demoEnabled = prefs.getBoolean(KEY_DEMO_ENABLED, false)
        val onlyPlaying = prefs.getBoolean(KEY_ONLY_PLAYING, false)
        val safeDb = prefs.getInt(KEY_SAFE_DB, 80)
        val connectSafeEnabled = prefs.getBoolean(KEY_CONNECT_SAFE_ENABLED, true)
        val connectSafePercent = prefs.getInt(KEY_CONNECT_SAFE_PERCENT, 60)
            .coerceIn(SafeVolumeGuard.MIN_CAP_PERCENT, SafeVolumeGuard.MAX_CAP_PERCENT)
        val connectPopupEnabled = prefs.getBoolean(KEY_CONNECT_POPUP_ENABLED, true)

        val statsPeriod = _statsPeriod.value
        val devicesPeriod = _devicesPeriod.value
        val statsSnap = buildSnapshot(
            period = statsPeriod,
            devices = devices,
            allSessions = sessions,
            sortMode = sortMode,
            demoEnabled = demoEnabled,
            onlyPlaying = onlyPlaying,
            safeDb = safeDb,
            connectSafeEnabled = connectSafeEnabled,
            connectSafePercent = connectSafePercent,
            connectPopupEnabled = connectPopupEnabled
        )
        _statsSnapshot.value = statsSnap
        _devicesSnapshot.value = if (devicesPeriod == statsPeriod) {
            statsSnap
        } else {
            buildSnapshot(
                period = devicesPeriod,
                devices = devices,
                allSessions = sessions,
                sortMode = sortMode,
                demoEnabled = demoEnabled,
                onlyPlaying = onlyPlaying,
                safeDb = safeDb,
                connectSafeEnabled = connectSafeEnabled,
                connectSafePercent = connectSafePercent,
                connectPopupEnabled = connectPopupEnabled
            )
        }
    }

    private fun buildSnapshot(
        period: StatsPeriod,
        devices: List<TrackedDevice>,
        allSessions: List<ListeningSession>,
        sortMode: DeviceSortMode,
        demoEnabled: Boolean,
        onlyPlaying: Boolean,
        safeDb: Int,
        connectSafeEnabled: Boolean,
        connectSafePercent: Int,
        connectPopupEnabled: Boolean
    ): StatsSnapshot {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val deviceMap = devices.associateBy { it.id }

        // Group children merged into each root device
        val childrenByRoot = mutableMapOf<String, MutableList<TrackedDevice>>()
        devices.forEach { d ->
            val root = resolveRootId(d.id, deviceMap)
            if (root != d.id) {
                childrenByRoot.getOrPut(root) { mutableListOf() }.add(d)
            }
        }
        val rootDevices = devices.filter { it.mergedIntoId == null || it.mergedIntoId !in deviceMap }
        val mergedDevices = devices.filter { it.mergedIntoId != null && it.mergedIntoId in deviceMap }

        // Personal records across ALL sessions
        val allTimeTotal = allSessions.sumOf { it.durationSec }
        val allByDay = mutableMapOf<LocalDate, Long>()
        val allByMonth = mutableMapOf<YearMonth, Long>()
        var longestSession: ListeningSession? = null
        val allDeviceTotals = mutableMapOf<String, Long>()
        val allDeviceDbWeight = mutableMapOf<String, Double>()
        val allDeviceCount = mutableMapOf<String, Int>()

        allSessions.forEach { s ->
            val date = Instant.ofEpochMilli(s.startMs).atZone(zone).toLocalDate()
            allByDay[date] = (allByDay[date] ?: 0L) + s.durationSec
            val ym = YearMonth.from(date)
            allByMonth[ym] = (allByMonth[ym] ?: 0L) + s.durationSec
            if (longestSession == null || s.durationSec > (longestSession?.durationSec ?: 0L)) {
                longestSession = s
            }
            val rootId = resolveRootId(s.deviceId, deviceMap)
            allDeviceTotals[rootId] = (allDeviceTotals[rootId] ?: 0L) + s.durationSec
            allDeviceDbWeight[rootId] = (allDeviceDbWeight[rootId] ?: 0.0) + s.avgVolumeDb * s.durationSec
            allDeviceCount[rootId] = (allDeviceCount[rootId] ?: 0) + 1
        }

        val longestDayEntry = allByDay.maxByOrNull { it.value }
        val longestMonthEntry = allByMonth.maxByOrNull { it.value }
        val (streakDays, streakRange) = computeLongestStreak(allByDay.keys)

        val mostUsedRootId = allDeviceTotals.maxByOrNull { it.value }?.key
        val mostUsedStat = mostUsedRootId?.let { id ->
            val dev = deviceMap[id] ?: return@let null
            val sec = allDeviceTotals[id] ?: 0L
            DeviceUsageStat(
                device = dev,
                totalSec = sec,
                sharePercent = if (allTimeTotal > 0) sec * 100f / allTimeTotal else 0f,
                avgVolumeDb = if (sec > 0) ((allDeviceDbWeight[id] ?: 0.0) / sec).toFloat() else 0f,
                sessionCount = allDeviceCount[id] ?: 0,
                mergedChildren = childrenByRoot[id].orEmpty()
            )
        }

        val longestSessionRange = longestSession?.let { s ->
            val st = Instant.ofEpochMilli(s.startMs).atZone(zone).format(dateTimeFormatter)
            val en = Instant.ofEpochMilli(s.endMs).atZone(zone).format(dateTimeFormatter)
            "$st\n至 $en"
        } ?: "--"

        val personalRecords = PersonalRecords(
            longestDaySec = longestDayEntry?.value ?: 0L,
            longestDayLabel = longestDayEntry?.key?.format(dayFormatter) ?: "--",
            longestSessionSec = longestSession?.durationSec ?: 0L,
            longestSessionRange = longestSessionRange,
            longestStreakDays = streakDays,
            longestStreakRange = streakRange,
            longestMonthSec = longestMonthEntry?.value ?: 0L,
            longestMonthLabel = longestMonthEntry?.key?.format(monthFormatter) ?: "--",
            mostUsedDevice = mostUsedStat
        )

        // Period filtering
        val periodStartDate: LocalDate? = when (period) {
            StatsPeriod.WEEK -> today.minusDays(6)
            StatsPeriod.MONTH -> today.minusDays(29)
            StatsPeriod.YEAR -> today.minusDays(364)
            StatsPeriod.ALL -> allByDay.keys.minOrNull()
        }
        val periodStartMs = periodStartDate?.atStartOfDay(zone)?.toInstant()?.toEpochMilli() ?: 0L
        val filteredSessions = if (period == StatsPeriod.ALL) {
            allSessions
        } else {
            allSessions.filter { it.endMs >= periodStartMs }
        }

        val periodTotal = filteredSessions.sumOf { it.durationSec }
        val periodByDay = mutableMapOf<LocalDate, Long>()
        val periodByDayDbWeight = mutableMapOf<LocalDate, Double>()
        val periodDeviceTotals = mutableMapOf<String, Long>()
        val periodDeviceDbWeight = mutableMapOf<String, Double>()
        val periodDeviceCount = mutableMapOf<String, Int>()
        var weightedDbSum = 0.0

        filteredSessions.forEach { s ->
            val d = Instant.ofEpochMilli(s.startMs).atZone(zone).toLocalDate()
            periodByDay[d] = (periodByDay[d] ?: 0L) + s.durationSec
            periodByDayDbWeight[d] = (periodByDayDbWeight[d] ?: 0.0) + s.avgVolumeDb * s.durationSec
            weightedDbSum += s.avgVolumeDb * s.durationSec

            val rootId = resolveRootId(s.deviceId, deviceMap)
            periodDeviceTotals[rootId] = (periodDeviceTotals[rootId] ?: 0L) + s.durationSec
            periodDeviceDbWeight[rootId] = (periodDeviceDbWeight[rootId] ?: 0.0) + s.avgVolumeDb * s.durationSec
            periodDeviceCount[rootId] = (periodDeviceCount[rootId] ?: 0) + 1
        }

        val recordedDays = periodByDay.size
        val effectiveStart = periodStartDate ?: today
        val spanDays = (ChronoUnit.DAYS.between(effectiveStart, today).toInt() + 1).coerceAtLeast(1)
        val dailyAvg = if (recordedDays > 0) periodTotal / recordedDays else 0L
        val avgDb = if (periodTotal > 0) (weightedDbSum / periodTotal).toFloat() else 0f

        val dateRangeLabel = if (filteredSessions.isEmpty() && period == StatsPeriod.ALL) {
            "暂无记录"
        } else {
            "${effectiveStart.format(dayFormatter)} — ${today.format(dayFormatter)}"
        }

        // Sparkline (max 42 buckets) & active day ticks (max 56 buckets)
        val sparkDays = sampleDays(effectiveStart, today, 38)
        val sparkline = sparkDays.map { (from, to) ->
            var sum = 0L
            var cur = from
            while (!cur.isAfter(to)) {
                sum += periodByDay[cur] ?: 0L
                cur = cur.plusDays(1)
            }
            sum
        }
        val tickDays = sampleDays(effectiveStart, today, 48)
        val ticks = tickDays.map { (from, to) ->
            var has = false
            var cur = from
            while (!cur.isAfter(to)) {
                if ((periodByDay[cur] ?: 0L) > 0L) {
                    has = true
                    break
                }
                cur = cur.plusDays(1)
            }
            has
        }

        // Device stats (include every root device so newly bonded/added devices show up in carousel)
        val deviceStats = rootDevices.map { dev ->
            val sec = periodDeviceTotals[dev.id] ?: 0L
            val dbSum = periodDeviceDbWeight[dev.id] ?: 0.0
            DeviceUsageStat(
                device = dev,
                totalSec = sec,
                sharePercent = if (periodTotal > 0) sec * 100f / periodTotal else 0f,
                avgVolumeDb = if (sec > 0) (dbSum / sec).toFloat() else 0f,
                sessionCount = periodDeviceCount[dev.id] ?: 0,
                mergedChildren = childrenByRoot[dev.id].orEmpty()
            )
        }

        val rankedByDuration = deviceStats
            .filter { it.totalSec > 0L }
            .sortedByDescending { it.totalSec }
            .ifEmpty { deviceStats.sortedByDescending { it.device.lastSeenMs } }

        val sortedForCarousel = when (sortMode) {
            DeviceSortMode.BY_DURATION -> deviceStats.sortedWith(
                compareByDescending<DeviceUsageStat> { it.totalSec }
                    .thenByDescending { it.device.lastSeenMs }
            )
            DeviceSortMode.BY_RECENT -> deviceStats.sortedByDescending { it.device.lastSeenMs }
            DeviceSortMode.BY_NAME -> deviceStats.sortedBy { it.device.displayName.lowercase() }
            DeviceSortMode.CUSTOM -> deviceStats.sortedBy { it.device.sortOrder }
        }

        // Volume trend (up to 36 points)
        val trendPoints = periodByDay.entries
            .sortedBy { it.key }
            .takeLast(36)
            .map { (day, sec) ->
                val db = if (sec > 0) ((periodByDayDbWeight[day] ?: 0.0) / sec).toFloat() else 0f
                DailyVolumePoint(
                    dateKey = day.toString(),
                    label = day.format(shortDayFormatter),
                    avgDb = db,
                    durationSec = sec
                )
            }

        // Today breakdown: accurately split cross-hour sessions across every overlapped hour bucket
        val dayStartMs = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEndMs = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val todaySessions = allSessions.filter { it.endMs > dayStartMs && it.startMs < dayEndMs }
        val todayStartedSessions = todaySessions.filter {
            Instant.ofEpochMilli(it.startMs).atZone(zone).toLocalDate() == today
        }
        val todaySec = todayStartedSessions.sumOf { it.durationSec }
        val todayDb = if (todaySec > 0) {
            (todayStartedSessions.sumOf { it.avgVolumeDb.toDouble() * it.durationSec } / todaySec).toFloat()
        } else {
            0f
        }
        val hourlySeconds = LongArray(24)
        var activeStart: Long? = null
        todaySessions.forEach { s ->
            if (s.isActive) activeStart = s.startMs
            var cursor = maxOf(s.startMs, dayStartMs)
            val endClamped = minOf(s.endMs, dayEndMs)
            if (endClamped <= cursor && s.durationSec > 0L) {
                val h = Instant.ofEpochMilli(cursor).atZone(zone).hour.coerceIn(0, 23)
                hourlySeconds[h] = (hourlySeconds[h] + s.durationSec).coerceAtMost(3600L)
            } else {
                while (cursor < endClamped) {
                    val zoned = Instant.ofEpochMilli(cursor).atZone(zone)
                    val hour = zoned.hour.coerceIn(0, 23)
                    val nextHourMs = zoned.toLocalDate()
                        .atTime(hour, 0)
                        .plusHours(1)
                        .atZone(zone)
                        .toInstant()
                        .toEpochMilli()
                    val sliceEnd = minOf(endClamped, nextHourMs)
                    val sliceSec = ((sliceEnd - cursor) / 1000L).coerceAtLeast(0L)
                    hourlySeconds[hour] = (hourlySeconds[hour] + sliceSec).coerceAtMost(3600L)
                    if (sliceEnd <= cursor) break
                    cursor = sliceEnd
                }
            }
        }
        val hourlyMinutes = hourlySeconds.map { sec ->
            when {
                sec <= 0L -> 0
                sec < 60L -> 1
                else -> (sec / 60L).toInt().coerceAtMost(60)
            }
        }

        // Current calendar week (Monday -> Sunday) daily totals for the Weekly Line Chart
        val todayDowIdx = (today.dayOfWeek.value - 1).coerceIn(0, 6) // 0=Mon .. 6=Sun
        val mondayDate = today.minusDays(todayDowIdx.toLong())
        val weeklyDailySec = (0..6).map { offset ->
            allByDay[mondayDate.plusDays(offset.toLong())] ?: 0L
        }

        return StatsSnapshot(
            period = period,
            dateRangeLabel = dateRangeLabel,
            personalRecords = personalRecords,
            periodTotalSec = periodTotal,
            allTimeTotalSec = allTimeTotal,
            dailyAvgSec = dailyAvg,
            recordedDaysCount = recordedDays,
            spanDaysCount = spanDays,
            dailySparkline = sparkline,
            activeDayTicks = ticks,
            deviceRanking = rankedByDuration,
            devicesSorted = sortedForCarousel,
            volumeTrend = trendPoints,
            avgVolumeDb = avgDb,
            todayTotalSec = todaySec,
            todayAvgVolumeDb = todayDb,
            todayHourlyMinutes = hourlyMinutes,
            weeklyDailySeconds = weeklyDailySec,
            todayDayOfWeekIndex = todayDowIdx,
            activeSessionStartMs = activeStart,
            allDevices = devices,
            mergedDevices = mergedDevices,
            sortMode = sortMode,
            demoDataEnabled = demoEnabled,
            countOnlyWhenPlaying = onlyPlaying,
            safeDbThreshold = safeDb,
            connectSafeGuardEnabled = connectSafeEnabled,
            connectSafeVolumePercent = connectSafePercent,
            connectPopupEnabled = connectPopupEnabled
        )
    }

    private fun resolveRootId(deviceId: String, map: Map<String, TrackedDevice>): String {
        var current = deviceId
        val visited = mutableSetOf<String>()
        while (visited.add(current)) {
            val next = map[current]?.mergedIntoId ?: break
            if (next !in map) break
            current = next
        }
        return current
    }

    private fun computeLongestStreak(days: Set<LocalDate>): Pair<Int, String> {
        if (days.isEmpty()) return 0 to "--"
        val sorted = days.sorted()
        var bestLen = 1
        var bestStart = sorted.first()
        var bestEnd = sorted.first()

        var curLen = 1
        var curStart = sorted.first()
        for (i in 1 until sorted.size) {
            if (sorted[i - 1].plusDays(1) == sorted[i]) {
                curLen++
            } else {
                curLen = 1
                curStart = sorted[i]
            }
            if (curLen > bestLen) {
                bestLen = curLen
                bestStart = curStart
                bestEnd = sorted[i]
            }
        }
        return bestLen to "${bestStart.format(dayFormatter)}\n至 ${bestEnd.format(dayFormatter)}"
    }

    private fun sampleDays(start: LocalDate, end: LocalDate, maxBuckets: Int): List<Pair<LocalDate, LocalDate>> {
        val total = (ChronoUnit.DAYS.between(start, end).toInt() + 1).coerceAtLeast(1)
        if (total <= maxBuckets) {
            return (0 until total).map { offset ->
                val d = start.plusDays(offset.toLong())
                d to d
            }
        }
        val result = mutableListOf<Pair<LocalDate, LocalDate>>()
        for (i in 0 until maxBuckets) {
            val fromOffset = (i.toLong() * total) / maxBuckets
            val toOffset = (((i + 1).toLong() * total) / maxBuckets - 1).coerceAtLeast(fromOffset)
            result.add(start.plusDays(fromOffset) to start.plusDays(toOffset))
        }
        return result
    }

    private fun clearDemoDataLocked() {
        val db = dbHelper.writableDatabase
        db.delete(TABLE_SESSIONS, "$COL_SES_IS_DEMO = 1", null)
        db.delete(TABLE_DEVICES, "$COL_DEV_IS_DEMO = 1", null)
    }

    private fun insertDemoDataLocked() {
        val db = dbHelper.writableDatabase
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val rng = Random(42)

        val demoDevices = listOf(
            Triple("DEMO:PRO1", "AirPods Pro 1", DeviceIconType.TWS_CASE),
            Triple("DEMO:EARP", "EarPods", DeviceIconType.GENERIC),
            Triple("DEMO:MAX2", "AirPods Max 2", DeviceIconType.OVER_EAR),
            Triple("DEMO:AP1", "AirPods 1", DeviceIconType.EARBUDS),
            Triple("DEMO:SPK", "桌面音响", DeviceIconType.SPEAKER)
        )

        db.beginTransaction()
        try {
            demoDevices.forEachIndexed { idx, (id, name, icon) ->
                val cv = ContentValues().apply {
                    put(COL_DEV_ID, id)
                    put(COL_DEV_NAME, name)
                    put(COL_DEV_ICON, icon.name)
                    put(COL_DEV_SORT_ORDER, 100 + idx)
                    put(COL_DEV_LAST_SEEN, System.currentTimeMillis() - idx * 86_400_000L)
                    put(COL_DEV_IS_DEMO, 1)
                }
                db.insertWithOnConflict(TABLE_DEVICES, null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
            }

            // 180 days of realistic sessions
            for (daysAgo in 180 downTo 0) {
                if (daysAgo > 0 && rng.nextFloat() < 0.08f) continue // Occasional gap day
                val day = today.minusDays(daysAgo.toLong())
                val sessionsCount = 1 + rng.nextInt(3)
                for (s in 0 until sessionsCount) {
                    val roll = rng.nextFloat()
                    val deviceId = when {
                        roll < 0.72f -> "DEMO:PRO1"
                        roll < 0.85f -> "DEMO:EARP"
                        roll < 0.93f -> "DEMO:MAX2"
                        roll < 0.98f -> "DEMO:AP1"
                        else -> "DEMO:SPK"
                    }
                    val startHour = when (s) {
                        0 -> 8 + rng.nextInt(3)
                        1 -> 13 + rng.nextInt(4)
                        else -> 19 + rng.nextInt(4)
                    }
                    val startMs = day.atTime(startHour, rng.nextInt(40)).atZone(zone).toInstant().toEpochMilli()
                    val durationSec = when (deviceId) {
                        "DEMO:PRO1" -> (25 + rng.nextInt(150)) * 60L
                        "DEMO:EARP" -> (15 + rng.nextInt(60)) * 60L
                        "DEMO:MAX2" -> (20 + rng.nextInt(90)) * 60L
                        "DEMO:AP1" -> (10 + rng.nextInt(35)) * 60L
                        else -> 40L + rng.nextInt(250)
                    }
                    val baseDb = 66f + (rng.nextFloat() * 11f) + if (abs(daysAgo % 7 - 5) <= 1) 2f else 0f
                    val cv = ContentValues().apply {
                        put(COL_SES_DEVICE_ID, deviceId)
                        put(COL_SES_START, startMs)
                        put(COL_SES_END, startMs + durationSec * 1000L)
                        put(COL_SES_DURATION, durationSec)
                        put(COL_SES_AVG_DB, baseDb.coerceIn(58f, 84f))
                        put(COL_SES_SAMPLES, (durationSec / 60L).coerceAtLeast(1L).toInt())
                        put(COL_SES_ACTIVE, 0)
                        put(COL_SES_IS_DEMO, 1)
                    }
                    db.insert(TABLE_SESSIONS, null, cv)
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    companion object {
        private const val PREFS_NAME = "calmbuds_prefs"
        private const val KEY_SORT_MODE = "sort_mode"
        private const val KEY_ONLY_PLAYING = "only_playing"
        private const val KEY_SAFE_DB = "safe_db"
        private const val KEY_CONNECT_SAFE_ENABLED = "connect_safe_enabled"
        private const val KEY_CONNECT_SAFE_PERCENT = "connect_safe_percent"
        private const val KEY_CONNECT_POPUP_ENABLED = "connect_popup_enabled"
        private const val KEY_DEMO_ENABLED = "demo_enabled"
        private const val SESSION_GAP_SPLIT_MS = 120_000L
        private const val BACKGROUND_RECOMPUTE_INTERVAL_MS = 60_000L

        @Volatile
        private var instance: HeadsetStatsRepository? = null

        fun getInstance(context: Context): HeadsetStatsRepository {
            return instance ?: synchronized(this) {
                instance ?: HeadsetStatsRepository(context.applicationContext).also { instance = it }
            }
        }
    }
}
