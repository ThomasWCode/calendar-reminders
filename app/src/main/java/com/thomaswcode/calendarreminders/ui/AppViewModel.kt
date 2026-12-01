package com.thomaswcode.calendarreminders.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.thomaswcode.calendarreminders.calendar.CalendarStore
import com.thomaswcode.calendarreminders.calendar.Occurrence
import com.thomaswcode.calendarreminders.claude.ClaudeReader
import com.thomaswcode.calendarreminders.data.KeyStorage
import com.thomaswcode.calendarreminders.reminders.RequestFlow
import com.thomaswcode.calendarreminders.spot.EventMatch
import com.thomaswcode.calendarreminders.spot.Spotted
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Screen {
    data object Events : Screen

    data object Settings : Screen

    data object Request : Screen
}

/** The event asked for from Google Calendar's screen, as it's looked for. */
sealed interface Matched {
    data object Looking : Matched

    /** [events] it could be, the only one opened at once; [picked] once one is. */
    data class Found(val events: List<Occurrence>, val picked: Boolean = false) : Matched

    data object None : Matched

    data object NoAccess : Matched
}

/** The event list as it stands. */
data class EventsState(val access: Boolean = false, val loading: Boolean = true, val events: List<Occurrence> = emptyList(), val query: String = "") {
    /** The events whose title holds [query], any case. */
    val shown: List<Occurrence> get() = query.trim().let { q -> if (q.isEmpty()) events else events.filter { it.title.contains(q, ignoreCase = true) } }
}

/** What outlives a rotation: the screen shown, the events, and the request under way. */
class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val store = CalendarStore(app)
    private val reader = ClaudeReader()
    private val keys = KeyStorage(app)

    private val _screen = MutableStateFlow<Screen>(Screen.Events)
    val screen: StateFlow<Screen> = _screen.asStateFlow()

    private val _events = MutableStateFlow(EventsState(access = store.hasAccess()))
    val events: StateFlow<EventsState> = _events.asStateFlow()

    private val _flow = MutableStateFlow<RequestFlow?>(null)
    val flow: StateFlow<RequestFlow?> = _flow.asStateFlow()

    /** A word at the bottom of the list, till it's shown. */
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private val _matched = MutableStateFlow<Matched>(Matched.Looking)
    val matched: StateFlow<Matched> = _matched.asStateFlow()

    val keySaved: Flow<Boolean> = keys.saved

    private var work: Job? = null
    private var loading: Job? = null

    /** The events from now to [AHEAD] on, read again. */
    fun refresh() {
        val access = store.hasAccess()
        _events.update { it.copy(access = access) }
        if (!access) return
        loading?.cancel()
        loading = viewModelScope.launch {
            val now = Instant.now()
            try {
                val found = withContext(Dispatchers.IO) { store.occurrences(now.minus(PAD), now.plus(AHEAD)) }
                val zone = ZoneId.systemDefault()
                val today = LocalDate.now(zone)
                // An all-day event is over at the end of its last day here, not in UTC.
                val upcoming = found.filter { if (it.allDay) !it.endDate(zone).isBefore(today) else it.end.isAfter(now) || !it.begin.isBefore(now) }
                _events.update { it.copy(loading = false, events = upcoming) }
            } catch (e: SecurityException) {
                _events.update { it.copy(loading = false, access = false) }
            }
        }
    }

    /** Looks for the event Google Calendar shows ([spotted]): nearby first, then further. Opens it if only one fits. */
    fun match(spotted: Spotted) {
        leaveQuietly()
        _matched.value = Matched.Looking
        if (!store.hasAccess()) {
            _matched.value = Matched.NoAccess
            return
        }
        loading?.cancel()
        loading = viewModelScope.launch {
            val zone = ZoneId.systemDefault()
            val found = try {
                withContext(Dispatchers.IO) {
                    EventMatch.WINDOWS_DAYS.firstNotNullOfOrNull { days ->
                        val now = Instant.now()
                        val all = store.occurrences(now.minus(Duration.ofDays(days)), now.plus(Duration.ofDays(days)))
                        EventMatch.find(spotted, all, zone, LocalDate.now(zone)).takeIf { it.isNotEmpty() }
                    }.orEmpty()
                }
            } catch (e: SecurityException) {
                _matched.value = Matched.NoAccess
                return@launch
            }
            when (found.size) {
                0 -> _matched.value = Matched.None
                1 -> pickMatched(found.single())
                else -> _matched.value = Matched.Found(EventMatch.order(found, LocalDateTime.now(zone), zone))
            }
        }
    }

    /** [occurrence], one of those found, opened. */
    fun pickMatched(occurrence: Occurrence) {
        _matched.value = Matched.Found(listOf(occurrence), picked = true)
        pick(occurrence)
    }

    private fun leaveQuietly() {
        work?.cancel()
        _flow.value = null
        _screen.value = Screen.Events
    }

    fun search(query: String) = _events.update { it.copy(query = query) }

    fun open(screen: Screen) {
        _screen.value = screen
    }

    /** Back from the settings: to the request under way, if there's one. */
    fun leaveSettings() {
        _screen.value = if (_flow.value != null) Screen.Request else Screen.Events
    }

    fun pick(occurrence: Occurrence) {
        val made = RequestFlow(occurrence, store, reader, keys::key)
        _flow.value = made
        _screen.value = Screen.Request
        launch { made.load() }
    }

    fun send() = launch { _flow.value?.send() }

    fun answer(text: String) = launch { _flow.value?.answer(text) }

    fun confirm() = launch {
        val flow = _flow.value ?: return@launch
        flow.confirm()
        if (flow.state.value.saved) {
            _notice.value = "Saved. Google gets it at the phone's next sync."
            leave()
        }
    }

    /** Back to the list, a call under way dropped. */
    fun leave() {
        val running = work
        _flow.value = null
        _screen.value = Screen.Events
        refresh()
        running?.cancel()
    }

    fun noticeShown() {
        _notice.value = null
    }

    fun saveKey(key: String) {
        viewModelScope.launch { keys.save(key) }
    }

    fun removeKey() {
        viewModelScope.launch { keys.remove() }
    }

    private fun launch(block: suspend () -> Unit) {
        work = viewModelScope.launch { block() }
    }

    private companion object {
        val AHEAD: Duration = Duration.ofDays(60)

        /** Further back than any time zone: an all-day event's times are midnights UTC, so today's may be over there and not here. */
        val PAD: Duration = Duration.ofDays(1)
    }
}
