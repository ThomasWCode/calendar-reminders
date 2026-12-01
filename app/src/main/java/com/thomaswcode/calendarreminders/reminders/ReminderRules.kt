package com.thomaswcode.calendarreminders.reminders

import com.thomaswcode.calendarreminders.calendar.Occurrence
import com.thomaswcode.calendarreminders.calendar.Scope
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** One reminder as asked for: [minutes] before the start, or at an exact local time [at]; one of the two is set. */
data class Wish(val method: Method, val minutes: Long? = null, val at: LocalDateTime? = null)

/** What a save would do: shown before it happens. [problems] stop it; [warnings] don't. */
data class Plan(
    val before: List<Reminder>,
    val after: List<Reminder>,
    val problems: List<String>,
    val warnings: List<String>,
) {
    val added: List<Reminder> get() = after - before.toSet()
    val removed: List<Reminder> get() = before - after.toSet()

    /** Whether saving would change this event's own reminders. */
    val changes: Boolean get() = added.isNotEmpty() || removed.isNotEmpty()
}

/**
 * Turns what was asked for into reminders a calendar takes, and says what it won't. The date
 * arithmetic is done here, never by the model: exact times to minutes before, over clock changes.
 */
object ReminderRules {
    /** The longest before the start Google takes: 4 weeks. */
    const val MAX_MINUTES = 40_320L

    /** The last minute of an all-day event's first day, counted from its midnight as Google does. */
    const val ALL_DAY_LAST = -1_439L

    fun plan(wishes: List<Wish>, before: List<Reminder>, occurrence: Occurrence, scope: Scope?, zone: ZoneId, now: ZonedDateTime): Plan {
        val calendar = occurrence.calendar
        val problems = ArrayList<String>()
        val warnings = ArrayList<String>()
        val after = LinkedHashSet<Reminder>()
        for (wish in wishes) {
            val minutes = minutesBefore(wish, occurrence, scope, zone)
            val said = say(wish, zone)
            val late = if (occurrence.allDay) minutes < ALL_DAY_LAST else minutes < 0
            when {
                late -> problems += "$said is after the event ${if (occurrence.allDay) "day ends" else "starts"}: Google Calendar can't remind you then."
                minutes > MAX_MINUTES -> problems += "$said is more than 4 weeks before: Google Calendar doesn't take reminders that early."
                wish.method !in calendar.methods -> problems += "$said: this calendar doesn't take ${if (wish.method == Method.Email) "email" else "popup"} reminders."
                else -> {
                    wish.at?.takeIf { zone.rules.getTransition(it)?.isGap == true }?.let { warnings += "${ReminderText.time(it)} doesn't exist that day: the clocks go forward over it." }
                    if (scope == Scope.Series && wish.at != null && !occurrence.allDay && !steady(occurrence, zone)) {
                        warnings += "$said: a reminder is a fixed time before, so where the clocks change between it and the event, it goes off an hour early or late."
                    }
                    after += Reminder(wish.method, minutes.toInt())
                }
            }
        }
        if (after.size > calendar.maxReminders) problems += "That makes ${after.size} reminders: an event can have at most ${calendar.maxReminders}."
        if (occurrence.allDay) warnings += "All-day event: reminders count from midnight at the start of the day, so a time on the day itself is allowed but nothing later than that day."
        // For a whole series, one that's passed for this occurrence still goes off for the later ones.
        if (scope != Scope.Series) {
            (after - before.toSet()).filter { ReminderText.goesOff(it, occurrence, zone).atZone(zone).isBefore(now) }.forEach { warnings += "${ReminderText.describe(it, occurrence, zone)} has already passed, so it won't go off." }
        }
        if (!calendar.writable) warnings += "You can't edit this calendar. Reminders are your own, but Google may not keep one set here: check the event in Google Calendar."
        return Plan(before, after.toList().sortedByDescending { it.minutes }, problems, warnings)
    }

    /**
     * How long before the event's anchor [wish] is, in minutes; negative once it's after. An all-day
     * event's are by the clock on the wall, as Google shows them (-540 is "9am" on any day, even one
     * the clocks change on). A timed event's are real minutes, but by the clock on the wall for a
     * whole series: the clocks changing at this occurrence would put every other one an hour out.
     */
    fun minutesBefore(wish: Wish, occurrence: Occurrence, scope: Scope?, zone: ZoneId): Long {
        wish.minutes?.let { return it }
        val at = requireNotNull(wish.at)
        if (scope == Scope.Series && !occurrence.allDay) return Duration.between(at, occurrence.begin.atZone(zone).toLocalDateTime()).toMinutes()
        if (occurrence.allDay) return Duration.between(at, occurrence.startDate(zone).atStartOfDay()).toMinutes()
        return Duration.between(at.atZone(zone), occurrence.anchor(zone)).toMinutes()
    }

    /** Whether clocks never change here or where the event is, and the two are always as far apart. */
    private fun steady(occurrence: Occurrence, zone: ZoneId): Boolean {
        val theirs = occurrence.timeZone?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: zone
        return zone.rules.isFixedOffset && theirs.rules.isFixedOffset
    }

    private fun say(wish: Wish, zone: ZoneId): String {
        val method = if (wish.method == Method.Email) "An email" else "A popup"
        return wish.at?.let { "$method at ${ReminderText.moment(it)}" } ?: "$method ${ReminderText.before(wish.minutes ?: 0)}"
    }
}
