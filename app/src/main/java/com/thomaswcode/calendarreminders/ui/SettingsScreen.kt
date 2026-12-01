package com.thomaswcode.calendarreminders.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thomaswcode.calendarreminders.spot.SpotService

/** The API key, entered once. What's typed isn't kept over a rotation, so it never sits in saved state. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(model: AppViewModel) {
    val saved by model.keySaved.collectAsStateWithLifecycle(false)
    var typed by remember { mutableStateOf("") }
    Scaffold(topBar = { TopAppBar(title = { Text("Settings") }, navigationIcon = { TextButton(onClick = model::leaveSettings) { Text("Back") } }) }) { insets ->
        Column(
            Modifier.padding(insets).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Anthropic API key", style = MaterialTheme.typography.titleMedium)
            Text(if (saved) "A key is saved, encrypted on this phone." else "No key yet. Use one made for this app, with a monthly spend limit, from the Anthropic Console.")
            OutlinedTextField(
                value = typed,
                onValueChange = { typed = it },
                label = { Text(if (saved) "New key" else "Key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done, autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        model.saveKey(typed)
                        typed = ""
                    },
                    enabled = typed.isNotBlank(),
                ) { Text("Save") }
                if (saved) TextButton(onClick = model::removeKey) { Text("Remove the key") }
            }
            Text(
                "Each request sends Claude the event's title, times and reminders, and what you type. Nothing else from your calendar.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider()
            SpotButton()
        }
    }
}

/** Whether the button over Google Calendar is on, and the way to it. */
@Composable
private fun SpotButton() {
    val context = LocalContext.current
    var on by remember { mutableStateOf(SpotService.enabled(context)) }
    LifecycleResumeEffect(Unit) {
        on = SpotService.enabled(context)
        onPauseOrDispose {}
    }
    Text("Button in Google Calendar", style = MaterialTheme.typography.titleMedium)
    Text(
        if (on) {
            "On: open an event in Google Calendar and tap the bell."
        } else {
            "Off. Switch on \"Calendar Reminders button\" under Accessibility, Installed apps. If Android calls it a restricted setting, open this app's info, choose the menu, then \"Allow restricted settings\", and try again."
        },
    )
    Button(onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) { Text("Open accessibility settings") }
}
