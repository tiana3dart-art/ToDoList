package com.example.todolist.data

import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.time.LocalDateTime

class TaskRepository(private val taskDao: TaskDao) {

    val allTasks: Flow<List<Task>> = taskDao.getAllTasks()
    val allGroups: Flow<List<TaskGroup>> = taskDao.getAllGroups()
    val completedTasks: Flow<List<Task>> = taskDao.getCompletedTasks()

    suspend fun getTask(id: Long): Task? = taskDao.getTaskById(id)

    suspend fun insertTask(task: Task): Long {
        return taskDao.insertTask(task)
    }

    suspend fun updateTask(task: Task) {
        taskDao.updateTask(task)
    }

    suspend fun deleteTask(task: Task) {
        taskDao.deleteTask(task)
    }

    suspend fun deleteTaskById(taskId: Long) {
        taskDao.deleteTaskById(taskId)
        taskDao.deleteEmptyGroups()
    }

    suspend fun toggleTaskCompletion(taskId: Long, completed: Boolean) {
        taskDao.toggleTaskCompletion(taskId, completed)
    }

    suspend fun markCompleted(taskId: Long, completedAt: LocalDateTime) {
        taskDao.markCompleted(taskId, completedAt)
    }

    suspend fun markNotCompleted(taskId: Long) {
        taskDao.markNotCompleted(taskId)
    }

    suspend fun rescheduleTask(taskId: Long, dateTime: LocalDateTime) {
        taskDao.rescheduleTask(taskId, dateTime)
    }

    suspend fun deleteCompletedTask(taskId: Long) {
        taskDao.deleteCompletedTaskById(taskId)
    }

    suspend fun clearCompletedTasks() {
        taskDao.deleteAllCompletedTasks()
    }

    suspend fun purgeCompletedBefore(cutoff: LocalDateTime) {
        taskDao.deleteCompletedBefore(cutoff)
    }

    suspend fun setPriority(taskId: Long, isPriority: Boolean) {
        taskDao.setPriority(taskId, isPriority)
    }

    suspend fun setCalendarEventKey(taskId: Long, key: String?) {
        taskDao.setCalendarEventKey(taskId, key)
    }

    suspend fun getCompletedTasksOnce(): List<Task> = taskDao.getCompletedTasksOnce()

    suspend fun getTasksWithoutCalendarKeyOnce(): List<Task> =
        taskDao.getTasksWithoutCalendarKeyOnce()

    suspend fun setSnoozedUntil(taskId: Long, snoozedUntil: LocalDate?) {
        taskDao.setSnoozedUntil(taskId, snoozedUntil)
    }

    suspend fun createGroup(title: String): Long =
        taskDao.insertGroup(TaskGroup(title = title))

    suspend fun renameGroup(groupId: Long, title: String) {
        taskDao.renameGroup(groupId, title)
    }

    suspend fun setGroupCompletionRule(groupId: Long, rule: GroupCompletionRule?) {
        taskDao.setGroupCompletionRule(groupId, rule)
    }

    suspend fun setGroupNote(groupId: Long, note: String?) {
        taskDao.setGroupNote(groupId, note)
    }

    suspend fun getActiveTasksOnce(): List<Task> = taskDao.getActiveTasksOnce()

    suspend fun getTasksForGroup(groupId: Long): List<Task> = taskDao.getTasksForGroup(groupId)

    suspend fun deleteGroup(groupId: Long) {
        taskDao.clearGroup(groupId)
        taskDao.deleteGroupById(groupId)
    }

    suspend fun setGroupPriority(groupId: Long, isPriority: Boolean) {
        taskDao.setGroupPriority(groupId, isPriority)
    }

    suspend fun setGroupSnoozedUntil(groupId: Long, snoozedUntil: LocalDate?) {
        taskDao.setGroupSnoozedUntil(groupId, snoozedUntil)
    }

    suspend fun assignTasksToGroup(taskIds: List<Long>, groupId: Long?) {
        taskDao.setGroupForTasks(taskIds, groupId)
        taskDao.deleteEmptyGroups()
    }

    suspend fun upsertCalendarTasks(events: List<CalendarEvent>): CalendarImportStats {
        var added = 0
        var updated = 0
        events.forEach { event ->
            val eventId = event.key.substringBefore(':').toLongOrNull()
            // A repeating event produces one task per occurrence, so only an occurrence on the same
            // day may be treated as "the same task". A one-off event may move to another day and is
            // still the same task.
            val existing = if (event.recurring) {
                taskDao.getTaskByCalendarKey(event.key)
                    ?: eventId?.let { id ->
                        taskDao.getTasksByCalendarKeyPrefix("$id:%").firstOrNull {
                            it.eventDateTime.toLocalDate() == event.dateTime.toLocalDate()
                        }
                    }
            } else {
                taskDao.getTaskByCalendarKey(event.key)
                    ?: eventId?.let { taskDao.getTaskByCalendarKeyPrefix("$it:%") }
            }
            val eventNote = event.note?.takeIf { it.isNotBlank() }
            val completed = event.title.startsWith(CalendarEventWriter.COMPLETED_MARK)
            val title = event.title.removePrefix(CalendarEventWriter.COMPLETED_MARK).trim()
                .ifEmpty { event.title }
            if (existing == null) {
                taskDao.insertTask(
                    Task(
                        title = title,
                        eventDateTime = event.dateTime,
                        calendarEventKey = event.key,
                        note = eventNote,
                        reminderMinutes = event.reminderMinutes,
                        completed = completed,
                        completedAt = if (completed) LocalDateTime.now() else null
                    )
                )
                added++
            } else {
                // Another task may already own this occurrence key; the calendar key column is
                // unique, so a duplicate keeps its old key and is merged by the cleanup below.
                val keyOwner = taskDao.getTaskByCalendarKey(event.key)
                val updatedTask = existing.copy(
                    title = title,
                    eventDateTime = event.dateTime,
                    calendarEventKey = if (keyOwner == null || keyOwner.id == existing.id) {
                        event.key
                    } else {
                        existing.calendarEventKey
                    },
                    note = eventNote ?: existing.note,
                    reminderMinutes = existing.reminderMinutes ?: event.reminderMinutes,
                    completed = completed,
                    completedAt = when {
                        completed -> existing.completedAt ?: LocalDateTime.now()
                        else -> null
                    }
                )
                if (updatedTask != existing) {
                    taskDao.updateTask(updatedTask)
                    updated++
                }
            }
        }
        collapseCalendarDuplicates(events.mapTo(mutableSetOf()) { it.key })
        return CalendarImportStats(added = added, updated = updated, found = events.size)
    }

    /**
     * Drops the tasks that describe the same calendar entry twice. When a series is edited in the
     * calendar (its start moved, or an ended series re-created) the old occurrence stays in the app
     * while the new one is imported, so the list shows the same task twice. The oldest row survives
     * with the fields of its duplicates and takes over a key that still exists in the calendar.
     */
    private suspend fun collapseCalendarDuplicates(importedKeys: Set<String>) {
        val duplicates = taskDao.getActiveTasksOnce()
            .filter { task -> task.calendarEventKey?.substringBefore(':')?.toLongOrNull() != null }
            .groupBy { it.title to it.eventDateTime }
            .values
            .filter { it.size > 1 }
        var removed = false
        duplicates.forEach { group ->
            val live = group.filter { task -> task.calendarEventKey?.let { it in importedKeys } == true }
            val stale = group.filterNot { task ->
                task.calendarEventKey?.let { it in importedKeys } == true
            }
            if (stale.isEmpty()) return@forEach
            if (live.size > 1) {
                // Several occurrences still exist: these are different events, drop only leftovers.
                stale.forEach { taskDao.deleteTaskById(it.id) }
                removed = true
                return@forEach
            }
            val keep = group.minByOrNull { it.id } ?: return@forEach
            group.filter { it.id != keep.id }.forEach { taskDao.deleteTaskById(it.id) }
            val merged = keep.copy(
                calendarEventKey = live.firstOrNull()?.calendarEventKey ?: keep.calendarEventKey,
                groupId = keep.groupId ?: group.firstNotNullOfOrNull { it.groupId },
                note = keep.note ?: group.firstNotNullOfOrNull { it.note },
                reminderMinutes = keep.reminderMinutes
                    ?: group.firstNotNullOfOrNull { it.reminderMinutes },
                isPriority = group.any { it.isPriority }
            )
            if (merged != keep) taskDao.updateTask(merged)
            removed = true
        }
        if (removed) taskDao.deleteEmptyGroups()
    }

    /**
     * Imports Google Tasks. They are matched by their stable API key, so repeated refreshes update
     * instead of duplicating. A task without a due date keeps the date it already has in the app.
     */
    suspend fun upsertGoogleTasks(items: List<GoogleTaskItem>): CalendarImportStats {
        var added = 0
        var updated = 0
        items.forEach { item ->
            val existing = taskDao.getTaskByCalendarKey(item.key)
            if (existing == null) {
                taskDao.insertTask(
                    Task(
                        title = item.title,
                        eventDateTime = item.due ?: LocalDateTime.now()
                            .withHour(GoogleTasksSource.DEFAULT_DUE_TIME.hour)
                            .withMinute(GoogleTasksSource.DEFAULT_DUE_TIME.minute)
                            .withSecond(0)
                            .withNano(0),
                        calendarEventKey = item.key,
                        note = item.notes,
                        completed = item.completed,
                        completedAt = if (item.completed) LocalDateTime.now() else null
                    )
                )
                added++
            } else {
                val updatedTask = existing.copy(
                    title = item.title,
                    eventDateTime = item.due ?: existing.eventDateTime,
                    note = item.notes ?: existing.note,
                    completed = item.completed,
                    completedAt = when {
                        item.completed -> existing.completedAt ?: LocalDateTime.now()
                        else -> null
                    }
                )
                if (updatedTask != existing) {
                    taskDao.updateTask(updatedTask)
                    updated++
                }
            }
        }
        return CalendarImportStats(added = added, updated = updated, found = items.size)
    }

    /** Imports rows parsed from a Google Takeout file, matching them by their stable key. */
    suspend fun importGoogleTasks(rows: List<TaskBackup.GoogleTaskRow>): CalendarImportStats {
        var added = 0
        var updated = 0
        rows.forEach { row ->
            val key = row.key
            val existing = taskDao.getTaskByCalendarKey(key)
            if (existing == null) {
                taskDao.insertTask(
                    Task(
                        title = row.title,
                        eventDateTime = row.due ?: LocalDateTime.now()
                            .withHour(9).withMinute(0).withSecond(0).withNano(0),
                        calendarEventKey = key,
                        note = row.notes,
                        completed = row.completed,
                        completedAt = row.completedAt
                            ?: if (row.completed) LocalDateTime.now() else null
                    )
                )
                added++
            } else {
                val updatedTask = existing.copy(
                    title = row.title,
                    eventDateTime = row.due ?: existing.eventDateTime,
                    note = row.notes ?: existing.note,
                    completed = row.completed,
                    completedAt = when {
                        row.completed -> existing.completedAt ?: row.completedAt
                            ?: LocalDateTime.now()
                        else -> null
                    }
                )
                if (updatedTask != existing) {
                    taskDao.updateTask(updatedTask)
                    updated++
                }
            }
        }
        return CalendarImportStats(added = added, updated = updated, found = rows.size)
    }

    suspend fun exportSnapshot(): TaskBackup.Snapshot = TaskBackup.Snapshot(
        groups = taskDao.getAllGroupsOnce(),
        tasks = taskDao.getAllTasksOnce()
    )

    /**
     * Restores a backup. With [replaceExisting] the current data is wiped first; otherwise only
     * missing groups and tasks are added, so nothing already in the app is overwritten.
     */
    suspend fun restore(
        snapshot: TaskBackup.Snapshot,
        replaceExisting: Boolean
    ): RestoreStats {
        var addedTasks = 0
        var addedGroups = 0

        if (replaceExisting) {
            taskDao.deleteAllTasks()
            taskDao.deleteAllGroups()
        }

        val groupIdMap = mutableMapOf<Long, Long>()
        val existingGroups = taskDao.getAllGroupsOnce().associateBy { it.title }
        snapshot.groups.forEach { group ->
            val sameTitle = existingGroups[group.title]
            if (sameTitle != null) {
                groupIdMap[group.id] = sameTitle.id
            } else {
                val newId = taskDao.insertGroup(group.copy(id = 0))
                groupIdMap[group.id] = newId
                addedGroups++
            }
        }

        val existingTasks = taskDao.getAllTasksOnce()
        val existingByTitleAndDate = existingTasks.associateBy {
            it.title + "|" + it.eventDateTime
        }
        val existingKeys = existingTasks.mapNotNull { it.calendarEventKey }.toSet()
        snapshot.tasks.forEach { task ->
            val duplicate = existingByTitleAndDate[task.title + "|" + task.eventDateTime] != null ||
                (task.calendarEventKey != null && task.calendarEventKey in existingKeys)
            if (duplicate) return@forEach
            val groupId = task.groupId?.let { groupIdMap[it] }
            taskDao.insertTask(task.copy(id = 0, groupId = groupId))
            addedTasks++
        }
        return RestoreStats(addedTasks = addedTasks, addedGroups = addedGroups)
    }
}

/** How a calendar refresh went: [found] entries in the calendar, [added] new tasks, [updated] changed ones. */
data class CalendarImportStats(
    val added: Int = 0,
    val updated: Int = 0,
    val found: Int = 0
)

/** How a restore went: [addedTasks] and [addedGroups] were created from the backup file. */
data class RestoreStats(
    val addedTasks: Int = 0,
    val addedGroups: Int = 0
)
