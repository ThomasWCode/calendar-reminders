package com.thomaswcode.calendarreminders

import com.thomaswcode.calendarreminders.calendar.RecurrenceText
import com.thomaswcode.calendarreminders.reminders.ReminderText
import com.thomaswcode.calendarreminders.ui.When
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class TextTest {
    @Test
    fun rules() {
        mapOf(
            "FREQ=WEEKLY;BYDAY=MO" to "every Monday",
            "FREQ=WEEKLY;UNTIL=20270630T225959Z;BYDAY=MO;WKST=SU" to "every Monday until 30 June 2027",
            "FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,WE,FR" to "every 2 weeks on Monday, Wednesday and Friday",
            "FREQ=DAILY;COUNT=4" to "every day, 4 times",
            "FREQ=MONTHLY;BYDAY=2TU" to "every month on the 2nd Tuesday",
            "FREQ=MONTHLY;BYDAY=-1FR" to "every month on the last Friday",
            "FREQ=MONTHLY;BYMONTHDAY=21" to "every month on the 21st",
            "FREQ=YEARLY" to "every year",
            "FREQ=WEEKLY" to "every week",
            // What isn't read is left at that.
            "FREQ=MONTHLY;BYDAY=MO,TU,WE,TH,FR;BYSETPOS=-1" to "repeats",
            "FREQ=HOURLY" to "repeats",
            "nonsense" to "repeats",
        ).forEach { (rule, words) -> assertEquals(rule, words, RecurrenceText.of(rule)) }
    }

    @Test
    fun lengthsOfTime() {
        mapOf(
            0L to "at the start", 1L to "1 minute before", 90L to "1 hour 30 minutes before", 1_440L to "1 day before",
            1_740L to "1 day 5 hours before", 10_080L to "1 week before", 40_320L to "4 weeks before", -540L to "9 hours after the start",
        ).forEach { (minutes, words) -> assertEquals(words, ReminderText.before(minutes)) }
    }

    @Test
    fun reminders() {
        assertEquals("Popup, 1 day 5 hours before (Sun 6 Dec, 09:00)", ReminderText.describe(popup(1_740), timed(), LONDON))
        assertEquals("Email, on the day (Mon 7 Dec, 06:00)", ReminderText.describe(email(-360), allDay(), LONDON))
        assertEquals("Popup, 15 hours before (Sun 6 Dec, 09:00)", ReminderText.describe(popup(900), allDay(), LONDON))
    }

    @Test
    fun whenItIs() {
        assertEquals("Mon 7 Dec 2026, 14:00–15:00", When.full(timed(), LONDON))
        assertEquals("Mon 7 Dec 2026, all day", When.full(allDay(), LONDON))
        assertEquals("Mon 7 Dec 2026 to Wed 9 Dec 2026, all day", When.full(allDay(days = 3), LONDON))
        assertEquals("23:30–00:30 on Tue 8 Dec 2026", When.short(timed(LocalDateTime.of(2026, 12, 7, 23, 30)), LONDON))
    }

    @Test
    fun allDayDatesAreTheSameEverywhere() {
        val west = java.time.ZoneId.of("America/Los_Angeles")
        assertEquals(LocalDate.of(2026, 12, 7), allDay().startDate(west))
        assertEquals(LocalDate.of(2026, 12, 7), allDay().endDate(west))
        assertEquals(LocalDate.of(2026, 12, 7).atStartOfDay(west), allDay().anchor(west))
    }
}
