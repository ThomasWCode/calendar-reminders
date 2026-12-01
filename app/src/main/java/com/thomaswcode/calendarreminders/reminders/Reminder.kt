package com.thomaswcode.calendarreminders.reminders

/** How a reminder reaches you. */
enum class Method { Popup, Email }

/**
 * One reminder: [minutes] before the event starts. Before midnight at the start of the day for an
 * all-day event, where a negative number is a time on the day itself (-540 is 9am).
 */
data class Reminder(val method: Method, val minutes: Int)
