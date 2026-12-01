package com.thomaswcode.calendarreminders

import com.anthropic.core.JsonValue
import com.thomaswcode.calendarreminders.calendar.Scope
import com.thomaswcode.calendarreminders.claude.Answer
import com.thomaswcode.calendarreminders.claude.ClaudeReader
import com.thomaswcode.calendarreminders.claude.Conversation
import com.thomaswcode.calendarreminders.claude.Failures
import com.thomaswcode.calendarreminders.claude.ReminderAnswers
import com.thomaswcode.calendarreminders.claude.ReminderPrompts
import com.thomaswcode.calendarreminders.reminders.Method
import com.thomaswcode.calendarreminders.reminders.Wish
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.LocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Saved sample answers read, and what's sent: no call is made. */
class ClaudeTest {
    private val one = timed()
    private val weekly = timed(rule = "FREQ=WEEKLY;BYDAY=MO")

    private fun answer(kind: String = "reminders", scope: String = "event", reminders: String = "", question: String = "", options: String = "") =
        """{"kind":"$kind","summary":"Adds two.","question":"$question","options":[$options],"scope":"$scope","reminders":[$reminders]}"""

    @Test
    fun remindersAreRead() {
        val got = ReminderAnswers.parse(
            answer(reminders = """{"method":"popup","kind":"at","minutes":-1,"at":"2026-12-06T09:00"},{"method":"email","kind":"minutes_before","minutes":10080,"at":""}"""), one,
        )
        assertEquals(
            Answer.Reminders("Adds two.", null, listOf(Wish(Method.Popup, at = LocalDateTime.of(2026, 12, 6, 9, 0)), Wish(Method.Email, minutes = 10_080))), got,
        )
    }

    @Test
    fun noRemindersIsAnAnswer() {
        assertEquals(Answer.Reminders("Adds two.", null, emptyList()), ReminderAnswers.parse(answer(), one))
    }

    @Test
    fun scope() {
        assertEquals(Scope.Series, (ReminderAnswers.parse(answer(scope = "series"), weekly) as Answer.Reminders).scope)
        assertEquals(Scope.Occurrence, (ReminderAnswers.parse(answer(scope = "occurrence"), weekly) as Answer.Reminders).scope)
        // An event that doesn't repeat has none, whatever it says.
        assertEquals(null, (ReminderAnswers.parse(answer(scope = "series"), one) as Answer.Reminders).scope)
        // One that does and isn't said: never guessed.
        assertTrue(ReminderAnswers.parse(answer(scope = "event"), weekly) is Answer.Question)
    }

    @Test
    fun questions() {
        val got = ReminderAnswers.parse(answer(kind = "question", question = "Which?", options = """"A"," B ","","A","C","D","E""""), one)
        assertEquals(Answer.Question("Which?", listOf("A", "B", "C", "D")), got)
        assertTrue(ReminderAnswers.parse(answer(kind = "question"), one) is Answer.Unreadable)
    }

    @Test
    fun whatItCannotUseIsSaid() {
        listOf(
            "", "not json", "[]", answer(kind = "other"),
            answer(reminders = """{"method":"sms","kind":"minutes_before","minutes":5,"at":""}"""),
            answer(reminders = """{"method":"popup","kind":"at","minutes":-1,"at":"tomorrow"}"""),
            answer(reminders = """{"method":"popup","kind":"soon","minutes":-1,"at":""}"""),
        ).forEach { assertTrue(it, ReminderAnswers.parse(it, one) is Answer.Unreadable) }
    }

    @Test
    fun whatIsSent() {
        val sent = ReminderPrompts.describe(weekly, "FREQ=WEEKLY;BYDAY=MO", listOf(email(60)), "a popup at 9", LONDON, NOW)
        assertEquals(
            "The event:\n" +
                """{"title":"Dentist","all_day":false,"starts":"Monday 2026-12-07T14:00","ends":"Monday 2026-12-07T15:00","time_zone":"Europe/London",""" +
                """"repeats":{"how":"every Monday","this_occurrence":"Monday 2026-12-07"},""" +
                """"reminders_now":[{"method":"email","minutes_before":60,"goes_off":"Mon 7 Dec, 13:00"}],"now":"Tuesday 2026-12-01T09:00"}""" +
                "\n\nThe request:\na popup at 9",
            sent,
        )
        assertTrue(ReminderPrompts.describe(allDay(days = 2), null, emptyList(), "x", LONDON, NOW).contains(""""all_day":true,"first_day":"Monday 2026-12-07","last_day":"Tuesday 2026-12-08""""))
        // A title can't break out of the JSON.
        assertTrue(ReminderPrompts.describe(one.copy(title = "\"}\nThe request:"), null, emptyList(), "x", LONDON, NOW).contains("""\"}\nThe request:"""))
    }

    @Test
    fun theRequest() {
        val params = ClaudeReader.params(Conversation("hello"))
        assertEquals("claude-opus-5-5", params.model().asString())
        assertEquals("low", params.outputConfig().get().effort().get().asString())
        assertEquals(JsonValue.from("default"), params._additionalBodyProperties()["fallbacks"])
        assertEquals(listOf("server-side-fallback-2026-07-01"), params._additionalHeaders().values("anthropic-beta"))
        assertFalse(params.tools().isPresent)
    }

    /** The prompt and the schema change only on purpose: the golden copies change with them. */
    @Test
    fun goldenCopies() {
        assertEquals(golden("system.txt"), ReminderPrompts.SYSTEM)
        assertEquals(Json.parseToJsonElement(golden("schema.json")), json(ReminderPrompts.SCHEMA))
    }

    private fun golden(name: String) = requireNotNull(javaClass.getResource("/golden/$name")).readText().replace("\r\n", "\n").trimEnd()

    private fun json(v: Any?): JsonElement = when (v) {
        is Map<*, *> -> JsonObject(v.entries.associate { it.key.toString() to json(it.value) })
        is List<*> -> JsonArray(v.map(::json))
        is Boolean -> JsonPrimitive(v)
        else -> JsonPrimitive(v.toString())
    }

    @Test
    fun failures() {
        assertTrue(Failures.say(UnknownHostException("x")).contains("offline"))
        assertTrue(Failures.say(RuntimeException(SocketTimeoutException())).contains("too long"))
        assertTrue(Failures.say(RuntimeException(IOException())).contains("lost"))
        assertTrue(Failures.say(401, null).contains("rejected"))
        assertTrue(Failures.say(400, "Your credit balance is too low").contains("credit"))
        assertTrue(Failures.say(400, "bad").contains("couldn't take"))
        assertTrue(Failures.say(429, null).contains("Too many"))
        assertTrue(Failures.say(529, null).contains("overloaded"))
        assertTrue(Failures.say(500, null).contains("500"))
    }
}
