package com.thomaswcode.calendarreminders.calendar

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** A recurrence rule (RRULE) in plain words: "every 2 weeks on Monday and Friday until 30 June 2027". */
object RecurrenceText {
    private val DATE = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.UK)
    private val DAYS = DayOfWeek.entries.associateBy { it.name.take(2) }
    private val READ = setOf("FREQ", "INTERVAL", "BYDAY", "BYMONTHDAY", "UNTIL", "COUNT", "WKST")
    private val UNITS = mapOf("DAILY" to "day", "WEEKLY" to "week", "MONTHLY" to "month", "YEARLY" to "year")

    /** [rule] in words, or "repeats" where it says something this doesn't read. */
    fun of(rule: String): String {
        val parts = rule.removePrefix("RRULE:").split(';').mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0].uppercase() to it[1].uppercase() } }.toMap()
        val unit = UNITS[parts["FREQ"]] ?: return "repeats"
        if (parts.keys.any { it !in READ && !(it == "BYMONTH" && unit == "year") }) return "repeats"
        val every = (parts["INTERVAL"]?.toIntOrNull() ?: 1).let { if (it <= 1) "every $unit" else "every $it ${unit}s" }
        val days = parts["BYDAY"]?.split(',')?.map { day(it) ?: return "repeats" }
        val monthDays = parts["BYMONTHDAY"]?.split(',')?.map { it.toIntOrNull() ?: return "repeats" }
        val said = when {
            // A single weekly day needs no "week": "every Monday".
            unit == "week" && every == "every week" && !days.isNullOrEmpty() -> "every " + list(days)
            !days.isNullOrEmpty() -> "$every on ${list(days)}"
            !monthDays.isNullOrEmpty() -> "$every on the ${list(monthDays.map(::ordinal))}"
            else -> every
        }
        return said + end(parts)
    }

    private fun end(parts: Map<String, String>): String {
        parts["UNTIL"]?.let { u -> runCatching { LocalDate.parse(u.take(8), DateTimeFormatter.BASIC_ISO_DATE) }.getOrNull()?.let { return " until ${DATE.format(it)}" } }
        parts["COUNT"]?.toIntOrNull()?.let { return ", $it times" }
        return ""
    }

    /** "MO" → "Monday", "2TU" → "the 2nd Tuesday", "-1FR" → "the last Friday". */
    private fun day(code: String): String? {
        val name = DAYS[code.takeLast(2)]?.getDisplayName(TextStyle.FULL, Locale.UK) ?: return null
        val n = code.dropLast(2)
        if (n.isEmpty()) return name
        return when (val i = n.removePrefix("+").toIntOrNull()) {
            null, 0 -> null
            -1 -> "the last $name"
            else -> if (i < 0) null else "the ${ordinal(i)} $name"
        }
    }

    private fun ordinal(n: Int): String = when {
        n == -1 -> "last day"
        n % 100 in 11..13 -> "${n}th"
        n % 10 == 1 -> "${n}st"
        n % 10 == 2 -> "${n}nd"
        n % 10 == 3 -> "${n}rd"
        else -> "${n}th"
    }

    private fun list(words: List<String>): String =
        if (words.size < 2) words.joinToString() else words.dropLast(1).joinToString(", ") + " and " + words.last()
}
