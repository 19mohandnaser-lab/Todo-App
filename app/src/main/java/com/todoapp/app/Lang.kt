package com.todoapp.app

import android.content.Context

/** Arabic / English switch. Every text in the app goes through t(ar, en). */
object Lang {
    var isArabic = true
        private set

    fun load(ctx: Context) {
        isArabic = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean("arabic", true)
    }

    fun set(ctx: Context, arabic: Boolean) {
        isArabic = arabic
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putBoolean("arabic", arabic).apply()
    }

    fun t(ar: String, en: String) = if (isArabic) ar else en
}
