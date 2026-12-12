package com.example.todolist.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDate
import java.time.LocalDateTime

@Entity(
    tableName = "tasks",
    indices = [
        Index(value = ["calendarEventKey"], unique = true),
        Index(value = ["groupId"])
    ]
)
data class Task(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val title: String,
    val eventDateTime: LocalDateTime,
    val isPriority: Boolean = false,
    val snoozedUntil: LocalDate? = null,
    val completed: Boolean = false,
    val completedAt: LocalDateTime? = null,
    val recurrence: Recurrence? = null,
    val calendarEventKey: String? = null,
    val groupId: Long? = null,
    val note: String? = null,
    val reminderMinutes: Int? = null
)
