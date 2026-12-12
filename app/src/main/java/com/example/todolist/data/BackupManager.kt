package com.example.todolist.data

import android.content.Context
import android.net.Uri
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Keeps JSON backups of the whole database in the app's private storage. */
class BackupManager(private val context: Context) {

    data class BackupFile(
        val file: File,
        val createdAt: LocalDateTime,
        val sizeBytes: Long
    )

    private val dir: File
        get() = File(context.filesDir, DIR_NAME).apply { if (!exists()) mkdirs() }

    fun list(): List<BackupFile> = dir.listFiles { file -> file.extension == "json" }
        ?.map { file ->
            BackupFile(
                file = file,
                createdAt = parseStamp(file.nameWithoutExtension) ?: file.lastModified().let {
                    LocalDateTime.ofInstant(
                        java.time.Instant.ofEpochMilli(it),
                        java.time.ZoneId.systemDefault()
                    )
                },
                sizeBytes = file.length()
            )
        }
        ?.sortedByDescending { it.createdAt }
        ?: emptyList()

    fun write(snapshot: TaskBackup.Snapshot): BackupFile {
        val now = LocalDateTime.now().withSecond(0).withNano(0)
        val file = File(dir, "$FILE_PREFIX${now.format(STAMP)}.json")
        file.writeText(TaskBackup.toJson(snapshot, now), Charsets.UTF_8)
        return BackupFile(file = file, createdAt = now, sizeBytes = file.length())
    }

    fun read(file: File): ByteArray = file.readBytes()

    fun read(uri: Uri): ByteArray = context.contentResolver.openInputStream(uri)?.use {
        it.readBytes()
    } ?: throw IllegalStateException("Не удалось открыть файл")

    /** Keeps the newest [keep] backups and deletes older ones. */
    fun prune(keep: Int = DEFAULT_KEEP): Int {
        val stale = list().drop(keep)
        stale.forEach { it.file.delete() }
        return stale.size
    }

    private fun parseStamp(name: String): LocalDateTime? {
        val stamp = name.removePrefix(FILE_PREFIX)
        return runCatching { LocalDateTime.parse(stamp, STAMP) }.getOrNull()
    }

    companion object {
        private const val DIR_NAME = "backups"
        private const val FILE_PREFIX = "todolist-backup-"
        private const val DEFAULT_KEEP = 8
        private val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm")
    }
}
