package com.example.calmbuds.model

/**
 * Upcoming event read from Android's system CalendarContract provider.
 */
data class CalendarEventItem(
    val id: Long,
    val title: String,
    val startMs: Long,
    val endMs: Long,
    val allDay: Boolean,
    val location: String?,
    val calendarName: String,
    val colorArgb: Int,
    val hasReminder: Boolean
)

/**
 * User-created task reminder managed by Auri (optionally synced to the phone's system calendar).
 */
data class UserTaskReminder(
    val id: Long,
    val title: String,
    val note: String,
    val triggerAtMs: Long,
    val eventTimeMs: Long,
    val remindBeforeMinutes: Int,
    val isCompleted: Boolean,
    val syncedCalendarEventId: Long?,
    val createdAtMs: Long
)

data class AddReminderResult(
    val saved: Boolean,
    val syncedCalendarEventId: Long? = null,
    val syncedCalendarName: String? = null,
    val syncError: String? = null
)

data class CalendarScheduleUiState(
    val hasCalendarPermission: Boolean = false,
    val isLoading: Boolean = false,
    val upcomingEvents: List<CalendarEventItem> = emptyList(),
    val taskReminders: List<UserTaskReminder> = emptyList(),
    val statusNote: String = ""
)
