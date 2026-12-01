package com.thomaswcode.calendarreminders.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thomaswcode.calendarreminders.calendar.CalendarStore
import com.thomaswcode.calendarreminders.calendar.Occurrence
import com.thomaswcode.calendarreminders.reminders.ReminderText
import com.thomaswcode.calendarreminders.spot.Spotted
import java.time.ZoneId

/** One event's page, opened from the button over Google Calendar: finishing it goes back there. */
class EventActivity : ComponentActivity() {
    private val model: AppViewModel by viewModels()

    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { match() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Over a rotation the model keeps what's found; a process started again has it to find.
        if (model.matched.value == Matched.Looking) start()
        setContent {
            AppTheme {
                val screen by model.screen.collectAsStateWithLifecycle()
                val notice by model.notice.collectAsStateWithLifecycle()
                val matched by model.matched.collectAsStateWithLifecycle()
                LaunchedEffect(notice) {
                    notice?.let {
                        Toast.makeText(this@EventActivity, it, Toast.LENGTH_LONG).show()
                        model.noticeShown()
                    }
                }
                LaunchedEffect(matched, screen) {
                    val found = matched
                    // Left the event's page (saved, or gone back): there's nothing else here.
                    if (screen == Screen.Events && found is Matched.Found && found.picked) finish()
                }
                when (screen) {
                    Screen.Request -> RequestScreen(model)
                    Screen.Settings -> {
                        BackHandler { model.leaveSettings() }
                        SettingsScreen(model)
                    }
                    Screen.Events -> Matching(matched)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        start()
    }

    private fun start() {
        if (CalendarStore(this).hasAccess()) match() else ask.launch(CalendarStore.PERMISSIONS)
    }

    private fun match() = model.match(spotted(intent))

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Matching(matched: Matched) {
        val zone = ZoneId.systemDefault()
        Scaffold(topBar = { TopAppBar(title = { Text("Calendar Reminders") }, navigationIcon = { TextButton(onClick = ::finish) { Text("Back") } }) }) { insets ->
            Column(Modifier.padding(insets)) {
                when (matched) {
                    Matched.Looking -> Centred { CircularProgressIndicator() }
                    is Matched.Found -> Choices(matched.events, zone)
                    Matched.NoAccess -> Message("The app has no access to your calendar.")
                    Matched.None -> Message("This event couldn't be found in the phone's calendar. Open the app to pick it from the list.")
                }
            }
        }
    }

    @Composable
    private fun Choices(events: List<Occurrence>, zone: ZoneId) {
        if (events.isEmpty()) return
        LazyColumn {
            item { Text("Which of these is it?", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(16.dp)) }
            items(events, key = { it.key }) {
                Column {
                    Text(ReminderText.day(it.startDate(zone)), modifier = Modifier.padding(start = 16.dp, top = 8.dp), style = MaterialTheme.typography.labelMedium)
                    EventRow(it, zone) { model.pickMatched(it) }
                }
            }
        }
    }

    @Composable
    private fun Message(text: String) = Centred {
        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(text)
            Button(onClick = {
                startActivity(Intent(this@EventActivity, MainActivity::class.java))
                finish()
            }) { Text("Open the app") }
        }
    }

    companion object {
        private const val TITLE = "title"
        private const val TIME = "time"
        private const val CALENDAR = "calendar"

        fun intent(context: Context, event: Spotted): Intent = Intent(context, EventActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(TITLE, event.title)
            .putExtra(TIME, event.time)
            .putExtra(CALENDAR, event.calendar.toTypedArray())

        private fun spotted(intent: Intent) = Spotted(
            intent.getStringExtra(TITLE).orEmpty(), intent.getStringExtra(TIME).orEmpty(), intent.getStringArrayExtra(CALENDAR).orEmpty().toList(),
        )
    }
}
