package com.example.todolist.ui.screens

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.todolist.data.Recurrence
import com.example.todolist.data.ReminderOption
import com.example.todolist.data.TaskInput
import com.example.todolist.ui.component.GroupPickerDialog
import com.example.todolist.viewmodel.TaskViewModel
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddEditTaskScreen(
    taskId: Long?,
    onNavigateBack: () -> Unit,
    onSave: (TaskInput) -> Unit,
    onDelete: (() -> Unit)?,
    viewModel: TaskViewModel
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    var title by remember { mutableStateOf("") }
    var eventDateTime by remember { mutableStateOf(roundToMinute(LocalDateTime.now())) }
    var isPriority by remember { mutableStateOf(false) }
    var groupId by remember { mutableStateOf<Long?>(null) }
    var recurrence by remember { mutableStateOf<Recurrence?>(null) }
    var note by remember { mutableStateOf("") }
    var reminderMinutes by remember { mutableStateOf<Int?>(0) }
    var showDateTimePicker by remember { mutableStateOf(false) }
    var showGroupPicker by remember { mutableStateOf(false) }
    var showRepeatPicker by remember { mutableStateOf(false) }
    var showReminderPicker by remember { mutableStateOf(false) }

    LaunchedEffect(taskId) {
        if (taskId != null) {
            viewModel.getTask(taskId)?.let { task ->
                title = task.title
                eventDateTime = task.eventDateTime
                isPriority = task.isPriority
                groupId = task.groupId
                recurrence = task.recurrence
                note = task.note.orEmpty()
                reminderMinutes = task.reminderMinutes
            }
        }
    }

    val groupTitle = uiState.groups.firstOrNull { it.id == groupId }?.title ?: "Без группы"

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (taskId == null) "Новая задача" else "Изменить задачу") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            context.startActivity(
                                Intent.createChooser(
                                    shareIntent(
                                        title = title,
                                        eventDateTime = eventDateTime,
                                        groupTitle = groupId?.let { groupTitle },
                                        recurrence = recurrence,
                                        note = note
                                    ),
                                    "Поделиться задачей"
                                )
                            )
                        },
                        enabled = title.isNotBlank()
                    ) {
                        Icon(Icons.Default.Share, contentDescription = "Поделиться")
                    }
                }
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Название задачи") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            FilterChip(
                selected = isPriority,
                onClick = { isPriority = !isPriority },
                label = { Text("Приоритет") },
                leadingIcon = {
                    Icon(
                        imageVector = if (isPriority) Icons.Filled.Star else Icons.Filled.StarBorder,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            )

            OutlinedButton(
                onClick = { showDateTimePicker = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Дата и время: ${eventDateTime.format(DATE_TIME_FORMAT)}")
            }

            OutlinedButton(
                onClick = { showGroupPicker = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Группа: $groupTitle")
            }

            OutlinedButton(
                onClick = { showRepeatPicker = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Повтор: ${recurrence?.label ?: "никогда"}")
            }

            OutlinedButton(
                onClick = { showReminderPicker = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Напоминание: ${ReminderOption.fromMinutes(reminderMinutes).label}")
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Заметка") },
                minLines = 3,
                maxLines = 8,
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = {
                    if (title.isNotBlank()) {
                        onSave(
                            TaskInput(
                                title = title,
                                eventDateTime = eventDateTime,
                                isPriority = isPriority,
                                groupId = groupId,
                                recurrence = recurrence,
                                note = note.takeIf { it.isNotBlank() },
                                reminderMinutes = reminderMinutes
                            )
                        )
                        onNavigateBack()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = title.isNotBlank()
            ) {
                Text("Сохранить")
            }

            if (onDelete != null) {
                OutlinedButton(
                    onClick = onDelete,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Удалить задачу")
                }
            }
        }
    }

    if (showGroupPicker) {
        GroupPickerDialog(
            groups = uiState.groups,
            allowNone = true,
            selectedGroupId = groupId,
            onDismiss = { showGroupPicker = false },
            onPick = { groupId = it },
            onCreate = { name -> viewModel.createGroup(name) { newId -> groupId = newId } }
        )
    }

    if (showRepeatPicker) {
        AlertDialog(
            onDismissRequest = { showRepeatPicker = false },
            title = { Text("Повтор") },
            text = {
                Column {
                    RecurrenceOption(
                        label = "Никогда",
                        selected = recurrence == null,
                        onClick = {
                            recurrence = null
                            showRepeatPicker = false
                        }
                    )
                    Recurrence.entries.forEach { option ->
                        RecurrenceOption(
                            label = option.label,
                            selected = recurrence == option,
                            onClick = {
                                recurrence = option
                                showRepeatPicker = false
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showRepeatPicker = false }) {
                    Text("Отмена")
                }
            }
        )
    }

    if (showReminderPicker) {
        AlertDialog(
            onDismissRequest = { showReminderPicker = false },
            title = { Text("Напоминание") },
            text = {
                Column {
                    ReminderOption.entries.forEach { option ->
                        RecurrenceOption(
                            label = option.label,
                            selected = reminderMinutes == option.minutes,
                            onClick = {
                                reminderMinutes = option.minutes
                                showReminderPicker = false
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showReminderPicker = false }) {
                    Text("Отмена")
                }
            }
        )
    }

    if (showDateTimePicker) {
        var tempYear by remember { mutableStateOf(eventDateTime.year) }
        var tempMonth by remember { mutableStateOf(eventDateTime.monthValue) }
        var tempDay by remember { mutableStateOf(eventDateTime.dayOfMonth) }
        var tempHour by remember { mutableStateOf(eventDateTime.hour) }
        var tempMinute by remember { mutableStateOf(eventDateTime.minute) }

        val daysInMonth = YearMonth.of(tempYear, tempMonth).lengthOfMonth()
        val visibleDay = tempDay.coerceAtMost(daysInMonth)

        AlertDialog(
            onDismissRequest = { showDateTimePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    eventDateTime = roundToMinute(
                        LocalDateTime.of(tempYear, tempMonth, visibleDay, tempHour, tempMinute)
                    )
                    showDateTimePicker = false
                }) {
                    Text("ОК")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDateTimePicker = false }) {
                    Text("Отмена")
                }
            },
            title = { Text("Дата и время") },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumberPicker(
                            value = visibleDay,
                            onValueChange = { tempDay = it },
                            valueRange = 1..daysInMonth,
                            label = "День"
                        )
                        NumberPicker(
                            value = tempMonth,
                            onValueChange = { tempMonth = it },
                            valueRange = 1..12,
                            label = "Месяц"
                        )
                        NumberPicker(
                            value = tempYear,
                            onValueChange = { tempYear = it },
                            valueRange = 2020..2035,
                            label = "Год"
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumberPicker(
                            value = tempHour,
                            onValueChange = { tempHour = it },
                            valueRange = 0..23,
                            label = "Час",
                            formatter = { it.toString().padStart(2, '0') }
                        )
                        NumberPicker(
                            value = tempMinute,
                            onValueChange = { tempMinute = it },
                            valueRange = 0..59,
                            label = "Минута",
                            formatter = { it.toString().padStart(2, '0') }
                        )
                    }
                }
            }
        )
    }
}

private val DATE_TIME_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")

private val SHARE_DATE_FORMAT = DateTimeFormatter.ofPattern("d MMMM yyyy, HH:mm", Locale("ru"))

private fun shareIntent(
    title: String,
    eventDateTime: LocalDateTime,
    groupTitle: String?,
    recurrence: Recurrence?,
    note: String
): Intent {
    val text = buildString {
        append(title)
        append('\n')
        append(eventDateTime.format(SHARE_DATE_FORMAT))
        recurrence?.let { append("\nПовтор: ").append(it.label.lowercase()) }
        groupTitle?.let { append("\nГруппа: ").append(it) }
        if (note.isNotBlank()) append("\n\n").append(note)
    }
    return Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, text)
    }
}

@Composable
private fun RecurrenceOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

private fun roundToMinute(dateTime: LocalDateTime): LocalDateTime =
    dateTime.withSecond(0).withNano(0)

@Composable
private fun NumberPicker(
    value: Int,
    onValueChange: (Int) -> Unit,
    valueRange: IntRange,
    label: String,
    formatter: (Int) -> String = { it.toString() }
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelSmall)
        IconButton(
            onClick = { if (value < valueRange.last) onValueChange(value + 1) },
            modifier = Modifier.size(32.dp)
        ) {
            Icon(
                imageVector = Icons.Default.KeyboardArrowUp,
                contentDescription = "Увеличить",
                modifier = Modifier.size(20.dp)
            )
        }
        Text(
            text = formatter(value),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center
        )
        IconButton(
            onClick = { if (value > valueRange.first) onValueChange(value - 1) },
            modifier = Modifier.size(32.dp)
        ) {
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = "Уменьшить",
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
