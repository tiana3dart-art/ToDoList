package com.example.todolist.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.todolist.data.TaskDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Alarms do not survive a reboot, so re-register every reminder. */
class ReminderBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val tasks = TaskDatabase.getDatabase(appContext).taskDao().getActiveTasksOnce()
                ReminderScheduler(appContext).sync(tasks)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
