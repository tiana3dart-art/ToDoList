package com.example.todolist.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.zip.ZipInputStream

/**
 * Reads and writes the app's data as JSON and understands Google Takeout exports, so reminders can
 * be imported in bulk without any Google Cloud setup.
 */
object TaskBackup {

    private const val APP_TAG = "ToDoList"
    private const val FORMAT_VERSION = 1
    private const val DEFAULT_HOUR = 9

    data class Snapshot(val groups: List<TaskGroup>, val tasks: List<Task>)

    /** One entry of a Google Tasks export (Tasks.json inside Takeout). */
    data class GoogleTaskRow(
        val id: String?,
        val title: String,
        val notes: String?,
        val due: LocalDateTime?,
        val completed: Boolean,
        val completedAt: LocalDateTime?,
        val parent: String?
    ) {
        /** Stable key so a repeated import updates tasks instead of duplicating them. */
        val key: String
            get() = "gtask:" + (id ?: (title + "|" + (due?.toString() ?: "")))
    }

    sealed interface Parsed {
        data class AppBackup(val snapshot: Snapshot) : Parsed
        data class GoogleTasks(val rows: List<GoogleTaskRow>) : Parsed
        data object Unknown : Parsed
    }

    fun toJson(snapshot: Snapshot, exportedAt: LocalDateTime = LocalDateTime.now()): String {
        val root = JSONObject()
        root.put("app", APP_TAG)
        root.put("version", FORMAT_VERSION)
        root.put("exportedAt", exportedAt.toString())

        val groups = JSONArray()
        snapshot.groups.forEach { group ->
            groups.put(
                JSONObject()
                    .put("id", group.id)
                    .put("title", group.title)
                    .put("isPriority", group.isPriority)
                    .put("snoozedUntil", group.snoozedUntil?.toString() ?: JSONObject.NULL)
                    .put("completionRule", group.completionRule?.name ?: JSONObject.NULL)
                    .put("note", group.note ?: JSONObject.NULL)
            )
        }
        root.put("groups", groups)

        val tasks = JSONArray()
        snapshot.tasks.forEach { task ->
            tasks.put(
                JSONObject()
                    .put("id", task.id)
                    .put("title", task.title)
                    .put("eventDateTime", task.eventDateTime.toString())
                    .put("isPriority", task.isPriority)
                    .put("snoozedUntil", task.snoozedUntil?.toString() ?: JSONObject.NULL)
                    .put("completed", task.completed)
                    .put("completedAt", task.completedAt?.toString() ?: JSONObject.NULL)
                    .put("recurrence", task.recurrence?.name ?: JSONObject.NULL)
                    .put("calendarEventKey", task.calendarEventKey ?: JSONObject.NULL)
                    .put("groupId", task.groupId ?: JSONObject.NULL)
                    .put("note", task.note ?: JSONObject.NULL)
                    .put("reminderMinutes", task.reminderMinutes ?: JSONObject.NULL)
            )
        }
        root.put("tasks", tasks)
        return root.toString(2)
    }

    /** Detects the file type: a plain backup, a Takeout zip, or a single Tasks.json. */
    fun parse(bytes: ByteArray): Parsed {
        if (isZip(bytes)) return parseZip(bytes)
        val text = String(bytes, Charsets.UTF_8).trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        return when {
            text.startsWith("{") -> parseRoot(JSONObject(text))
            text.startsWith("[") -> Parsed.GoogleTasks(parseGoogleTasksArray(JSONArray(text)))
            else -> Parsed.Unknown
        }
    }

    private fun isZip(bytes: ByteArray): Boolean =
        bytes.size > 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()

    private fun parseZip(bytes: ByteArray): Parsed {
        val rows = mutableListOf<GoogleTaskRow>()
        var appBackup: Snapshot? = null
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name.replace('\\', '/')
                if (entry.isDirectory || !name.endsWith(".json", ignoreCase = true)) {
                    zip.closeEntry()
                    continue
                }
                val lower = name.lowercase()
                val isTasks = lower.contains("/tasks/") || lower.substringAfterLast('/')
                    .startsWith("tasks", ignoreCase = true)
                if (!isTasks) {
                    zip.closeEntry()
                    continue
                }
                val text = zip.readBytes().toString(Charsets.UTF_8).trim()
                zip.closeEntry()
                when (val parsed = runCatching { parseRoot(JSONObject(text)) }.getOrNull()) {
                    is Parsed.GoogleTasks -> rows += parsed.rows
                    is Parsed.AppBackup -> appBackup = parsed.snapshot
                    else -> Unit
                }
            }
        }
        return when {
            appBackup != null -> Parsed.AppBackup(appBackup!!)
            rows.isNotEmpty() -> Parsed.GoogleTasks(rows)
            else -> Parsed.Unknown
        }
    }

    private fun parseRoot(root: JSONObject): Parsed {
        if (root.optString("app") == APP_TAG && root.has("tasks")) {
            return Parsed.AppBackup(parseAppBackup(root))
        }
        val items = root.optJSONArray("items")
        if (items != null) return Parsed.GoogleTasks(parseGoogleTasksArray(items))
        if (root.has("tasks") && root.optJSONArray("tasks") != null) {
            return Parsed.AppBackup(parseAppBackup(root))
        }
        return Parsed.Unknown
    }

    private fun parseAppBackup(root: JSONObject): Snapshot {
        val groupsJson = root.optJSONArray("groups") ?: JSONArray()
        val groups = (0 until groupsJson.length()).mapNotNull { index ->
            val item = groupsJson.optJSONObject(index) ?: return@mapNotNull null
            val title = item.text("title") ?: return@mapNotNull null
            TaskGroup(
                id = item.optLong("id", 0L),
                title = title,
                isPriority = item.optBoolean("isPriority", false),
                snoozedUntil = item.text("snoozedUntil")?.toLocalDateOrNull(),
                completionRule = GroupCompletionRule.fromName(item.text("completionRule")),
                note = item.text("note")
            )
        }

        val tasksJson = root.optJSONArray("tasks") ?: JSONArray()
        val tasks = (0 until tasksJson.length()).mapNotNull { index ->
            val item = tasksJson.optJSONObject(index) ?: return@mapNotNull null
            val title = item.text("title") ?: return@mapNotNull null
            val dateTime = item.text("eventDateTime")?.toLocalDateTimeOrNull()
                ?: return@mapNotNull null
            Task(
                id = item.optLong("id", 0L),
                title = title,
                eventDateTime = dateTime,
                isPriority = item.optBoolean("isPriority", false),
                snoozedUntil = item.text("snoozedUntil")?.toLocalDateOrNull(),
                completed = item.optBoolean("completed", false),
                completedAt = item.text("completedAt")?.toLocalDateTimeOrNull(),
                recurrence = item.text("recurrence")?.let { name ->
                    Recurrence.entries.firstOrNull { it.name == name }
                },
                calendarEventKey = item.text("calendarEventKey"),
                groupId = item.text("groupId")?.toLongOrNull(),
                note = item.text("note"),
                reminderMinutes = item.text("reminderMinutes")?.toIntOrNull()
            )
        }
        return Snapshot(groups = groups, tasks = tasks)
    }

    private fun parseGoogleTasksArray(array: JSONArray): List<GoogleTaskRow> {
        val rows = mutableListOf<GoogleTaskRow>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            if (item.optBoolean("deleted", false) || item.optBoolean("hidden", false)) continue
            val title = item.text("title") ?: continue
            val due = item.text("due")?.toInstantOrNull()?.let { instant ->
                instant.atZone(ZoneId.systemDefault()).toLocalDate().atTime(DEFAULT_HOUR, 0)
            }
            val completed = item.text("status") == "completed"
            rows += GoogleTaskRow(
                id = item.text("id"),
                title = title,
                notes = item.text("notes"),
                due = due,
                completed = completed,
                completedAt = item.text("completed")?.toInstantOrNull()
                    ?.atZone(ZoneId.systemDefault())?.toLocalDateTime(),
                parent = item.text("parent")
            )
        }
        return rows
    }

    private fun JSONObject.text(name: String): String? {
        if (isNull(name)) return null
        val value = optString(name)
        return value.takeIf { it.isNotBlank() && it != "null" }
    }

    private fun String.toLocalDateOrNull(): LocalDate? =
        runCatching { LocalDate.parse(this) }.getOrNull()

    private fun String.toLocalDateTimeOrNull(): LocalDateTime? =
        runCatching { LocalDateTime.parse(this) }.getOrNull()

    private fun String.toInstantOrNull(): Instant? {
        runCatching { Instant.parse(this) }.getOrNull()?.let { return it }
        runCatching { OffsetDateTime.parse(this).toInstant() }.getOrNull()?.let { return it }
        return runCatching { LocalDateTime.parse(this).atZone(ZoneId.systemDefault()).toInstant() }
            .getOrNull()
    }
}
