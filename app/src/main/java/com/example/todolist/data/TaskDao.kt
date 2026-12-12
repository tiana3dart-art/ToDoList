package com.example.todolist.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.time.LocalDateTime

@Dao
interface TaskDao {

    @Query("SELECT * FROM tasks")
    fun getAllTasks(): Flow<List<Task>>

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun getTaskById(id: Long): Task?

    @Query("SELECT * FROM tasks WHERE calendarEventKey = :key LIMIT 1")
    suspend fun getTaskByCalendarKey(key: String): Task?

    @Query("SELECT * FROM tasks WHERE calendarEventKey LIKE :prefix LIMIT 1")
    suspend fun getTaskByCalendarKeyPrefix(prefix: String): Task?

    @Query("SELECT * FROM tasks WHERE calendarEventKey LIKE :prefix")
    suspend fun getTasksByCalendarKeyPrefix(prefix: String): List<Task>

    @Query(
        "UPDATE tasks SET calendarEventKey = :key WHERE id = :taskId AND (" +
            ":key IS NULL OR NOT EXISTS (" +
            "SELECT 1 FROM tasks WHERE calendarEventKey = :key AND id != :taskId))"
    )
    suspend fun setCalendarEventKey(taskId: Long, key: String?)

    @Query("SELECT * FROM tasks WHERE completed = 1")
    suspend fun getCompletedTasksOnce(): List<Task>

    @Query("SELECT * FROM tasks WHERE completed = 0 AND (calendarEventKey IS NULL OR calendarEventKey = '')")
    suspend fun getTasksWithoutCalendarKeyOnce(): List<Task>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTask(task: Task): Long

    @Update
    suspend fun updateTask(task: Task)

    @Delete
    suspend fun deleteTask(task: Task)

    @Query("DELETE FROM tasks WHERE id = :taskId")
    suspend fun deleteTaskById(taskId: Long)

    @Query("UPDATE tasks SET completed = :completed WHERE id = :taskId")
    suspend fun toggleTaskCompletion(taskId: Long, completed: Boolean)

    @Query("SELECT * FROM tasks WHERE completed = 1")
    fun getCompletedTasks(): Flow<List<Task>>

    @Query("UPDATE tasks SET completed = 1, completedAt = :completedAt, snoozedUntil = NULL WHERE id = :taskId")
    suspend fun markCompleted(taskId: Long, completedAt: LocalDateTime)

    @Query("UPDATE tasks SET completed = 0, completedAt = NULL WHERE id = :taskId")
    suspend fun markNotCompleted(taskId: Long)

    @Query("UPDATE tasks SET eventDateTime = :dateTime, snoozedUntil = NULL WHERE id = :taskId")
    suspend fun rescheduleTask(taskId: Long, dateTime: LocalDateTime)

    @Query("DELETE FROM tasks WHERE id = :taskId AND completed = 1")
    suspend fun deleteCompletedTaskById(taskId: Long)

    @Query("DELETE FROM tasks WHERE completed = 1")
    suspend fun deleteAllCompletedTasks()

    @Query("DELETE FROM tasks WHERE completed = 1 AND completedAt IS NOT NULL AND completedAt < :cutoff")
    suspend fun deleteCompletedBefore(cutoff: LocalDateTime)

    @Query("UPDATE tasks SET isPriority = :isPriority WHERE id = :taskId")
    suspend fun setPriority(taskId: Long, isPriority: Boolean)

    @Query("UPDATE tasks SET snoozedUntil = :snoozedUntil WHERE id = :taskId")
    suspend fun setSnoozedUntil(taskId: Long, snoozedUntil: LocalDate?)

    @Query("UPDATE tasks SET groupId = :groupId WHERE id IN (:taskIds)")
    suspend fun setGroupForTasks(taskIds: List<Long>, groupId: Long?)

    @Query("SELECT * FROM task_groups")
    fun getAllGroups(): Flow<List<TaskGroup>>

    @Query("SELECT * FROM task_groups WHERE id = :id")
    suspend fun getGroupById(id: Long): TaskGroup?

    @Insert
    suspend fun insertGroup(group: TaskGroup): Long

    @Update
    suspend fun updateGroup(group: TaskGroup)

    @Query("DELETE FROM task_groups WHERE id = :id")
    suspend fun deleteGroupById(id: Long)

    @Query("UPDATE tasks SET groupId = NULL WHERE groupId = :groupId")
    suspend fun clearGroup(groupId: Long)

    @Query("UPDATE task_groups SET isPriority = :isPriority WHERE id = :groupId")
    suspend fun setGroupPriority(groupId: Long, isPriority: Boolean)

    @Query("UPDATE task_groups SET snoozedUntil = :snoozedUntil WHERE id = :groupId")
    suspend fun setGroupSnoozedUntil(groupId: Long, snoozedUntil: LocalDate?)

    @Query("UPDATE task_groups SET title = :title WHERE id = :groupId")
    suspend fun renameGroup(groupId: Long, title: String)

    @Query("UPDATE task_groups SET completionRule = :rule WHERE id = :groupId")
    suspend fun setGroupCompletionRule(groupId: Long, rule: GroupCompletionRule?)

    @Query("UPDATE task_groups SET note = :note WHERE id = :groupId")
    suspend fun setGroupNote(groupId: Long, note: String?)

    @Query("SELECT * FROM tasks WHERE completed = 0")
    suspend fun getActiveTasksOnce(): List<Task>

    @Query("SELECT * FROM tasks WHERE groupId = :groupId")
    suspend fun getTasksForGroup(groupId: Long): List<Task>

    @Query("SELECT * FROM tasks")
    suspend fun getAllTasksOnce(): List<Task>

    @Query("SELECT * FROM task_groups")
    suspend fun getAllGroupsOnce(): List<TaskGroup>

    @Query("DELETE FROM tasks")
    suspend fun deleteAllTasks()

    @Query("DELETE FROM task_groups")
    suspend fun deleteAllGroups()

    @Query("DELETE FROM task_groups WHERE id NOT IN (SELECT DISTINCT groupId FROM tasks WHERE groupId IS NOT NULL)")
    suspend fun deleteEmptyGroups()
}
