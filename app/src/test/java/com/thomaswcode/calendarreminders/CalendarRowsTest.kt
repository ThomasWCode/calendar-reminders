package com.thomaswcode.calendarreminders

import com.thomaswcode.calendarreminders.calendar.CalendarRows
import com.thomaswcode.calendarreminders.calendar.ReminderRow
import com.thomaswcode.calendarreminders.reminders.Method
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarRowsTest {
    private val calendarRow = mapOf(
        "_id" to "9", "calendar_displayName" to "Mine", "calendar_color" to "-123", "account_type" to "com.google",
        "calendar_access_level" to "700", "maxReminders" to "5", "allowedReminders" to "0,1,2",
    )

    private val instance = mapOf(
        "event_id" to "3", "calendar_id" to "9", "title" to "Dentist", "begin" to "2000", "end" to "3000", "allDay" to "0",
        "eventTimezone" to "Europe/London", "rrule" to null, "original_id" to null, "eventStatus" to "1",
    )

    @Test
    fun calendars() {
        val mine = CalendarRows.calendars(listOf(calendarRow)).getValue(9)
        assertTrue(mine.google)
        assertTrue(mine.writable)
        assertEquals(setOf(Method.Popup, Method.Email), mine.methods)
        val other = CalendarRows.calendars(listOf(calendarRow + mapOf("account_type" to "LOCAL", "calendar_access_level" to "200", "allowedReminders" to "0,1", "maxReminders" to "99"))).getValue(9)
        assertFalse(other.google)
        assertFalse(other.writable)
        assertEquals(setOf(Method.Popup), other.methods)
        assertEquals(5, other.maxReminders)
    }

    @Test
    fun occurrencesInOrderWithoutCancelledOrHidden() {
        val calendars = CalendarRows.calendars(listOf(calendarRow))
        val got = CalendarRows.occurrences(
            listOf(
                instance + ("begin" to "9000"), instance, instance + mapOf("event_id" to "4", "eventStatus" to "2"), instance + mapOf("event_id" to "5", "calendar_id" to "77"),
                instance + mapOf("event_id" to "6", "begin" to "1000", "rrule" to "FREQ=DAILY"), instance + mapOf("event_id" to "7", "begin" to "8000", "original_id" to "6"),
            ),
            calendars,
        )
        assertEquals(listOf(6L, 3L, 7L, 3L), got.map { it.eventId })
        assertEquals(listOf(true, false, true, false), got.map { it.recurring })
        assertEquals(6L, got[2].seriesId)
        assertFalse(got[2].moved)
        assertNull(got[1].rule)
    }

    @Test
    fun movedAndTheSame() {
        val calendars = CalendarRows.calendars(listOf(calendarRow))
        fun one(vararg changes: Pair<String, String?>) = CalendarRows.occurrences(listOf(instance + changes), calendars).single()
        assertTrue(one("original_id" to "6", "originalInstanceTime" to "1000").moved)
        assertFalse(one("original_id" to "6", "originalInstanceTime" to "2000").moved)
        assertTrue(one().sameAs(one("title" to "Renamed")))
        assertFalse(one().sameAs(one("rrule" to "FREQ=DAILY")))
        assertFalse(one().sameAs(one("end" to "4000")))
    }

    @Test
    fun aListOfDatesRecursToo() {
        val got = CalendarRows.occurrences(listOf(instance + ("rdate" to "20261207T140000Z")), CalendarRows.calendars(listOf(calendarRow))).single()
        assertTrue(got.recurring)
        assertNull(got.rule)
    }

    @Test
    fun reminders() {
        val got = CalendarRows.reminders(
            listOf(
                mapOf("_id" to "1", "minutes" to "10", "method" to "1"), mapOf("_id" to "2", "minutes" to "-360", "method" to "2"),
                mapOf("_id" to "3", "minutes" to "30", "method" to "0"), mapOf("_id" to "4", "minutes" to null, "method" to "1"),
            ),
        )
        assertEquals(listOf(popup(10), email(-360), popup(30)), got.map { it.reminder })
        assertEquals(listOf(1, 2), listOf(Method.Popup, Method.Email).map(CalendarRows::code))
    }

    @Test
    fun onlyTheDifferenceIsWritten() {
        val rows = listOf(ReminderRow(1, popup(10)), ReminderRow(2, email(60)), ReminderRow(3, popup(10)))
        assertEquals(listOf(2L, 3L) to listOf(popup(30)), CalendarRows.diff(rows, listOf(popup(10), popup(30))))
        assertEquals(listOf(1L, 2L, 3L) to emptyList<Any>(), CalendarRows.diff(rows, emptyList()))
        assertEquals(emptyList<Long>() to listOf(popup(5)), CalendarRows.diff(emptyList(), listOf(popup(5), popup(5))))
    }
}
