package com.todoapp.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** An exam to count down to, with the lessons to revise (one per line). */
class Exam(
    val id: String = UUID.randomUUID().toString(),
    var subject: String,
    var day: String,
    var topics: String = "",
    var minute: Int = -1               // optional start time, minute of the day (-1 = not set)
) {
    fun topicList(): List<String> = topics.lines().map { it.trim() }.filter { it.isNotEmpty() }

    fun toJson(): JSONObject = JSONObject().put("id", id).put("subject", subject).put("day", day).put("topics", topics).put("minute", minute)

    companion object {
        fun fromJson(o: JSONObject) = Exam(o.getString("id"), o.optString("subject"), o.optString("day"), o.optString("topics"), o.optInt("minute", -1))
    }
}

object Exams {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("tasks", Context.MODE_PRIVATE)

    fun load(ctx: Context): MutableList<Exam> {
        val arr = runCatching { JSONArray(prefs(ctx).getString("exams", "[]")) }.getOrDefault(JSONArray())
        return MutableList(arr.length()) { Exam.fromJson(arr.getJSONObject(it)) }.sortedBy { it.day }.toMutableList()
    }

    fun save(ctx: Context, list: List<Exam>) {
        val old = load(ctx)
        val arr = JSONArray(); list.forEach { arr.put(it.toJson()) }
        prefs(ctx).edit().putString("exams", arr.toString()).apply()
        old.filter { o -> list.none { it.id == o.id } }.forEach { Reminders.cancelExam(ctx, it.id) }
        scheduleAll(ctx, list)
    }

    /**
     * Alerts for every coming exam: the evening before (8 pm), and either two hours before the exam
     * (if it has a time) or 7 am on the day.
     */
    fun scheduleAll(ctx: Context, given: List<Exam>? = null) {
        val now = System.currentTimeMillis()
        (given ?: load(ctx)).forEach { e ->
            Reminders.cancelExam(ctx, e.id)
            if (daysLeft(e.day) < 0) return@forEach
            val eve = Days.millis(Days.offset(e.day, -1), 20 * 60)
            if (eve > now) Reminders.scheduleExam(ctx, e.id, "eve", eve)
            if (e.minute >= 0) {
                val soon = Days.millis(e.day, e.minute) - 2 * 3_600_000L
                if (soon > now) Reminders.scheduleExam(ctx, e.id, "soon", soon)
            } else {
                val today = Days.millis(e.day, 7 * 60)
                if (today > now) Reminders.scheduleExam(ctx, e.id, "today", today)
            }
        }
    }

    /** Days from today until [day] (0 = today, negative = passed). */
    fun daysLeft(day: String): Int =
        Math.round((Days.calendarOf(day).timeInMillis - Days.calendarOf(Days.today()).timeInMillis) / 86_400_000.0).toInt()

    /**
     * Spreads the lessons over the days from today up to the day before the exam
     * (all on today if the exam is today or tomorrow). Returns day -> lessons.
     */
    fun plan(e: Exam): List<Pair<String, List<String>>> {
        val topics = e.topicList()
        if (topics.isEmpty()) return emptyList()
        val left = daysLeft(e.day)
        val span = maxOf(1, left)              // days from today to the day before the exam
        val buckets = Array(span) { mutableListOf<String>() }
        topics.forEachIndexed { i, t -> buckets[i * span / topics.size].add(t) }
        return buckets.mapIndexedNotNull { i, l -> if (l.isEmpty()) null else Days.offset(Days.today(), i) to l.toList() }
    }
}

class FlashDeck(val id: String = UUID.randomUUID().toString(), var name: String) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name)
    companion object { fun fromJson(o: JSONObject) = FlashDeck(o.getString("id"), o.optString("name")) }
}

class FlashCard(
    val id: String = UUID.randomUUID().toString(),
    val deckId: String,
    var q: String,
    var a: String,
    var known: Boolean = false,
    var info: Boolean = false          // an important fact instead of a plain question / answer
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("deck", deckId).put("q", q).put("a", a).put("known", known).put("info", info)
    companion object {
        fun fromJson(o: JSONObject) = FlashCard(o.getString("id"), o.optString("deck"), o.optString("q"), o.optString("a"), o.optBoolean("known"), o.optBoolean("info"))
    }
}

object Flash {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("tasks", Context.MODE_PRIVATE)

    fun decks(ctx: Context): MutableList<FlashDeck> {
        val arr = runCatching { JSONArray(prefs(ctx).getString("decks", "[]")) }.getOrDefault(JSONArray())
        return MutableList(arr.length()) { FlashDeck.fromJson(arr.getJSONObject(it)) }
    }

    fun saveDecks(ctx: Context, list: List<FlashDeck>) {
        val arr = JSONArray(); list.forEach { arr.put(it.toJson()) }
        prefs(ctx).edit().putString("decks", arr.toString()).apply()
    }

    fun cards(ctx: Context): MutableList<FlashCard> {
        val arr = runCatching { JSONArray(prefs(ctx).getString("cards", "[]")) }.getOrDefault(JSONArray())
        return MutableList(arr.length()) { FlashCard.fromJson(arr.getJSONObject(it)) }
    }

    fun saveCards(ctx: Context, list: List<FlashCard>) {
        val arr = JSONArray(); list.forEach { arr.put(it.toJson()) }
        prefs(ctx).edit().putString("cards", arr.toString()).apply()
    }
}
