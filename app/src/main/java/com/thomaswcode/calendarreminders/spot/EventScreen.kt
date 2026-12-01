package com.thomaswcode.calendarreminders.spot

import android.view.accessibility.AccessibilityNodeInfo

/** Reads Google Calendar's event screen: which event it shows, if it is one. */
object EventScreen {
    const val PACKAGE = "com.google.android.calendar"
    private const val ID = "$PACKAGE:id/"

    private const val ROW = "Calendar Name"

    /** How far above a row's first line its description is looked for. */
    private const val UP = 3

    /** Whether [root] is an event's screen: its close and edit buttons, or its title and time. */
    fun isEvent(root: AccessibilityNodeInfo): Boolean =
        root.packageName == PACKAGE && node(root, "cancel") != null && (node(root, "info_action_edit") != null || node(root, "time") != null)

    /** The event [root] shows; null where its words aren't there (still loading, or scrolled away). */
    fun read(root: AccessibilityNodeInfo): Spotted? {
        if (!isEvent(root)) return null
        val title = node(root, "title")?.text?.toString() ?: return null
        val time = node(root, "time")?.text?.toString() ?: return null
        return Spotted(title, time, calendar(root))
    }

    /** "Calendar Name\nMy calendar\naccount" (no account for a calendar subscribed to): its row's description, without its first line. */
    private fun calendar(root: AccessibilityNodeInfo): List<String> {
        val rows = root.findAccessibilityNodeInfosByViewId(ID + "first_line_text").orEmpty()
        return rows.firstNotNullOfOrNull { line ->
            val lines = generateSequence(line.parent) { it.parent }.take(UP).firstNotNullOfOrNull { it.contentDescription }?.toString()?.lines().orEmpty()
            lines.drop(1).takeIf { lines.size >= 2 && (lines.first() == ROW || lines.any { l -> '@' in l }) }
        }.orEmpty()
    }

    private fun node(root: AccessibilityNodeInfo, id: String): AccessibilityNodeInfo? = root.findAccessibilityNodeInfosByViewId(ID + id)?.firstOrNull()
}
