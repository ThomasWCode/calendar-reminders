package com.thomaswcode.calendarreminders.calendar

import com.thomaswcode.calendarreminders.reminders.Method
import com.thomaswcode.calendarreminders.reminders.Reminder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

/** A calendar the phone syncs, and what it lets an event's reminders be. */
data class CalendarInfo(
    val id: Long,
    val name: String,
    val color: Int,
    val google: Boolean,
    val writable: Boolean,
    /** The most reminders one event takes. */
    val maxReminders: Int,
    val methods: Set<Method>,
    val account: String = "",
    /** The account's own calendar, which Google Calendar calls "My calendar". */
    val primary: Boolean = false,
)

/** One occurrence of an event (a recurring event has one each time it happens). */
data class Occurrence(
    /** The provider's row: the series, or a changed single occurrence of it. */
    val eventId: Long,
    val calendar: CalendarInfo,
    val title: String,
    /** As the provider gives them: for an all-day event, midnight UTC of its days. */
    val begin: Instant,
    val end: Instant,
    val allDay: Boolean,
    /** The event's own time zone, as the provider names it; null if it doesn't. */
    val timeZone: String?,
    /** The series' rule; null on a one-off, on a changed occurrence, and on a series that's only a list of dates. */
    val rule: String?,
    /** Set on a changed occurrence: its series' row. */
    val seriesId: Long?,
    /** Whether the series is, or is also, a list of dates (RDATE). */
    val dates: Boolean = false,
    /** On a changed occurrence: when the series had it. */
    val originalBegin: Instant? = null,
) {
    /** Whether it's a changed occurrence now at another time than the series has it. */
    val moved: Boolean get() = seriesId != null && originalBegin != null && originalBegin != begin

    val recurring: Boolean get() = rule != null || dates || seriesId != null

    /** This occurrence of this row: unique in a list. */
    val key: String get() = "$eventId@${begin.toEpochMilli()}"

    /** Whether [other] is the same event, at the same time and repeating the same way. */
    fun sameAs(other: Occurrence): Boolean =
        key == other.key && end == other.end && allDay == other.allDay && rule == other.rule && dates == other.dates && seriesId == other.seriesId

    /** The first day, in [zone] (an all-day event's is the same everywhere). */
    fun startDate(zone: ZoneId): LocalDate = begin.atZone(if (allDay) ZoneOffset.UTC else zone).toLocalDate()

    /** The last day: an event ending at midnight ends the day before. */
    fun endDate(zone: ZoneId): LocalDate {
        val z = if (allDay) ZoneOffset.UTC else zone
        val last = if (end.isAfter(begin)) end.minusMillis(1) else end
        return last.atZone(z).toLocalDate()
    }

    /** The moment reminders count back from: the start, or an all-day event's first midnight in [zone]. */
    fun anchor(zone: ZoneId): ZonedDateTime = if (allDay) startDate(zone).atStartOfDay(zone) else begin.atZone(zone)
}

/** A reminder's row in the provider. */
data class ReminderRow(val id: Long, val reminder: Reminder)

/** Which part of a recurring event a change is for. */
enum class Scope { Occurrence, Series }
