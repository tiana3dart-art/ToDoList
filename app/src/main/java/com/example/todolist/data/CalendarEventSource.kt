package com.example.todolist.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.provider.CalendarContract
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

data class CalendarEvent(
    val key: String,
    val title: String,
    val dateTime: LocalDateTime,
    val note: String? = null,
    val reminderMinutes: Int? = null,
    val recurring: Boolean = false
)

/** One calendar as it is registered on the device, with how many entries it contributes. */
data class CalendarBucket(
    val name: String,
    val accountType: String,
    val visible: Boolean,
    val events: Int,
    val total: Int = 0
)

/** Everything the calendar provider exposes, used by the long-press diagnostics dialog. */
data class CalendarSummary(
    val calendars: List<CalendarBucket> = emptyList(),
    val eventsInWindow: Int = 0,
    val remindersInWindow: Int = 0,
    val rowsTotal: Int = 0,
    val rowsBefore: Int = 0,
    val rowsAfter: Int = 0,
    val rowsDeleted: Int = 0,
    val rowsWithoutStart: Int = 0,
    val rowsWithAlarm: Int = 0,
    val rowsRecurring: Int = 0,
    val reminderRows: Int = 0
)

class CalendarEventSource(private val context: Context) {

    fun hasPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * Reads calendar entries in the given window. [CalendarContract.Instances] only returns entries
     * that have an end time, so Google Calendar reminders (start without end) are read straight from
     * the events table and merged in.
     */
    fun readEvents(startMillis: Long, endMillis: Long): List<CalendarEvent> {
        if (!hasPermission()) return emptyList()

        val events = LinkedHashMap<String, CalendarEvent>()
        readInstances(startMillis, endMillis).forEach { events[it.key] = it }
        readRawEvents(startMillis, endMillis).forEach { events.putIfAbsent(it.key, it) }
        if (events.isEmpty()) return emptyList()

        val eventIds = events.keys.mapNotNull { it.substringBefore(':').toLongOrNull() }.distinct()
        val reminders = readReminderMinutes(eventIds)
        val recurring = readRecurringEventIds(eventIds)
        return events.values
            .map { event ->
                val eventId = event.key.substringBefore(':').toLongOrNull()
                event.copy(
                    reminderMinutes = eventId?.let { reminders[it] },
                    recurring = eventId != null && eventId in recurring
                )
            }
            .sortedBy { it.dateTime }
    }

    /** Ids of the events that repeat, so every occurrence can become its own task. */
    private fun readRecurringEventIds(eventIds: List<Long>): Set<Long> {
        if (eventIds.isEmpty()) return emptySet()
        val result = mutableSetOf<Long>()
        eventIds.chunked(MAX_QUERY_ARGS).forEach { chunk ->
            val placeholders = chunk.joinToString(",") { "?" }
            try {
                context.contentResolver.query(
                    CalendarContract.Events.CONTENT_URI,
                    arrayOf(CalendarContract.Events._ID, CalendarContract.Events.RRULE),
                    "${CalendarContract.Events._ID} IN ($placeholders)",
                    chunk.map { it.toString() }.toTypedArray(),
                    null
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        if (!cursor.isNull(1) && cursor.getString(1).orEmpty().isNotEmpty()) {
                            result += cursor.getLong(0)
                        }
                    }
                }
            } catch (e: SecurityException) {
                return result
            } catch (e: IllegalArgumentException) {
                return result
            }
        }
        return result
    }

    /**
     * Lists every calendar the device knows about and how many entries in the window come from each,
     * so the refresh button can explain what it actually sees. Google Calendar "Reminders" only show
     * up here if the CalendarProvider exposes them to other apps.
     */
    fun summarize(startMillis: Long, endMillis: Long): CalendarSummary {
        if (!hasPermission()) return CalendarSummary()

        val eventsPerCalendar = mutableMapOf<String, Int>()
        val noEndPerCalendar = mutableMapOf<String, Int>()
        val totalsPerCalendar = mutableMapOf<String, Int>()
        var eventsInWindow = 0
        var remindersInWindow = 0
        var rowsTotal = 0
        var rowsBefore = 0
        var rowsAfter = 0
        var rowsDeleted = 0
        var rowsWithoutStart = 0
        var rowsWithAlarm = 0
        var rowsRecurring = 0

        // Scan the whole events table (not just the window) so the dialog can tell "nothing
        // exists" apart from "everything exists outside the synced window".
        val eventsProjection = arrayOf(
            CalendarContract.Events.CALENDAR_DISPLAY_NAME,
            CalendarContract.Events.DTSTART,
            CalendarContract.Events.DTEND,
            CalendarContract.Events.DELETED,
            CalendarContract.Events.HAS_ALARM,
            CalendarContract.Events.RRULE
        )
        try {
            context.contentResolver.query(
                CalendarContract.Events.CONTENT_URI,
                eventsProjection,
                null,
                null,
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    rowsTotal++
                    val name = cursor.getString(0) ?: UNKNOWN_CALENDAR
                    val deleted = !cursor.isNull(3) && cursor.getInt(3) == 1
                    if (deleted) {
                        rowsDeleted++
                        continue
                    }
                    val recurring = !cursor.isNull(5) && cursor.getString(5).orEmpty().isNotEmpty()
                    if (recurring) rowsRecurring++
                    if (cursor.isNull(4).not() && cursor.getInt(4) == 1) rowsWithAlarm++
                    totalsPerCalendar[name] = (totalsPerCalendar[name] ?: 0) + 1
                    if (cursor.isNull(1)) {
                        rowsWithoutStart++
                        continue
                    }
                    val start = cursor.getLong(1)
                    if (start < startMillis) {
                        rowsBefore++
                        continue
                    }
                    if (start > endMillis) {
                        rowsAfter++
                        continue
                    }
                    // Entries without an end time never show up in Instances, so they are counted
                    // here and merged with the instance list below. Repeating series are excluded
                    // because their occurrences already come from the Instances table.
                    if (cursor.isNull(2) && !recurring) {
                        noEndPerCalendar[name] = (noEndPerCalendar[name] ?: 0) + 1
                        remindersInWindow++
                    }
                }
            }
        } catch (e: SecurityException) {
            return CalendarSummary()
        } catch (e: IllegalArgumentException) {
            return CalendarSummary()
        }

        // Recurring series keep their original (old) DTSTART, so their instances inside the window
        // are only visible through the Instances table.
        val instanceUri = CalendarContract.Instances.CONTENT_URI.buildUpon()
            .appendPath(startMillis.toString())
            .appendPath(endMillis.toString())
            .build()
        try {
            context.contentResolver.query(
                instanceUri,
                arrayOf(CalendarContract.Instances.CALENDAR_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val name = cursor.getString(0) ?: UNKNOWN_CALENDAR
                    eventsPerCalendar[name] = (eventsPerCalendar[name] ?: 0) + 1
                }
            }
        } catch (e: SecurityException) {
            return CalendarSummary()
        } catch (e: IllegalArgumentException) {
            return CalendarSummary()
        }

        noEndPerCalendar.forEach { (name, count) ->
            eventsPerCalendar[name] = (eventsPerCalendar[name] ?: 0) + count
        }
        eventsInWindow = eventsPerCalendar.values.sum()

        val reminderRows = countRows(CalendarContract.Reminders.CONTENT_URI)

        val calendars = mutableMapOf<String, CalendarBucket>()
        val calendarProjection = arrayOf(
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_TYPE,
            CalendarContract.Calendars.VISIBLE
        )
        try {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                calendarProjection,
                null,
                null,
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val name = cursor.getString(0) ?: UNKNOWN_CALENDAR
                    val accountType = cursor.getString(1) ?: "?"
                    val visible = cursor.getInt(2) == 1
                    val previous = calendars[name]
                    calendars[name] = CalendarBucket(
                        name = name,
                        accountType = previous?.accountType ?: accountType,
                        visible = previous?.visible ?: visible,
                        events = eventsPerCalendar[name] ?: 0,
                        total = totalsPerCalendar[name] ?: 0
                    )
                }
            }
        } catch (e: SecurityException) {
            return CalendarSummary()
        } catch (e: IllegalArgumentException) {
            return CalendarSummary()
        }

        eventsPerCalendar.forEach { (name, count) ->
            if (!calendars.containsKey(name)) {
                calendars[name] = CalendarBucket(name, "?", true, count, totalsPerCalendar[name] ?: 0)
            }
        }

        return CalendarSummary(
            calendars = calendars.values.sortedWith(
                compareByDescending<CalendarBucket> { it.events }.thenBy { it.name.lowercase() }
            ),
            eventsInWindow = eventsInWindow,
            remindersInWindow = remindersInWindow,
            rowsTotal = rowsTotal,
            rowsBefore = rowsBefore,
            rowsAfter = rowsAfter,
            rowsDeleted = rowsDeleted,
            rowsWithoutStart = rowsWithoutStart,
            rowsWithAlarm = rowsWithAlarm,
            rowsRecurring = rowsRecurring,
            reminderRows = reminderRows
        )
    }

    private fun countRows(uri: Uri): Int {
        return try {
            context.contentResolver.query(uri, arrayOf(BASE_ID), null, null, null)?.use { it.count } ?: 0
        } catch (e: SecurityException) {
            0
        } catch (e: IllegalArgumentException) {
            0
        }
    }

    /** Earliest notification reminder set on the event itself, if the user configured one. */
    private fun readReminderMinutes(eventIds: List<Long>): Map<Long, Int> {
        if (eventIds.isEmpty()) return emptyMap()
        val result = mutableMapOf<Long, Int>()
        eventIds.distinct().chunked(MAX_QUERY_ARGS).forEach { chunk ->
            readReminderMinutesChunk(chunk, result)
        }
        return result
    }

    private fun readReminderMinutesChunk(eventIds: List<Long>, result: MutableMap<Long, Int>) {
        val placeholders = eventIds.joinToString(",") { "?" }
        val projection = arrayOf(
            CalendarContract.Reminders.EVENT_ID,
            CalendarContract.Reminders.MINUTES
        )
        try {
            context.contentResolver.query(
                CalendarContract.Reminders.CONTENT_URI,
                projection,
                "${CalendarContract.Reminders.EVENT_ID} IN ($placeholders)",
                eventIds.map { it.toString() }.toTypedArray(),
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val minutes = cursor.getInt(1)
                    if (minutes in 0..MAX_REMINDER_MINUTES) {
                        result[id] = minOf(result[id] ?: Int.MAX_VALUE, minutes)
                    }
                }
            }
        } catch (e: SecurityException) {
            return
        } catch (e: IllegalArgumentException) {
            return
        }
    }

    private fun readInstances(startMillis: Long, endMillis: Long): List<CalendarEvent> {
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
            .appendPath(startMillis.toString())
            .appendPath(endMillis.toString())
            .build()
        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.DESCRIPTION
        )
        return query(uri, projection, null, null, "${CalendarContract.Instances.BEGIN} ASC") { cursor ->
            CalendarEvent(
                key = "${cursor.getLong(0)}:${cursor.getLong(1)}",
                title = cursor.getString(2)?.takeIf { it.isNotBlank() } ?: NO_TITLE,
                dateTime = toDateTime(cursor.getLong(1)),
                note = cleanDescription(cursor.getString(3))
            )
        }
    }

    private fun readRawEvents(startMillis: Long, endMillis: Long): List<CalendarEvent> {
        val projection = arrayOf(
            CalendarContract.Events._ID,
            CalendarContract.Events.DTSTART,
            CalendarContract.Events.TITLE,
            CalendarContract.Events.DESCRIPTION
        )
        val selection = "${CalendarContract.Events.DELETED} = 0 AND " +
            "${CalendarContract.Events.DTSTART} IS NOT NULL AND " +
            "${CalendarContract.Events.DTSTART} >= ? AND ${CalendarContract.Events.DTSTART} <= ?"
        val args = arrayOf(startMillis.toString(), endMillis.toString())
        return query(
            CalendarContract.Events.CONTENT_URI,
            projection,
            selection,
            args,
            "${CalendarContract.Events.DTSTART} ASC"
        ) { cursor ->
            CalendarEvent(
                key = "${cursor.getLong(0)}:${cursor.getLong(1)}",
                title = cursor.getString(2)?.takeIf { it.isNotBlank() } ?: NO_TITLE,
                dateTime = toDateTime(cursor.getLong(1)),
                note = cleanDescription(cursor.getString(3))
            )
        }
    }

    private fun query(
        uri: Uri,
        projection: Array<String>,
        selection: String?,
        args: Array<String>?,
        sortOrder: String?,
        map: (Cursor) -> CalendarEvent
    ): List<CalendarEvent> {
        val result = mutableListOf<CalendarEvent>()
        try {
            context.contentResolver.query(
                uri,
                projection,
                selection,
                args,
                sortOrder
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    result += map(cursor)
                }
            }
        } catch (e: SecurityException) {
            return emptyList()
        } catch (e: IllegalArgumentException) {
            return emptyList()
        }
        return result
    }

    private fun toDateTime(millis: Long): LocalDateTime = Instant.ofEpochMilli(millis)
        .atZone(ZoneId.systemDefault())
        .toLocalDateTime()
        .withSecond(0)
        .withNano(0)

    /** Google Calendar descriptions may contain html, so tags and basic entities are stripped. */
    private fun cleanDescription(raw: String?): String? {
        val text = raw
            ?.replace(HTML_TAG, " ")
            ?.replace("&nbsp;", " ")
            ?.replace("&amp;", "&")
            ?.replace("&lt;", "<")
            ?.replace("&gt;", ">")
            ?.replace("&quot;", "\"")
            ?.replace("&#39;", "'")
            ?.replace(WHITESPACE, " ")
            ?.trim()
        return text?.takeIf { it.isNotEmpty() }
    }

    private companion object {
        const val NO_TITLE = "(No title)"
        const val UNKNOWN_CALENDAR = "(без названия)"
        const val BASE_ID = "_id"
        const val MAX_REMINDER_MINUTES = 60 * 24 * 7
        const val MAX_QUERY_ARGS = 500
        val HTML_TAG = Regex("<[^>]*>")
        val WHITESPACE = Regex("\\s+")
    }
}
