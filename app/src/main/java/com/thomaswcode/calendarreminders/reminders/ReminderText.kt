package com.thomaswcode.calendarreminders.reminders

import com.thomaswcode.calendarreminders.calendar.Occurrence
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Reminders and times in words. */
object ReminderText {
    private val TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.UK)
    private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)
    private val LONG_DAY = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.UK)
    private val YEAR = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.UK)

    fun time(at: LocalDateTime): String = TIME.format(at)

    fun day(date: LocalDate): String = YEAR.format(date)

    fun longDay(date: LocalDate): String = LONG_DAY.format(date)

    fun moment(at: LocalDateTime): String = "${TIME.format(at)} on ${YEAR.format(at)}"

    /** "Popup, 1 day before (Sun 6 Dec, 09:00)": when it goes off for [occurrence], in [zone]. */
    fun describe(reminder: Reminder, occurrence: Occurrence, zone: ZoneId): String =
        "${method(reminder.method)}, ${if (occurrence.allDay && reminder.minutes <= 0) "on the day" else before(reminder.minutes.toLong())} (${at(reminder, occurrence, zone)})"

    fun at(reminder: Reminder, occurrence: Occurrence, zone: ZoneId): String {
        val at = goesOff(reminder, occurrence, zone)
        return "${DAY.format(at)}, ${TIME.format(at)}"
    }

    /** The local time [reminder] goes off: an all-day event's by the clock on the wall ([ReminderRules.minutesBefore]). */
    fun goesOff(reminder: Reminder, occurrence: Occurrence, zone: ZoneId): LocalDateTime {
        val minutes = reminder.minutes.toLong()
        return if (occurrence.allDay) occurrence.startDate(zone).atStartOfDay().minusMinutes(minutes) else occurrence.anchor(zone).minusMinutes(minutes).toLocalDateTime()
    }

    fun method(method: Method): String = when (method) {
        Method.Popup -> "Popup"
        Method.Email -> "Email"
    }

    /** "1 week 2 days before", "at the start", "9 hours after the start". */
    fun before(minutes: Long): String {
        if (minutes == 0L) return "at the start"
        val (word, left) = if (minutes > 0) "before" to minutes else "after the start" to -minutes
        val parts = listOf("week" to 10_080L, "day" to 1_440L, "hour" to 60L, "minute" to 1L)
        var rest = left
        val said = parts.mapNotNull { (unit, size) ->
            val n = rest / size
            rest %= size
            if (n == 0L) null else "$n $unit${if (n == 1L) "" else "s"}"
        }
        return "${said.joinToString(" ")} $word"
    }
}
