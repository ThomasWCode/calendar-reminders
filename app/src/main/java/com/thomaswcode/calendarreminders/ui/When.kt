package com.thomaswcode.calendarreminders.ui

import com.thomaswcode.calendarreminders.calendar.Occurrence
import com.thomaswcode.calendarreminders.reminders.ReminderText
import java.time.ZoneId

/** When an occurrence is, in words. */
object When {
    /** "14:00–15:00", or "All day". */
    fun short(o: Occurrence, zone: ZoneId): String {
        if (o.allDay) return "All day"
        val start = o.begin.atZone(zone).toLocalDateTime()
        val end = o.end.atZone(zone).toLocalDateTime()
        val last = if (start.toLocalDate() == end.toLocalDate()) ReminderText.time(end) else "${ReminderText.time(end)} on ${ReminderText.day(end.toLocalDate())}"
        return if (start == end) ReminderText.time(start) else "${ReminderText.time(start)}–$last"
    }

    /** With its day, or its days. */
    fun full(o: Occurrence, zone: ZoneId): String {
        val first = ReminderText.day(o.startDate(zone))
        if (!o.allDay) return "$first, ${short(o, zone)}"
        val last = o.endDate(zone)
        return if (last.isAfter(o.startDate(zone))) "$first to ${ReminderText.day(last)}, all day" else "$first, all day"
    }
}
