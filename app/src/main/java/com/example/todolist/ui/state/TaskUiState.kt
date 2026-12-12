package com.example.todolist.ui.state

import com.example.todolist.data.GroupCompletionRule
import java.time.LocalDate

data class TaskUiState(
    val days: List<TaskDay> = emptyList(),
    val groups: List<GroupOption> = emptyList(),
    val completed: List<CompletedTaskItem> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null
)

data class TaskDay(
    val date: LocalDate,
    val label: String,
    val entries: List<TaskEntry>
)

sealed interface TaskEntry {
    val key: String

    data class Single(val task: TaskItem) : TaskEntry {
        override val key: String get() = "task_${task.id}"
    }

    data class Grouped(val group: GroupItem) : TaskEntry {
        override val key: String get() = "group_${group.id}"
    }
}

data class GroupItem(
    val id: Long,
    val title: String,
    val time: String,
    val isPriority: Boolean,
    val isSnoozed: Boolean,
    val expanded: Boolean,
    val completionRule: GroupCompletionRule,
    val tasks: List<TaskItem>,
    val futureTasks: List<TaskItem> = emptyList(),
    val futureExpanded: Boolean = false,
    val taskCount: Int = tasks.size,
    val note: String? = null
)

data class TaskItem(
    val id: Long,
    val title: String,
    val time: String,
    val isPriority: Boolean,
    val isSnoozed: Boolean,
    val completed: Boolean,
    val recurrenceLabel: String? = null,
    val dayHeader: String? = null,
    val note: String? = null,
    val reminderLabel: String? = null
)

data class CompletedTaskItem(
    val id: Long,
    val title: String,
    val groupTitle: String?,
    val scheduledLabel: String,
    val completedLabel: String
)

data class GroupOption(
    val id: Long,
    val title: String
)
