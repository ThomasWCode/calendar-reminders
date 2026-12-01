package com.thomaswcode.calendarreminders.debug

import android.app.Activity
import android.os.Bundle
import android.util.Log
import com.thomaswcode.calendarreminders.data.KeyStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Set-up from a PC, in debug builds only. `key-import`: the API key in `files/key.txt` (pushed with
 * run-as) moved into encrypted settings, the file deleted whatever happens. Never logs the key.
 */
class CommandActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = applicationContext
        when (val cmd = intent.getStringExtra("cmd")) {
            "key-import" -> CoroutineScope(Dispatchers.IO).launch {
                val file = app.filesDir.resolve("key.txt")
                try {
                    KeyStorage(app).save(file.readText())
                    Log.i(TAG, "key-import: done")
                } catch (e: Exception) {
                    Log.w(TAG, "key-import: failed (${e.javaClass.simpleName})")
                } finally {
                    file.delete()
                }
            }
            else -> Log.w(TAG, "Unknown command: $cmd")
        }
        finish()
    }

    private companion object {
        const val TAG = "CalendarReminders"
    }
}
