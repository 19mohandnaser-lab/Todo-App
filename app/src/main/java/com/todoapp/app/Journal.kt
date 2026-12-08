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

/** Numbers used by badges and the weekly challenge, all worked out from what the app already keeps. */
object Stats {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("tasks", Context.MODE_PRIVATE)

    fun studyMinutes(ctx: Context, day: String) = prefs(ctx).getInt("study_$day", 0)
    fun totalStudyMinutes(ctx: Context) = prefs(ctx).all.entries.filter { it.key.startsWith("study_") }.sumOf { (it.value as? Int) ?: 0 }
    fun weekStudyMinutes(ctx: Context, week: String) = (0..6).sumOf { studyMinutes(ctx, Days.offset(week, it)) }

    fun tasksDone(ctx: Context) = TaskStore(ctx).load().count { it.fixedKey == null && it.done }
    fun weekTasksDone(ctx: Context, week: String): Int {
        val days = (0..6).map { Days.offset(week, it) }
        return TaskStore(ctx).load().count { it.fixedKey == null && it.done && it.day in days }
    }

    private fun fajrDays(ctx: Context): Set<String> =
        TaskStore(ctx).load().filter { it.fixedKey == "fajr" && it.done }.map { it.day }.toSet()
    fun weekFajr(ctx: Context, week: String): Int { val f = fajrDays(ctx); return (0..6).count { Days.offset(week, it) in f } }

    /** The longest run of days in a row that are in [days]. */
    fun longestRun(days: Set<String>): Int {
        var best = 0
        for (d in days) {
            if (Days.offset(d, -1) in days) continue
            var n = 0; var x = d
            while (x in days) { n++; x = Days.offset(x, 1) }
            if (n > best) best = n
        }
        return best
    }
    fun fajrRun(ctx: Context) = longestRun(fajrDays(ctx))
    fun studyRun(ctx: Context) = longestRun(prefs(ctx).all.keys.filter { it.startsWith("study_") && (prefs(ctx).getInt(it, 0) > 0) }.map { it.removePrefix("study_") }.toSet())
    fun diaryDays(ctx: Context) = Diary.days(ctx).size
    fun weekDiary(ctx: Context, week: String) = (0..6).count { Diary.has(ctx, Days.offset(week, it)) }
    fun moodDays(ctx: Context) = prefs(ctx).all.keys.count { it.startsWith("mood_") }
}

/** This week's challenge. It is picked by the week number, and the challenges you finished are remembered. */
object Challenge {
    class Def(val id: String, val icon: String, val title: String, val target: Int, val unit: String)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("tasks", Context.MODE_PRIVATE)

    val all get() = listOf(
        Def("study", "📚", Lang.t("ذاكر ٥ ساعات", "Study 5 hours"), 5 * 60, Lang.t("دقيقة", "min")),
        Def("fajr", "🌅", Lang.t("صلّي الفجر ٥ أيام", "Pray Fajr on 5 days"), 5, Lang.t("يوم", "days")),
        Def("tasks", "✅", Lang.t("خلّص ٢٠ مهمة", "Finish 20 tasks"), 20, Lang.t("مهمة", "tasks")),
        Def("diary", "🌙", Lang.t("اكتب في دفترك ٥ أيام", "Write in your diary on 5 days"), 5, Lang.t("يوم", "days"))
    )

    fun forWeek(week: String): Def {
        val n = (Days.calendarOf(week).timeInMillis / (7 * 86_400_000L)).toInt()
        return all[Math.floorMod(n, all.size)]
    }

    fun progress(ctx: Context, d: Def, week: String): Int = when (d.id) {
        "study" -> Stats.weekStudyMinutes(ctx, week)
        "fajr" -> Stats.weekFajr(ctx, week)
        "tasks" -> Stats.weekTasksDone(ctx, week)
        else -> Stats.weekDiary(ctx, week)
    }

    fun doneWeeks(ctx: Context): Set<String> =
        runCatching { val a = JSONArray(prefs(ctx).getString("challenges_done", "[]")); (0 until a.length()).map { a.getString(it) }.toSet() }.getOrDefault(emptySet())

    /** Marks finished challenges (this week's and last week's). Returns the ones finished just now. */
    fun check(ctx: Context): List<Def> {
        val done = doneWeeks(ctx).toMutableSet()
        val fresh = mutableListOf<Def>()
        val now = WeekGoals.weekStart(Days.today())
        for (w in listOf(Days.offset(now, -7), now)) {
            val d = forWeek(w)
            if (w !in done && progress(ctx, d, w) >= d.target) { done.add(w); fresh.add(d) }
        }
        if (fresh.isNotEmpty()) prefs(ctx).edit().putString("challenges_done", JSONArray(done.toList()).toString()).apply()
        return fresh
    }
}

class Badge(val id: String, val icon: String, val title: String, val hint: String, val have: (Context) -> Boolean)

object Badges {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("tasks", Context.MODE_PRIVATE)

    val all get() = listOf(
        Badge("study10", "📘", Lang.t("١٠ ساعات مذاكرة", "10 study hours"), Lang.t("ذاكر ١٠ ساعات إجمالي", "Study 10 hours in total")) { Stats.totalStudyMinutes(it) >= 600 },
        Badge("study50", "📗", Lang.t("٥٠ ساعة مذاكرة", "50 study hours"), Lang.t("ذاكر ٥٠ ساعة إجمالي", "Study 50 hours in total")) { Stats.totalStudyMinutes(it) >= 3000 },
        Badge("study100", "🏆", Lang.t("١٠٠ ساعة مذاكرة", "100 study hours"), Lang.t("ذاكر ١٠٠ ساعة إجمالي", "Study 100 hours in total")) { Stats.totalStudyMinutes(it) >= 6000 },
        Badge("studyrun7", "🔥", Lang.t("أسبوع مذاكرة متواصل", "A week of studying"), Lang.t("ذاكر ٧ أيام ورا بعض", "Study 7 days in a row")) { Stats.studyRun(it) >= 7 },
        Badge("tasks50", "✅", Lang.t("٥٠ مهمة", "50 tasks"), Lang.t("خلّص ٥٠ مهمة", "Finish 50 tasks")) { Stats.tasksDone(it) >= 50 },
        Badge("tasks200", "💪", Lang.t("٢٠٠ مهمة", "200 tasks"), Lang.t("خلّص ٢٠٠ مهمة", "Finish 200 tasks")) { Stats.tasksDone(it) >= 200 },
        Badge("fajr7", "🌅", Lang.t("أسبوع على الفجر", "A week of Fajr"), Lang.t("صلّي الفجر ٧ أيام ورا بعض", "Pray Fajr 7 days in a row")) { Stats.fajrRun(it) >= 7 },
        Badge("fajr30", "🌄", Lang.t("شهر على الفجر", "A month of Fajr"), Lang.t("صلّي الفجر ٣٠ يوم ورا بعض", "Pray Fajr 30 days in a row")) { Stats.fajrRun(it) >= 30 },
        Badge("goals", "🎯", Lang.t("أسبوع أهداف كاملة", "A perfect goals week"), Lang.t("حقّق كل أهداف أسبوع", "Finish every goal of a week")) { ctx ->
            WeekGoals.load(ctx).groupBy { it.week }.values.any { g -> g.isNotEmpty() && g.all { it.done } } },
        Badge("capsule", "⏳", Lang.t("رسالة من الماضي", "A message from the past"), Lang.t("افتح أول كبسولة زمن", "Open your first time capsule")) { ctx -> Capsules.load(ctx).any { it.isOpen() } },
        Badge("diary7", "🌙", Lang.t("٧ ليالي في الدفتر", "7 diary nights"), Lang.t("اكتب في دفترك ٧ أيام", "Write in your diary on 7 days")) { Stats.diaryDays(it) >= 7 },
        Badge("mood7", "😊", Lang.t("بتعرف نفسك", "Know yourself"), Lang.t("سجّل مزاجك ٧ أيام", "Log your mood on 7 days")) { Stats.moodDays(it) >= 7 },
        Badge("chal1", "⚡", Lang.t("أول تحدي", "First challenge"), Lang.t("خلّص تحدي أسبوع", "Finish a weekly challenge")) { Challenge.doneWeeks(it).isNotEmpty() },
        Badge("chal5", "🥇", Lang.t("٥ تحديات", "5 challenges"), Lang.t("خلّص ٥ تحديات", "Finish 5 weekly challenges")) { Challenge.doneWeeks(it).size >= 5 }
    )

    /** badge id -> the day you got it */
    fun unlocked(ctx: Context): Map<String, String> =
        runCatching { val o = JSONObject(prefs(ctx).getString("badges", "{}")); o.keys().asSequence().associateWith { o.getString(it) } }.getOrDefault(emptyMap())

    /** Saves any badge you've just earned and returns it. */
    fun check(ctx: Context): List<Badge> {
        val have = unlocked(ctx).toMutableMap()
        val fresh = all.filter { it.id !in have && runCatching { it.have(ctx) }.getOrDefault(false) }
        if (fresh.isNotEmpty()) {
            fresh.forEach { have[it.id] = Days.today() }
            prefs(ctx).edit().putString("badges", JSONObject(have as Map<*, *>).toString()).apply()
        }
        return fresh
    }
}
