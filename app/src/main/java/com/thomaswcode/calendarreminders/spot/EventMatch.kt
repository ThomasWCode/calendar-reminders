package com.thomaswcode.calendarreminders.spot

import com.thomaswcode.calendarreminders.calendar.Occurrence
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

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
    /** The start: the first clock time, or an hour alone where it's followed by "pm" or a dash ("3–4 pm"). */
    private val START = Regex("""(?<![\d:.])(\d{1,2}[:.]\d{2}|\d{1,2}(?=\s?(?:[ap]\.?m|[–-]\s?\d)))""", RegexOption.IGNORE_CASE)
    private val SPACES = Regex("""[\s   ]+""")
    private val TITLE_MISSING = setOf("(no title)", "no title")

    /** The occurrences [spotted] could be, of [all]: one if the words tell it apart. */
    fun find(spotted: Spotted, all: List<Occurrence>, zone: ZoneId, today: LocalDate, locale: Locale = Locale.getDefault()): List<Occurrence> {
        val title = plain(spotted.title).let { if (it.lowercase() in TITLE_MISSING) "" else it }
        val time = plain(spotted.time)
        val fits = all.filter { plain(it.title) == title && saysTime(time, it, zone) && saysDay(time, it, zone, today, locale) }
        if (fits.size < 2) return fits
        // Two in different calendars: the one the screen names, where that tells them apart.
        val named = fits.filter { o -> spotted.calendar.any { plain(it) == plain(o.calendar.name) } }
        return named.ifEmpty { fits }
    }

    private fun saysTime(text: String, o: Occurrence, zone: ZoneId): Boolean {
        val shown = START.find(text)?.value
        if (o.allDay || shown == null) return o.allDay && shown == null
        val start = o.begin.atZone(zone).toLocalDateTime()
        val forms = listOf("HH:mm", "H:mm", "h:mm", "HH.mm") + if (start.minute == 0) listOf("h") else emptyList()
        return forms.any { DateTimeFormatter.ofPattern(it, Locale.UK).format(start) == shown }
    }

    private fun saysDay(text: String, o: Occurrence, zone: ZoneId, today: LocalDate, locale: Locale): Boolean {
        val day = o.startDate(zone)
        val near = when (day) {
            today -> "Today"
            today.plusDays(1) -> "Tomorrow"
            today.minusDays(1) -> "Yesterday"
            else -> null
        }
        if (near != null && text.contains(near, ignoreCase = true)) return true
        val months = listOf(Locale.UK, locale).flatMap { l -> listOf(TextStyle.SHORT, TextStyle.FULL).map { day.month.getDisplayName(it, l).removeSuffix(".") } }
        if (months.none { text.contains(it, ignoreCase = true) } || !has(text, day.dayOfMonth.toString())) return false
        // A year not shown is the one the screen would leave out: this one.
        val year = Regex("""\b(19|20)\d{2}\b""").find(text)?.value
        return year == null && day.year == today.year || year == day.year.toString()
    }

    /** Whether [text] has [token] as itself, not inside a longer number. */
    private fun has(text: String, token: String): Boolean = Regex("""(?<![\d:.])${Regex.escape(token)}(?![\d])""").containsMatchIn(text)

    private fun plain(text: String): String = text.replace(SPACES, " ").trim()

    /** The words of [spotted]'s title, to look for where nothing fits. */
    fun query(spotted: Spotted): String = plain(spotted.title)

    /** How far from now to look first, and then. */
    val WINDOWS_DAYS = listOf(60L, 400L)

    /** For a candidate list: when each is. */
    fun order(found: List<Occurrence>, now: LocalDateTime, zone: ZoneId): List<Occurrence> =
        found.sortedBy { kotlin.math.abs(java.time.Duration.between(now, it.anchor(zone).toLocalDateTime()).toMinutes()) }
}
