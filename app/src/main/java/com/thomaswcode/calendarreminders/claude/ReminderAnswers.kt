package com.thomaswcode.calendarreminders.claude

import com.thomaswcode.calendarreminders.calendar.Occurrence
import com.thomaswcode.calendarreminders.calendar.Scope
import com.thomaswcode.calendarreminders.reminders.Method
import com.thomaswcode.calendarreminders.reminders.Wish
import java.time.LocalDateTime
import java.time.format.DateTimeParseException
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** What Claude's answer says, once it's been checked. */
sealed interface Answer {
    data class Reminders(val summary: String, val scope: Scope?, val wishes: List<Wish>) : Answer

    data class Question(val text: String, val options: List<String>) : Answer

    /** An answer the app can't use, and [why]. */
    data class Unreadable(val why: String) : Answer
}

/** Reads Claude's answer ([ReminderPrompts.SCHEMA]). Pure, so saved answers test it. */
object ReminderAnswers {
    private val json = Json { ignoreUnknownKeys = true }

    /** More options than this make poor buttons: the rest are dropped. */
    private const val MAX_OPTIONS = 4

    @Serializable
    private data class Raw(
        val kind: String,
        val summary: String = "",
        val question: String = "",
        val options: List<String> = emptyList(),
        val scope: String = "event",
        val reminders: List<RawReminder> = emptyList(),
    )

    @Serializable
    private data class RawReminder(val method: String, val kind: String, val minutes: Long = -1, val at: String = "")

    fun parse(text: String, occurrence: Occurrence): Answer {
        val raw = try {
            json.decodeFromString<Raw>(text)
        } catch (e: SerializationException) {
            return Answer.Unreadable("Claude's answer wasn't in the form the app reads.")
        } catch (e: IllegalArgumentException) {
            return Answer.Unreadable("Claude's answer wasn't in the form the app reads.")
        }
        return when (raw.kind) {
            "question" -> question(raw)
            "reminders" -> reminders(raw, occurrence)
            else -> Answer.Unreadable("Claude's answer was of a kind the app doesn't know.")
        }
    }

    private fun question(raw: Raw): Answer {
        val text = raw.question.trim()
        if (text.isEmpty()) return Answer.Unreadable("Claude asked a question without saying what.")
        return Answer.Question(text, raw.options.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(MAX_OPTIONS))
    }

    private fun reminders(raw: Raw, occurrence: Occurrence): Answer {
        val scope = when {
            !occurrence.recurring -> null
            raw.scope == "occurrence" -> Scope.Occurrence
            raw.scope == "series" -> Scope.Series
            // Claude is told to ask rather than guess; an answer that doesn't say gets the question anyway.
            else -> return Answer.Question("Just this one, or every time it happens?", listOf("Just this one", "Every time"))
        }
        val wishes = raw.reminders.map { r ->
            val method = when (r.method) {
                "popup" -> Method.Popup
                "email" -> Method.Email
                else -> return Answer.Unreadable("Claude's answer had a reminder that's neither a popup nor an email.")
            }
            when (r.kind) {
                "minutes_before" -> Wish(method, minutes = r.minutes)
                "at" -> Wish(method, at = local(r.at) ?: return Answer.Unreadable("Claude's answer had a date the app can't read."))
                else -> return Answer.Unreadable("Claude's answer had a reminder without a time.")
            }
        }
        return Answer.Reminders(raw.summary.trim(), scope, wishes)
    }

    private fun local(at: String): LocalDateTime? = try {
        LocalDateTime.parse(at.trim())
    } catch (e: DateTimeParseException) {
        null
    }
}
