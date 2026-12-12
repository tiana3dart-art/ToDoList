package com.example.todolist.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.todolist.data.BackupManager
import com.example.todolist.data.CalendarEventSource
import com.example.todolist.data.CalendarImportStats
import com.example.todolist.data.CalendarSync
import com.example.todolist.data.CalendarSyncResult
import com.example.todolist.data.GoogleTasksAuth
import com.example.todolist.data.GoogleTasksSource
import com.example.todolist.data.GroupCompletionRule
import com.example.todolist.data.Recurrence
import com.example.todolist.data.ReminderOption
import com.example.todolist.data.RestoreStats
import com.example.todolist.data.Task
import com.example.todolist.data.TaskBackup
import com.example.todolist.data.TaskGroup
import com.example.todolist.data.TaskInput
import com.example.todolist.data.TaskRepository
import com.example.todolist.reminder.TaskReminderSync
import com.example.todolist.ui.state.CompletedTaskItem
import com.example.todolist.ui.state.GroupItem
import com.example.todolist.ui.state.GroupOption
import com.example.todolist.ui.state.TaskDay
import com.example.todolist.ui.state.TaskEntry
import com.example.todolist.ui.state.TaskItem
import com.example.todolist.ui.state.TaskUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class TaskViewModel(
    private val repository: TaskRepository,
    private val calendarEventSource: CalendarEventSource,
    private val reminderSync: TaskReminderSync? = null,
    private val calendarSync: CalendarSync? = null,
    private val googleTasks: GoogleTasksSource? = null,
    private val googleTasksAuth: GoogleTasksAuth? = null,
    private val backupManager: BackupManager? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(TaskUiState(isLoading = true))
    val uiState = _uiState.asStateFlow()

    private val collapsedGroups = MutableStateFlow<Set<Long>>(emptySet())
    private val expandedFutureGroups = MutableStateFlow<Set<Long>>(emptySet())

    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private val dayFormatter = DateTimeFormatter.ofPattern("d MMMM", Locale("ru"))
    private val dayWithYearFormatter = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale("ru"))
    private val shortDayFormatter = DateTimeFormatter.ofPattern("d MMM", Locale("ru"))

    init {
        purgeOldCompleted()
        loadTasks()
    }

    private fun purgeOldCompleted() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.purgeCompletedBefore(LocalDateTime.now().minusMonths(1))
        }
    }

    fun syncCalendarEvents(onFinished: ((CalendarSyncResult) -> Unit)? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            val zone = ZoneId.systemDefault()
            val start = LocalDate.now().minusDays(7)
                .atStartOfDay(zone).toInstant().toEpochMilli()
            val end = LocalDate.now().plusDays(90)
                .atTime(23, 59).atZone(zone).toInstant().toEpochMilli()
            val result = try {
                val events = calendarEventSource.readEvents(start, end)
                val stats = if (events.isEmpty()) {
                    CalendarImportStats()
                } else {
                    repository.upsertCalendarTasks(events)
                }
                val pushed = calendarSync?.pushMissing() ?: 0
                CalendarSyncResult(
                    imported = stats.added,
                    updated = stats.updated,
                    found = stats.found,
                    pushed = pushed
                )
            } catch (e: Exception) {
                CalendarSyncResult(error = e.message ?: e.javaClass.simpleName)
            }
            if (onFinished != null) {
                withContext(Dispatchers.Main) { onFinished(result) }
            }
        }
    }

    fun saveGoogleCredentials(clientId: String, clientSecret: String) {
        googleTasksAuth?.clientId = clientId
        googleTasksAuth?.clientSecret = clientSecret
    }

    fun googleCredentials(): Pair<String, String> =
        (googleTasksAuth?.clientId ?: "") to (googleTasksAuth?.clientSecret ?: "")

    fun isGoogleTasksSignedIn(): Boolean = googleTasks?.isSignedIn == true

    /** True when the APK already carries an OAuth client, so the user only presses one button. */
    fun hasBuiltInGoogleClient(): Boolean = googleTasksAuth?.hasBuiltInClient == true

    fun signOutGoogleTasks() {
        googleTasksAuth?.signOut()
    }

    /** Runs the OAuth flow; [onResult] receives an error text or null on success. */
    fun signInGoogleTasks(openBrowser: (String) -> Unit, onResult: (String?) -> Unit) {
        val auth = googleTasksAuth
        if (auth == null) {
            onResult("Google Задачи недоступны")
            return
        }
        viewModelScope.launch {
            val error = auth.signIn(openBrowser)
            withContext(Dispatchers.Main) { onResult(error) }
        }
    }

    /** Downloads Google Tasks (Google Calendar reminders) and merges them into the task list. */
    fun syncGoogleTasks(onFinished: (String) -> Unit) {
        val source = googleTasks
        if (source == null) {
            onFinished("Google Задачи недоступны")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val text = try {
                val result = source.fetchTasks()
                val items = result.getOrNull()
                when {
                    result.isFailure || items == null -> {
                        "Не удалось загрузить задачи Google: " +
                            (result.exceptionOrNull()?.message ?: "неизвестная ошибка")
                    }
                    items.isEmpty() -> "В Google Задачах ничего нет"
                    else -> {
                        val stats = repository.upsertGoogleTasks(items)
                        if (stats.added == 0 && stats.updated == 0) {
                            "Задачи Google без изменений · всего: ${stats.found}"
                        } else {
                            buildString {
                                append("Задачи Google: новых ${stats.added}")
                                if (stats.updated > 0) append(", обновлено ${stats.updated}")
                                append(" · всего: ${stats.found}")
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                "Ошибка загрузки задач Google: ${e.message ?: e.javaClass.simpleName}"
            }
            withContext(Dispatchers.Main) { onFinished(text) }
        }
    }

    /** Builds the text of the calendar diagnostics dialog (long press on the refresh button). */    fun calendarDiagnostics(onResult: (String) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val zone = ZoneId.systemDefault()
            val start = LocalDate.now().minusDays(7)
                .atStartOfDay(zone).toInstant().toEpochMilli()
            val end = LocalDate.now().plusDays(90)
                .atTime(23, 59).atZone(zone).toInstant().toEpochMilli()
            val summary = try {
                calendarEventSource.summarize(start, end)
            } catch (e: Exception) {
                null
            }
            val text = if (summary == null) {
                "Не удалось прочитать календарь"
            } else {
                buildString {
                    appendLine("Календарей на телефоне: ${summary.calendars.size}")
                    summary.calendars.forEach { calendar ->
                        append("• ")
                        append(calendar.name)
                        append(" — ")
                        append(calendar.events)
                        append(" в окне / ")
                        append(calendar.total)
                        append(" всего")
                        if (!calendar.visible) append(" (скрыт)")
                        append(" · ")
                        appendLine(calendar.accountType)
                    }
                    appendLine()
                    append("Событий за −7…+90 дней: ")
                    appendLine(summary.eventsInWindow)
                    append("Из них без времени окончания (напоминания): ")
                    appendLine(summary.remindersInWindow)
                    appendLine()
                    append("Строк в таблице событий всего: ")
                    appendLine(summary.rowsTotal)
                    append("• удалённых: ")
                    appendLine(summary.rowsDeleted)
                    append("• без даты начала: ")
                    appendLine(summary.rowsWithoutStart)
                    append("• раньше окна: ")
                    appendLine(summary.rowsBefore)
                    append("• позже окна: ")
                    appendLine(summary.rowsAfter)
                    append("• повторяющихся: ")
                    appendLine(summary.rowsRecurring)
                    append("• с будильником: ")
                    appendLine(summary.rowsWithAlarm)
                    append("Напоминаний-будильников в базе: ")
                    appendLine(summary.reminderRows)
                    appendLine()
                    append(
                        "Если строк в таблице событий мало (десятки), значит напоминания " +
                            "Google Календаря системе не отдаются — они живут только внутри " +
                            "приложения Google Календарь."
                    )
                }
            }
            withContext(Dispatchers.Main) { onResult(text) }
        }
    }

    private fun loadTasks() {        viewModelScope.launch {
            combine(
                combine(repository.allTasks, repository.allGroups) { tasks, groups ->
                    tasks to groups
                },
                collapsedGroups,
                expandedFutureGroups
            ) { (tasks, groups), collapsed, expandedFuture ->
                TaskBundle(tasks, groups, collapsed, expandedFuture)
            }
                .catch { e ->
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = e.message
                    )
                }
                .collectLatest { bundle ->
                    _uiState.value = _uiState.value.copy(
                        days = buildDays(
                            bundle.tasks,
                            bundle.groups,
                            bundle.collapsed,
                            bundle.expandedFuture
                        ),
                        groups = bundle.groups
                            .sortedBy { it.title.lowercase() }
                            .map { GroupOption(id = it.id, title = it.title) },
                        completed = buildCompleted(bundle.tasks, bundle.groups),
                        isLoading = false
                    )
                    withContext(Dispatchers.IO) {
                        reminderSync?.sync(bundle.tasks)
                    }
                }
        }
    }

    private data class TaskBundle(
        val tasks: List<Task>,
        val groups: List<TaskGroup>,
        val collapsed: Set<Long>,
        val expandedFuture: Set<Long>
    )

    private fun dayLabel(date: LocalDate, today: LocalDate): String = when {
        date == today -> "Сегодня"
        date == today.plusDays(1) -> "Завтра"
        date.year == today.year -> date.format(dayFormatter)
        else -> date.format(dayWithYearFormatter)
    }

    private fun buildDays(
        tasks: List<Task>,
        groups: List<TaskGroup>,
        collapsed: Set<Long>,
        expandedFuture: Set<Long>
    ): List<TaskDay> {
        val today = LocalDate.now()
        val groupsById = groups.associateBy { it.id }
        val activeTasks = tasks.filter { !it.completed }
        val groupedTasks = activeTasks
            .filter { it.groupId != null && groupsById.containsKey(it.groupId) }
            .groupBy { it.groupId!! }
        val singleTasks = activeTasks.filter { it.groupId == null || !groupsById.containsKey(it.groupId) }

        val entries = mutableListOf<AnchoredEntry>()

        singleTasks.forEach { task ->
            entries += AnchoredEntry(
                date = task.eventDateTime.toLocalDate(),
                dateTime = task.eventDateTime,
                isPriority = task.isPriority,
                isSnoozed = task.isSnoozed(today),
                id = task.id,
                entry = TaskEntry.Single(task.toUiItem(today))
            )
        }

        groupedTasks.forEach { (groupId, groupTasks) ->
            val group = groupsById[groupId] ?: return@forEach
            val earliest = groupTasks.minOf { it.eventDateTime }
            val groupDate = earliest.toLocalDate()

            val byDay = groupTasks
                .groupBy { it.eventDateTime.toLocalDate() }
                .toSortedMap()
            val showDayHeaders = byDay.size > 1

            val visibleDays = byDay.entries.filter { !it.key.isAfter(today) }
            val futureDays = byDay.entries.filter { it.key.isAfter(today) }
            val shownDays: List<Map.Entry<LocalDate, List<Task>>>
            val hiddenDays: List<Map.Entry<LocalDate, List<Task>>>
            if (visibleDays.isEmpty() && futureDays.isNotEmpty()) {
                shownDays = listOf(futureDays.first())
                hiddenDays = futureDays.drop(1)
            } else {
                shownDays = visibleDays
                hiddenDays = futureDays
            }

            fun childrenOf(days: List<Map.Entry<LocalDate, List<Task>>>): List<TaskItem> {
                val children = mutableListOf<TaskItem>()
                days.forEach { (date, tasksOnDate) ->
                    val (snoozed, active) = tasksOnDate.partition {
                        it.isSnoozed(today) && !it.isPriority
                    }
                    val ordered = active.sortedWith(taskComparator) +
                        snoozed.sortedWith(compareBy<Task> { it.eventDateTime }.thenBy { it.id })
                    ordered.forEachIndexed { index, task ->
                        children += task.toUiItem(
                            today = today,
                            dayHeader = if (showDayHeaders && index == 0) {
                                dayLabel(date, today)
                            } else {
                                null
                            }
                        )
                    }
                }
                return children
            }

            entries += AnchoredEntry(
                date = groupDate,
                dateTime = earliest,
                isPriority = group.isPriority,
                isSnoozed = group.isSnoozed(today),
                id = groupId,
                entry = TaskEntry.Grouped(
                    GroupItem(
                        id = group.id,
                        title = group.title,
                        time = earliest.format(timeFormatter),
                        isPriority = group.isPriority,
                        isSnoozed = group.isSnoozed(today),
                        expanded = groupId !in collapsed,
                        completionRule = group.completionRule
                            ?: GroupCompletionRule.MOVE_ALL_TO_TOMORROW,
                        tasks = childrenOf(shownDays),
                        futureTasks = childrenOf(hiddenDays),
                        futureExpanded = groupId in expandedFuture,
                        taskCount = groupTasks.size,
                        note = group.note?.takeIf { it.isNotBlank() }
                    )
                )
            )
        }

        return entries
            .groupBy { it.date }
            .toSortedMap()
            .map { (date, dayEntries) ->
                val (snoozed, active) = dayEntries.partition { it.isSnoozed }
                val ordered = active.sortedWith(
                    compareByDescending<AnchoredEntry> { it.isPriority }
                        .thenBy { it.dateTime }
                        .thenBy { it.id }
                ) + snoozed.sortedWith(
                    compareBy<AnchoredEntry> { it.dateTime }.thenBy { it.id }
                )

                TaskDay(
                    date = date,
                    label = dayLabel(date, today),
                    entries = ordered.map { it.entry }
                )
            }
    }

    private val taskComparator = compareByDescending<Task> { it.isPriority }
        .thenBy { it.eventDateTime }
        .thenBy { it.id }

    private fun buildCompleted(tasks: List<Task>, groups: List<TaskGroup>): List<CompletedTaskItem> {
        val groupsById = groups.associateBy { it.id }
        return tasks
            .filter { it.completed }
            .sortedByDescending { it.completedAt ?: it.eventDateTime }
            .map { task ->
                CompletedTaskItem(
                    id = task.id,
                    title = task.title,
                    groupTitle = task.groupId?.let { groupsById[it]?.title },
                    scheduledLabel = task.eventDateTime.format(shortDayFormatter) +
                        ", " + task.eventDateTime.format(timeFormatter),
                    completedLabel = task.completedAt
                        ?.let { "Выполнено " + it.format(shortDayFormatter) }
                        ?: "Выполнено"
                )
            }
    }

    private fun Task.isSnoozed(today: LocalDate): Boolean =
        snoozedUntil?.let { !it.isBefore(today) } ?: false

    private fun TaskGroup.isSnoozed(today: LocalDate): Boolean =
        snoozedUntil?.let { !it.isBefore(today) } ?: false

    private fun Task.toUiItem(today: LocalDate, dayHeader: String? = null) = TaskItem(
        id = id,
        title = title,
        time = eventDateTime.format(timeFormatter),
        isPriority = isPriority,
        isSnoozed = isSnoozed(today),
        completed = completed,
        recurrenceLabel = recurrence?.shortLabel,
        dayHeader = dayHeader,
        note = note?.takeIf { it.isNotBlank() },
        reminderLabel = reminderMinutes?.let { ReminderOption.fromMinutes(it).shortLabel }
    )

    private data class AnchoredEntry(
        val date: LocalDate,
        val dateTime: LocalDateTime,
        val isPriority: Boolean,
        val isSnoozed: Boolean,
        val id: Long,
        val entry: TaskEntry
    )

    suspend fun getTask(taskId: Long): Task? = repository.getTask(taskId)

    fun saveTask(taskId: Long?, input: TaskInput) {
        viewModelScope.launch {
            if (taskId == null) {
                val newId = repository.insertTask(
                    Task(
                        title = input.title,
                        eventDateTime = input.eventDateTime,
                        isPriority = input.isPriority,
                        groupId = input.groupId,
                        recurrence = input.recurrence,
                        note = input.note,
                        reminderMinutes = input.reminderMinutes
                    )
                )
                calendarSync?.push(newId)
            } else {
                val existing = repository.getTask(taskId) ?: return@launch
                repository.updateTask(
                    existing.copy(
                        title = input.title,
                        eventDateTime = input.eventDateTime,
                        isPriority = input.isPriority,
                        groupId = input.groupId,
                        recurrence = input.recurrence,
                        note = input.note,
                        reminderMinutes = input.reminderMinutes
                    )
                )
                calendarSync?.push(taskId)
            }
        }
    }

    fun deleteTask(taskId: Long) {
        viewModelScope.launch {
            calendarSync?.remove(taskId)
            repository.deleteTaskById(taskId)
        }
    }

    fun toggleCompletion(task: TaskItem) {
        viewModelScope.launch {
            val entity = repository.getTask(task.id) ?: return@launch
            val recurrence = entity.recurrence
            when {
                entity.completed -> repository.markNotCompleted(entity.id)
                recurrence != null -> repository.rescheduleTask(
                    entity.id,
                    recurrence.nextOccurrence(entity.eventDateTime, LocalDateTime.now())
                )
                else -> repository.markCompleted(entity.id, LocalDateTime.now())
            }
            calendarSync?.push(entity.id)
        }
    }

    fun restoreCompleted(taskId: Long) {
        viewModelScope.launch {
            repository.markNotCompleted(taskId)
            calendarSync?.push(taskId)
        }
    }

    fun deleteCompleted(taskId: Long) {
        viewModelScope.launch {
            calendarSync?.remove(taskId)
            repository.deleteCompletedTask(taskId)
        }
    }

    fun clearCompleted() {
        viewModelScope.launch {
            repository.getCompletedTasksOnce().forEach { task ->
                calendarSync?.remove(task)
            }
            repository.clearCompletedTasks()
        }
    }

    fun togglePriority(task: TaskItem) {
        viewModelScope.launch {
            val priority = !task.isPriority
            repository.setPriority(task.id, priority)
            if (priority && task.isSnoozed) {
                repository.setSnoozedUntil(task.id, null)
            }
        }
    }

    fun toggleSnooze(task: TaskItem) {
        viewModelScope.launch {
            val snooze = !task.isSnoozed
            repository.setSnoozedUntil(task.id, if (snooze) LocalDate.now() else null)
            if (snooze && task.isPriority) {
                repository.setPriority(task.id, false)
            }
        }
    }

    fun toggleGroupExpanded(groupId: Long) {
        collapsedGroups.value = collapsedGroups.value.let { current ->
            if (groupId in current) current - groupId else current + groupId
        }
    }

    fun toggleGroupFuture(groupId: Long) {
        expandedFutureGroups.value = expandedFutureGroups.value.let { current ->
            if (groupId in current) current - groupId else current + groupId
        }
    }

    fun setGroupNote(groupId: Long, note: String?) {
        viewModelScope.launch {
            repository.setGroupNote(groupId, note?.takeIf { it.isNotBlank() })
        }
    }

    fun toggleGroupPriority(group: GroupItem) {
        viewModelScope.launch {
            val priority = !group.isPriority
            repository.setGroupPriority(group.id, priority)
            if (priority && group.isSnoozed) {
                repository.setGroupSnoozedUntil(group.id, null)
            }
        }
    }

    fun toggleGroupSnooze(group: GroupItem) {
        viewModelScope.launch {
            val snooze = !group.isSnoozed
            repository.setGroupSnoozedUntil(group.id, if (snooze) LocalDate.now() else null)
            if (snooze && group.isPriority) {
                repository.setGroupPriority(group.id, false)
            }
        }
    }

    fun renameGroup(groupId: Long, title: String) {
        if (title.isBlank()) return
        viewModelScope.launch {
            repository.renameGroup(groupId, title)
        }
    }

    fun setGroupCompletionRule(groupId: Long, rule: GroupCompletionRule) {
        viewModelScope.launch {
            repository.setGroupCompletionRule(groupId, rule)
        }
    }

    fun completeGroup(group: GroupItem) {
        viewModelScope.launch {
            val now = LocalDateTime.now()
            val today = now.toLocalDate()
            val activeTasks = repository.getTasksForGroup(group.id).filter { !it.completed }
            if (activeTasks.isEmpty()) return@launch

            // Задачи «на сейчас»: всё, что не позже сегодняшнего дня. Если таких нет,
            // работаем с самым ранним днём группы (например, группа целиком на завтра).
            val current = activeTasks.filter { !it.eventDateTime.toLocalDate().isAfter(today) }
            val targets = current.ifEmpty {
                val earliest = activeTasks.minOf { it.eventDateTime.toLocalDate() }
                activeTasks.filter { it.eventDateTime.toLocalDate() == earliest }
            }

            targets.forEach { task ->
                val taskDay = task.eventDateTime.toLocalDate()
                // Просроченное подтягиваем на сегодня, остальное сдвигаем на день вперёд.
                val targetDay = if (taskDay.isBefore(today)) today else taskDay.plusDays(1)
                val moveForward =
                    group.completionRule == GroupCompletionRule.MOVE_ALL_TO_TOMORROW ||
                        task.recurrence != null
                if (moveForward) {
                    repository.rescheduleTask(
                        task.id,
                        LocalDateTime.of(targetDay, task.eventDateTime.toLocalTime())
                    )
                } else {
                    repository.markCompleted(task.id, now)
                }
                calendarSync?.push(task.id)
            }
        }
    }

    fun deleteGroup(groupId: Long) {
        viewModelScope.launch {
            repository.deleteGroup(groupId)
        }
    }

    fun createGroup(
        title: String,
        taskIds: List<Long> = emptyList(),
        onCreated: (Long) -> Unit = {}
    ) {
        if (title.isBlank()) return
        viewModelScope.launch {
            val groupId = repository.createGroup(title)
            if (taskIds.isNotEmpty()) {
                repository.assignTasksToGroup(taskIds, groupId)
            }
            onCreated(groupId)
        }
    }

    fun assignTasksToGroup(taskIds: List<Long>, groupId: Long?) {
        if (taskIds.isEmpty()) return
        viewModelScope.launch {
            repository.assignTasksToGroup(taskIds, groupId)
        }
    }

    /** Writes a backup file into the app storage; [onFinished] gets a status text. */
    fun createBackup(onFinished: (String) -> Unit = {}) {
        val manager = backupManager
        if (manager == null) {
            onFinished("Резервные копии недоступны")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val text = try {
                val snapshot = repository.exportSnapshot()
                val backup = manager.write(snapshot)
                manager.prune()
                "Копия сохранена: ${backup.file.name}"
            } catch (e: Exception) {
                "Не удалось сохранить копию: ${e.message ?: e.javaClass.simpleName}"
            }
            withContext(Dispatchers.Main) { onFinished(text) }
        }
    }

    /** Produces the JSON of a fresh backup, e.g. to be written into a user-chosen file. */
    fun exportJson(onReady: (String?) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val json = runCatching { TaskBackup.toJson(repository.exportSnapshot()) }.getOrNull()
            withContext(Dispatchers.Main) { onReady(json) }
        }
    }

    fun backupFiles(onResult: (List<BackupManager.BackupFile>) -> Unit) {
        val manager = backupManager
        if (manager == null) {
            onResult(emptyList())
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val files = runCatching { manager.list() }.getOrDefault(emptyList())
            withContext(Dispatchers.Main) { onResult(files) }
        }
    }

    fun backupBytes(file: java.io.File): ByteArray? =
        runCatching { backupManager?.read(file) }.getOrNull()

    /**
     * Reads a backup or a Google Takeout export picked by the user and applies it.
     * [onFinished] gets a human readable report.
     */
    fun importFromUri(uri: android.net.Uri, onFinished: (String) -> Unit) {
        val manager = backupManager
        if (manager == null) {
            onFinished("Импорт недоступен")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val text = try {
                val parsed = TaskBackup.parse(manager.read(uri))
                when (parsed) {
                    is TaskBackup.Parsed.AppBackup -> {
                        val stats = repository.restore(parsed.snapshot, replaceExisting = false)
                        report("Резервная копия", stats)
                    }
                    is TaskBackup.Parsed.GoogleTasks -> {
                        if (parsed.rows.isEmpty()) {
                            "В файле нет задач Google"
                        } else {
                            val stats = repository.importGoogleTasks(parsed.rows)
                            buildString {
                                append("Импорт Google Задач: новых ${stats.added}")
                                if (stats.updated > 0) append(", обновлено ${stats.updated}")
                                append(" · всего в файле: ${stats.found}")
                            }
                        }
                    }
                    TaskBackup.Parsed.Unknown ->
                        "Не удалось распознать файл. Подойдёт копия приложения или Tasks.json из Google Takeout."
                }
            } catch (e: Exception) {
                "Ошибка импорта: ${e.message ?: e.javaClass.simpleName}"
            }
            withContext(Dispatchers.Main) { onFinished(text) }
        }
    }

    /** Restores a stored backup file, optionally replacing everything that is in the app now. */
    fun restoreFromFile(
        file: java.io.File,
        replaceExisting: Boolean,
        onFinished: (String) -> Unit
    ) {
        val manager = backupManager
        if (manager == null) {
            onFinished("Восстановление недоступно")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val text = try {
                val parsed = TaskBackup.parse(manager.read(file))
                when (parsed) {
                    is TaskBackup.Parsed.AppBackup -> {
                        val stats = repository.restore(parsed.snapshot, replaceExisting)
                        report("Восстановлено", stats)
                    }
                    is TaskBackup.Parsed.GoogleTasks -> {
                        val stats = repository.importGoogleTasks(parsed.rows)
                        buildString {
                            append("Импорт Google Задач: новых ${stats.added}")
                            if (stats.updated > 0) append(", обновлено ${stats.updated}")
                            append(" · всего в файле: ${stats.found}")
                        }
                    }
                    TaskBackup.Parsed.Unknown -> "Файл не похож на резервную копию"
                }
            } catch (e: Exception) {
                "Ошибка восстановления: ${e.message ?: e.javaClass.simpleName}"
            }
            withContext(Dispatchers.Main) { onFinished(text) }
        }
    }

    private fun report(prefix: String, stats: RestoreStats): String =
        "$prefix: задач ${stats.addedTasks}, групп ${stats.addedGroups}"
}
