package com.todoapp.app

import android.content.Context

/**
 * Study timer: study → rings like an alarm → break (starts by itself) → rings like an alarm when the break ends.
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

    /** The subject you're studying now (kept until you change it). Its minutes are counted per subject. */
    fun subject(ctx: Context): String = prefs(ctx).getString("subject", "") ?: ""
    fun setSubject(ctx: Context, v: String) = prefs(ctx).edit().putString("subject", v).apply()

    /** Subjects to pick from: ones you typed, exam subjects, flashcard decks. */
    fun knownSubjects(ctx: Context): List<String> {
        val own = runCatching {
            val a = org.json.JSONArray(ctx.getSharedPreferences("tasks", Context.MODE_PRIVATE).getString("subjects", "[]"))
            List(a.length()) { a.getString(it) }
        }.getOrDefault(emptyList())
        return (own + Exams.load(ctx).map { it.subject } + Flash.decks(ctx).map { it.name })
            .map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    fun addSubject(ctx: Context, name: String) {
        val p = ctx.getSharedPreferences("tasks", Context.MODE_PRIVATE)
        val a = runCatching { org.json.JSONArray(p.getString("subjects", "[]")) }.getOrDefault(org.json.JSONArray())
        if ((0 until a.length()).none { a.getString(it) == name }) { a.put(name); p.edit().putString("subjects", a.toString()).apply() }
    }

    fun start(ctx: Context, taskTitle: String = "") {
        val now = System.currentTimeMillis()
        val end = now + studyMin(ctx) * 60_000L
        prefs(ctx).edit().putString("phase", STUDY).putLong("endAt", end).putLong("startedAt", now)
            .putBoolean("paused", false).putString("taskTitle", taskTitle).apply()
        Reminders.scheduleTimer(ctx, end)
    }

    fun isPaused(ctx: Context): Boolean = phase(ctx) != IDLE && prefs(ctx).getBoolean("paused", false)

    /** Time left in the current phase (frozen while paused). */
    fun remainingMs(ctx: Context): Long =
        if (isPaused(ctx)) prefs(ctx).getLong("remaining", 0L)
        else (endAt(ctx) - System.currentTimeMillis()).coerceAtLeast(0L)

    /** Pause: the countdown freezes and nothing rings until you continue. */
    fun pause(ctx: Context) {
        if (phase(ctx) == IDLE || isPaused(ctx)) return
        val left = remainingMs(ctx)
        prefs(ctx).edit().putBoolean("paused", true).putLong("remaining", left).apply()
        Reminders.cancelTimer(ctx)
    }

    fun resume(ctx: Context) {
        if (!isPaused(ctx)) return
        val end = System.currentTimeMillis() + prefs(ctx).getLong("remaining", 0L)
        prefs(ctx).edit().putBoolean("paused", false).putLong("endAt", end).apply()
        Reminders.scheduleTimer(ctx, end)
    }

    /** Stop early: the minutes already studied still count (paused time doesn't). */
    fun stop(ctx: Context) {
        if (phase(ctx) == STUDY) {
            val studiedMs = studyMin(ctx) * 60_000L - remainingMs(ctx)
            TaskStore(ctx).addStudyMinutes(Days.today(), (studiedMs / 60_000L).toInt().coerceAtLeast(0), subject(ctx))
        }
        prefs(ctx).edit().putString("phase", IDLE).putLong("endAt", 0L).putBoolean("paused", false).apply()
        Reminders.cancelTimer(ctx)
    }

    /** Called by the alarm when a phase ends. */
    fun onPhaseEnd(ctx: Context) {
        if (isPaused(ctx)) return
        when (phase(ctx)) {
            STUDY -> {
                TaskStore(ctx).addStudyMinutes(Days.today(), studyMin(ctx), subject(ctx))
                val now = System.currentTimeMillis()
                val end = now + breakMin(ctx) * 60_000L
                prefs(ctx).edit().putString("phase", BREAK).putLong("endAt", end).putLong("startedAt", now).putBoolean("paused", false).apply()
                Reminders.scheduleTimer(ctx, end)
                Reminders.ringAlarm(
                    ctx, Reminders.TIMER_ID,
                    Lang.t("☕ وقت الراحة: خلصت ${Days.minutesLabel(studyMin(ctx))} مذاكرة، راحة ${Days.minutesLabel(breakMin(ctx))}",
                        "☕ Break time: ${Days.minutesLabel(studyMin(ctx))} of study done, ${Days.minutesLabel(breakMin(ctx))} break")
                )
            }
            BREAK -> {
                prefs(ctx).edit().putString("phase", IDLE).putLong("endAt", 0L).apply()
                Reminders.ringAlarm(ctx, Reminders.TIMER_ID, Lang.t("الراحة خلصت، يلا نكمل مذاكرة", "Break's over, back to study"))
            }
        }
    }
}
