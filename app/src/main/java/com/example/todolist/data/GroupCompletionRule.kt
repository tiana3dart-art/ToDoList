package com.example.todolist.data

enum class GroupCompletionRule(val label: String) {
    MOVE_ALL_TO_TOMORROW("Перенести все текущие задачи на следующий день"),
    RECURRING_TO_TOMORROW("Повторяющиеся перенести, разовые отметить выполненными");

    companion object {
        fun fromName(name: String?): GroupCompletionRule? =
            entries.firstOrNull { it.name == name }
    }
}
