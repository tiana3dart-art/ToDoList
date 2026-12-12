package com.example.todolist.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.todolist.data.GroupCompletionRule
import com.example.todolist.ui.state.GroupItem
import com.example.todolist.ui.state.TaskItem

@Composable
fun TaskGroupCard(
    group: GroupItem,
    onToggleExpanded: () -> Unit,
    onToggleFuture: () -> Unit,
    onTogglePriority: () -> Unit,
    onToggleSnooze: () -> Unit,
    onCompleteGroup: () -> Unit,
    onEditGroup: () -> Unit,
    onTaskToggle: (TaskItem) -> Unit,
    onTaskPriority: (TaskItem) -> Unit,
    onTaskSnooze: (TaskItem) -> Unit,
    onTaskEdit: (Long) -> Unit,
    selectionMode: Boolean,
    selectedIds: Set<Long>,
    onSelectTask: (Long) -> Unit,
    onLongPressTask: (Long) -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .alpha(if (group.isSnoozed) 0.45f else 1f)
            .clip(RoundedCornerShape(12.dp)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!selectionMode) {
                Checkbox(
                    checked = false,
                    onCheckedChange = { onCompleteGroup() },
                    modifier = Modifier
                        .padding(end = 2.dp)
                        .semantics { contentDescription = "Отметить группу выполненной" }
                )
            }

            IconButton(onClick = onToggleExpanded, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = if (group.expanded) {
                        Icons.Default.KeyboardArrowDown
                    } else {
                        Icons.Default.KeyboardArrowUp
                    },
                    contentDescription = if (group.expanded) "Свернуть" else "Развернуть"
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onToggleExpanded() }
            ) {
                Text(
                    text = group.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${group.time} · ${taskCountLabel(group.taskCount)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                group.note?.let { note ->
                    Text(
                        text = note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }

            if (!selectionMode) {
                PriorityButton(isPriority = group.isPriority, onClick = onTogglePriority)
                SnoozeButton(isSnoozed = group.isSnoozed, onClick = onToggleSnooze)
                IconButton(onClick = onEditGroup, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Настройки группы")
                }
            }
        }

        if (group.expanded) {
            HorizontalDivider(modifier = Modifier.padding(horizontal = 12.dp))
            Column(modifier = Modifier.padding(start = 16.dp, end = 4.dp, bottom = 4.dp)) {
                group.tasks.forEach { task ->
                    GroupChildRow(
                        task = task,
                        onTaskToggle = onTaskToggle,
                        onTaskPriority = onTaskPriority,
                        onTaskSnooze = onTaskSnooze,
                        onTaskEdit = onTaskEdit,
                        selectionMode = selectionMode,
                        selectedIds = selectedIds,
                        onSelectTask = onSelectTask,
                        onLongPressTask = onLongPressTask
                    )
                }

                if (group.futureTasks.isNotEmpty()) {
                    if (group.futureExpanded) {
                        FutureDaysRow(
                            label = "Скрыть следующие дни",
                            expanded = true,
                            onClick = onToggleFuture
                        )
                        group.futureTasks.forEach { task ->
                            GroupChildRow(
                                task = task,
                                onTaskToggle = onTaskToggle,
                                onTaskPriority = onTaskPriority,
                                onTaskSnooze = onTaskSnooze,
                                onTaskEdit = onTaskEdit,
                                selectionMode = selectionMode,
                                selectedIds = selectedIds,
                                onSelectTask = onSelectTask,
                                onLongPressTask = onLongPressTask
                            )
                        }
                    } else {
                        FutureDaysRow(
                            label = "Показать следующие дни (${group.futureTasks.size})",
                            expanded = false,
                            onClick = onToggleFuture
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupChildRow(
    task: TaskItem,
    onTaskToggle: (TaskItem) -> Unit,
    onTaskPriority: (TaskItem) -> Unit,
    onTaskSnooze: (TaskItem) -> Unit,
    onTaskEdit: (Long) -> Unit,
    selectionMode: Boolean,
    selectedIds: Set<Long>,
    onSelectTask: (Long) -> Unit,
    onLongPressTask: (Long) -> Unit
) {
    task.dayHeader?.let { header ->
        Text(
            text = header,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp, top = 8.dp, bottom = 2.dp)
        )
    }
    TaskItemCard(
        task = task,
        onToggle = { onTaskToggle(task) },
        onTogglePriority = { onTaskPriority(task) },
        onToggleSnooze = { onTaskSnooze(task) },
        onEdit = { onTaskEdit(task.id) },
        selectionMode = selectionMode,
        selected = task.id in selectedIds,
        onLongClick = { onLongPressTask(task.id) },
        onSelect = { onSelectTask(task.id) },
        compact = true
    )
}

@Composable
private fun FutureDaysRow(label: String, expanded: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (expanded) {
                Icons.Default.KeyboardArrowUp
            } else {
                Icons.Default.KeyboardArrowDown
            },
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
fun GroupEditDialog(
    group: GroupItem,
    onSave: (title: String, rule: GroupCompletionRule, note: String?) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf(group.title) }
    var rule by remember { mutableStateOf(group.completionRule) }
    var note by remember { mutableStateOf(group.note.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Группа") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Название группы") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Заметка") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "При отметке группы выполненной",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                GroupCompletionRule.entries.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { rule = option }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = rule == option, onClick = { rule = option })
                        Text(option.label, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                TextButton(
                    onClick = {
                        onDelete()
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Удалить группу", color = MaterialTheme.colorScheme.error)
                }
                Text(
                    text = "При удалении группы её задачи сохранятся и станут обычными.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(title, rule, note.takeIf { it.isNotBlank() })
                    onDismiss()
                },
                enabled = title.isNotBlank()
            ) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Отмена")
            }
        }
    )
}

private fun taskCountLabel(count: Int): String {
    val mod100 = count % 100
    val mod10 = count % 10
    val word = when {
        mod100 in 11..14 -> "задач"
        mod10 == 1 -> "задача"
        mod10 in 2..4 -> "задачи"
        else -> "задач"
    }
    return "$count $word"
}
