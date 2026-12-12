package com.example.todolist.ui.screens

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.todolist.ui.component.GroupEditDialog
import com.example.todolist.ui.component.GroupPickerDialog
import com.example.todolist.ui.component.TaskGroupCard
import com.example.todolist.ui.component.TaskItemCard
import com.example.todolist.ui.state.GroupItem
import com.example.todolist.ui.state.TaskEntry
import com.example.todolist.viewmodel.TaskViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskListScreen(
    onAddTask: () -> Unit,
    onEditTask: (id: Long) -> Unit,
    onSyncCalendar: () -> Unit,
    onCalendarDiagnostics: () -> Unit,
    onOpenCompleted: () -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: TaskViewModel
) {
    val uiState by viewModel.uiState.collectAsState()
    var selectedIds by remember { mutableStateOf(setOf<Long>()) }
    var showGroupPicker by remember { mutableStateOf(false) }
    var editingGroup by remember { mutableStateOf<GroupItem?>(null) }

    val selectionMode = selectedIds.isNotEmpty()

    Scaffold(
        topBar = {
            if (selectionMode) {
                TopAppBar(
                    title = { Text("Выбрано: ${selectedIds.size}") },
                    navigationIcon = {
                        IconButton(onClick = { selectedIds = emptySet() }) {
                            Icon(Icons.Default.Close, contentDescription = "Отменить выбор")
                        }
                    },
                    actions = {
                        IconButton(onClick = { showGroupPicker = true }) {
                            Icon(
                                Icons.Default.CreateNewFolder,
                                contentDescription = "Объединить в группу"
                            )
                        }
                    }
                )
            } else {
                TopAppBar(
                    title = { Text("Мои задачи") },
                    actions = {
                        IconButton(onClick = onOpenCompleted) {
                            Icon(Icons.Default.CheckCircle, contentDescription = "Выполненные задачи")
                        }
                        IconButton(onClick = onOpenSettings) {
                            Icon(Icons.Default.Settings, contentDescription = "Данные и резервные копии")
                        }
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .combinedClickable(
                                    onClick = onSyncCalendar,
                                    onLongClick = onCalendarDiagnostics
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = "Синхронизировать с календарём")
                        }
                    }
                )
            }
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onAddTask) {
                Icon(Icons.Default.Add, contentDescription = "Добавить задачу")
            }
        }
    ) { paddingValues ->
        when {
            uiState.isLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }
            uiState.days.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = uiState.error?.let { "Пока нет задач. Добавьте первую!\n\n$it" }
                            ?: "Пока нет задач. Добавьте первую!",
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.padding(24.dp)
                    )
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                ) {
                    item {
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                    uiState.days.forEach { day ->
                        item(key = "day_${day.date}") {
                            Text(
                                text = day.label,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(
                                    start = 20.dp,
                                    end = 20.dp,
                                    top = 12.dp,
                                    bottom = 4.dp
                                )
                            )
                        }
                        items(day.entries, key = { it.key }) { entry ->
                            when (entry) {
                                is TaskEntry.Single -> TaskItemCard(
                                    task = entry.task,
                                    onToggle = { viewModel.toggleCompletion(entry.task) },
                                    onTogglePriority = { viewModel.togglePriority(entry.task) },
                                    onToggleSnooze = { viewModel.toggleSnooze(entry.task) },
                                    onEdit = { onEditTask(entry.task.id) },
                                    selectionMode = selectionMode,
                                    selected = entry.task.id in selectedIds,
                                    onLongClick = { selectedIds = selectedIds + entry.task.id },
                                    onSelect = {
                                        selectedIds = if (entry.task.id in selectedIds) {
                                            selectedIds - entry.task.id
                                        } else {
                                            selectedIds + entry.task.id
                                        }
                                    }
                                )

                                is TaskEntry.Grouped -> TaskGroupCard(
                                    group = entry.group,
                                    onToggleExpanded = { viewModel.toggleGroupExpanded(entry.group.id) },
                                    onToggleFuture = { viewModel.toggleGroupFuture(entry.group.id) },
                                    onTogglePriority = { viewModel.toggleGroupPriority(entry.group) },
                                    onToggleSnooze = { viewModel.toggleGroupSnooze(entry.group) },
                                    onCompleteGroup = { viewModel.completeGroup(entry.group) },
                                    onEditGroup = { editingGroup = entry.group },
                                    onTaskToggle = { viewModel.toggleCompletion(it) },
                                    onTaskPriority = { viewModel.togglePriority(it) },
                                    onTaskSnooze = { viewModel.toggleSnooze(it) },
                                    onTaskEdit = { onEditTask(it) },
                                    selectionMode = selectionMode,
                                    selectedIds = selectedIds,
                                    onSelectTask = { id ->
                                        selectedIds = if (id in selectedIds) {
                                            selectedIds - id
                                        } else {
                                            selectedIds + id
                                        }
                                    },
                                    onLongPressTask = { id -> selectedIds = selectedIds + id }
                                )
                            }
                        }
                    }
                    item {
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                }
            }
        }
    }

    if (showGroupPicker) {
        GroupPickerDialog(
            groups = uiState.groups,
            allowNone = true,
            selectedGroupId = null,
            onDismiss = { showGroupPicker = false },
            onPick = { groupId ->
                viewModel.assignTasksToGroup(selectedIds.toList(), groupId)
                selectedIds = emptySet()
            },
            onCreate = { title ->
                viewModel.createGroup(title, selectedIds.toList())
                selectedIds = emptySet()
            }
        )
    }

    editingGroup?.let { group ->
        GroupEditDialog(
            group = group,
            onSave = { title, rule, note ->
                viewModel.renameGroup(group.id, title)
                viewModel.setGroupCompletionRule(group.id, rule)
                viewModel.setGroupNote(group.id, note)
            },
            onDelete = { viewModel.deleteGroup(group.id) },
            onDismiss = { editingGroup = null }
        )
    }
}
