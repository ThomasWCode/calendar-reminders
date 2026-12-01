package com.thomaswcode.calendarreminders

import com.thomaswcode.calendarreminders.calendar.Occurrence
import com.thomaswcode.calendarreminders.spot.EventMatch
import com.thomaswcode.calendarreminders.spot.Spotted
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The words Google Calendar's event screen shows (seen on a phone), matched to the phone's occurrences. */
class EventMatchTest {
    private val today = LocalDate.of(2026, 12, 1)

    private fun at(text: String, id: Long = 10) = timed(LocalDateTime.parse(text), id = id)

    private fun find(time: String, vararg all: Occurrence, title: String = "Dentist", calendar: List<String> = emptyList()) =
        EventMatch.find(Spotted(title, time, calendar), all.toList(), LONDON, today, Locale.UK)

    @Test
    fun todayTomorrowYesterday() {
        val all = arrayOf(at("2026-12-01T15:50", 1), at("2026-12-02T15:50", 2), at("2026-11-30T15:50", 3))
        assertEquals(listOf(1L), find("Today  •  15:50–16:50", *all).map { it.eventId })
        assertEquals(listOf(2L), find("Tomorrow  •  15:50–16:50", *all).map { it.eventId })
        assertEquals(listOf(3L), find("Yesterday  •  15:50–16:50", *all).map { it.eventId })
    }

    @Test
    fun dates() {
        val all = arrayOf(at("2026-12-07T14:00", 1), at("2026-12-17T14:00", 2), at("2027-12-07T14:00", 3))
        assertEquals(listOf(1L), find("Monday 7 Dec  •  14:00–15:00", *all).map { it.eventId })
        assertEquals(listOf(2L), find("Thursday, 17 December  •  14:00 – 15:00", *all).map { it.eventId })
        assertEquals(listOf(3L), find("Tuesday 7 Dec 2027  •  14:00–15:00", *all).map { it.eventId })
    }

    @Test
    fun theStartIsMatchedNotTheEnd() {
        val all = arrayOf(at("2026-12-07T14:00", 1), at("2026-12-07T15:00", 2), at("2026-12-07T04:00", 3))
        assertEquals(listOf(1L), find("Monday 7 Dec  •  14:00–15:00", *all).map { it.eventId })
        assertEquals(listOf(2L), find("Monday 7 Dec  •  15:00–16:00", *all).map { it.eventId })
        assertEquals(listOf(3L), find("Monday 7 Dec  •  04:00–05:00", *all).map { it.eventId })
    }

    @Test
    fun twelveHourClock() {
        assertEquals(1, find("Monday, Dec 7  •  2:00–3:00 PM", at("2026-12-07T14:00")).size)
        assertEquals(1, find("Monday, Dec 7  •  2–3\u202fPM", at("2026-12-07T14:00")).size)
        assertEquals(1, find("Monday, Dec 7  •  2 PM", at("2026-12-07T14:00")).size)
        assertTrue(find("Monday, Dec 7  •  2 PM", at("2026-12-07T14:30")).isEmpty())
    }

    @Test
    fun morningAndAfternoonAreToldApart() {
        val all = arrayOf(at("2026-12-07T02:00", 1), at("2026-12-07T14:00", 2))
        assertEquals(listOf(2L), find("Monday, Dec 7  •  2:00–3:00 PM", *all).map { it.eventId })
        assertEquals(listOf(1L), find("Monday, Dec 7  •  2:00–3:00 AM", *all).map { it.eventId })
        assertEquals(listOf(2L), find("Monday, Dec 7  •  2 p.m.", *all).map { it.eventId })
        val noon = arrayOf(at("2026-12-07T00:30", 1), at("2026-12-07T12:30", 2), at("2026-12-07T11:00", 3))
        assertEquals(listOf(2L), find("Monday, Dec 7  •  12:30–1:30 PM", *noon).map { it.eventId })
        assertEquals(listOf(1L), find("Monday, Dec 7  •  12:30–1:30 AM", *noon).map { it.eventId })
        assertEquals(listOf(3L), find("Monday, Dec 7  •  11:00 AM – 1:00 PM", *noon).map { it.eventId })
    }

    @Test
    fun theDayIsNotSeenInTheTime() {
        val all = arrayOf(at("2026-12-07T14:00", 1), at("2026-12-14T14:00", 2), at("2026-12-15T14:00", 3))
        assertEquals(listOf(1L), find("Monday 7 Dec  •  14:00–15:00", *all).map { it.eventId })
    }

    @Test
    fun severalDaysAreNotATime() {
        assertEquals(1, find("7–9 Dec", allDay(days = 3), title = "Trip").size)
        assertEquals(1, find("Dec 7 – 9, 2026", allDay(days = 3), title = "Trip").size)
        assertEquals(1, find("30 Dec 2026, 22:00 – 31 Dec 2026, 01:00", at("2026-12-30T22:00")).size)
    }

    @Test
    fun allDayEvents() {
        assertEquals(1, find("Monday 7 Dec", allDay(), title = "Trip").size)
        assertTrue(find("Monday 7 Dec", at("2026-12-07T14:00")).isEmpty())
        assertTrue(find("Monday 7 Dec  •  14:00–15:00", allDay(), title = "Trip").isEmpty())
        // Several days: "Monday 7 – Wednesday 9 Dec" shows no clock.
        assertEquals(1, find("Monday 7 – Wednesday 9 Dec", allDay(days = 3), title = "Trip").size)
    }

    @Test
    fun titles() {
        val event = at("2026-12-07T14:00").copy(title = "Dentist  (check-up)")
        assertEquals(1, find("Monday 7 Dec  •  14:00–15:00", event, title = "Dentist\u00a0(check-up) ").size)
        assertTrue(find("Monday 7 Dec  •  14:00–15:00", event, title = "Dentist").isEmpty())
        assertEquals(1, find("Monday 7 Dec  •  14:00–15:00", event.copy(title = ""), title = "(No title)").size)
    }

    @Test
    fun theCalendarMustBeTheOneNamed() {
        val time = "Monday 7 Dec  •  14:00–15:00"
        val me = "me@example.com"
        val mine = timed(calendar = CALENDAR.copy(account = me, primary = true), id = 1)
        val lessons = timed(calendar = CALENDAR.copy(id = 2, name = "Lessons", account = me), id = 2)
        val other = timed(calendar = CALENDAR.copy(id = 3, account = "other@example.com", primary = true), id = 3)
        val holidays = timed(calendar = CALENDAR.copy(id = 4, name = "Holidays", account = "other@example.com"), id = 4)
        val all = arrayOf(mine, lessons, other, holidays)
        assertEquals(listOf(1L), find(time, *all, calendar = listOf("My calendar", me)).map { it.eventId })
        assertEquals(listOf(2L), find(time, *all, calendar = listOf("Lessons", me)).map { it.eventId })
        assertEquals(listOf(4L), find(time, *all, calendar = listOf("Holidays")).map { it.eventId })
        // The only one alike, in another calendar: not it.
        assertTrue(find(time, mine, calendar = listOf("Hidden one", me)).isEmpty())
        assertTrue(find(time, other, calendar = listOf("My calendar", me)).isEmpty())
        // No calendar read: all that fit are offered.
        assertEquals(4, find(time, *all).size)
    }

    @Test
    fun monthsAreWholeWords() {
        val december = at("2026-12-08T14:00", 1)
        val march = at("2026-03-08T14:00", 2)
        fun french(time: String) = EventMatch.find(Spotted("Dentist", time), listOf(december, march), LONDON, today, Locale.FRANCE).map { it.eventId }
        assertEquals(listOf(1L), french("mardi 8 décembre  •  14:00–15:00"))
        assertEquals(listOf(2L), french("dimanche 8 mars  •  14:00–15:00"))
        // Every month, short and full, as English has them.
        for (m in 1..12) {
            val event = at("2026-%02d-08T14:00".format(m))
            listOf("MMM", "MMMM").forEach {
                val month = java.time.format.DateTimeFormatter.ofPattern(it, Locale.UK).format(event.begin.atZone(LONDON))
                assertEquals(month, 1, find("Tuesday 8 $month  •  14:00–15:00", event).size)
            }
        }
    }

    @Test
    fun theFirstDayIsTheStart() {
        val starts7 = allDay(days = 3)
        val starts9 = allDay(LocalDate.of(2026, 12, 9)).copy(eventId = 12)
        assertEquals(listOf(11L), find("Monday 7 – Wednesday 9 Dec", starts7, starts9, title = "Trip").map { it.eventId })
        assertEquals(listOf(12L), find("Wednesday 9 Dec", starts7, starts9, title = "Trip").map { it.eventId })
        val newYear = allDay(LocalDate.of(2026, 12, 30), days = 4)
        assertEquals(1, find("30 Dec 2026 – 2 Jan 2027", newYear, title = "Trip").size)
        assertTrue(find("30 Jan 2026 – 2 Dec 2026", newYear, title = "Trip").isEmpty())
        // As seen on the phone for one over midnight.
        assertEquals(1, find("Monday 7 Dec, 22:10 – \nTuesday 8 Dec, 02:00", at("2026-12-07T22:10")).size)
        assertEquals(1, find("Thursday, 7 Jan 2027", allDay(LocalDate.of(2027, 1, 7)), title = "Trip").size)
    }
}
