package com.thomaswcode.calendarreminders

import com.thomaswcode.calendarreminders.calendar.CalendarInfo
import com.thomaswcode.calendarreminders.calendar.Occurrence
import com.thomaswcode.calendarreminders.reminders.Method
import com.thomaswcode.calendarreminders.reminders.Reminder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

/** Made-up events the tests share. */
val LONDON: ZoneId = ZoneId.of("Europe/London")

/** Tuesday 1 December 2026, 09:00. */
val NOW: ZonedDateTime = LocalDateTime.of(2026, 12, 1, 9, 0).atZone(LONDON)

val CALENDAR = CalendarInfo(id = 1, name = "Mine", color = 0, google = true, writable = true, maxReminders = 5, methods = setOf(Method.Popup, Method.Email))

fun timed(
    start: LocalDateTime = LocalDateTime.of(2026, 12, 7, 14, 0), zone: ZoneId = LONDON, rule: String? = null, seriesId: Long? = null, calendar: CalendarInfo = CALENDAR, id: Long = 10,
) = Occurrence(
    eventId = id, calendar = calendar, title = "Dentist", begin = start.atZone(zone).toInstant(), end = start.plusHours(1).atZone(zone).toInstant(),
    allDay = false, timeZone = zone.id, rule = rule, seriesId = seriesId,
)

fun allDay(day: LocalDate = LocalDate.of(2026, 12, 7), days: Long = 1) = Occurrence(
    eventId = 11, calendar = CALENDAR, title = "Trip", begin = day.atStartOfDay(ZoneOffset.UTC).toInstant(), end = day.plusDays(days).atStartOfDay(ZoneOffset.UTC).toInstant(),
    allDay = true, timeZone = "UTC", rule = null, seriesId = null,
)

fun popup(minutes: Int) = Reminder(Method.Popup, minutes)

fun email(minutes: Int) = Reminder(Method.Email, minutes)
