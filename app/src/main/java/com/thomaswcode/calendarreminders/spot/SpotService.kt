package com.thomaswcode.calendarreminders.spot

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import com.thomaswcode.calendarreminders.R
import com.thomaswcode.calendarreminders.ui.EventActivity

/**
 * Puts a button over Google Calendar's event screen. It hears of events from that app alone (its
 * config's packageNames), reads the event's title, time and calendar from that screen alone, and
 * only while the button shows looks every [CHECK_MS] at which app is in front, to take it down.
 */
class SpotService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private var button: ImageView? = null

    /** The event the screen shows, as last read: kept while it's scrolled away. */
    private var spotted: Spotted? = null

    private val check = object : Runnable {
        override fun run() {
            if (button == null) return
            look()
            if (button != null) main.postDelayed(this, CHECK_MS)
        }
    }

    /** An event may be open already, with nothing to come that says so. */
    override fun onServiceConnected() = look()

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = look()

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        hide()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        hide()
        super.onDestroy()
    }

    /** Shows the button if an event's screen is in front, else takes it down. Never throws: a service that crashes is switched off. */
    private fun look() {
        try {
            val root: AccessibilityNodeInfo? = rootInActiveWindow
            if (root == null || !EventScreen.isEvent(root)) {
                hide()
                return
            }
            EventScreen.read(root)?.let { spotted = it }
            if (spotted != null) show()
        } catch (e: RuntimeException) {
            Log.w(TAG, "The event screen couldn't be read (${e.javaClass.simpleName})")
            hide()
        }
    }

    private fun show() {
        if (button != null) return
        val density = resources.displayMetrics.density
        fun px(dp: Int) = (dp * density).toInt()
        val view = ImageView(this).apply {
            setImageResource(R.drawable.ic_bell)
            setBackgroundResource(R.drawable.spot_button)
            setPadding(px(16), px(16), px(16), px(16))
            contentDescription = getString(R.string.spot_button)
            alpha = ALPHA
            setOnClickListener { open() }
        }
        val params = WindowManager.LayoutParams(
            px(SIZE_DP), px(SIZE_DP), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            x = px(MARGIN_DP)
            // Above the Yes/No/Maybe bar.
            y = px(BOTTOM_DP)
            title = "Calendar Reminders button"
        }
        getSystemService(WindowManager::class.java).addView(view, params)
        button = view
        main.postDelayed(check, CHECK_MS)
    }

    private fun hide() {
        spotted = null
        main.removeCallbacks(check)
        button?.let { runCatching { getSystemService(WindowManager::class.java).removeView(it) } }
        button = null
    }

    private fun open() {
        val event = spotted ?: return
        hide()
        startActivity(EventActivity.intent(this, event))
    }

    companion object {
        private const val TAG = "CalendarReminders"
        private const val CHECK_MS = 400L
        private const val ALPHA = 0.6f
        private const val SIZE_DP = 56
        private const val MARGIN_DP = 16
        private const val BOTTOM_DP = 88

        /** Whether it's switched on in Android's accessibility settings. */
        fun enabled(context: Context): Boolean {
            val on = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            return on.split(':').any { ComponentName.unflattenFromString(it) == ComponentName(context, SpotService::class.java) }
        }
    }
}
