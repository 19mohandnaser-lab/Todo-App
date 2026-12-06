package com.todoapp.app

import org.junit.Assert.assertEquals
import org.junit.Test

class TaskOrderingTest {

    private fun task(
        title: String,
        reminder: Int? = null,
        deadline: Int? = null,
        important: Boolean = false,
        done: Boolean = false,
        createdAt: Long = 1L
    ) = Task(
        title = title,
        day = "2026-12-06",
        catId = Cats.STUDY,
        reminderMin = reminder,
        deadlineMin = deadline,
        important = important,
        done = done,
        createdAt = createdAt
    )

    @Test
    fun unfinishedTasksComeBeforeCompletedTasks() {
        val completed = task("completed", reminder = 100, done = true)
        val unfinished = task("unfinished", reminder = 900)

        val sorted = listOf(completed, unfinished).sortedWith(
            TaskOrdering.comparator { it.deadlineMin }
        )

        assertEquals(listOf("unfinished", "completed"), sorted.map { it.title })
    }

    @Test
    fun remindersComeBeforeDeadlineOnlyAndUntimedTasks() {
        val untimed = task("untimed")
        val deadlineOnly = task("deadline", deadline = 700)
        val reminder = task("reminder", reminder = 800)

        val sorted = listOf(untimed, deadlineOnly, reminder).sortedWith(
            TaskOrdering.comparator { it.deadlineMin }
        )

        assertEquals(listOf("reminder", "deadline", "untimed"), sorted.map { it.title })
    }

    @Test
    fun remindersAndDeadlinesAreSortedByTime() {
        val laterReminder = task("later reminder", reminder = 900)
        val earlierReminder = task("earlier reminder", reminder = 300)
        val laterDeadline = task("later deadline", deadline = 900)
        val earlierDeadline = task("earlier deadline", deadline = 300)

        val sorted = listOf(laterDeadline, laterReminder, earlierDeadline, earlierReminder)
            .sortedWith(TaskOrdering.comparator { it.deadlineMin })

        assertEquals(
            listOf("earlier reminder", "later reminder", "earlier deadline", "later deadline"),
            sorted.map { it.title }
        )
    }

    @Test
    fun importantTasksWinTiesAndOlderTasksComeFirst() {
        val newerNormal = task("newer normal", reminder = 500, createdAt = 20L)
        val olderNormal = task("older normal", reminder = 500, createdAt = 10L)
        val important = task("important", reminder = 500, important = true, createdAt = 30L)

        val sorted = listOf(newerNormal, olderNormal, important).sortedWith(
            TaskOrdering.comparator { it.deadlineMin }
        )

        assertEquals(
            listOf("important", "older normal", "newer normal"),
            sorted.map { it.title }
        )
    }
}
