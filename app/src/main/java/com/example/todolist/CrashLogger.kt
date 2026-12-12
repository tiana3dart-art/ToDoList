package com.example.todolist

import android.app.Application
import android.content.Context
import java.io.File
import java.time.LocalDateTime

/** Keeps the last crash report in the app storage so it can be shown without a computer. */
object CrashLogger {

    private const val FILE_NAME = "last_crash.txt"

    fun install(context: Context) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                File(appContext.filesDir, FILE_NAME).writeText(
                    buildString {
                        appendLine(LocalDateTime.now())
                        appendLine(error.toString())
                        appendLine()
                        appendLine(error.stackTraceToString())
                    },
                    Charsets.UTF_8
                )
            }
            previous?.uncaughtException(thread, error)
        }
    }

    fun readLast(context: Context): String? = runCatching {
        File(context.filesDir, FILE_NAME).takeIf { it.exists() }?.readText(Charsets.UTF_8)
    }.getOrNull()?.takeIf { it.isNotBlank() }

    fun clear(context: Context) {
        runCatching { File(context.filesDir, FILE_NAME).delete() }
    }
}

class TodoListApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLogger.install(this)
    }
}
