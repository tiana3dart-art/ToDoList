package com.example.todolist.backup

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.todolist.data.BackupManager
import com.example.todolist.data.TaskDatabase
import com.example.todolist.data.TaskRepository
import java.util.concurrent.TimeUnit

/** Writes a backup once a week and keeps only the newest files. */
class WeeklyBackupWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = try {
        val repository = TaskRepository(TaskDatabase.getDatabase(applicationContext).taskDao())
        val manager = BackupManager(applicationContext)
        manager.write(repository.exportSnapshot())
        manager.prune()
        Result.success()
    } catch (e: Exception) {
        Result.retry()
    }
}

object WeeklyBackupScheduler {

    private const val WORK_NAME = "weekly_backup"

    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<WeeklyBackupWorker>(7, TimeUnit.DAYS)
            .setInitialDelay(1, TimeUnit.HOURS)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }
}
