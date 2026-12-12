package com.example.todolist.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Keeps Google Calendar in step with the tasks that live in the app: every change made in the app is
 * written back to the calendar event that belongs to the task.
 */class CalendarSync(
    private val repository: TaskRepository,
    private val writer: CalendarEventWriter
) {

    fun isAvailable(): Boolean = writer.hasPermission()

    /**
     * Uploads the tasks that exist only in the app (created before sync was enabled or while the
     * write permission was missing). Returns how many events were created.
     */
    suspend fun pushMissing(): Int = withContext(Dispatchers.IO) {
        if (!writer.hasPermission()) return@withContext 0
        var pushed = 0
        repository.getTasksWithoutCalendarKeyOnce().forEach { task ->
            val created = writer.insertEvent(task) ?: return@forEach
            repository.setCalendarEventKey(task.id, created)
            pushed++
        }
        pushed
    }

    /** Creates or updates the calendar event of the task. */
    suspend fun push(taskId: Long) {
        if (!writer.hasPermission()) return
        val task = repository.getTask(taskId) ?: return
        push(task)
    }

    suspend fun push(task: Task) = withContext(Dispatchers.IO) {
        if (!writer.hasPermission()) return@withContext
        val key = task.calendarEventKey
        if (key == null) {
            val created = writer.insertEvent(task) ?: return@withContext
            repository.setCalendarEventKey(task.id, created)
            return@withContext
        }
        val eventId = key.substringBefore(':').toLongOrNull() ?: return@withContext
        val updated = writer.updateEvent(eventId, task)
        if (updated == null) {
            val created = writer.insertEvent(task) ?: return@withContext
            repository.setCalendarEventKey(task.id, created)
        } else if (updated != key) {
            repository.setCalendarEventKey(task.id, updated)
        }
    }

    /** Deletes the calendar event of the task; call it before the task itself is removed. */
    suspend fun remove(taskId: Long) {
        if (!writer.hasPermission()) return
        repository.getTask(taskId)?.let { remove(it) }
    }

    suspend fun remove(task: Task) = withContext(Dispatchers.IO) {
        if (!writer.hasPermission()) return@withContext
        val eventId = task.calendarEventKey?.substringBefore(':')?.toLongOrNull() ?: return@withContext
        writer.deleteEvent(eventId)
        Unit
    }
}

/** Outcome of a calendar refresh, shown to the user so the button never feels dead. */
data class CalendarSyncResult(
    val imported: Int = 0,
    val updated: Int = 0,
    val found: Int = 0,
    val pushed: Int = 0,
    val error: String? = null
)
