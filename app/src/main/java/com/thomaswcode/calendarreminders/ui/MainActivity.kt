package com.thomaswcode.calendarreminders.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thomaswcode.calendarreminders.calendar.CalendarStore

class MainActivity : ComponentActivity() {
    private val model: AppViewModel by viewModels()

    /** Whether the permission has been asked for: refused for good, the way to it is Android's settings. */
    private var asked = false

    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { model.refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        asked = savedInstanceState?.getBoolean(ASKED) ?: false
        setContent {
            AppTheme {
                val screen by model.screen.collectAsStateWithLifecycle()
                val events by model.events.collectAsStateWithLifecycle()
                if (!events.access) LaunchedEffect(Unit) { askOnce() }
                when (screen) {
                    Screen.Events -> EventsScreen(model, onGrant = ::grant)
                    Screen.Settings -> {
                        BackHandler { model.leaveSettings() }
                        SettingsScreen(model)
                    }
                    Screen.Request -> RequestScreen(model)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        model.refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(ASKED, asked)
    }

    private fun askOnce() {
        if (asked) return
        asked = true
        ask.launch(CalendarStore.PERMISSIONS)
    }

    private fun grant() {
        if (asked && CalendarStore.PERMISSIONS.none { shouldShowRequestPermissionRationale(it) }) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        } else {
            asked = true
            ask.launch(CalendarStore.PERMISSIONS)
        }
    }

    private companion object {
        const val ASKED = "asked"
    }
}
