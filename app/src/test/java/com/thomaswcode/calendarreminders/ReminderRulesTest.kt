package com.thomaswcode.calendarreminders

import com.thomaswcode.calendarreminders.calendar.Occurrence
import com.thomaswcode.calendarreminders.calendar.Scope
import com.thomaswcode.calendarreminders.reminders.Method
import com.thomaswcode.calendarreminders.reminders.Plan
import com.thomaswcode.calendarreminders.reminders.Reminder
import com.thomaswcode.calendarreminders.reminders.ReminderRules
import com.thomaswcode.calendarreminders.reminders.Wish
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderRulesTest {
    private fun plan(vararg wishes: Wish, before: List<Reminder> = emptyList(), on: Occurrence = timed(), scope: Scope? = null): Plan =
        ReminderRules.plan(wishes.toList(), before, on, scope, LONDON, NOW)

    private fun at(text: String, method: Method = Method.Popup) = Wish(method, at = LocalDateTime.parse(text))

    private fun before(minutes: Long, method: Method = Method.Popup) = Wish(method, minutes = minutes)

    @Test
    fun minutesPassThrough() {
        assertEquals(listOf(email(10_080), popup(30)), plan(before(30), before(10_080, Method.Email)).after)
    }

    @Test
    fun exactTimeBecomesMinutes() {
        // 9am the day before a 2pm event: 29 hours.
        assertEquals(listOf(popup(29 * 60)), plan(at("2026-12-06T09:00")).after)
    }

    @Test
    fun clocksGoingForwardCostAnHour() {
        // BST starts on Sunday 28 March 2027: 9am on Saturday to 9am on Monday is 47 hours.
        val monday = timed(LocalDateTime.of(2027, 3, 29, 9, 0))
        assertEquals(listOf(popup(47 * 60)), plan(at("2027-03-27T09:00"), on = monday).after)
    }

    @Test
    fun aSeriesIsByTheClockOnTheWallSoOtherWeeksAreRight() {
        // BST starts that morning, so only 28 hours pass; every other Sunday it's 29.
        val sunday = timed(LocalDateTime.of(2027, 3, 28, 14, 0), rule = "FREQ=WEEKLY;BYDAY=SU")
        val plan = plan(at("2027-03-27T09:00"), on = sunday, scope = Scope.Series)
        assertEquals(listOf(popup(29 * 60)), plan.after)
        assertTrue(plan.warnings.any { "hour early or late" in it })
        // This one alone gets the real length, and needs no warning.
        val alone = plan(at("2027-03-27T09:00"), on = sunday, scope = Scope.Occurrence)
        assertEquals(listOf(popup(28 * 60)), alone.after)
        assertTrue(alone.warnings.isEmpty())
        // Nor does a length of time.
        assertTrue(plan(before(60), on = sunday, scope = Scope.Series).warnings.isEmpty())
    }

    @Test
    fun clocksGoingBackGiveAnHour() {
        // And ends on Sunday 31 October 2027.
        val monday = timed(LocalDateTime.of(2027, 11, 1, 9, 0))
        assertEquals(listOf(popup(49 * 60)), plan(at("2027-10-30T09:00"), on = monday).after)
    }

    @Test
    fun aTimeTheClocksSkipIsPointedOut() {
        val monday = timed(LocalDateTime.of(2027, 3, 29, 9, 0))
        val plan = plan(at("2027-03-28T01:30"), on = monday)
        // Shifted to 02:30 BST, 30.5 hours before.
        assertEquals(listOf(popup(30 * 60 + 30)), plan.after)
        assertTrue(plan.warnings.any { "clocks go forward" in it })
    }

    @Test
    fun anEventAbroadCountsFromItsOwnInstant() {
        val abroad = timed(LocalDateTime.of(2026, 12, 7, 9, 0), ZoneId.of("America/New_York"))
        // 9am in New York is 2pm in London.
        assertEquals(listOf(popup(5 * 60)), plan(at("2026-12-07T09:00"), on = abroad).after)
    }

    @Test
    fun theLimitsAreInclusive() {
        assertTrue(plan(before(0), before(40_320)).problems.isEmpty())
    }

    @Test
    fun tooEarlyIsRefused() {
        val plan = plan(before(40_321))
        assertTrue(plan.problems.single().contains("more than 4 weeks"))
        assertTrue(plan.after.isEmpty())
    }

    @Test
    fun afterTheStartIsRefused() {
        assertTrue(plan(at("2026-12-07T14:01")).problems.single().contains("after the event starts"))
        assertTrue(plan(before(-1)).problems.single().contains("after the event starts"))
    }

    @Test
    fun hugeMinutesAreRefusedNotWrapped() {
        assertTrue(plan(before(Long.MAX_VALUE)).problems.single().contains("more than 4 weeks"))
    }

    @Test
    fun moreThanFiveIsRefused() {
        val plan = plan(*(1L..6L).map { before(it) }.toTypedArray())
        assertTrue(plan.problems.single().contains("6 reminders"))
    }

    @Test
    fun theSameTwiceCountsOnce() {
        val plan = plan(before(1_440), at("2026-12-06T14:00"), before(1), before(2), before(3), before(4))
        assertEquals(5, plan.after.size)
        assertTrue(plan.problems.isEmpty())
    }

    @Test
    fun aCalendarWithoutEmailRefusesIt() {
        val plan = plan(before(10, Method.Email), on = timed(calendar = CALENDAR.copy(methods = setOf(Method.Popup))))
        assertTrue(plan.problems.single().contains("email"))
    }

    @Test
    fun allDayCountsFromMidnight() {
        assertEquals(listOf(popup(900)), plan(at("2026-12-06T09:00"), on = allDay()).after)
    }

    @Test
    fun allDayTakesATimeOnTheDay() {
        val plan = plan(at("2026-12-07T09:00"), at("2026-12-07T06:00", Method.Email), on = allDay())
        assertEquals(setOf(popup(-540), email(-360)), plan.after.toSet())
        assertTrue(plan.problems.isEmpty())
        assertTrue(plan.warnings.any { it.startsWith("All-day event") })
    }

    @Test
    fun allDayRefusesTheNextDay() {
        assertTrue(plan(at("2026-12-07T23:59"), on = allDay()).problems.isEmpty())
        assertTrue(plan(at("2026-12-08T00:00"), on = allDay(days = 3)).problems.single().contains("after the event day ends"))
    }

    @Test
    fun allDayIsByTheClockOnTheWall() {
        // The days the clocks change, 23 and 25 hours long: 9am is still 9am to Google, and the last minute 23:59.
        listOf("2027-03-28", "2027-10-31").forEach { d ->
            val day = allDay(LocalDate.parse(d))
            assertEquals(d, listOf(popup(-540)), plan(at("${d}T09:00"), on = day).after)
            assertEquals(d, listOf(popup(-1_439)), plan(at("${d}T23:59"), on = day).after)
            assertTrue(plan(at("${LocalDate.parse(d).plusDays(1)}T00:00"), on = day).problems.isNotEmpty())
        }
    }

    @Test
    fun allDayOnAClockChangeDay() {
        // The day before BST starts, and the day itself: midnight is still GMT.
        val day = allDay(LocalDate.of(2027, 3, 28))
        assertEquals(listOf(popup(900)), plan(at("2027-03-27T09:00"), on = day).after)
    }

    @Test
    fun passedRemindersAreWarnedOf() {
        val soon = timed(LocalDateTime.of(2026, 12, 1, 10, 0))
        assertTrue(plan(before(120), on = soon).warnings.single().contains("already passed"))
        assertTrue(plan(before(30), on = soon).warnings.isEmpty())
    }

    @Test
    fun passedIsNoWarningForASeriesOrOneThereAlready() {
        val soon = timed(LocalDateTime.of(2026, 12, 1, 10, 0), rule = "FREQ=WEEKLY")
        assertTrue(plan(before(120), on = soon, scope = Scope.Series).warnings.isEmpty())
        assertTrue(plan(before(120), on = soon, scope = Scope.Occurrence).warnings.isNotEmpty())
        assertTrue(plan(before(120), on = soon, scope = Scope.Occurrence, before = listOf(popup(120))).warnings.isEmpty())
    }

    @Test
    fun theChangeIsTheDifference() {
        val plan = plan(before(30), before(60), before = listOf(popup(30), email(1_440)))
        assertEquals(listOf(popup(60)), plan.added)
        assertEquals(listOf(email(1_440)), plan.removed)
        assertTrue(plan.changes)
        assertFalse(plan(before(30), before = listOf(popup(30))).changes)
    }

    @Test
    fun aReadOnlyCalendarIsWarnedOf() {
        assertTrue(plan(before(30), on = timed(calendar = CALENDAR.copy(writable = false))).warnings.any { "can't edit" in it })
    }
}
