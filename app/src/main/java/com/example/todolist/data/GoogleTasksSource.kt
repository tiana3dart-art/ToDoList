package com.example.todolist.data

import android.net.Uri
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** One Google Task (the same thing Google Calendar shows in its "Reminders" section). */
data class GoogleTaskItem(
    val key: String,
    val title: String,
    val notes: String?,
    val due: LocalDateTime?,
    val completed: Boolean,
    val listName: String
)

/** Reads every task list of the signed-in account through the Google Tasks API. */
class GoogleTasksSource(private val auth: GoogleTasksAuth) {

    val isConfigured: Boolean get() = auth.isConfigured

    val isSignedIn: Boolean get() = auth.isSignedIn

    suspend fun fetchTasks(): Result<List<GoogleTaskItem>> {
        val token = auth.accessToken()
            ?: return Result.failure(IllegalStateException("Нужно войти в аккаунт Google"))

        val lists = GoogleHttp.getJson("$API/users/@me/lists?maxResults=100", token)
            ?: return Result.failure(IllegalStateException("Google не вернул список задач"))

        val result = mutableListOf<GoogleTaskItem>()
        val listsArray = lists.optJSONArray("items") ?: return Result.success(emptyList())
        for (i in 0 until listsArray.length()) {
            val list = listsArray.optJSONObject(i) ?: continue
            val listId = list.optString("id").takeIf { it.isNotEmpty() } ?: continue
            val listName = list.optString("title").takeIf { it.isNotEmpty() } ?: "Задачи"
            readList(token, listId, listName, result)
        }
        return Result.success(result.sortedBy { it.due ?: LocalDateTime.MAX })
    }

    private fun readList(
        token: String,
        listId: String,
        listName: String,
        target: MutableList<GoogleTaskItem>
    ) {
        var pageToken: String? = null
        do {
            val url = buildString {
                append("$API/lists/")
                append(Uri.encode(listId))
                append("/tasks?maxResults=100&showCompleted=true&showHidden=true")
                if (pageToken != null) append("&pageToken=").append(Uri.encode(pageToken))
            }
            val page = GoogleHttp.getJson(url, token) ?: return
            val items = page.optJSONArray("items") ?: return
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                val id = item.optString("id").takeIf { it.isNotEmpty() } ?: continue
                if (item.optBoolean("deleted")) continue
                val title = item.optString("title").takeIf { it.isNotBlank() } ?: continue
                target += GoogleTaskItem(
                    key = "$KEY_PREFIX$listId:$id",
                    title = title,
                    notes = item.optString("notes").takeIf { it.isNotBlank() },
                    due = parseDue(item.optString("due")),
                    completed = item.optString("status") == "completed",
                    listName = listName
                )
            }
            pageToken = page.optString("nextPageToken").takeIf { it.isNotEmpty() }
        } while (pageToken != null)
    }

    /**
     * Google Tasks stores a due date only, always as midnight UTC. Midnight therefore means "date
     * without time" and is shown at a comfortable hour of the local day.
     */
    private fun parseDue(raw: String?): LocalDateTime? {
        if (raw.isNullOrBlank()) return null
        val instant = runCatching { Instant.parse(raw) }.getOrNull() ?: return null
        val utc = instant.atZone(ZoneId.of("UTC"))
        val localDate: LocalDate = utc.toLocalDate()
        return if (utc.toLocalTime() == LocalTime.MIDNIGHT) {
            LocalDateTime.of(localDate, DEFAULT_DUE_TIME)
        } else {
            instant.atZone(ZoneId.systemDefault()).toLocalDateTime()
        }
    }

    companion object {
        private const val API = "https://tasks.googleapis.com/tasks/v1"
        const val KEY_PREFIX = "gtask:"
        val DEFAULT_DUE_TIME: LocalTime = LocalTime.of(9, 0)
        val DUE_FORMAT: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE_TIME
    }
}
