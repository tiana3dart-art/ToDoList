package com.example.todolist.data

enum class ReminderOption(val minutes: Int?, val label: String, val shortLabel: String = "") {
    OFF(null, "Выкл"),
    AT_TIME(0, "В момент события"),
    TEN_MINUTES(10, "За 10 минут", "10 мин"),
    THIRTY_MINUTES(30, "За 30 минут", "30 мин"),
    ONE_HOUR(60, "За 1 час", "1 час"),
    ONE_DAY(1440, "За 1 день", "1 день");

    companion object {
        fun fromMinutes(minutes: Int?): ReminderOption =
            entries.firstOrNull { it.minutes == minutes } ?: OFF
    }
}
