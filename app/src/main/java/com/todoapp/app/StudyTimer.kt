package com.todoapp.app

import android.content.Context

/**
 * Study timer: study → break (starts by itself) → rings like an alarm when the break ends.
 * State is saved so it keeps going when the app is closed.
 */
object StudyTimer {
    const val IDLE = "idle"
    const val STUDY = "study"
    const val BREAK = "break"
    const val MAX_STUDY = 240
    const val MAX_BREAK = 60

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("timer", Context.MODE_PRIVATE)

    fun phase(ctx: Context): String = prefs(ctx).getString("phase", IDLE) ?: IDLE
    fun endAt(ctx: Context): Long = prefs(ctx).getLong("endAt", 0L)
    private fun startedAt(ctx: Context): Long = prefs(ctx).getLong("startedAt", 0L)
    fun taskTitle(ctx: Context): String = prefs(ctx).getString("taskTitle", "") ?: ""

    fun studyMin(ctx: Context): Int = prefs(ctx).getInt("studyMin", 50)
    fun breakMin(ctx: Context): Int = prefs(ctx).getInt("breakMin", 10)
    fun setStudyMin(ctx: Context, v: Int) = prefs(ctx).edit().putInt("studyMin", v.coerceIn(5, MAX_STUDY)).apply()
    fun setBreakMin(ctx: Context, v: Int) = prefs(ctx).edit().putInt("breakMin", v.coerceIn(5, MAX_BREAK)).apply()

    fun start(ctx: Context, taskTitle: String = "") {
        val now = System.currentTimeMillis()
        val end = now + studyMin(ctx) * 60_000L
        prefs(ctx).edit().putString("phase", STUDY).putLong("endAt", end).putLong("startedAt", now)
            .putString("taskTitle", taskTitle).apply()
        Reminders.scheduleTimer(ctx, end)
    }

    /** Stop early: the minutes already studied still count. */
    fun stop(ctx: Context) {
        if (phase(ctx) == STUDY) {
            val minutes = ((System.currentTimeMillis() - startedAt(ctx)) / 60_000L).toInt()
            TaskStore(ctx).addStudyMinutes(Days.today(), minutes)
        }
        prefs(ctx).edit().putString("phase", IDLE).putLong("endAt", 0L).apply()
        Reminders.cancelTimer(ctx)
    }

    /** Called by the alarm when a phase ends. */
    fun onPhaseEnd(ctx: Context) {
        when (phase(ctx)) {
            STUDY -> {
                TaskStore(ctx).addStudyMinutes(Days.today(), studyMin(ctx))
                val now = System.currentTimeMillis()
                val end = now + breakMin(ctx) * 60_000L
                prefs(ctx).edit().putString("phase", BREAK).putLong("endAt", end).putLong("startedAt", now).apply()
                Reminders.scheduleTimer(ctx, end)
                Reminders.notify(
                    ctx, 770010, Lang.t("☕ وقت الراحة", "☕ Break time"),
                    Lang.t("خلصت ${Days.minutesLabel(studyMin(ctx))} مذاكرة. راحة ${Days.minutesLabel(breakMin(ctx))}",
                        "${Days.minutesLabel(studyMin(ctx))} of study done. ${Days.minutesLabel(breakMin(ctx))} break")
                )
            }
            BREAK -> {
                prefs(ctx).edit().putString("phase", IDLE).putLong("endAt", 0L).apply()
                Reminders.ringAlarm(ctx, Reminders.TIMER_ID, Lang.t("الراحة خلصت، يلا نكمل مذاكرة", "Break's over, back to study"))
            }
        }
    }
}
