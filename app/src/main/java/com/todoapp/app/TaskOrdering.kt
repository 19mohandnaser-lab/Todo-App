package com.todoapp.app

/** Keeps the task-list ordering rules in one small, independently testable place. */
internal object TaskOrdering {
    /**
     * Unfinished tasks first; then reminders by time, deadline-only tasks by deadline,
     * and tasks without a time last. Important tasks win ties, then older tasks.
     */
    fun comparator(deadlineOf: (Task) -> Int?): Comparator<Task> = compareBy(
        { it.done },
        { if (it.reminderMin != null) 0 else if (deadlineOf(it) != null) 1 else 2 },
        { it.reminderMin ?: 9999 },
        { deadlineOf(it) ?: 9999 },
        { !it.important },
        { it.createdAt }
    )
}
