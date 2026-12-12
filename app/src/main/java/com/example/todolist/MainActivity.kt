package com.example.todolist

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.example.todolist.backup.WeeklyBackupScheduler
import com.example.todolist.data.BackupManager
import com.example.todolist.data.CalendarEventSource
import com.example.todolist.data.CalendarEventWriter
import com.example.todolist.data.CalendarSync
import com.example.todolist.data.GoogleTasksAuth
import com.example.todolist.data.GoogleTasksSource
import com.example.todolist.data.TaskDatabase
import com.example.todolist.data.TaskRepository
import com.example.todolist.reminder.ReminderScheduler
import com.example.todolist.ui.navigation.TaskNavigator
import com.example.todolist.ui.theme.ToDoListTheme
import com.example.todolist.viewmodel.TaskViewModel

class MainActivity : ComponentActivity() {

    private val calendarEventSource by lazy { CalendarEventSource(applicationContext) }

    private val calendarEventWriter by lazy { CalendarEventWriter(applicationContext) }

    private val googleTasksAuth by lazy { GoogleTasksAuth(applicationContext) }

    private val googleTasksSource by lazy { GoogleTasksSource(googleTasksAuth) }

    private val backupManager by lazy { BackupManager(applicationContext) }

    private var pendingBackupJson: String? = null

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            taskViewModel.importFromUri(uri) { text -> toast(text) }
        }
    }

    private val saveLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val json = pendingBackupJson
        pendingBackupJson = null
        if (uri == null || json == null) return@registerForActivityResult
        val ok = runCatching {
            contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(json.toByteArray(Charsets.UTF_8))
            }
        }.isSuccess
        toast(if (ok) "Копия сохранена в файл" else "Не удалось записать файл")
    }

    private val taskViewModel: TaskViewModel by lazy {
        val db = TaskDatabase.getDatabase(applicationContext)
        val repository = TaskRepository(db.taskDao())
        TaskViewModel(
            repository = repository,
            calendarEventSource = calendarEventSource,
            reminderSync = ReminderScheduler(applicationContext),
            calendarSync = CalendarSync(repository, calendarEventWriter),
            googleTasks = googleTasksSource,
            googleTasksAuth = googleTasksAuth,
            backupManager = backupManager
        )
    }

    private val calendarPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (hasReadPermission()) {
            syncCalendar()
            if (!hasWritePermission()) {
                toast("Нет доступа на запись в календарь: задачи не будут попадать в календарь")
            }
        } else {
            toast("Без доступа к календарю синхронизация невозможна")
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ToDoListTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    var calendarDiagnostics by remember { mutableStateOf<String?>(null) }
                    TaskNavigator(
                        viewModel = taskViewModel,
                        onSyncCalendar = { requestCalendarSync() },
                        onCalendarDiagnostics = {
                            taskViewModel.calendarDiagnostics { text ->
                                calendarDiagnostics = text
                            }
                        },
                        onOpenBrowser = { url -> openBrowser(url) },
                        onSaveBackupToFile = { saveBackupToFile() },
                        onImportBackupFile = { importLauncher.launch(arrayOf("*/*")) },
                        onMessage = { message -> toast(message) }
                    )
                    calendarDiagnostics?.let { text ->
                        AlertDialog(
                            onDismissRequest = { calendarDiagnostics = null },
                            title = { Text("Календарь на телефоне") },
                            text = {
                                Text(
                                    text = text,
                                    modifier = Modifier.verticalScroll(rememberScrollState())
                                )
                            },
                            confirmButton = {
                                TextButton(onClick = { calendarDiagnostics = null }) {
                                    Text("Закрыть")
                                }
                            }
                        )
                    }
                }
            }
        }
        runCatching { syncCalendarOnFirstLaunch() }
        runCatching { syncGoogleTasksOnLaunch() }
        runCatching { requestNotificationPermission() }
        runCatching { WeeklyBackupScheduler.schedule(this) }
    }

    /** Exports the data and lets the user pick where to store the JSON file. */
    private fun saveBackupToFile() {
        taskViewModel.exportJson { json ->
            if (json == null) {
                toast("Не удалось собрать данные для копии")
                return@exportJson
            }
            pendingBackupJson = json
            val stamp = java.time.LocalDateTime.now()
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm"))
            saveLauncher.launch("todolist-backup-$stamp.json")
        }
    }

    /** After the first sign-in the reminders are refreshed silently on every launch. */
    private fun syncGoogleTasksOnLaunch() {
        if (!taskViewModel.isGoogleTasksSignedIn()) return
        taskViewModel.syncGoogleTasks { }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun requestCalendarSync() {
        if (!hasReadPermission() || !hasWritePermission()) {
            calendarPermissionLauncher.launch(CALENDAR_PERMISSIONS)
        } else {
            syncCalendar()
        }
    }

    private fun syncCalendar() {
        taskViewModel.syncCalendarEvents { result ->
            val text = when {
                result.error != null -> "Не удалось обновить календарь: ${result.error}"
                result.imported == 0 && result.updated == 0 && result.pushed == 0 ->
                    "Новых событий нет · в календаре найдено: ${result.found}"
                else -> buildString {
                    append("Новых: ${result.imported}")
                    if (result.updated > 0) append(" · обновлено: ${result.updated}")
                    if (result.pushed > 0) append(" · отправлено в календарь: ${result.pushed}")
                    append(" · всего в календаре: ${result.found}")
                }
            }
            toast(
                if (hasWritePermission()) text
                else "$text · нет доступа на запись в календарь"
            )
        }
    }

    private fun hasReadPermission(): Boolean = ContextCompat.checkSelfPermission(
        this,
        Manifest.permission.READ_CALENDAR
    ) == PackageManager.PERMISSION_GRANTED

    private fun hasWritePermission(): Boolean = ContextCompat.checkSelfPermission(
        this,
        Manifest.permission.WRITE_CALENDAR
    ) == PackageManager.PERMISSION_GRANTED

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun openBrowser(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(intent)
        } catch (e: Exception) {
            toast("Не нашлось браузера для входа в Google")
        }
    }

    private fun syncCalendarOnFirstLaunch() {
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        when {
            hasReadPermission() && hasWritePermission() -> syncCalendar()
            !prefs.getBoolean(KEY_CALENDAR_PERMISSIONS_REQUESTED, false) -> {
                prefs.edit().putBoolean(KEY_CALENDAR_PERMISSIONS_REQUESTED, true).apply()
                calendarPermissionLauncher.launch(CALENDAR_PERMISSIONS)
            }
            hasReadPermission() -> syncCalendar()
        }
    }

    private companion object {
        const val KEY_CALENDAR_PERMISSIONS_REQUESTED = "calendar_permissions_requested_v2"
        val CALENDAR_PERMISSIONS = arrayOf(
            Manifest.permission.READ_CALENDAR,
            Manifest.permission.WRITE_CALENDAR
        )
    }
}
