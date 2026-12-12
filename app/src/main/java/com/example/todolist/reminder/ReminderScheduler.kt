package com.example.todolist.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.todolist.data.Task
import java.time.LocalDateTime
import java.time.ZoneId

/** Keeps the system alarms in sync with the tasks that have a reminder set. */
fun interface TaskReminderSync {
    fun sync(tasks: List<Task>)
}

class ReminderScheduler(private val context: Context) : TaskReminderSync {

    private val alarmManager = context.getSystemService(AlarmManager::class.java)
    private val prefs = context.getSharedPreferences("reminders", Context.MODE_PRIVATE)

    override fun sync(tasks: List<Task>) {
        val now = LocalDateTime.now()
        val desired = tasks
            .filter { !it.completed }
            .mapNotNull { task ->
                val minutes = task.reminderMinutes ?: return@mapNotNull null
                val triggerAt = task.eventDateTime.minusMinutes(minutes.toLong())
                if (triggerAt.isBefore(now)) null else task.id to triggerAt
            }
            .sortedBy { it.second }
            .take(MAX_ALARMS)
            .toMap()

        val previouslyScheduled = prefs.getStringSet(KEY_SCHEDULED, emptySet())
            .orEmpty()
            .mapNotNull { it.toLongOrNull() }
        (previouslyScheduled - desired.keys).forEach { cancel(it) }

        val scheduled = desired.mapNotNull { (taskId, triggerAt) ->
            if (schedule(taskId, triggerAt)) taskId else null
        }

        prefs.edit()
            .putStringSet(KEY_SCHEDULED, scheduled.map { it.toString() }.toSet())
            .apply()
    }

    fun cancel(taskId: Long) {
        alarmManager.cancel(pendingIntent(taskId))
        val remaining = prefs.getStringSet(KEY_SCHEDULED, emptySet())
            .orEmpty()
            .filter { it != taskId.toString() }
            .toSet()
        prefs.edit().putStringSet(KEY_SCHEDULED, remaining).apply()
    }

    private fun schedule(taskId: Long, triggerAt: LocalDateTime): Boolean {
        val millis = triggerAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val pending = pendingIntent(taskId)
        val canScheduleExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            alarmManager.canScheduleExactAlarms()
        // The system caps alarms per app (500 on Android 12+); one failure must not kill the process.
        return runCatching {
            if (canScheduleExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pending)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pending)
            }
        }.isSuccess
    }

    private fun pendingIntent(taskId: Long): PendingIntent = PendingIntent.getBroadcast(
        context,
        taskId.toInt(),
        Intent(context, ReminderReceiver::class.java)
            .setAction(ReminderReceiver.ACTION_REMIND)
            .putExtra(ReminderReceiver.EXTRA_TASK_ID, taskId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private companion object {
        const val KEY_SCHEDULED = "scheduled_task_ids"

        /**
         * Android rejects the 501st concurrent alarm for an app, so only the nearest reminders are
         * registered; the rest are picked up as earlier ones fire or the app syncs again.
         */
        const val MAX_ALARMS = 400
    }
}
