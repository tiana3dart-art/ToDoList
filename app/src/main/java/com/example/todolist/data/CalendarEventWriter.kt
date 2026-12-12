package com.example.todolist.data

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Writes tasks into the calendar chosen by the user. The completion state is stored in the event
 * title with [COMPLETED_MARK], because CalendarProvider has no notion of a finished event.
 */
class CalendarEventWriter(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun hasPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED &&
            context.checkSelfPermission(Manifest.permission.WRITE_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    /** Inserts the task into the target calendar and returns the new task key, or null on failure. */
    fun insertEvent(task: Task): String? {
        val calendar = writableCalendar() ?: return null
        val startMillis = toMillis(task.eventDateTime)
        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calendar.id)
            put(CalendarContract.Events.DTSTART, startMillis)
            put(
                CalendarContract.Events.DTEND,
                toMillis(task.eventDateTime.plusMinutes(DEFAULT_DURATION_MINUTES))
            )
            put(CalendarContract.Events.TITLE, eventTitle(task))
            put(CalendarContract.Events.DESCRIPTION, task.note)
            put(CalendarContract.Events.EVENT_TIMEZONE, ZoneId.systemDefault().id)
            put(CalendarContract.Events.HAS_ALARM, if (task.reminderMinutes != null) 1 else 0)
        }
        return runCatching {
            val uri = context.contentResolver.insert(
                syncAdapterUri(CalendarContract.Events.CONTENT_URI, calendar),
                values
            ) ?: return null
            val eventId = ContentUris.parseId(uri)
            writeReminder(eventId, task.reminderMinutes, calendar)
            keyOf(eventId, startMillis)
        }.getOrNull()
    }

    /** Updates an existing event and returns its (possibly changed) task key. */
    fun updateEvent(eventId: Long, task: Task): String? {
        val calendar = writableCalendar() ?: return null
        val startMillis = toMillis(task.eventDateTime)
        val values = ContentValues().apply {
            put(CalendarContract.Events.DTSTART, startMillis)
            put(
                CalendarContract.Events.DTEND,
                toMillis(task.eventDateTime.plusMinutes(DEFAULT_DURATION_MINUTES))
            )
            put(CalendarContract.Events.TITLE, eventTitle(task))
            put(CalendarContract.Events.DESCRIPTION, task.note)
            put(CalendarContract.Events.EVENT_TIMEZONE, ZoneId.systemDefault().id)
            put(CalendarContract.Events.HAS_ALARM, if (task.reminderMinutes != null) 1 else 0)
        }
        return runCatching {
            val uri = ContentUris.withAppendedId(
                syncAdapterUri(CalendarContract.Events.CONTENT_URI, calendar),
                eventId
            )
            val updated = context.contentResolver.update(uri, values, null, null)
            if (updated == 0) return null
            writeReminder(eventId, task.reminderMinutes, calendar)
            keyOf(eventId, startMillis)
        }.getOrNull()
    }

    fun deleteEvent(eventId: Long): Boolean {
        val calendar = writableCalendar() ?: return false
        return runCatching {
            val uri = ContentUris.withAppendedId(
                syncAdapterUri(CalendarContract.Events.CONTENT_URI, calendar),
                eventId
            )
            context.contentResolver.delete(uri, null, null) > 0
        }.getOrDefault(false)
    }

    private fun writeReminder(eventId: Long, minutes: Int?, calendar: WritableCalendar) {
        val uri = syncAdapterUri(CalendarContract.Reminders.CONTENT_URI, calendar)
        context.contentResolver.delete(
            uri,
            "${CalendarContract.Reminders.EVENT_ID} = ?",
            arrayOf(eventId.toString())
        )
        if (minutes == null) return
        val values = ContentValues().apply {
            put(CalendarContract.Reminders.EVENT_ID, eventId)
            put(CalendarContract.Reminders.MINUTES, minutes)
            put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
        }
        context.contentResolver.insert(uri, values)
    }

    private fun writableCalendar(): WritableCalendar? {
        if (!hasPermission()) return null

        val cachedId = prefs.getLong(KEY_CALENDAR_ID, NO_ID)
        val cachedName = prefs.getString(KEY_ACCOUNT_NAME, null)
        val cachedType = prefs.getString(KEY_ACCOUNT_TYPE, null)
        if (cachedId > 0 && cachedName != null && cachedType != null) {
            return WritableCalendar(cachedId, cachedName, cachedType)
        }

        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.ACCOUNT_TYPE
        )
        val selection = "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ? AND " +
            "${CalendarContract.Calendars.VISIBLE} = 1 AND ${CalendarContract.Calendars.DELETED} = 0"
        val args = arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString())
        val sort = "${CalendarContract.Calendars.IS_PRIMARY} DESC, " +
            "${CalendarContract.Calendars._ID} ASC"

        val calendar = runCatching {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                selection,
                args,
                sort
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val accountName = cursor.getString(1) ?: return@use null
                val accountType = cursor.getString(2) ?: return@use null
                WritableCalendar(cursor.getLong(0), accountName, accountType)
            }
        }.getOrNull() ?: return null

        prefs.edit()
            .putLong(KEY_CALENDAR_ID, calendar.id)
            .putString(KEY_ACCOUNT_NAME, calendar.accountName)
            .putString(KEY_ACCOUNT_TYPE, calendar.accountType)
            .apply()
        return calendar
    }

    private fun syncAdapterUri(uri: Uri, calendar: WritableCalendar): Uri = uri.buildUpon()
        .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
        .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, calendar.accountName)
        .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE, calendar.accountType)
        .build()

    private fun eventTitle(task: Task): String =
        if (task.completed) COMPLETED_MARK + task.title else task.title

    private fun toMillis(dateTime: LocalDateTime): Long =
        dateTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun keyOf(eventId: Long, startMillis: Long): String = "$eventId:$startMillis"

    private data class WritableCalendar(
        val id: Long,
        val accountName: String,
        val accountType: String
    )

    companion object {
        const val COMPLETED_MARK = "✔ "
        private const val PREFS_NAME = "calendar_sync"
        private const val KEY_CALENDAR_ID = "target_calendar_id"
        private const val KEY_ACCOUNT_NAME = "target_account_name"
        private const val KEY_ACCOUNT_TYPE = "target_account_type"
        private const val NO_ID = -1L
        private const val DEFAULT_DURATION_MINUTES = 60L
    }
}
