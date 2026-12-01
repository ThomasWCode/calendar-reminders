package com.thomaswcode.calendarreminders.reminders

import com.thomaswcode.calendarreminders.calendar.Occurrence
import com.thomaswcode.calendarreminders.calendar.RecurrenceText
import com.thomaswcode.calendarreminders.calendar.ReminderStore
import com.thomaswcode.calendarreminders.calendar.SaveProblem
import com.thomaswcode.calendarreminders.calendar.Scope
import com.thomaswcode.calendarreminders.claude.Answer
import com.thomaswcode.calendarreminders.claude.Conversation
import com.thomaswcode.calendarreminders.claude.Failures
import com.thomaswcode.calendarreminders.claude.ReminderPrompts
import com.thomaswcode.calendarreminders.claude.ReminderReader
import com.thomaswcode.calendarreminders.claude.Reply
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** A question of Claude's, waiting for an answer. */
data class Asked(val text: String, val options: List<String>)

/** A plan ready to look at: what it would change and for which occurrences. */
data class Proposal(
    val plan: Plan,
    val scope: Scope?,
    val scopeText: String?,
    val summary: String,
    /** The whole series' reminders as previewed, where this occurrence has its own row; else null. */
    val series: List<Reminder>? = null,
) {
    /** Whether saving would change anything: this occurrence's reminders, or the series' beside them. */
    val changes: Boolean get() = plan.changes || (series != null && series.toSet() != plan.after.toSet())
}

/** Everything the request and preview screens show about one event. */
data class RequestState(
    val occurrence: Occurrence,
    /** The series' rule, if it repeats. */
    val rule: String? = null,
    /** Its reminders now; null until they're read. */
    val reminders: List<Reminder>? = null,
    val text: String = "",
    val busy: Boolean = false,
    val asked: Asked? = null,
    val error: String? = null,
    val needsKey: Boolean = false,
    val proposal: Proposal? = null,
    val saved: Boolean = false,
) {
    val repeats: String? get() = if (occurrence.recurring) rule?.let(RecurrenceText::of) ?: "repeats" else null
}

/**
 * One event's request, from the words typed to the reminders saved: Claude asked (and answered back
 * where it asks), its answer turned into a [Proposal], and, only on [confirm], saved. Holds no
 * Android, so plain JVM tests run it.
 */
class RequestFlow(
    occurrence: Occurrence,
    private val store: ReminderStore,
    private val reader: ReminderReader,
    private val key: suspend () -> String?,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val now: () -> ZonedDateTime = ZonedDateTime::now,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val _state = MutableStateFlow(RequestState(occurrence))
    val state: StateFlow<RequestState> = _state.asStateFlow()

    private val occurrence get() = _state.value.occurrence

    /** The last reply, whose question an answer goes back to. */
    private var reply: Reply? = null

    /** Reads the event's reminders now. */
    suspend fun load() = guarded {
        val (rule, reminders) = withContext(io) { (occurrence.rule ?: occurrence.seriesId?.let(store::rule)) to read(occurrence.eventId) }
        _state.update { it.copy(rule = rule, reminders = reminders) }
    }

    fun type(text: String) = _state.update { it.copy(text = text) }

    /** Asks Claude for what's typed. */
    suspend fun send() = guarded {
        val text = _state.value.text.trim()
        if (text.isEmpty()) return@guarded
        request(text)
    }

    private suspend fun request(text: String) {
        // Read again: they may have changed since the screen opened.
        val reminders = withContext(io) { read(occurrence.eventId) }
        // A question of Claude's was about the last request, not this one.
        reply = null
        _state.update { it.copy(reminders = reminders, asked = null) }
        ask(Conversation(ReminderPrompts.describe(occurrence, _state.value.rule, reminders, text, zone(), now())))
    }

    /** Answers Claude's question with [text]. */
    suspend fun answer(text: String) = guarded {
        val on = reply?.answered(text.trim()) ?: throw SaveProblem("Claude's question can't be answered from here. Send the request again with the answer in it.")
        ask(on)
    }

    private suspend fun ask(conversation: Conversation) {
        val key = key()
        if (key.isNullOrBlank()) {
            _state.update { it.copy(needsKey = true, error = "Add your Anthropic API key in Settings first.") }
            return
        }
        val got = try {
            reader.ask(key, conversation, occurrence)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(error = Failures.say(e)) }
            return
        }
        reply = got
        when (val answer = got.answer) {
            is Answer.Question -> _state.update { it.copy(asked = Asked(answer.text, answer.options)) }
            is Answer.Unreadable -> _state.update { it.copy(asked = null, error = answer.why) }
            is Answer.Reminders -> {
                val proposal = withContext(io) { propose(answer) }
                _state.update { it.copy(asked = null, proposal = proposal) }
            }
        }
    }

    private fun propose(answer: Answer.Reminders): Proposal {
        val before = _state.value.reminders.orEmpty()
        val planned = ReminderRules.plan(answer.wishes, before, occurrence, answer.scope, zone(), now())
        // A time of day here is worked out from where this occurrence is now, which isn't where the series has it.
        val plan = if (answer.scope == Scope.Series && occurrence.moved && answer.wishes.any { it.at != null }) {
            planned.copy(problems = planned.problems + "This occurrence has been moved, so a time of day can't be worked out from it for the others. Ask for a length of time before instead, or pick another occurrence.")
        } else {
            planned
        }
        val scopeText = when (answer.scope) {
            null -> null
            Scope.Occurrence -> "${ReminderText.longDay(occurrence.startDate(zone()))} only"
            Scope.Series -> "All occurrences" + (_state.value.repeats?.takeIf { it != "repeats" }?.let { " ($it)" } ?: "")
        }
        if (answer.scope != Scope.Series) return Proposal(plan, answer.scope, scopeText, answer.summary)
        val extra = ArrayList<String>()
        val theirs = occurrence.seriesId?.let(::read)
        if (theirs != null) {
            if (theirs.toSet() != before.toSet()) {
                extra += "The other occurrences have different reminders now (${theirs.joinToString("; ") { "${ReminderText.method(it.method)} ${ReminderText.before(it.minutes.toLong())}" }.ifEmpty { "none" }}): they get the same as this one."
            }
        }
        val others = store.changedOccurrences(occurrence.seriesId ?: occurrence.eventId).count { it != occurrence.eventId }
        // The app leaves them alone, but Google replaced theirs with the series' each time it was tried (3 of 3).
        if (others > 0) extra += "$others ${if (others == 1) "occurrence was" else "occurrences were"} changed separately. Expect Google to replace ${if (others == 1) "its" else "their"} reminders with these too."
        return Proposal(plan.copy(warnings = plan.warnings + extra), answer.scope, scopeText, answer.summary, theirs)
    }

    /** Back from the preview, the words kept to be changed. */
    fun edit() = _state.update { it.copy(proposal = null, asked = null, error = null) }

    /** Saves the proposal. Nothing is saved without this. */
    suspend fun confirm() = guarded {
        val proposal = _state.value.proposal ?: return@guarded
        if (proposal.plan.problems.isNotEmpty() || !proposal.changes) return@guarded
        try {
            withContext(io) { save(proposal) }
            _state.update { it.copy(saved = true) }
        } catch (e: SaveProblem) {
            // What's there now, so the next preview is of it.
            val reminders = runCatching { withContext(io) { read(occurrence.eventId) } }.getOrNull()
            _state.update { it.copy(error = e.message, proposal = null, reminders = reminders ?: it.reminders) }
        }
    }

    private fun save(proposal: Proposal) {
        if (!store.stillThere(occurrence)) throw SaveProblem("This event has moved or gone since you opened it. Go back and pick it again.")
        val series = occurrence.seriesId
        val seriesMoved = series != null && proposal.series != null && read(series).toSet() != proposal.series.toSet()
        if (seriesMoved || read(occurrence.eventId).toSet() != proposal.plan.before.toSet()) {
            throw SaveProblem("This event's reminders changed while you were looking. They're shown as they are now: send the request again.")
        }
        val after = proposal.plan.after
        when (proposal.scope) {
            null -> store.save(listOf(occurrence.eventId), after)
            // Already a row of its own.
            Scope.Occurrence -> if (series != null) store.save(listOf(occurrence.eventId), after) else store.saveOccurrence(occurrence.eventId, occurrence.begin, after)
            Scope.Series -> store.save(listOfNotNull(series, occurrence.eventId), after)
        }
    }

    private fun read(eventId: Long): List<Reminder> = store.reminders(eventId).map { it.reminder }.distinct().sortedByDescending { it.minutes }

    /** [block] with the screen busy, one at a time; what it throws said, not crashed on. */
    private suspend fun guarded(block: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null, needsKey = false) }
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            _state.update { it.copy(error = "The app has no access to the calendar any more.") }
        } catch (e: Exception) {
            _state.update { it.copy(error = e.message?.takeIf { _ -> e is SaveProblem } ?: "Something went wrong (${e.javaClass.simpleName}).") }
        } finally {
            _state.update { it.copy(busy = false) }
        }
    }
}
