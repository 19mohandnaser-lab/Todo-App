package com.todoapp.app

import java.util.Locale

/** Formats a duration as hours, minutes, and seconds. */
internal object TimeFormat {
    fun clock(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        return "%d:%02d:%02d".format(Locale.US, total / 3600, (total % 3600) / 60, total % 60)
    }
}
