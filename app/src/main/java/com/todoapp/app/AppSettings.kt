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

    /** Alarm sound just for the study timer: "default" means the same as the general alarm. */
    fun timerSound(ctx: Context): String = prefs(ctx).getString("timerSound", DEFAULT) ?: DEFAULT
    fun setTimerSound(ctx: Context, v: String) {
        prefs(ctx).edit().putString("timerSound", v).apply()
        Reminders.resetChannels(ctx)
    }

    fun setReminderSound(ctx: Context, v: String) {
        prefs(ctx).edit().putString("reminderSound", v).apply()
        Reminders.resetChannels(ctx)
    }

    fun setAlarmSound(ctx: Context, v: String) {
        prefs(ctx).edit().putString("alarmSound", v).apply()
        Reminders.resetChannels(ctx)
    }

    /** Voice for reminders that are read out loud: 0 = male, 1 = female. */
    fun voiceGender(ctx: Context): Int = prefs(ctx).getInt("voiceGender", 0)
    fun setVoiceGender(ctx: Context, v: Int) = prefs(ctx).edit().putInt("voiceGender", v).apply()

    fun deadlineWarning(ctx: Context): Boolean = prefs(ctx).getBoolean("deadlineWarning", true)
    fun setDeadlineWarning(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("deadlineWarning", on).apply()

    fun azkar(ctx: Context): Boolean = prefs(ctx).getBoolean("azkar", true)
    fun setAzkar(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("azkar", on).apply()

    /** Adhan alert: 0 sound + notification, 1 notification only, 2 off. Fajr has its own. */
    fun adhanMode(ctx: Context): Int = prefs(ctx).getInt("adhanMode", Adhan.MODE_SOUND)
    fun setAdhanMode(ctx: Context, v: Int) = prefs(ctx).edit().putInt("adhanMode", v).apply()
    fun fajrMode(ctx: Context): Int = prefs(ctx).getInt("fajrMode", Adhan.MODE_SOUND)
    fun setFajrMode(ctx: Context, v: Int) = prefs(ctx).edit().putInt("fajrMode", v).apply()
    /** 0 = the whole adhan, 1 = only the first 10 seconds (the takbeer). */
    fun adhanLen(ctx: Context): Int = prefs(ctx).getInt("adhanLen", 0)
    fun setAdhanLen(ctx: Context, v: Int) = prefs(ctx).edit().putInt("adhanLen", v).apply()
    /** Minutes before each prayer for a heads-up (0 = off). */
    fun preMin(ctx: Context): Int = prefs(ctx).getInt("preMin", 0)
    fun setPreMin(ctx: Context, v: Int) = prefs(ctx).edit().putInt("preMin", v).apply()
    /** Minutes after each prayer to ask "did you pray?" (0 = off). */
    fun trackMin(ctx: Context): Int = prefs(ctx).getInt("trackMin", 0)
    fun setTrackMin(ctx: Context, v: Int) = prefs(ctx).edit().putInt("trackMin", v).apply()
    /** Study goal for the week, in hours (0 = none). */
    fun studyGoal(ctx: Context): Int = prefs(ctx).getInt("studyGoal", 0)
    fun setStudyGoal(ctx: Context, v: Int) = prefs(ctx).edit().putInt("studyGoal", v).apply()
    /** A Friday-evening summary of the week. */
    /** The evening review notification: on/off and the time (minute of the day, default 10 pm). */
    fun diaryOn(ctx: Context): Boolean = prefs(ctx).getBoolean("diaryOn", true)
    fun setDiaryOn(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("diaryOn", v).apply()
    fun diaryMin(ctx: Context): Int = prefs(ctx).getInt("diaryMin", 22 * 60)
    fun setDiaryMin(ctx: Context, v: Int) = prefs(ctx).edit().putInt("diaryMin", v).apply()

    fun weeklyReport(ctx: Context): Boolean = prefs(ctx).getBoolean("weeklyReport", true)
    fun setWeeklyReport(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("weeklyReport", v).apply()
    fun adhanAsset(ctx: Context): String = prefs(ctx).getString("adhanAsset", Adhan.DEFAULT) ?: Adhan.DEFAULT
    fun setAdhanAsset(ctx: Context, v: String) = prefs(ctx).edit().putString("adhanAsset", v).apply()

    /** Encouraging messages: every N hours (0 = off), only between cheerFrom and cheerTo. */
    fun cheerHours(ctx: Context): Int = prefs(ctx).getInt("cheerHours", 0)
    fun setCheerHours(ctx: Context, v: Int) = prefs(ctx).edit().putInt("cheerHours", v).apply()
    fun cheerFrom(ctx: Context): Int = prefs(ctx).getInt("cheerFrom", 9 * 60)
    fun setCheerFrom(ctx: Context, v: Int) = prefs(ctx).edit().putInt("cheerFrom", v).apply()
    fun cheerTo(ctx: Context): Int = prefs(ctx).getInt("cheerTo", 23 * 60)
    fun setCheerTo(ctx: Context, v: Int) = prefs(ctx).edit().putInt("cheerTo", v).apply()

    /** Auto-delete old records: 0 = never, 7 = older than a week, 30 = older than a month. */
    fun cleanupDays(ctx: Context): Int = prefs(ctx).getInt("cleanupDays", 0)
    fun setCleanupDays(ctx: Context, v: Int) = prefs(ctx).edit().putInt("cleanupDays", v).apply()

    fun kahf(ctx: Context): Boolean = prefs(ctx).getBoolean("kahf", true)
    fun setKahf(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("kahf", on).apply()

    /** Drawing on the prayer card: 0 standing, 1 bowing (ruku), 2 prostrating (sujood). */
    fun prayerPose(ctx: Context): Int = prefs(ctx).getInt("pose", 2)
    fun setPrayerPose(ctx: Context, v: Int) = prefs(ctx).edit().putInt("pose", v).apply()

    fun morningOn(ctx: Context): Boolean = prefs(ctx).getBoolean("morningOn", true)
    fun setMorningOn(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("morningOn", on).apply()
    fun morningMin(ctx: Context): Int = prefs(ctx).getInt("morningMin", 7 * 60)
    fun setMorningMin(ctx: Context, v: Int) = prefs(ctx).edit().putInt("morningMin", v).apply()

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

    fun timerUri(ctx: Context): Uri? = when (val s = timerSound(ctx)) {
        DEFAULT -> alarmUri(ctx)
        SILENT -> null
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
