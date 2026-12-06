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
    var topics: String = ""
) {
    fun topicList(): List<String> = topics.lines().map { it.trim() }.filter { it.isNotEmpty() }

    fun toJson(): JSONObject = JSONObject().put("id", id).put("subject", subject).put("day", day).put("topics", topics)

    companion object {
        fun fromJson(o: JSONObject) = Exam(o.getString("id"), o.optString("subject"), o.optString("day"), o.optString("topics"))
    }
}

object Exams {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("tasks", Context.MODE_PRIVATE)

    fun load(ctx: Context): MutableList<Exam> {
        val arr = runCatching { JSONArray(prefs(ctx).getString("exams", "[]")) }.getOrDefault(JSONArray())
        return MutableList(arr.length()) { Exam.fromJson(arr.getJSONObject(it)) }.sortedBy { it.day }.toMutableList()
    }

    fun save(ctx: Context, list: List<Exam>) {
        val arr = JSONArray(); list.forEach { arr.put(it.toJson()) }
        prefs(ctx).edit().putString("exams", arr.toString()).apply()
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
