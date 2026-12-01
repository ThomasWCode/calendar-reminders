package com.thomaswcode.calendarreminders.spot

import com.thomaswcode.calendarreminders.calendar.Occurrence
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Month
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs

/** What Google Calendar's event screen shows of an event: never an id, so it's matched by its words. */
data class Spotted(
    val title: String,
    /** "Today  •  15:50–16:30", "Friday 4 Dec". */
    val time: String,
    /** The calendar's name and account, as shown. */
    val calendar: List<String> = emptyList(),
)

/** Finds the phone's occurrence an event screen shows. Pure, for the tests. */
object EventMatch {
    private val HALF = Regex("""([ap])\.?\s?m\b""", RegexOption.IGNORE_CASE)

    /** A clock time; its hour alone only where the text says am or pm ("3–4 pm"), as "7–9 Dec" is dates. */
    private val CLOCK = Regex("""(?<![\d:.])(\d{1,2})[:.](\d{2})(?!\d)""")
    private val HOUR = Regex("""(?<![\d:.])(\d{1,2})(?=\s?(?:[ap]\.?\s?m\b|[–-]\s?\d))""", RegexOption.IGNORE_CASE)
    private val DAY = Regex("""(?<!\d)\d{1,2}(?!\d)""")
    private val YEAR = Regex("""\b(19|20)\d{2}\b""")
    private const val MINE = "My calendar"
    private val SPACES = Regex("""[\s   ]+""")
    private val TITLE_MISSING = setOf("(no title)", "no title")

    /** The occurrences [spotted] could be, of [all]: one if the words tell it apart. */
    fun find(spotted: Spotted, all: List<Occurrence>, zone: ZoneId, today: LocalDate, locale: Locale = Locale.getDefault()): List<Occurrence> {
        val title = plain(spotted.title).let { if (it.lowercase() in TITLE_MISSING) "" else it }
        val time = plain(spotted.time)
        return all.filter { plain(it.title) == title && inCalendar(spotted.calendar, it) && saysTime(time, it, zone) && saysDay(time, it, zone, today, locale) }
    }

    /** Whether [o]'s calendar is the one the screen names ([lines]: its name, and its account unless it's subscribed to). */
    private fun inCalendar(lines: List<String>, o: Occurrence): Boolean {
        val name = lines.firstOrNull()?.let(::plain) ?: return true
        val account = lines.drop(1).map(::plain).firstOrNull { '@' in it }
        if (account != null && !account.equals(o.calendar.account, ignoreCase = true)) return false
        return name == plain(o.calendar.name) || o.calendar.primary && (name == MINE || name.equals(o.calendar.account, ignoreCase = true))
    }

    /** The start time [text] shows: where in it, and the hour and minute; null where it shows none. */
    private fun start(text: String): Pair<Int, LocalTime>? {
        val half = HALF.containsMatchIn(text)
        val clock = listOfNotNull(CLOCK.find(text), if (half) HOUR.find(text) else null).minByOrNull { it.range.first } ?: return null
        val hour = clock.groupValues[1].toInt()
        val minute = clock.groupValues.getOrNull(2)?.toIntOrNull() ?: 0
        // The first am or pm after it: its own, or the one said once for both ends ("3:50–4:30 pm").
        val pm = HALF.find(text, clock.range.last)?.let { it.groupValues[1].equals("p", ignoreCase = true) }
        val on24 = if (pm == null) hour else hour % 12 + if (pm) 12 else 0
        if (on24 > 23 || minute > 59) return null
        return clock.range.first to LocalTime.of(on24, minute)
    }

    private fun saysTime(text: String, o: Occurrence, zone: ZoneId): Boolean {
        val shown = start(text)?.second
        if (o.allDay || shown == null) return o.allDay && shown == null
        return o.begin.atZone(zone).toLocalTime().withSecond(0).withNano(0) == shown
    }

    private fun saysDay(all: String, o: Occurrence, zone: ZoneId, today: LocalDate, locale: Locale): Boolean {
        // Before the time alone, so the 14th isn't seen in "14:00".
        val text = start(all)?.let { all.take(it.first) } ?: all
        val day = o.startDate(zone)
        val near = when (day) {
            today -> "Today"
            today.plusDays(1) -> "Tomorrow"
            today.minusDays(1) -> "Yesterday"
            else -> null
        }
        if (near != null && text.contains(near, ignoreCase = true)) return true
        // The first day and the first month said are the start's, whatever an event of several days ends on.
        if (DAY.find(text)?.value?.toInt() != day.dayOfMonth || firstMonth(text, locale) != day.month) return false
        // A year not shown is the one the screen would leave out: this one.
        val year = YEAR.find(text)?.value
        return year == null && day.year == today.year || year == day.year.toString()
    }

    private fun firstMonth(text: String, locale: Locale): Month? = Month.entries.mapNotNull { month ->
        val names = listOf(Locale.UK, locale).flatMap { l -> listOf(TextStyle.SHORT, TextStyle.FULL).map { month.getDisplayName(it, l).removeSuffix(".") } } + month.name.take(3)
        // Whole words: "mar" isn't March in French "mardi".
        names.mapNotNull { Regex("""(?<!\p{L})${Regex.escape(it)}(?!\p{L})""", RegexOption.IGNORE_CASE).find(text)?.range?.first }.minOrNull()?.let { it to month }
    }.minByOrNull { it.first }?.second

    private fun plain(text: String): String = text.replace(SPACES, " ").trim()

    /** How far from now to look, in days: near, and then further if nothing there fits. */
    val WINDOWS_DAYS = listOf(60L, 400L)

    /** The ones found, the nearest to [now] first. */
    fun order(found: List<Occurrence>, now: LocalDateTime, zone: ZoneId): List<Occurrence> =
        found.sortedBy { abs(Duration.between(now, it.anchor(zone).toLocalDateTime()).toMinutes()) }
}
