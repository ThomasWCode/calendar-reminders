package com.thomaswcode.calendarreminders.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thomaswcode.calendarreminders.reminders.Asked
import com.thomaswcode.calendarreminders.reminders.Proposal
import com.thomaswcode.calendarreminders.reminders.Reminder
import com.thomaswcode.calendarreminders.reminders.ReminderText
import com.thomaswcode.calendarreminders.reminders.RequestState
import java.time.ZoneId

/** One event: its details, the request, and the preview of what it would change. */
@Composable
fun RequestScreen(model: AppViewModel) {
    val flow by model.flow.collectAsStateWithLifecycle()
    val now = flow ?: return
    val state by now.state.collectAsStateWithLifecycle()
    val proposal = state.proposal
    if (proposal != null) {
        BackHandler { if (!state.busy) now.edit() }
        Preview(state, proposal, onConfirm = { model.confirm() }, onEdit = now::edit)
    } else {
        BackHandler { model.leave() }
        Request(
            state,
            onType = now::type,
            onSend = { model.send() },
            onAnswer = { model.answer(it) },
            onSettings = { model.open(Screen.Settings) },
            onBack = model::leave,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Page(title: String, onBack: () -> Unit, backEnabled: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    Scaffold(topBar = { TopAppBar(title = { Text(title) }, navigationIcon = { TextButton(onClick = onBack, enabled = backEnabled) { Text("Back") } }) }) { insets ->
        Column(
            Modifier.padding(insets).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = content,
        )
    }
}

@Composable
private fun Request(state: RequestState, onType: (String) -> Unit, onSend: () -> Unit, onAnswer: (String) -> Unit, onSettings: () -> Unit, onBack: () -> Unit) {
    val zone = ZoneId.systemDefault()
    val occurrence = state.occurrence
    Page("Reminders", onBack) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Dot(occurrence)
            Text(occurrence.title.ifBlank { "(No title)" }, style = MaterialTheme.typography.titleLarge)
        }
        Column {
            Text(When.full(occurrence, zone))
            state.repeats?.let { Text("Repeats" + if (it == "repeats") "" else " $it") }
            Text(occurrence.calendar.name, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Heading("Reminders now")
            val reminders = state.reminders
            when {
                reminders == null -> Text("Reading…")
                reminders.isEmpty() -> Text("None")
                else -> reminders.forEach { Text("• " + ReminderText.describe(it, occurrence, zone)) }
            }
        }
        OutlinedTextField(
            value = state.text,
            onValueChange = onType,
            label = { Text("What reminders do you want?") },
            placeholder = { Text("popup 9am the day before and an email a week before") },
            minLines = 3,
            enabled = !state.busy,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Button(onClick = onSend, enabled = !state.busy && state.text.isNotBlank()) { Text("Ask Claude") }
            if (state.busy) CircularProgressIndicator(Modifier.size(24.dp))
        }
        state.asked?.let { Question(it, enabled = !state.busy, onAnswer) }
        Problem(state.error)
        if (state.needsKey) OutlinedButton(onClick = onSettings) { Text("Open Settings") }
    }
}

/** Claude's question, its suggested answers as buttons, and a box for another. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Question(asked: Asked, enabled: Boolean, onAnswer: (String) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(asked.text, style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                asked.options.forEach { OutlinedButton(onClick = { onAnswer(it) }, enabled = enabled) { Text(it) } }
            }
            var own by rememberSaveable(asked.text) { mutableStateOf("") }
            OutlinedTextField(value = own, onValueChange = { own = it }, label = { Text("Or answer in your own words") }, enabled = enabled, modifier = Modifier.fillMaxWidth())
            Button(onClick = { onAnswer(own) }, enabled = enabled && own.isNotBlank()) { Text("Answer") }
        }
    }
}

@Composable
private fun Preview(state: RequestState, proposal: Proposal, onConfirm: () -> Unit, onEdit: () -> Unit) {
    val zone = ZoneId.systemDefault()
    val plan = proposal.plan
    Page("Check the change", onEdit, backEnabled = !state.busy) {
        Column {
            Text(state.occurrence.title.ifBlank { "(No title)" }, style = MaterialTheme.typography.titleLarge)
            Text(When.full(state.occurrence, zone))
        }
        if (proposal.summary.isNotEmpty()) Text(proposal.summary)
        proposal.scopeText?.let {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Changes", style = MaterialTheme.typography.labelMedium)
                    Text(it, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        Listed("Now", plan.before, state, zone, gone = plan.removed.toSet())
        Listed("After", plan.after, state, zone, added = plan.added.toSet())
        plan.warnings.forEach { Text("Note: $it", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        plan.problems.forEach { Problem(it) }
        Problem(state.error)
        if (plan.problems.isEmpty() && !proposal.changes) Text("This is what the event has already, so there's nothing to save.")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Button(onClick = onConfirm, enabled = !state.busy && plan.problems.isEmpty() && proposal.changes) { Text("Confirm") }
            OutlinedButton(onClick = onEdit, enabled = !state.busy) { Text("Edit") }
            if (state.busy) CircularProgressIndicator(Modifier.size(24.dp))
        }
    }
}

@Composable
private fun Listed(title: String, reminders: List<Reminder>, state: RequestState, zone: ZoneId, gone: Set<Reminder> = emptySet(), added: Set<Reminder> = emptySet()) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Heading(title)
        if (reminders.isEmpty()) Text("None")
        reminders.forEach {
            val text = ReminderText.describe(it, state.occurrence, zone)
            when (it) {
                in gone -> Text("− $text (removed)", textDecoration = TextDecoration.LineThrough, color = MaterialTheme.colorScheme.error)
                in added -> Text("+ $text (new)", color = MaterialTheme.colorScheme.primary)
                else -> Text("• $text")
            }
        }
    }
}

@Composable
private fun Heading(text: String) = Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })

@Composable
private fun Problem(text: String?) {
    if (text != null) Text(text, color = MaterialTheme.colorScheme.error)
}
