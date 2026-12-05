package com.todoapp.app

import android.content.Context
import android.media.RingtoneManager
import android.net.Uri

/** In-app settings: sounds and the deadline warning. */
object AppSettings {
    const val DEFAULT = "default"
    const val SILENT = "silent"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** "default", "silent" or a sound address picked from the phone. */
    fun reminderSound(ctx: Context): String = prefs(ctx).getString("reminderSound", DEFAULT) ?: DEFAULT
    fun alarmSound(ctx: Context): String = prefs(ctx).getString("alarmSound", DEFAULT) ?: DEFAULT

    fun setReminderSound(ctx: Context, v: String) {
        prefs(ctx).edit().putString("reminderSound", v).apply()
        Reminders.resetChannels(ctx)
    }

    fun setAlarmSound(ctx: Context, v: String) {
        prefs(ctx).edit().putString("alarmSound", v).apply()
        Reminders.resetChannels(ctx)
    }

    fun deadlineWarning(ctx: Context): Boolean = prefs(ctx).getBoolean("deadlineWarning", true)
    fun setDeadlineWarning(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("deadlineWarning", on).apply()

    /** Channels can't change sound after creation, so a new version is made on every change. */
    fun channelVersion(ctx: Context): Int = prefs(ctx).getInt("channelVersion", 1)
    fun bumpChannelVersion(ctx: Context) = prefs(ctx).edit().putInt("channelVersion", channelVersion(ctx) + 1).apply()

    fun reminderUri(ctx: Context): Uri? = when (val s = reminderSound(ctx)) {
        SILENT -> null
        DEFAULT -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        else -> Uri.parse(s)
    }

    fun alarmUri(ctx: Context): Uri? = when (val s = alarmSound(ctx)) {
        DEFAULT, SILENT -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        else -> Uri.parse(s)
    }

    /** Readable name of a sound setting. */
    fun soundName(ctx: Context, value: String, isAlarm: Boolean): String = when (value) {
        SILENT -> Lang.t("صامت", "Silent")
        DEFAULT -> if (isAlarm) Lang.t("صوت المنبه العادي", "Default alarm") else Lang.t("الصوت العادي", "Default")
        else -> runCatching { RingtoneManager.getRingtone(ctx, Uri.parse(value))?.getTitle(ctx) }.getOrNull()
            ?: Lang.t("صوت مختار", "Custom sound")
    }
}
