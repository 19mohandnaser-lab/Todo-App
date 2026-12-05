package com.todoapp.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.UUID

enum class Repeat { NONE, DAILY, WEEKLY }

/** done: null = not marked yet, true = ✔ done, false = ✘ not done */
class Task(
    val id: String = UUID.randomUUID().toString(),
    var title: String,
    var day: String,                 // "yyyy-MM-dd"
    var reminderMin: Int? = null,    // minute of the day for the reminder, or none
    var deadlineMin: Int? = null,    // own deadline (exception), or none → day deadline
    var important: Boolean = false,
    var repeat: Repeat = Repeat.NONE,
    var seriesId: String = UUID.randomUUID().toString(),
    var done: Boolean? = null,
    var alarm: Boolean = false,       // ring like an alarm clock
    val createdAt: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("title", title); put("day", day)
        put("reminderMin", reminderMin ?: -1)
        put("deadlineMin", deadlineMin ?: -1)
        put("important", important); put("repeat", repeat.name)
        put("seriesId", seriesId)
        put("done", when (done) { true -> 1; false -> 0; null -> -1 })
        put("createdAt", createdAt)
        put("alarm", alarm)
    }

    /** A fresh copy of this task for another day (not marked yet). */
    fun copyFor(newDay: String) = Task(
        title = title, day = newDay, reminderMin = reminderMin, deadlineMin = deadlineMin,
        important = important, repeat = repeat, seriesId = seriesId, alarm = alarm
    )

    companion object {
        fun fromJson(o: JSONObject) = Task(
            id = o.getString("id"),
            title = o.getString("title"),
            day = o.getString("day"),
            reminderMin = o.optInt("reminderMin", -1).takeIf { it >= 0 },
            deadlineMin = o.optInt("deadlineMin", -1).takeIf { it >= 0 },
            important = o.optBoolean("important", false),
            repeat = runCatching { Repeat.valueOf(o.optString("repeat", "NONE")) }.getOrDefault(Repeat.NONE),
            seriesId = o.optString("seriesId", o.getString("id")),
            done = when (o.optInt("done", -1)) { 1 -> true; 0 -> false; else -> null },
            createdAt = o.optLong("createdAt", 0L),
            alarm = o.optBoolean("alarm", false)
        )
    }
}

object Days {
    private fun fmt() = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    fun today(): String = fmt().format(Calendar.getInstance().time)

    fun offset(day: String, days: Int): String {
        val cal = calendarOf(day)
        cal.add(Calendar.DAY_OF_YEAR, days)
        return fmt().format(cal.time)
    }

    fun calendarOf(day: String): Calendar = Calendar.getInstance().apply {
        time = fmt().parse(day)!!
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }

    /** Epoch millis for a minute of the day on a given day. */
    fun millis(day: String, minuteOfDay: Int): Long =
        calendarOf(day).timeInMillis + minuteOfDay * 60_000L

    fun weekday(day: String): Int = calendarOf(day).get(Calendar.DAY_OF_WEEK)

    /** "3:05 م" style label. */
    fun timeLabel(minuteOfDay: Int): String {
        val h = minuteOfDay / 60
        val m = minuteOfDay % 60
        val h12 = if (h % 12 == 0) 12 else h % 12
        val ampm = if (h < 12) Lang.t("ص", "AM") else Lang.t("م", "PM")
        return "%d:%02d %s".format(Locale.US, h12, m, ampm)
    }

    /** "النهارده", "بكرة", or a date like "الأحد 7 ديسمبر". */
    fun dayLabel(day: String): String {
        val today = today()
        return when (day) {
            today -> Lang.t("النهارده", "Today")
            offset(today, 1) -> Lang.t("بكرة", "Tomorrow")
            else -> shortDate(day, withWeekday = true)
        }
    }

    fun shortDate(day: String, withWeekday: Boolean = false): String {
        val loc = if (Lang.isArabic) Locale("ar", "EG") else Locale.ENGLISH
        val pattern = if (withWeekday) "EEEE d MMMM" else "EEE d/M"
        return SimpleDateFormat(pattern, loc).format(calendarOf(day).time)
    }

    fun nowMinute(): Int {
        val c = Calendar.getInstance()
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
    }
}

/** Saves everything in the phone's private app storage. */
class TaskStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("tasks", Context.MODE_PRIVATE)

    fun load(): MutableList<Task> {
        val raw = prefs.getString("list", "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        return MutableList(arr.length()) { Task.fromJson(arr.getJSONObject(it)) }
    }

    fun save(tasks: List<Task>) {
        val arr = JSONArray()
        tasks.forEach { arr.put(it.toJson()) }
        prefs.edit().putString("list", arr.toString()).apply()
    }

    fun dayDeadline(day: String): Int? =
        prefs.getInt("deadline_$day", -1).takeIf { it >= 0 }

    fun setDayDeadline(day: String, minute: Int) {
        prefs.edit().putInt("deadline_$day", minute).apply()
    }

    /** The deadline that applies to a task: its own exception, or the day's. */
    fun effectiveDeadline(t: Task): Int? = t.deadlineMin ?: dayDeadline(t.day)

    fun isLate(t: Task): Boolean {
        if (t.done == true) return false
        val dl = effectiveDeadline(t) ?: return false
        return System.currentTimeMillis() > Days.millis(t.day, dl)
    }

    var lastOpenedDay: String?
        get() = prefs.getString("lastDay", null)
        set(v) { prefs.edit().putString("lastDay", v).apply() }

    fun wasAsked(key: String) = prefs.getBoolean("asked_$key", false)
    fun markAsked(key: String) { prefs.edit().putBoolean("asked_$key", true).apply() }

    /**
     * Creates today's copies of tasks set to repeat daily or weekly.
     * Returns true if anything was added.
     */
    fun createRepeatsFor(today: String, tasks: MutableList<Task>): Boolean {
        var changed = false
        val bySeries = tasks.filter { it.repeat != Repeat.NONE }.groupBy { it.seriesId }
        for ((_, list) in bySeries) {
            val latest = list.maxByOrNull { it.day } ?: continue
            if (latest.day >= today) continue
            val due = when (latest.repeat) {
                Repeat.DAILY -> true
                Repeat.WEEKLY -> Days.weekday(latest.day) == Days.weekday(today)
                Repeat.NONE -> false
            }
            if (due) { tasks.add(latest.copyFor(today)); changed = true }
        }
        return changed
    }
}
