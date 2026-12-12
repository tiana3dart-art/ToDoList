package com.example.todolist.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [Task::class, TaskGroup::class], version = 7, exportSchema = false)
@TypeConverters(Converters::class)
abstract class TaskDatabase : RoomDatabase() {

    abstract fun taskDao(): TaskDao

    companion object {
        @Volatile
        private var INSTANCE: TaskDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `tasks_new` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`title` TEXT NOT NULL, " +
                        "`eventDateTime` TEXT NOT NULL, " +
                        "`isPriority` INTEGER NOT NULL, " +
                        "`snoozedUntil` TEXT, " +
                        "`completed` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "INSERT INTO `tasks_new` (`id`, `title`, `eventDateTime`, `isPriority`, `snoozedUntil`, `completed`) " +
                        "SELECT `id`, `title`, " +
                        "CASE WHEN `deadline` IS NULL THEN strftime('%Y-%m-%dT%H:%M', 'now') " +
                        "ELSE `deadline` || 'T00:00' END, " +
                        "CASE WHEN `priority` = 'HIGH' THEN 1 ELSE 0 END, NULL, `completed` FROM `tasks`"
                )
                db.execSQL("DROP TABLE `tasks`")
                db.execSQL("ALTER TABLE `tasks_new` RENAME TO `tasks`")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `tasks` ADD COLUMN `calendarEventKey` TEXT")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_tasks_calendarEventKey` " +
                        "ON `tasks` (`calendarEventKey`)"
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `task_groups` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`title` TEXT NOT NULL, " +
                        "`isPriority` INTEGER NOT NULL, " +
                        "`snoozedUntil` TEXT)"
                )
                db.execSQL("ALTER TABLE `tasks` ADD COLUMN `groupId` INTEGER")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_groupId` ON `tasks` (`groupId`)")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `tasks` ADD COLUMN `recurrence` TEXT")
                db.execSQL("ALTER TABLE `tasks` ADD COLUMN `completedAt` TEXT")
                db.execSQL(
                    "UPDATE `tasks` SET `completedAt` = strftime('%Y-%m-%dT%H:%M:%S', 'now') " +
                        "WHERE `completed` = 1"
                )
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `task_groups` ADD COLUMN `completionRule` TEXT")
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `tasks` ADD COLUMN `note` TEXT")
                db.execSQL("ALTER TABLE `tasks` ADD COLUMN `reminderMinutes` INTEGER")
                db.execSQL("ALTER TABLE `task_groups` ADD COLUMN `note` TEXT")
                db.execSQL(
                    "UPDATE `tasks` SET `reminderMinutes` = 0 " +
                        "WHERE `completed` = 0 AND `calendarEventKey` IS NULL"
                )
            }
        }

        fun getDatabase(context: Context): TaskDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    TaskDatabase::class.java,
                    "task_database"
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7
                    )
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
