package com.thomaswcode.calendarreminders.calendar

import com.thomaswcode.calendarreminders.reminders.Method
import com.thomaswcode.calendarreminders.reminders.Reminder
import java.time.Instant

/** One provider row: column name → value, as the provider returns it (numbers as text). */
typealias Row = Map<String, String?>

/**
 * Turns calendar-provider rows into [CalendarInfo], [Occurrence] and [ReminderRow], and back. Pure,
 * so it runs in plain JVM tests; [CalendarStore] does the querying. Names are CalendarContract's.
 */
object CalendarRows {
    const val GOOGLE = "com.google"

    /** CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR */
    private const val ACCESS_CONTRIBUTOR = 500

    /** CalendarContract.Events.STATUS_CANCELED */
    private const val STATUS_CANCELED = 2

    /** CalendarContract.Reminders.METHOD_* */
    private const val METHOD_DEFAULT = 0
    private const val METHOD_ALERT = 1
    private const val METHOD_EMAIL = 2

    /** What Google allows an event, where a calendar doesn't say. */
    const val MAX_REMINDERS = 5

    fun calendars(rows: List<Row>): Map<Long, CalendarInfo> = rows.mapNotNull { r ->
        val id = r.long("_id") ?: return@mapNotNull null
        CalendarInfo(
            id = id,
            name = r["calendar_displayName"].orEmpty(),
            color = r.int("calendar_color") ?: 0,
            google = r["account_type"] == GOOGLE,
            writable = (r.int("calendar_access_level") ?: 0) >= ACCESS_CONTRIBUTOR,
            maxReminders = (r.int("maxReminders") ?: MAX_REMINDERS).coerceIn(0, MAX_REMINDERS),
            methods = methods(r["allowedReminders"]),
            account = r["account_name"].orEmpty(),
            primary = r.int("isPrimary") == 1,
        )
    }.associateBy { it.id }

    private fun methods(allowed: String?): Set<Method> {
        val codes = allowed.orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }
        if (codes.isEmpty()) return setOf(Method.Popup)
        return buildSet {
            if (METHOD_ALERT in codes || METHOD_DEFAULT in codes) add(Method.Popup)
            if (METHOD_EMAIL in codes) add(Method.Email)
        }
    }

    /** The occurrences in [rows] (the `instances` table's), in start order; cancelled ones and hidden calendars' left out. */
    fun occurrences(rows: List<Row>, calendars: Map<Long, CalendarInfo>): List<Occurrence> = rows.mapNotNull { r ->
        if (r.int("eventStatus") == STATUS_CANCELED) return@mapNotNull null
        Occurrence(
            eventId = r.long("event_id") ?: return@mapNotNull null,
            calendar = calendars[r.long("calendar_id")] ?: return@mapNotNull null,
            title = r["title"].orEmpty(),
            begin = Instant.ofEpochMilli(r.long("begin") ?: return@mapNotNull null),
            end = Instant.ofEpochMilli(r.long("end") ?: return@mapNotNull null),
            allDay = r.int("allDay") == 1,
            timeZone = r["eventTimezone"]?.ifBlank { null },
            rule = r["rrule"]?.ifBlank { null },
            seriesId = r.long("original_id"),
            dates = !r["rdate"].isNullOrBlank(),
            originalBegin = r.long("originalInstanceTime")?.let(Instant::ofEpochMilli),
        )
    }.sortedWith(compareBy({ it.begin }, { it.title }))

    fun reminders(rows: List<Row>): List<ReminderRow> = rows.mapNotNull { r ->
        ReminderRow(
            id = r.long("_id") ?: return@mapNotNull null,
            reminder = Reminder(
                // Alerts, alarms, and the calendar's default all show on the phone.
                method = if (r.int("method") == METHOD_EMAIL) Method.Email else Method.Popup,
                minutes = r.int("minutes") ?: return@mapNotNull null,
            ),
        )
    }

    fun code(method: Method): Int = when (method) {
        Method.Popup -> METHOD_ALERT
        Method.Email -> METHOD_EMAIL
    }

    /**
     * What turns [rows] into [after]: the ids to delete, and the reminders to add. A row already
     * as wanted is left alone; a second one like it goes.
     */
    fun diff(rows: List<ReminderRow>, after: List<Reminder>): Pair<List<Long>, List<Reminder>> {
        val kept = HashSet<Reminder>()
        val gone = rows.filterNot { it.reminder in after && kept.add(it.reminder) }.map { it.id }
        return gone to after.distinct().filterNot { it in kept }
    }

    private fun Row.long(key: String): Long? = this[key]?.trim()?.toLongOrNull()

    private fun Row.int(key: String): Int? = this[key]?.trim()?.toIntOrNull()
}
