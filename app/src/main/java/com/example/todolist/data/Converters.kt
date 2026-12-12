package com.example.todolist.data

import androidx.room.TypeConverter
import java.time.LocalDate
import java.time.LocalDateTime

class Converters {

    @TypeConverter
    fun fromLocalDate(date: LocalDate?): String? = date?.toString()

    @TypeConverter
    fun toLocalDate(value: String?): LocalDate? =
        value?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    @TypeConverter
    fun fromLocalDateTime(dateTime: LocalDateTime?): String? = dateTime?.toString()

    @TypeConverter
    fun toLocalDateTime(value: String?): LocalDateTime? =
        value?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }

    @TypeConverter
    fun fromRecurrence(recurrence: Recurrence?): String? = recurrence?.name

    @TypeConverter
    fun toRecurrence(value: String?): Recurrence? = value?.let { name ->
        Recurrence.entries.firstOrNull { it.name == name }
    }

    @TypeConverter
    fun fromGroupCompletionRule(rule: GroupCompletionRule?): String? = rule?.name

    @TypeConverter
    fun toGroupCompletionRule(value: String?): GroupCompletionRule? =
        GroupCompletionRule.fromName(value)
}
