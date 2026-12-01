package com.thomaswcode.calendarreminders.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thomaswcode.calendarreminders.calendar.Occurrence
import com.thomaswcode.calendarreminders.reminders.ReminderText
import java.time.ZoneId

/** The upcoming events, searchable: the first screen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventsScreen(model: AppViewModel, onGrant: () -> Unit) {
    val state by model.events.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(notice) {
        notice?.let {
            snackbar.showSnackbar(it)
            model.noticeShown()
        }
    }
    Scaffold(
        topBar = { TopAppBar(title = { Text("Calendar Reminders") }, actions = { TextButton(onClick = { model.open(Screen.Settings) }) { Text("Settings") } }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { insets ->
        Column(Modifier.padding(insets).fillMaxSize()) {
            when {
                !state.access -> NoAccess(onGrant)
                state.loading -> Centred { CircularProgressIndicator() }
                else -> Events(state, model)
            }
        }
    }
}

@Composable
private fun NoAccess(onGrant: () -> Unit) = Centred {
    Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("The app needs access to your calendar, to read your events and save the reminders you confirm.", style = MaterialTheme.typography.bodyLarge)
        Button(onClick = onGrant) { Text("Give access") }
    }
}

@Composable
private fun Events(state: EventsState, model: AppViewModel) {
    OutlinedTextField(
        value = state.query,
        onValueChange = model::search,
        label = { Text("Search the next 60 days") },
        singleLine = true,
        trailingIcon = { if (state.query.isNotEmpty()) TextButton(onClick = { model.search("") }) { Text("Clear") } },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    )
    val zone = ZoneId.systemDefault()
    val shown = state.shown
    if (shown.isEmpty()) {
        Centred { Text(if (state.query.isBlank()) "No events in the next 60 days." else "No event's title matches.", style = MaterialTheme.typography.bodyLarge) }
        return
    }
    val days = remember(shown, zone) { shown.groupBy { it.startDate(zone) }.toSortedMap() }
    LazyColumn(Modifier.fillMaxSize()) {
        days.forEach { (day, events) ->
            item(key = day.toString()) {
                Text(
                    ReminderText.day(day),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp).semantics { heading() },
                )
            }
            items(events, key = { it.key }) { EventRow(it, zone) { model.pick(it) } }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun EventRow(occurrence: Occurrence, zone: ZoneId, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Dot(occurrence)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(occurrence.title.ifBlank { "(No title)" }, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(When.short(occurrence, zone), if (occurrence.recurring) "repeats" else null).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The calendar's colour. */
@Composable
fun Dot(occurrence: Occurrence) = Box(Modifier.size(12.dp).clip(CircleShape).background(Color(occurrence.calendar.color or (0xFF shl 24))))

@Composable
fun Centred(content: @Composable () -> Unit) = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
