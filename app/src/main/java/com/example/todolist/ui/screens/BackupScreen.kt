package com.example.todolist.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.todolist.CrashLogger
import com.example.todolist.data.BackupManager
import com.example.todolist.viewmodel.TaskViewModel
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupScreen(
    onNavigateBack: () -> Unit,
    onSaveToFile: () -> Unit,
    onImportFile: () -> Unit,
    onOpenGoogleTasks: () -> Unit,
    onMessage: (String) -> Unit,
    viewModel: TaskViewModel
) {
    var backups by remember { mutableStateOf<List<BackupManager.BackupFile>>(emptyList()) }
    var selected by remember { mutableStateOf<BackupManager.BackupFile?>(null) }
    var crashText by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val dateFormatter = remember { DateTimeFormatter.ofPattern("d MMMM yyyy, HH:mm", Locale("ru")) }

    fun refresh() = viewModel.backupFiles { backups = it }

    LaunchedEffect(Unit) {
        refresh()
        crashText = CrashLogger.readLast(context)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Данные и копии") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Назад")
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Перенос напоминаний из Google", style = MaterialTheme.typography.titleMedium)
            Text(
                "Напоминания Google хранятся в Google Задачах. Их можно скачать файлом и загрузить " +
                    "в приложение — все сразу, без ручного ввода.",
                style = MaterialTheme.typography.bodyMedium
            )
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("Как получить файл", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "1. Откройте на компьютере takeout.google.com\n" +
                            "2. «Снять выбор со всех» → отметьте только «Задачи»\n" +
                            "3. «Следующий шаг» → «Экспортировать» → скачайте архив\n" +
                            "4. Ниже нажмите «Импортировать файл» и выберите скачанный архив " +
                            "или файл Tasks.json из него",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            Button(
                onClick = onImportFile,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Импортировать файл")
            }

            HorizontalDivider()

            Text("Резервные копии", style = MaterialTheme.typography.titleMedium)
            Text(
                "Копия создаётся автоматически раз в неделю и хранится в приложении. " +
                    "Перед сменой телефона сохраните копию в файл и перенесите его на новый телефон.",
                style = MaterialTheme.typography.bodyMedium
            )
            Button(
                onClick = {
                    viewModel.createBackup { text ->
                        onMessage(text)
                        refresh()
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Сохранить копию сейчас")
            }
            OutlinedButton(
                onClick = onSaveToFile,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Сохранить копию в файл…")
            }
            Text(
                "Кнопка «Импортировать файл» подходит и для копии приложения, и для архива Takeout.",
                style = MaterialTheme.typography.bodySmall
            )

            if (backups.isEmpty()) {
                Text(
                    "Копий пока нет",
                    style = MaterialTheme.typography.bodySmall
                )
            } else {
                Text("Последние копии", style = MaterialTheme.typography.titleSmall)
                backups.forEach { backup ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selected = backup }
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = backup.createdAt.format(dateFormatter),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = "${backup.sizeBytes / 1024} КБ",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            HorizontalDivider()

            crashText?.let { text ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            "Последняя ошибка приложения",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(text = text, style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = {
                            CrashLogger.clear(context)
                            crashText = null
                        }) {
                            Text("Скрыть")
                        }
                    }
                }
                HorizontalDivider()
            }

            TextButton(onClick = onOpenGoogleTasks) {
                Text("Подключение к Google Задачам напрямую (нужен свой ключ)")
            }
        }
    }

    selected?.let { backup ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text("Восстановить копию?") },
            text = {
                Text(
                    "Копия от ${backup.createdAt.format(dateFormatter)}.\n\n" +
                        "«Добавить» — задачи и группы из копии добавятся к текущим.\n" +
                        "«Заменить всё» — текущие задачи и группы будут удалены."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val file = backup.file
                    selected = null
                    viewModel.restoreFromFile(file, replaceExisting = false) { text ->
                        onMessage(text)
                        refresh()
                    }
                }) {
                    Text("Добавить")
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        val file = backup.file
                        selected = null
                        viewModel.restoreFromFile(file, replaceExisting = true) { text ->
                            onMessage(text)
                            refresh()
                        }
                    }) {
                        Text("Заменить всё")
                    }
                    TextButton(onClick = { selected = null }) {
                        Text("Отмена")
                    }
                }
            }
        )
    }
}
