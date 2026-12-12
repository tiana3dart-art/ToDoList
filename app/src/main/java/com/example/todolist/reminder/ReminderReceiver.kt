package com.example.todolist.reminder

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.todolist.MainActivity
import com.example.todolist.R
import com.example.todolist.data.TaskDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import java.util.Locale

class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val taskId = intent.getLongExtra(EXTRA_TASK_ID, -1L)
        if (taskId <= 0L) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val dao = TaskDatabase.getDatabase(appContext).taskDao()
                val task = dao.getTaskById(taskId)
                if (task != null && !task.completed) {
                    notify(
                        appContext,
                        taskId,
                        task.title,
                        task.note,
                        task.eventDateTime.format(timeFormatter)
                    )
                }
                // The fired alarm frees a slot, so pull the next reminders into the schedule.
                ReminderScheduler(appContext).sync(dao.getActiveTasksOnce())
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun notify(
        context: Context,
        taskId: Long,
        title: String,
        note: String?,
        timeLabel: String
    ) {
        val manager = NotificationManagerCompat.from(context)
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val channelId = ensureChannel(context)
        val contentIntent = PendingIntent.getActivity(
            context,
            taskId.toInt(),
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val body = if (note.isNullOrBlank()) timeLabel else "$timeLabel · $note"
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()

        runCatching { manager.notify(taskId.toInt(), notification) }
    }

    private fun ensureChannel(context: Context): String {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.reminder_channel_name),
                    NotificationManager.IMPORTANCE_HIGH
                )
            )
        }
        return CHANNEL_ID
    }

    companion object {
        const val ACTION_REMIND = "com.example.todolist.action.REMIND"
        const val EXTRA_TASK_ID = "task_id"
        private const val CHANNEL_ID = "task_reminders"
        private val timeFormatter = DateTimeFormatter.ofPattern("d MMMM, HH:mm", Locale("ru"))
    }
}
