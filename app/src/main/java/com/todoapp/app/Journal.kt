package com.todoapp.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** How you feel each day: 1 = low, 2 = okay, 3 = good. Kept in the "tasks" prefs so it is part of the backup. */
object Mood {
    val faces = mapOf(1 to "😔", 2 to "😐", 3 to "😊")

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("tasks", Context.MODE_PRIVATE)

    fun get(ctx: Context, day: String): Int = prefs(ctx).getInt("mood_$day", 0)
    fun set(ctx: Context, day: String, v: Int) = prefs(ctx).edit().putInt("mood_$day", v).apply()

    fun greeting(mood: Int): String = when (mood) {
        3 -> Lang.t("يوم حلو! خلّينا نستغل الطاقة دي 💪", "Great! Let's use that energy 💪")
        2 -> Lang.t("يوم عادي، خطوة خطوة وهتخلّص 👌", "An ordinary day. One step at a time 👌")
        1 -> Lang.t("معلش، خلّي النهارده خفيف. حاجة صغيرة كفاية 🤍", "It's okay. Keep today light. One small thing is enough 🤍")
        else -> ""
    }
}

/** A message to yourself that stays locked until a day you choose. */
class Capsule(val id: String = UUID.randomUUID().toString(), var text: String, val created: String, var open: String) {
    fun toJson() = JSONObject().put("id", id).put("text", text).put("created", created).put("open", open)
    fun isOpen() = Days.today() >= open
    companion object {
        fun fromJson(o: JSONObject) = Capsule(o.getString("id"), o.optString("text"), o.optString("created"), o.optString("open"))
    }
}

object Capsules {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("tasks", Context.MODE_PRIVATE)

    fun load(ctx: Context): MutableList<Capsule> {
        val arr = runCatching { JSONArray(prefs(ctx).getString("capsules", "[]")) }.getOrDefault(JSONArray())
        return MutableList(arr.length()) { Capsule.fromJson(arr.getJSONObject(it)) }.sortedBy { it.open }.toMutableList()
    }

    fun save(ctx: Context, list: List<Capsule>) {
        val old = load(ctx)
        val arr = JSONArray(); list.forEach { arr.put(it.toJson()) }
        prefs(ctx).edit().putString("capsules", arr.toString()).apply()
        old.filter { o -> list.none { it.id == o.id } }.forEach { Reminders.cancelCapsule(ctx, it.id) }
        scheduleAll(ctx, list)
    }

    /** A notification at 9 am on the day each locked capsule opens. */
    fun scheduleAll(ctx: Context, given: List<Capsule>? = null) {
        val now = System.currentTimeMillis()
        (given ?: load(ctx)).forEach { c ->
            Reminders.cancelCapsule(ctx, c.id)
            val at = Days.millis(c.open, 9 * 60)
            if (at > now) Reminders.scheduleCapsule(ctx, c.id, at)
        }
    }

    fun daysLeft(c: Capsule): Int = Exams.daysLeft(c.open)
}

/** One goal for a week. [week] is the Saturday the week starts on. */
class WeekGoal(val id: String = UUID.randomUUID().toString(), var text: String, val week: String, var done: Boolean = false) {
    fun toJson() = JSONObject().put("id", id).put("text", text).put("week", week).put("done", done)
    companion object {
        fun fromJson(o: JSONObject) = WeekGoal(o.getString("id"), o.optString("text"), o.optString("week"), o.optBoolean("done"))
    }
}

object WeekGoals {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("tasks", Context.MODE_PRIVATE)

    /** The Saturday on or before [day] (weeks start on Saturday). */
    fun weekStart(day: String): String {
        var d = day
        while (Days.weekday(d) != java.util.Calendar.SATURDAY) d = Days.offset(d, -1)
        return d
    }

    fun load(ctx: Context): MutableList<WeekGoal> {
        val arr = runCatching { JSONArray(prefs(ctx).getString("wgoals", "[]")) }.getOrDefault(JSONArray())
        return MutableList(arr.length()) { WeekGoal.fromJson(arr.getJSONObject(it)) }
    }

    fun save(ctx: Context, list: List<WeekGoal>) {
        val arr = JSONArray(); list.forEach { arr.put(it.toJson()) }
        prefs(ctx).edit().putString("wgoals", arr.toString()).apply()
    }

    fun forWeek(ctx: Context, week: String) = load(ctx).filter { it.week == week }
}

/** The evening review: three short answers a day, kept as a diary. */
object Diary {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("tasks", Context.MODE_PRIVATE)

    val questions get() = listOf(
        Lang.t("إيه أحسن حاجة حصلت النهارده؟", "What was the best thing today?"),
        Lang.t("إيه اللي اتعلمته أو عملته؟", "What did you learn or get done?"),
        Lang.t("إيه اللي هتعمله بكرة؟", "What will you do tomorrow?")
    )

    fun get(ctx: Context, day: String): List<String>? {
        val raw = prefs(ctx).getString("diary_$day", null) ?: return null
        return runCatching { val a = JSONArray(raw); List(a.length()) { a.getString(it) } }.getOrNull()
    }

    fun save(ctx: Context, day: String, answers: List<String>) {
        val e = prefs(ctx).edit()
        if (answers.all { it.isBlank() }) e.remove("diary_$day") else e.putString("diary_$day", JSONArray(answers).toString())
        e.apply()
    }

    fun has(ctx: Context, day: String) = get(ctx, day) != null

    /** Days that have an entry, newest first. */
    fun days(ctx: Context): List<String> =
        prefs(ctx).all.keys.filter { it.startsWith("diary_") }.map { it.removePrefix("diary_") }.sortedDescending()
}
