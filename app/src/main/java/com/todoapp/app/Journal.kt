package com.todoapp.app

import android.content.Context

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
