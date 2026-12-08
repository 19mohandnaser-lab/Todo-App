package com.todoapp.app

import android.content.Context

/** The prayer section's own tasks: the five prayers, azkar and Surat Al-Kahf. */
object Prayer {
    val prayers = listOf("fajr", "dhuhr", "asr", "maghrib", "isha")

    fun name(key: String): String = when (key) {
        "fajr" -> Lang.t("الفجر", "Fajr")
        "dhuhr" -> Lang.t("الضهر", "Dhuhr")
        "asr" -> Lang.t("العصر", "Asr")
        "maghrib" -> Lang.t("المغرب", "Maghrib")
        "isha" -> Lang.t("العشا", "Isha")
        "azkar_am" -> Lang.t("أذكار الصباح", "Morning azkar")
        "azkar_pm" -> Lang.t("أذكار المسا", "Evening azkar")
        "kahf" -> Lang.t("سورة الكهف", "Surat Al-Kahf")
        else -> key
    }

    /** Adds the prayer tasks of a day if they are missing. Returns true if anything changed. */
    fun ensureDay(ctx: Context, day: String, tasks: MutableList<Task>): Boolean {
        PrayerTimes.load(ctx)
        val t = PrayerTimes.forDay(day) // fajr, sunrise, dhuhr, asr, maghrib, isha
        // Each prayer is due by the start of the next one; Fajr by sunrise.
        val plan = mutableListOf(
            Triple("fajr", t[0], t[1]),
            Triple("dhuhr", t[2], t[3]),
            Triple("asr", t[3], t[4]),
            Triple("maghrib", t[4], t[5]),
            Triple("isha", t[5], 23 * 60 + 59)
        )
        val extras = mutableListOf<Pair<String, Int?>>()
        if (AppSettings.azkar(ctx)) {
            extras.add("azkar_am" to t[2])   // by Dhuhr
            extras.add("azkar_pm" to t[5])   // by Isha
        }
        if (AppSettings.kahf(ctx) && Days.weekday(day) == java.util.Calendar.FRIDAY) {
            extras.add("kahf" to t[4])       // by Maghrib
        }

        var changed = false
        val existing = tasks.filter { it.day == day && it.fixedKey != null }.mapNotNull { it.fixedKey }.toSet()
        for ((key, at, due) in plan) {
            val task = tasks.firstOrNull { it.day == day && it.fixedKey == key }
            if (task == null) {
                tasks.add(Task(title = key, day = day, catId = Cats.PRAYER, reminderMin = at, deadlineMin = due, fixedKey = key))
                changed = true
            } else if (task.reminderMin != at || task.deadlineMin != due) {
                task.reminderMin = at; task.deadlineMin = due; changed = true
            }
        }
        for ((key, due) in extras) {
            if (key !in existing) {
                tasks.add(Task(title = key, day = day, catId = Cats.PRAYER, deadlineMin = due, fixedKey = key))
                changed = true
            }
        }
        // Remove azkar/Kahf from today and later if they were turned off (only unticked ones).
        val wanted = extras.map { it.first }.toSet()
        val removed = tasks.removeAll {
            it.day == day && it.fixedKey != null && it.fixedKey !in prayers && it.fixedKey !in wanted && !it.done
        }
        return changed || removed
    }

    /** Days in a row with all five prayers ticked. Today counts once it's complete. */
    fun streak(tasks: List<Task>): Int {
        fun complete(day: String) = prayers.all { k -> tasks.any { it.day == day && it.fixedKey == k && it.done } }
        var day = Days.today()
        if (!complete(day)) day = Days.offset(day, -1)
        var count = 0
        while (count < 36500) {
            if (day == carryEnd) { count += carryCount; break } // days already cleaned up are counted from here
            if (!complete(day)) break
            count++; day = Days.offset(day, -1)
        }
        return count
    }

    /** Streak days that belong to records deleted by the auto-cleanup: they end on carryEnd. */
    var carryEnd: String? = null
    var carryCount = 0

    fun loadCarry(ctx: Context) {
        val p = ctx.getSharedPreferences("tasks", Context.MODE_PRIVATE)
        carryEnd = p.getString("carryEnd", null)
        carryCount = p.getInt("carryCount", 0)
    }
}

/** Work done once a day (and on app start): repeats, prayer tasks and alarms. */
object Daily {
    fun ensure(ctx: Context): MutableList<Task> {
        val store = TaskStore(ctx)
        val tasks = store.load()
        val today = Days.today()
        val tomorrow = Days.offset(today, 1)
        val cleanup = AppSettings.cleanupDays(ctx)
        if (cleanup > 0 && !store.wasAsked("clean_$today")) {
            store.markAsked("clean_$today")
            store.cleanOld(tasks, cleanup)
        }
        Prayer.loadCarry(ctx)
        var changed = store.createRepeatsFor(today, tasks)
        changed = store.createRepeatsFor(tomorrow, tasks) || changed
        changed = Prayer.ensureDay(ctx, today, tasks) || changed
        changed = Prayer.ensureDay(ctx, tomorrow, tasks) || changed
        // A couple of days ahead too, in case the phone stays untouched.
        changed = Prayer.ensureDay(ctx, Days.offset(today, 2), tasks) || changed
        if (changed) store.save(tasks)
        Reminders.rescheduleAll(ctx, tasks)
        Reminders.scheduleDaily(ctx)
        Reminders.scheduleMorning(ctx)
        Reminders.scheduleCheerIfMissing(ctx)
        Appointments.scheduleAll(ctx)
        Memos.scheduleAll(ctx)
        Exams.scheduleAll(ctx)
        Capsules.scheduleAll(ctx)
        Reminders.scheduleWeekly(ctx)
        Reminders.scheduleDiary(ctx)
        return tasks
    }

    /** The week in numbers (the last 7 days): shown in the Friday notification. */
    fun weeklyText(ctx: Context): String {
        val store = TaskStore(ctx)
        val tasks = store.load()
        val days = (0..6).map { Days.offset(Days.today(), -it) }
        val study = days.sumOf { store.studyMinutes(it) }
        val mine = tasks.filter { it.day in days && it.fixedKey == null }
        val done = mine.count { it.done }
        val prayed = tasks.count { it.day in days && it.fixedKey in Prayer.prayers && it.done }
        val subj = mutableMapOf<String, Int>()
        days.forEach { d -> store.subjectMinutes(d).forEach { (k, v) -> subj[k] = (subj[k] ?: 0) + v } }
        val top = subj.maxByOrNull { it.value }?.key
        val goal = AppSettings.studyGoal(ctx)
        val parts = mutableListOf<String>()
        parts.add(Lang.t("📚 ذاكرت ${Days.minutesLabel(study)}", "📚 Studied ${Days.minutesLabel(study)}"))
        if (goal > 0) parts.add(Lang.t("🎯 ${study * 100 / (goal * 60)}% من هدفك", "🎯 ${study * 100 / (goal * 60)}% of your goal"))
        parts.add(Lang.t("✅ $done من ${mine.size} مهمة", "✅ $done of ${mine.size} tasks"))
        parts.add(Lang.t("🕌 $prayed من 35 صلاة", "🕌 $prayed of 35 prayers"))
        if (top != null) parts.add(Lang.t("⭐ أكتر مادة: $top", "⭐ Most studied: $top"))
        return parts.joinToString("  ·  ")
    }

    /** Text of the morning summary. */
    fun morningText(ctx: Context): String? {
        val store = TaskStore(ctx)
        val today = Days.today()
        val todays = store.load().filter { it.day == today && !it.done }
        if (todays.isEmpty()) return null
        val first = todays.mapNotNull { it.reminderMin }.filter { it >= Days.nowMinute() }.minOrNull()
        val base = Lang.t("عندك ${todays.size} مهام النهارده", "You have ${todays.size} tasks today")
        return if (first != null) base + Lang.t("، أولها ${Days.timeLabel(first)}", ", first at ${Days.timeLabel(first)}") else base
    }
}
