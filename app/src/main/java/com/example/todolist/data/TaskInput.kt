package com.example.todolist.data

import java.time.LocalDateTime

data class TaskInput(
    val title: String,
    val eventDateTime: LocalDateTime,
    val isPriority: Boolean,
    val groupId: Long?,
    val recurrence: Recurrence?,
    val note: String? = null,
    val reminderMinutes: Int? = null
)
