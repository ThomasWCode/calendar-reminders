package com.thomaswcode.calendarreminders.calendar

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentProviderResult
import android.content.ContentUris
import android.content.Context
import android.content.OperationApplicationException
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.RemoteException
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.thomaswcode.calendarreminders.reminders.Reminder
import java.time.Instant

/** Why a save didn't happen, or what it left. */
class SaveProblem(message: String) : Exception(message)

/** What a request needs of the calendar ([CalendarStore] on the phone, a stand-in in a test). */
interface ReminderStore {
    fun reminders(eventId: Long): List<ReminderRow>

    /** The series' rule for [seriesId], or null if it has none (or is gone). */
    fun rule(seriesId: Long): String?

    /** Whether [occurrence] is still where it was. */
    fun stillThere(occurrence: Occurrence): Boolean

    /** The rows of series [seriesId]'s occurrences changed on their own. */
    fun changedOccurrences(seriesId: Long): List<Long>

    /** The reminders of each of [eventIds] made [after], in one transaction. */
    fun save(eventIds: List<Long>, after: List<Reminder>)

    /**
     * One occurrence of series [seriesId] (the one starting at [begin]) given reminders of its own:
     * an exception, which the provider copies from the series, and its reminders made [after]. All
     * in one transaction, so a failure leaves no exception behind. Returns the exception's row.
     */
    fun saveOccurrence(seriesId: Long, begin: Instant, after: List<Reminder>): Long
}

/**
 * The phone's own copy of the calendars (Android's calendar provider), which the Google account's
 * sync keeps in step both ways: occurrences and reminders are read from it and reminders written
 * to it. Needs READ_CALENDAR, and WRITE_CALENDAR to save.
 */
class CalendarStore(context: Context) : ReminderStore {
    private val app = context.applicationContext
    private val resolver = app.contentResolver

    fun hasAccess(): Boolean = PERMISSIONS.all { ContextCompat.checkSelfPermission(app, it) == PackageManager.PERMISSION_GRANTED }

    /** The calendars shown on the phone, by id. */
    fun calendars(): Map<Long, CalendarInfo> = CalendarRows.calendars(
        query(
            CalendarContract.Calendars.CONTENT_URI,
            arrayOf("_id", "calendar_displayName", "calendar_color", "account_type", "account_name", "isPrimary", "calendar_access_level", "maxReminders", "allowedReminders"),
            "visible = 1",
        ),
    )

    /** The occurrences overlapping [from]..[to] in the calendars shown, in start order. */
    fun occurrences(from: Instant, to: Instant): List<Occurrence> {
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, from.toEpochMilli())
            ContentUris.appendId(it, to.toEpochMilli())
        }.build()
        val rows = query(
            uri,
            arrayOf("event_id", "calendar_id", "title", "begin", "end", "allDay", "eventTimezone", "rrule", "rdate", "original_id", "originalInstanceTime", "eventStatus"),
            "visible = 1",
        )
        return CalendarRows.occurrences(rows, calendars())
    }

    override fun reminders(eventId: Long): List<ReminderRow> =
        CalendarRows.reminders(query(CalendarContract.Reminders.CONTENT_URI, arrayOf("_id", "minutes", "method"), "event_id = ?", arrayOf(eventId.toString())))

    override fun rule(seriesId: Long): String? =
        query(CalendarContract.Events.CONTENT_URI, arrayOf("rrule"), "_id = ? AND deleted = 0", arrayOf(seriesId.toString())).firstOrNull()?.get("rrule")?.ifBlank { null }

    override fun stillThere(occurrence: Occurrence): Boolean =
        occurrences(occurrence.begin, occurrence.begin.plusMillis(1)).any(occurrence::sameAs)

    override fun changedOccurrences(seriesId: Long): List<Long> =
        query(CalendarContract.Events.CONTENT_URI, arrayOf("_id", "eventStatus"), "original_id = ? AND deleted = 0", arrayOf(seriesId.toString()))
            .filterNot { it["eventStatus"] == CalendarContract.Events.STATUS_CANCELED.toString() }
            .mapNotNull { it["_id"]?.toLongOrNull() }

    private fun exists(eventId: Long): Boolean =
        query(CalendarContract.Events.CONTENT_URI, arrayOf("_id"), "_id = ? AND deleted = 0", arrayOf(eventId.toString())).isNotEmpty()

    override fun save(eventIds: List<Long>, after: List<Reminder>) {
        val ops = eventIds.flatMap { eventId ->
            if (!exists(eventId)) throw SaveProblem("This event is no longer in the phone's calendar.")
            val (gone, added) = CalendarRows.diff(reminders(eventId), after)
            reminderOps(gone, added) { withValue(CalendarContract.Reminders.EVENT_ID, eventId) }
        }
        apply(ops)
        eventIds.forEach { check(it, after) }
    }

    override fun saveOccurrence(seriesId: Long, begin: Instant, after: List<Reminder>): Long {
        val row = query(CalendarContract.Events.CONTENT_URI, arrayOf("rrule", "_sync_id"), "_id = ? AND deleted = 0", arrayOf(seriesId.toString())).firstOrNull()
            ?: throw SaveProblem("This event is no longer in the phone's calendar.")
        // The provider finds a series' occurrences again by its sync id: one not synced yet loses all the others from view.
        if (row["_sync_id"].isNullOrBlank()) throw SaveProblem("This event hasn't been synced yet, so one occurrence can't be changed on its own. Try again after the phone's next sync, or ask for all occurrences.")
        // It makes no exception of a series without a rule.
        if (row["rrule"].isNullOrBlank()) throw SaveProblem("Android can't change just one occurrence of this event. Ask for all of them instead, or change it in Google Calendar.")
        val ops = ArrayList<ContentProviderOperation>()
        ops += ContentProviderOperation.newInsert(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_EXCEPTION_URI, seriesId))
            .withValue(CalendarContract.Events.ORIGINAL_INSTANCE_TIME, begin.toEpochMilli())
            .build()
        // The series' reminders come across with the copy.
        ops += ContentProviderOperation.newDelete(CalendarContract.Reminders.CONTENT_URI)
            .withSelection("event_id = ?", arrayOf("0"))
            .withSelectionBackReference(0, 0)
            .build()
        ops += reminderOps(emptyList(), after) { withValueBackReference(CalendarContract.Reminders.EVENT_ID, 0) }
        val made = apply(ops).first().uri ?: throw SaveProblem("The phone's calendar didn't say what it saved.")
        val id = ContentUris.parseId(made)
        check(id, after)
        return id
    }

    /** The provider's rows read back: anything but [after] is a failed save. */
    private fun check(eventId: Long, after: List<Reminder>) {
        if (reminders(eventId).map { it.reminder }.toSet() != after.toSet()) {
            throw SaveProblem("The phone's calendar kept something other than what was saved. Check the event in Google Calendar.")
        }
    }

    private fun reminderOps(
        gone: List<Long>, added: List<Reminder>, event: ContentProviderOperation.Builder.() -> Unit,
    ): List<ContentProviderOperation> =
        gone.map { ContentProviderOperation.newDelete(ContentUris.withAppendedId(CalendarContract.Reminders.CONTENT_URI, it)).build() } +
            added.map {
                ContentProviderOperation.newInsert(CalendarContract.Reminders.CONTENT_URI)
                    .withValue(CalendarContract.Reminders.MINUTES, it.minutes)
                    .withValue(CalendarContract.Reminders.METHOD, CalendarRows.code(it.method))
                    .apply(event)
                    .build()
            }

    private fun apply(ops: List<ContentProviderOperation>): Array<ContentProviderResult> = try {
        if (ops.isEmpty()) emptyArray() else resolver.applyBatch(CalendarContract.AUTHORITY, ArrayList(ops))
    } catch (e: OperationApplicationException) {
        throw SaveProblem("The phone's calendar refused the change, so nothing was saved.")
    } catch (e: RemoteException) {
        throw SaveProblem("The phone's calendar stopped answering. Check the event before trying again.")
    } catch (e: IllegalArgumentException) {
        throw SaveProblem("The phone's calendar refused the change, so nothing was saved.")
    }

    private fun query(uri: Uri, projection: Array<String>, selection: String?, args: Array<String>? = null): List<Row> =
        resolver.query(uri, projection, selection, args, null)?.use { it.rows() }.orEmpty()

    private fun Cursor.rows(): List<Row> {
        val names = columnNames
        val out = ArrayList<Row>(count)
        while (moveToNext()) {
            val row = HashMap<String, String?>(names.size)
            for (i in names.indices) row[names[i]] = if (isNull(i)) null else getString(i)
            out += row
        }
        return out
    }

    companion object {
        val PERMISSIONS = arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
    }
}
