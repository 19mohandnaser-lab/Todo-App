package com.todoapp.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.UUID

enum class Repeat { NONE, DAILY, WEEKLY }

class SubTask(var text: String, var done: Boolean = false)

class Task(
    val id: String = UUID.randomUUID().toString(),
    var title: String,
    var day: String,                 // "yyyy-MM-dd"
    var catId: String,
    var reminderMin: Int? = null,    // minute of the day, or none
    var deadlineMin: Int? = null,    // own deadline (exception), or none
    var important: Boolean = false,
    var repeat: Repeat = Repeat.NONE,
    var seriesId: String = UUID.randomUUID().toString(),
    var done: Boolean = false,
    var alarm: Boolean = false,
    var fixedKey: String? = null,    // prayer tasks made by the app: "fajr", "azkar_am", ...
    var note: String = "",
    val subs: MutableList<SubTask> = mutableListOf(),
    val createdAt: Long = System.currentTimeMillis()
) {
    /** Name to show: the app's own tasks follow the chosen language. */
    fun displayTitle(): String = fixedKey?.let { Prayer.name(it) } ?: title

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("title", title); put("day", day); put("cat", catId)
        put("reminderMin", reminderMin ?: -1); put("deadlineMin", deadlineMin ?: -1)
        put("important", important); put("repeat", repeat.name); put("seriesId", seriesId)
        put("done", done); put("alarm", alarm); put("fixedKey", fixedKey ?: "")
        put("note", note); put("createdAt", createdAt)
        put("subs", JSONArray().apply {
            subs.forEach { put(JSONObject().put("t", it.text).put("d", it.done)) }
        })
    }

    /** A fresh copy for another day (not done, steps unticked). */
    fun copyFor(newDay: String) = Task(
        title = title, day = newDay, catId = catId, reminderMin = reminderMin, deadlineMin = deadlineMin,
        important = important, repeat = repeat, seriesId = seriesId, alarm = alarm, note = note,
        subs = subs.map { SubTask(it.text) }.toMutableList()
    )

    companion object {
        fun fromJson(o: JSONObject): Task {
            val subsArr = o.optJSONArray("subs") ?: JSONArray()
            return Task(
                id = o.getString("id"),
                title = o.getString("title"),
                day = o.getString("day"),
                catId = o.optString("cat", Cats.STUDY),
                reminderMin = o.optInt("reminderMin", -1).takeIf { it >= 0 },
                deadlineMin = o.optInt("deadlineMin", -1).takeIf { it >= 0 },
                important = o.optBoolean("important", false),
                repeat = runCatching { Repeat.valueOf(o.optString("repeat", "NONE")) }.getOrDefault(Repeat.NONE),
                seriesId = o.optString("seriesId", o.getString("id")),
                done = o.optBoolean("done", false),
                alarm = o.optBoolean("alarm", false),
                fixedKey = o.optString("fixedKey", "").ifEmpty { null },
                note = o.optString("note", ""),
                subs = MutableList(subsArr.length()) {
                    val s = subsArr.getJSONObject(it); SubTask(s.optString("t"), s.optBoolean("d"))
                },
                createdAt = o.optLong("createdAt", 0L)
            )
        }
    }
}

class Category(
    val id: String = UUID.randomUUID().toString(),
    var name: String,
    var color: Int = 0,          // index into Cats.colors
    var icon: String = "📚",
    var deadlineMin: Int? = null, // every day, for this section
    var order: Int = 0,
    var wide: Boolean = id == Cats.PRAYER || id == Cats.STUDY // full width on Home, or half
) {
    val fixed get() = id == Cats.PRAYER || id == Cats.STUDY

    fun displayName(): String = when (id) {
        Cats.PRAYER -> Lang.t("الصلاة", "Prayer")
        Cats.STUDY -> Lang.t("المذاكرة", "Study")
        else -> name
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("name", name); put("color", color); put("icon", icon)
        put("deadlineMin", deadlineMin ?: -1); put("order", order); put("wide", wide)
    }

    companion object {
        fun fromJson(o: JSONObject) = Category(
            id = o.getString("id"), name = o.optString("name"), color = o.optInt("color"),
            icon = o.optString("icon", "📚"), deadlineMin = o.optInt("deadlineMin", -1).takeIf { it >= 0 },
            order = o.optInt("order")
        ).also { c -> if (o.has("wide")) c.wide = o.optBoolean("wide") }
    }
}

object Cats {
    const val PRAYER = "prayer"
    const val STUDY = "study"

    /** Calm colors that read well on black. */
    val colors = intArrayOf(
        0xFF8AB4F8.toInt(), 0xFF81C995.toInt(), 0xFFFDD663.toInt(), 0xFFF28B82.toInt(),
        0xFFC58AF9.toInt(), 0xFF78D9EC.toInt(), 0xFFFCAD70.toInt(), 0xFFFF8BCB.toInt(), 0xFFBDC1C6.toInt()
    )
    val icons = arrayOf("📚", "💼", "🏋️", "🏠", "💰", "🛒", "❤️", "🎯", "✈️", "🎨", "🧠", "📝")

    fun colorOf(c: Category) = when (c.id) {
        PRAYER -> colors[1]
        STUDY -> colors[0]
        else -> colors[c.color.coerceIn(0, colors.size - 1)]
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

    fun of(cal: Calendar): String = fmt().format(cal.time)

    fun calendarOf(day: String): Calendar = Calendar.getInstance().apply {
        time = fmt().parse(day)!!
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }

    fun millis(day: String, minuteOfDay: Int): Long =
        calendarOf(day).timeInMillis + minuteOfDay * 60_000L

    fun weekday(day: String): Int = calendarOf(day).get(Calendar.DAY_OF_WEEK)

    fun timeLabel(minuteOfDay: Int): String {
        val h = minuteOfDay / 60
        val m = minuteOfDay % 60
        val h12 = if (h % 12 == 0) 12 else h % 12
        val ampm = if (h < 12) Lang.t("ص", "AM") else Lang.t("م", "PM")
        return "%d:%02d %s".format(Locale.US, h12, m, ampm)
    }

    fun nowMinute(): Int {
        val c = Calendar.getInstance()
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
    }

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

    fun minutesLabel(total: Int): String {
        val h = total / 60
        val m = total % 60
        return when {
            h == 0 -> Lang.t("$m د", "${m}m")
            m == 0 -> Lang.t("$h س", "${h}h")
            else -> Lang.t("$h س $m د", "${h}h ${m}m")
        }
    }
}

/** Saves everything in the phone's private app storage. */
class TaskStore(context: Context) {
    private val ctx = context.applicationContext
    private val prefs = ctx.getSharedPreferences("tasks", Context.MODE_PRIVATE)

    // "list2": the early test tasks from the first versions are left behind on purpose.
    fun load(): MutableList<Task> {
        val arr = runCatching { JSONArray(prefs.getString("list2", "[]")) }.getOrDefault(JSONArray())
        return MutableList(arr.length()) { Task.fromJson(arr.getJSONObject(it)) }
    }

    fun save(tasks: List<Task>) {
        val arr = JSONArray()
        tasks.forEach { arr.put(it.toJson()) }
        prefs.edit().putString("list2", arr.toString()).apply()
        TodoWidget.updateAll(ctx, tasks)
    }

    fun loadCats(): MutableList<Category> {
        val arr = runCatching { JSONArray(prefs.getString("cats", "[]")) }.getOrDefault(JSONArray())
        val list = MutableList(arr.length()) { Category.fromJson(arr.getJSONObject(it)) }
        if (list.none { it.id == Cats.PRAYER }) list.add(0, Category(id = Cats.PRAYER, name = "", order = -2))
        if (list.none { it.id == Cats.STUDY }) list.add(1, Category(id = Cats.STUDY, name = "", order = -1))
        return list
    }

    fun saveCats(cats: List<Category>) {
        val arr = JSONArray()
        cats.forEach { arr.put(it.toJson()) }
        prefs.edit().putString("cats", arr.toString()).apply()
    }

    fun dayDeadline(day: String): Int? = prefs.getInt("deadline_$day", -1).takeIf { it >= 0 }
    fun setDayDeadline(day: String, minute: Int) { prefs.edit().putInt("deadline_$day", minute).apply() }

    /** Task's own deadline → its section's → the day's. */
    fun effectiveDeadline(t: Task, cats: List<Category>? = null): Int? =
        t.deadlineMin
            ?: (cats ?: loadCats()).firstOrNull { it.id == t.catId }?.deadlineMin
            ?: dayDeadline(t.day)

    fun isLate(t: Task, cats: List<Category>? = null): Boolean {
        if (t.done) return false
        val dl = effectiveDeadline(t, cats) ?: return false
        return System.currentTimeMillis() > Days.millis(t.day, dl)
    }

    var lastOpenedDay: String?
        get() = prefs.getString("lastDay", null)
        set(v) { prefs.edit().putString("lastDay", v).apply() }

    /** Free notes written for one day (what happened, what to remember). */
    fun dayNote(day: String): String = prefs.getString("daynote_$day", "") ?: ""
    fun setDayNote(day: String, text: String) { prefs.edit().putString("daynote_$day", text).apply() }

    fun wasAsked(key: String) = prefs.getBoolean("asked_$key", false)
    fun markAsked(key: String) { prefs.edit().putBoolean("asked_$key", true).apply() }

    fun studyMinutes(day: String): Int = prefs.getInt("study_$day", 0)
    fun addStudyMinutes(day: String, minutes: Int, subject: String? = null) {
        if (minutes <= 0) return
        prefs.edit().putInt("study_$day", studyMinutes(day) + minutes).apply()
        if (!subject.isNullOrBlank()) {
            val map = subjectMinutes(day).toMutableMap()
            map[subject] = (map[subject] ?: 0) + minutes
            val o = org.json.JSONObject(); map.forEach { (k, v) -> o.put(k, v) }
            prefs.edit().putString("subj_$day", o.toString()).apply()
        }
    }

    /** Minutes studied per subject on a day. */
    fun subjectMinutes(day: String): Map<String, Int> {
        val o = runCatching { org.json.JSONObject(prefs.getString("subj_$day", "{}") ?: "{}") }.getOrDefault(org.json.JSONObject())
        return o.keys().asSequence().associateWith { o.getInt(it) }
    }

    /**
     * Deletes records older than [days]: old tasks, day notes, study minutes. The latest task of each
     * repeating series stays so repeats keep going, and the prayer streak is remembered.
     */
    fun cleanOld(tasks: MutableList<Task>, days: Int) {
        val today = Days.today()
        val cutoff = Days.offset(today, -days)
        val old = tasks.filter { it.day < cutoff }
        if (old.isEmpty() && prefs.all.keys.none { dated(it)?.let { d -> d < cutoff } == true }) return

        // Remember how many streak days are about to disappear.
        val before = Days.offset(cutoff, -1)
        fun complete(day: String) = Prayer.prayers.all { k -> tasks.any { it.day == day && it.fixedKey == k && it.done } }
        var count = 0
        var d = before
        while (count < 36500) {
            if (d == Prayer.carryEnd) { count += Prayer.carryCount; break }
            if (!complete(d)) break
            count++; d = Days.offset(d, -1)
        }
        if (count > 0) {
            prefs.edit().putString("carryEnd", before).putInt("carryCount", count).apply()
        } else if (Prayer.carryEnd != null && Prayer.carryEnd!! < cutoff) {
            prefs.edit().remove("carryEnd").remove("carryCount").apply()
        }

        val keep = tasks.filter { it.repeat != Repeat.NONE }.groupBy { it.seriesId }
            .mapNotNull { (_, l) -> l.maxByOrNull { it.day }?.id }.toSet()
        tasks.removeAll { it.day < cutoff && it.id !in keep }
        save(tasks)

        val ed = prefs.edit()
        for (k in prefs.all.keys) {
            val day = dated(k) ?: continue
            if (day < cutoff) ed.remove(k)
        }
        ed.apply()
    }

    /** The date at the end of a per-day setting key like "study_2026-12-05", or null. */
    private fun dated(key: String): String? {
        val m = Regex("""^(study|daynote|deadline|asked_repeat|asked_clean)_?(\d{4}-\d{2}-\d{2})$""").find(key)
        return m?.groupValues?.get(2)
    }

    /** Today's copies of tasks set to repeat. Returns true if anything was added. */
    fun createRepeatsFor(day: String, tasks: MutableList<Task>): Boolean {
        var changed = false
        val bySeries = tasks.filter { it.repeat != Repeat.NONE }.groupBy { it.seriesId }
        for ((_, list) in bySeries) {
            val latest = list.maxByOrNull { it.day } ?: continue
            if (latest.day >= day) continue
            val due = when (latest.repeat) {
                Repeat.DAILY -> true
                Repeat.WEEKLY -> Days.weekday(latest.day) == Days.weekday(day)
                Repeat.NONE -> false
            }
            if (due) { tasks.add(latest.copyFor(day)); changed = true }
        }
        return changed
    }
}
