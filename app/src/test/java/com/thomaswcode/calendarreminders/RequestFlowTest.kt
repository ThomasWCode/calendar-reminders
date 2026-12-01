package com.thomaswcode.calendarreminders

import com.thomaswcode.calendarreminders.calendar.Occurrence
import com.thomaswcode.calendarreminders.calendar.ReminderRow
import com.thomaswcode.calendarreminders.calendar.ReminderStore
import com.thomaswcode.calendarreminders.calendar.SaveProblem
import com.thomaswcode.calendarreminders.calendar.Scope
import com.thomaswcode.calendarreminders.claude.Answer
import com.thomaswcode.calendarreminders.claude.Conversation
import com.thomaswcode.calendarreminders.claude.ReminderReader
import com.thomaswcode.calendarreminders.claude.Reply
import com.anthropic.models.messages.MessageParam
import com.thomaswcode.calendarreminders.reminders.Method
import com.thomaswcode.calendarreminders.reminders.Reminder
import com.thomaswcode.calendarreminders.reminders.RequestFlow
import com.thomaswcode.calendarreminders.reminders.Wish
import java.net.UnknownHostException
import java.time.Instant
import java.time.LocalDateTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RequestFlowTest {
    private class Store : ReminderStore {
        val kept = HashMap<Long, List<Reminder>>()
        val calls = ArrayList<String>()
        var there = true
        var changed = emptyList<Long>()
        var fails = false

        override fun reminders(eventId: Long) = kept[eventId].orEmpty().mapIndexed { i, r -> ReminderRow(i.toLong(), r) }

        override fun rule(seriesId: Long) = "FREQ=WEEKLY;BYDAY=MO"

        override fun stillThere(occurrence: Occurrence) = there

        override fun changedOccurrences(seriesId: Long) = changed

        override fun save(eventIds: List<Long>, after: List<Reminder>) {
            if (fails) throw SaveProblem("refused")
            calls += "save $eventIds"
            eventIds.forEach { kept[it] = after }
        }

        override fun saveOccurrence(seriesId: Long, begin: Instant, after: List<Reminder>): Long {
            calls += "occurrence $seriesId"
            return 99
        }
    }

    private class Reader(vararg answers: Answer) : ReminderReader {
        val waiting = ArrayDeque(answers.toList())
        var fails: Exception? = null
        val asked = ArrayList<Conversation>()
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun ask(key: String, conversation: Conversation, occurrence: Occurrence): Reply {
            asked += conversation
            gate?.await()
            fails?.let { throw it }
            return Reply(waiting.removeFirst(), conversation, MessageParam.builder().role(MessageParam.Role.ASSISTANT).content("said").build())
        }
    }

    private val store = Store()

    private fun flow(reader: ReminderReader, on: Occurrence = timed(), key: String? = "k") =
        RequestFlow(on, store, reader, { key }, { LONDON }, { NOW }, Dispatchers.Unconfined)

    private fun wish(minutes: Long) = Wish(Method.Popup, minutes = minutes)

    private fun reminders(scope: Scope?, vararg minutes: Long) = Answer.Reminders("Does it.", scope, minutes.map(::wish))

    private suspend fun RequestFlow.request(text: String = "a popup") {
        load()
        type(text)
        send()
    }

    @Test
    fun nothingIsSavedBeforeConfirm() = runTest {
        store.kept[10] = listOf(popup(10))
        val flow = flow(Reader(reminders(null, 10, 30)))
        flow.request()
        assertEquals(listOf(popup(30), popup(10)), flow.state.value.proposal!!.plan.after)
        assertTrue(store.calls.isEmpty())
        flow.confirm()
        assertEquals(listOf("save [10]"), store.calls)
        assertTrue(flow.state.value.saved)
    }

    @Test
    fun aQuestionIsAnsweredInTheSameConversation() = runTest {
        val reader = Reader(Answer.Question("Which?", listOf("Just this one", "Every time")), reminders(Scope.Series, 30))
        val flow = flow(reader, timed(rule = "FREQ=WEEKLY;BYDAY=MO"))
        flow.request()
        assertEquals("Which?", flow.state.value.asked!!.text)
        assertNull(flow.state.value.proposal)
        flow.answer("Every time")
        assertNull(flow.state.value.asked)
        assertEquals("All occurrences (every Monday)", flow.state.value.proposal!!.scopeText)
        // The first turn, Claude's, and the answer.
        assertEquals(3, reader.asked.last().turnCount)
        flow.confirm()
        assertEquals(listOf("save [10]"), store.calls)
    }

    @Test
    fun oneOccurrenceIsAnException() = runTest {
        val flow = flow(Reader(reminders(Scope.Occurrence, 30)), timed(rule = "FREQ=WEEKLY"))
        flow.request()
        assertEquals("Monday 7 December only", flow.state.value.proposal!!.scopeText)
        flow.confirm()
        assertEquals(listOf("occurrence 10"), store.calls)
    }

    @Test
    fun aChangedOccurrenceHasItsOwnRow() = runTest {
        val changed = timed(seriesId = 5)
        val flow = flow(Reader(reminders(Scope.Occurrence, 30)), changed)
        flow.request()
        assertEquals("every Monday", flow.state.value.repeats)
        flow.confirm()
        assertEquals(listOf("save [10]"), store.calls)
    }

    @Test
    fun theSeriesFromAChangedOccurrenceChangesBothAndSaysSo() = runTest {
        store.kept[5] = listOf(email(60))
        store.changed = listOf(10, 11)
        val flow = flow(Reader(reminders(Scope.Series, 30)), timed(seriesId = 5))
        flow.request()
        val notes = flow.state.value.proposal!!.plan.warnings
        assertTrue(notes.any { "different reminders now (Email 1 hour before)" in it })
        assertTrue(notes.any { it.startsWith("1 occurrence was changed separately. Expect Google to replace its") })
        flow.confirm()
        assertEquals(listOf("save [5, 10]"), store.calls)
    }

    @Test
    fun theSeriesIsChangedEvenIfThisOneAlreadyHasThem() = runTest {
        store.kept[10] = listOf(popup(30))
        store.kept[5] = listOf(email(60))
        val flow = flow(Reader(reminders(Scope.Series, 30)), timed(seriesId = 5))
        flow.request()
        assertTrue(flow.state.value.proposal!!.changes)
        flow.confirm()
        assertEquals(listOf("save [5, 10]"), store.calls)
    }

    @Test
    fun aSeriesChangedMeanwhileIsNotSaved() = runTest {
        val flow = flow(Reader(reminders(Scope.Series, 30)), timed(seriesId = 5))
        flow.request()
        store.kept[5] = listOf(email(60))
        flow.confirm()
        assertTrue(store.calls.isEmpty())
        assertTrue(flow.state.value.error!!.contains("changed while"))
    }

    @Test
    fun changedMeanwhileIsNotSaved() = runTest {
        val flow = flow(Reader(reminders(null, 30)))
        flow.request()
        store.kept[10] = listOf(email(5))
        flow.confirm()
        assertTrue(store.calls.isEmpty())
        assertNull(flow.state.value.proposal)
        assertTrue(flow.state.value.error!!.contains("changed while"))
        // Shown as they are now.
        assertEquals(listOf(email(5)), flow.state.value.reminders)
    }

    @Test
    fun goneMeanwhileIsNotSaved() = runTest {
        val flow = flow(Reader(reminders(null, 30)))
        flow.request()
        store.there = false
        flow.confirm()
        assertTrue(store.calls.isEmpty())
        assertTrue(flow.state.value.error!!.contains("moved or gone"))
    }

    @Test
    fun aRefusedSaveIsSaidAndNotSaved() = runTest {
        val flow = flow(Reader(reminders(null, 30)))
        flow.request()
        store.fails = true
        flow.confirm()
        assertFalse(flow.state.value.saved)
        assertEquals("refused", flow.state.value.error)
    }

    @Test
    fun problemsAndNoChangeCannotBeConfirmed() = runTest {
        val late = flow(Reader(reminders(null, 50_000)))
        late.request()
        late.confirm()
        store.kept[10] = listOf(popup(30))
        val same = flow(Reader(reminders(null, 30)))
        same.request()
        same.confirm()
        assertTrue(store.calls.isEmpty())
    }

    @Test
    fun withoutAKeyNothingIsAsked() = runTest {
        val reader = Reader()
        val flow = flow(reader, key = null)
        flow.request()
        assertTrue(flow.state.value.needsKey)
        assertTrue(reader.asked.isEmpty())
    }

    @Test
    fun aFailedCallIsSaidAndCanBeSentAgain() = runTest {
        val reader = Reader(reminders(null, 30)).apply { fails = UnknownHostException() }
        val flow = flow(reader)
        flow.request("my words")
        assertTrue(flow.state.value.error!!.contains("offline"))
        assertFalse(flow.state.value.busy)
        assertEquals("my words", flow.state.value.text)
        reader.fails = null
        flow.send()
        assertNull(flow.state.value.error)
        assertNotNull(flow.state.value.proposal)
    }

    @Test
    fun editKeepsTheWords() = runTest {
        val flow = flow(Reader(reminders(null, 30)))
        flow.request("my words")
        flow.edit()
        assertNull(flow.state.value.proposal)
        assertEquals("my words", flow.state.value.text)
    }

    @Test
    fun oneCallAtATime() = runTest {
        val reader = Reader(reminders(null, 30)).apply { gate = CompletableDeferred() }
        val flow = flow(reader)
        flow.load()
        flow.type("a popup")
        val first = launch { flow.send() }
        testScheduler.runCurrent()
        flow.send()
        reader.gate!!.complete(Unit)
        first.join()
        assertEquals(1, reader.asked.size)
    }

    @Test
    fun cancelledIsNotBusyForEver() = runTest {
        val reader = Reader(reminders(null, 30)).apply { gate = CompletableDeferred() }
        val flow = flow(reader)
        flow.load()
        flow.type("a popup")
        val first = launch { flow.send() }
        testScheduler.runCurrent()
        first.cancel()
        first.join()
        assertFalse(flow.state.value.busy)
        assertNull(flow.state.value.error)
    }

    @Test
    fun aNewRequestDropsAnOldQuestionEvenIfItFails() = runTest {
        val reader = Reader(Answer.Question("Which?", listOf("This", "That")))
        val flow = flow(reader)
        flow.request()
        reader.fails = UnknownHostException()
        flow.send()
        assertNull(flow.state.value.asked)
        flow.answer("This")
        // Never sent: there's no question left for it to answer.
        assertEquals(2, reader.asked.size)
    }

    @Test
    fun aTimeOfDayFromAMovedOccurrenceIsRefusedForTheSeries() = runTest {
        val moved = timed(seriesId = 5).copy(originalBegin = Instant.EPOCH)
        val at = Answer.Reminders("Does it.", Scope.Series, listOf(Wish(Method.Popup, at = LocalDateTime.of(2026, 12, 7, 9, 0))))
        val flow = flow(Reader(at), moved)
        flow.request()
        assertTrue(flow.state.value.proposal!!.plan.problems.single().contains("has been moved"))
        // A length of time is the same for them all.
        val before = flow(Reader(reminders(Scope.Series, 30)), moved)
        before.request()
        assertTrue(before.state.value.proposal!!.plan.problems.isEmpty())
    }

    @Test
    fun aNewRequestClearsAnOldQuestion() = runTest {
        val flow = flow(Reader(Answer.Question("Which?", emptyList()), Answer.Unreadable("No.")))
        flow.request()
        flow.type("something else at ${LocalDateTime.MIN.year}")
        flow.send()
        assertNull(flow.state.value.asked)
        assertEquals("No.", flow.state.value.error)
    }
}
