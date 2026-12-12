package com.example.todolist.data

import java.time.LocalDateTime

enum class Recurrence(val label: String, val shortLabel: String) {
    DAILY("Каждый день", "каждый день"),
    WEEKLY("Каждую неделю", "каждую неделю"),
    MONTHLY("Каждый месяц", "каждый месяц"),
    YEARLY("Каждый год", "каждый год");

    /** Next occurrence strictly after [now], so overdue tasks roll forward instead of piling up. */
    fun nextOccurrence(from: LocalDateTime, now: LocalDateTime): LocalDateTime {
        var next = advance(from)
        var guard = 0
        while (!next.isAfter(now) && guard < 1000) {
            next = advance(next)
            guard++
        }
        return next
    }

    private fun advance(dateTime: LocalDateTime): LocalDateTime = when (this) {
        DAILY -> dateTime.plusDays(1)
        WEEKLY -> dateTime.plusWeeks(1)
        MONTHLY -> dateTime.plusMonths(1)
        YEARLY -> dateTime.plusYears(1)
    }

    companion object {
        fun fromLabel(label: String?): Recurrence? =
            entries.firstOrNull { it.label == label }
    }
}
