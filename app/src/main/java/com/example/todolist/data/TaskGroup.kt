package com.example.todolist.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.LocalDate

@Entity(tableName = "task_groups")
data class TaskGroup(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val title: String,
    val isPriority: Boolean = false,
    val snoozedUntil: LocalDate? = null,
    val completionRule: GroupCompletionRule? = null,
    val note: String? = null
)
