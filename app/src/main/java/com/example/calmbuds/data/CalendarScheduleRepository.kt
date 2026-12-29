package com.example.calmbuds.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.example.calmbuds.model.CalendarEventItem
import com.example.calmbuds.model.CalendarScheduleUiState
import com.example.calmbuds.model.UserTaskReminder
import com.example.calmbuds.service.TaskReminderScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.util.TimeZone

/**
 * Integrates with Android's system CalendarContract provider to read upcoming events (today + 7 days)
 * and optionally write new user-created reminders into the primary system calendar, while persisting
 * Auri local task reminders in SharedPreferences JSON and arming AlarmManager notifications.
 */
class CalendarScheduleRepository private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()

    private val _state = MutableStateFlow(
        CalendarScheduleUiState(
            hasCalendarPermission = hasReadPermission(),
            taskReminders = loadRemindersLocked()
        )
    )
    val state: StateFlow<CalendarScheduleUiState> = _state.asStateFlow()

    fun hasReadPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.READ_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED

    fun hasWritePermission(): Boolean =
        ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.WRITE_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED

    fun refresh() {
        val canRead = hasReadPermission()
        _state.update { it.copy(hasCalendarPermission = canRead, isLoading = canRead) }
        scope.launch {
            val saved = synchronized(lock) { loadRemindersLocked() }
            val events = if (canRead) queryUpcomingSystemEvents() else emptyList()
            _state.update {
                it.copy(
                    hasCalendarPermission = canRead,
                    isLoading = false,
                    upcomingEvents = events,
                    taskReminders = saved,
                    statusNote = when {
                        !canRead -> "未授权系统日历（仍可使用本地提醒）"
                        events.isEmpty() -> "未来 7 天暂无系统日程"
                        else -> "已同步 ${events.size} 条系统日程"
                    }
                )
            }
        }
    }

    fun addTaskReminder(
        title: String,
        note: String,
        eventTimeMs: Long,
        remindBeforeMinutes: Int,
        syncToSystemCalendar: Boolean
    ): Boolean {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return false
        val safeBefore = remindBeforeMinutes.coerceIn(0, 180)
        val triggerAtMs = (eventTimeMs - safeBefore * 60_000L).coerceAtLeast(System.currentTimeMillis() + 3000L)

        val syncedEventId = if (syncToSystemCalendar && hasWritePermission()) {
            insertIntoSystemCalendar(cleanTitle, note.trim(), eventTimeMs, safeBefore)
        } else {
            null
        }

        val id = System.currentTimeMillis()
        val item = UserTaskReminder(
            id = id,
            title = cleanTitle,
            note = note.trim(),
            triggerAtMs = triggerAtMs,
            eventTimeMs = eventTimeMs,
            remindBeforeMinutes = safeBefore,
            isCompleted = false,
            syncedCalendarEventId = syncedEventId,
            createdAtMs = id
        )

        val updated = synchronized(lock) {
            val list = loadRemindersLocked().toMutableList()
            list.add(item)
            val sorted = sortReminders(list)
            saveRemindersLocked(sorted)
            sorted
        }

        TaskReminderScheduler.schedule(appContext, item)
        _state.update { it.copy(taskReminders = updated) }
        if (syncedEventId != null) {
            refresh()
        }
        return true
    }

    fun remindForSystemEvent(event: CalendarEventItem, remindBeforeMinutes: Int = 10): UserTaskReminder? {
        val alreadyExists = synchronized(lock) {
            loadRemindersLocked().firstOrNull {
                !it.isCompleted && it.syncedCalendarEventId == event.id
            }
        }
        if (alreadyExists != null) return alreadyExists

        val id = System.currentTimeMillis()
        val triggerAtMs = (event.startMs - remindBeforeMinutes * 60_000L)
            .coerceAtLeast(System.currentTimeMillis() + 3000L)
        val item = UserTaskReminder(
            id = id,
            title = event.title,
            note = event.location?.takeIf { it.isNotBlank() }?.let { "地点：$it" }
                ?: "来自系统日历 · ${event.calendarName}",
            triggerAtMs = triggerAtMs,
            eventTimeMs = event.startMs,
            remindBeforeMinutes = remindBeforeMinutes,
            isCompleted = false,
            syncedCalendarEventId = event.id,
            createdAtMs = id
        )

        val updated = synchronized(lock) {
            val list = loadRemindersLocked().toMutableList()
            list.add(item)
            val sorted = sortReminders(list)
            saveRemindersLocked(sorted)
            sorted
        }
        TaskReminderScheduler.schedule(appContext, item)
        _state.update { it.copy(taskReminders = updated) }
        return item
    }

    fun setTaskCompleted(id: Long, completed: Boolean) {
        val target: UserTaskReminder?
        val updated = synchronized(lock) {
            var matched: UserTaskReminder? = null
            val list = loadRemindersLocked().map { r ->
                if (r.id == id) {
                    val next = r.copy(isCompleted = completed)
                    matched = next
                    next
                } else {
                    r
                }
            }
            target = matched
            val sorted = sortReminders(list)
            saveRemindersLocked(sorted)
            sorted
        }
        target?.let {
            if (completed) TaskReminderScheduler.cancel(appContext, id)
            else TaskReminderScheduler.schedule(appContext, it)
        }
        _state.update { it.copy(taskReminders = updated) }
    }

    fun snoozeTaskReminder(id: Long, minutes: Int) {
        val nextTrigger = System.currentTimeMillis() + minutes.coerceAtLeast(1) * 60_000L
        var snoozed: UserTaskReminder? = null
        val updated = synchronized(lock) {
            val list = loadRemindersLocked().map { r ->
                if (r.id == id) {
                    val next = r.copy(triggerAtMs = nextTrigger, isCompleted = false)
                    snoozed = next
                    next
                } else {
                    r
                }
            }
            val sorted = sortReminders(list)
            saveRemindersLocked(sorted)
            sorted
        }
        snoozed?.let { TaskReminderScheduler.schedule(appContext, it) }
        _state.update { it.copy(taskReminders = updated) }
    }

    fun deleteTaskReminder(id: Long) {
        TaskReminderScheduler.cancel(appContext, id)
        val updated = synchronized(lock) {
            val list = loadRemindersLocked().filterNot { it.id == id }
            saveRemindersLocked(list)
            list
        }
        _state.update { it.copy(taskReminders = updated) }
    }

    @SuppressLint("MissingPermission")
    private fun queryUpcomingSystemEvents(): List<CalendarEventItem> {
        if (!hasReadPermission()) return emptyList()
        val zone = ZoneId.systemDefault()
        val startOfTodayMs = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
        val endRangeMs = startOfTodayMs + 7L * 86_400_000L

        val uriBuilder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uriBuilder, startOfTodayMs)
        ContentUris.appendId(uriBuilder, endRangeMs)

        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.CALENDAR_DISPLAY_NAME,
            CalendarContract.Instances.DISPLAY_COLOR,
            CalendarContract.Instances.HAS_ALARM,
            CalendarContract.Instances.SELF_ATTENDEE_STATUS
        )

        val result = mutableListOf<CalendarEventItem>()
        runCatching {
            appContext.contentResolver.query(
                uriBuilder.build(),
                projection,
                "${CalendarContract.Instances.VISIBLE} = 1",
                null,
                "${CalendarContract.Instances.BEGIN} ASC"
            )?.use { cursor ->
                val seen = HashSet<String>()
                while (cursor.moveToNext() && result.size < 30) {
                    val attendStatus = cursor.getInt(9)
                    if (attendStatus == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED) continue
                    val eventId = cursor.getLong(0)
                    val title = cursor.getString(1)?.takeIf { it.isNotBlank() } ?: continue
                    val beginMs = cursor.getLong(2)
                    val endMs = cursor.getLong(3)
                    val dedupKey = "$eventId:$beginMs"
                    if (!seen.add(dedupKey)) continue

                    result.add(
                        CalendarEventItem(
                            id = eventId,
                            title = title,
                            startMs = beginMs,
                            endMs = maxOf(endMs, beginMs),
                            allDay = cursor.getInt(4) == 1,
                            location = cursor.getString(5)?.takeIf { it.isNotBlank() },
                            calendarName = cursor.getString(6)?.takeIf { it.isNotBlank() } ?: "系统日历",
                            colorArgb = cursor.getInt(7).takeIf { it != 0 } ?: 0xFF007AFF.toInt(),
                            hasReminder = cursor.getInt(8) == 1
                        )
                    )
                }
            }
        }
        return result
    }

    @SuppressLint("MissingPermission")
    private fun insertIntoSystemCalendar(
        title: String,
        description: String,
        eventStartMs: Long,
        remindBeforeMinutes: Int
    ): Long? {
        if (!hasWritePermission()) return null
        val calendarId = findPrimaryWritableCalendarId() ?: return null
        return runCatching {
            val values = ContentValues().apply {
                put(CalendarContract.Events.CALENDAR_ID, calendarId)
                put(CalendarContract.Events.TITLE, title)
                put(CalendarContract.Events.DESCRIPTION, description.ifBlank { "由 聆光 Auri 创建" })
                put(CalendarContract.Events.DTSTART, eventStartMs)
                put(CalendarContract.Events.DTEND, eventStartMs + 30L * 60_000L)
                put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
                put(CalendarContract.Events.HAS_ALARM, 1)
            }
            val eventUri = appContext.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
                ?: return@runCatching null
            val eventId = eventUri.lastPathSegment?.toLongOrNull() ?: return@runCatching null

            val remValues = ContentValues().apply {
                put(CalendarContract.Reminders.EVENT_ID, eventId)
                put(CalendarContract.Reminders.MINUTES, remindBeforeMinutes.coerceAtLeast(0))
                put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
            }
            runCatching { appContext.contentResolver.insert(CalendarContract.Reminders.CONTENT_URI, remValues) }
            eventId
        }.getOrNull()
    }

    @SuppressLint("MissingPermission")
    private fun findPrimaryWritableCalendarId(): Long? {
        if (!hasReadPermission()) return null
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.IS_PRIMARY
        )
        return runCatching {
            var fallbackId: Long? = null
            appContext.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?",
                arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString()),
                null
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val isPrimary = c.getInt(1) == 1
                    if (isPrimary) return@use id
                    if (fallbackId == null) fallbackId = id
                }
                fallbackId
            }
        }.getOrNull()
    }

    private fun sortReminders(list: List<UserTaskReminder>): List<UserTaskReminder> {
        return list.sortedWith(
            compareBy<UserTaskReminder> { it.isCompleted }
                .thenBy { it.triggerAtMs }
        )
    }

    private fun loadRemindersLocked(): List<UserTaskReminder> {
        val raw = prefs.getString(KEY_REMINDERS_JSON, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = ArrayList<UserTaskReminder>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val synced = if (o.isNull("syncedId")) null else o.optLong("syncedId")
                list.add(
                    UserTaskReminder(
                        id = o.getLong("id"),
                        title = o.getString("title"),
                        note = o.optString("note", ""),
                        triggerAtMs = o.getLong("triggerAtMs"),
                        eventTimeMs = o.optLong("eventTimeMs", o.getLong("triggerAtMs")),
                        remindBeforeMinutes = o.optInt("remindBeforeMinutes", 0),
                        isCompleted = o.optBoolean("isCompleted", false),
                        syncedCalendarEventId = synced,
                        createdAtMs = o.optLong("createdAtMs", o.getLong("id"))
                    )
                )
            }
            sortReminders(list)
        }.getOrDefault(emptyList())
    }

    private fun saveRemindersLocked(list: List<UserTaskReminder>) {
        val arr = JSONArray()
        list.take(80).forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("title", r.title)
                    put("note", r.note)
                    put("triggerAtMs", r.triggerAtMs)
                    put("eventTimeMs", r.eventTimeMs)
                    put("remindBeforeMinutes", r.remindBeforeMinutes)
                    put("isCompleted", r.isCompleted)
                    if (r.syncedCalendarEventId != null) put("syncedId", r.syncedCalendarEventId)
                    put("createdAtMs", r.createdAtMs)
                }
            )
        }
        prefs.edit().putString(KEY_REMINDERS_JSON, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "calmbuds_reminders"
        private const val KEY_REMINDERS_JSON = "task_reminders_json"

        @Volatile
        private var instance: CalendarScheduleRepository? = null

        fun getInstance(context: Context): CalendarScheduleRepository {
            return instance ?: synchronized(this) {
                instance ?: CalendarScheduleRepository(context.applicationContext).also { instance = it }
            }
        }
    }
}
