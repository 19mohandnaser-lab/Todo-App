package com.todoapp.app

import android.content.Context
import android.content.Intent
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** "ذكّرني": a dhikr or a piece of info that comes as a notification at a set time, maybe read out loud. */
class Memo(
    val id: String = UUID.randomUUID().toString(),
    var text: String,
    var minute: Int,
    var daily: Boolean = true,
    var day: String? = null,     // for a one-time memo
    var voice: Boolean = false,
    var on: Boolean = true,
    var everyMin: Int = 0,        // repeat every N minutes (0 = no; the smallest step is 30), from the chosen time until untilMin, each day
    var untilMin: Int = 23 * 60,
    var audio: String? = null     // a sound file chosen by the user, in files/memos
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("text", text).put("minute", minute)
        .put("daily", daily).put("day", day ?: "").put("voice", voice).put("on", on)
        .put("everyMin", everyMin).put("untilMin", untilMin).put("audio", audio ?: "")

    /** When it fires next, or null if it won't. */
    fun nextAt(): Long? {
        if (!on) return null
        val now = System.currentTimeMillis()
        val today = Days.today()
        return if (daily && everyMin > 0) {
            var m = minute
            while (m <= maxOf(untilMin, minute)) {
                val t = Days.millis(today, m)
                if (t > now) return t
                m += everyMin
            }
            Days.millis(Days.offset(today, 1), minute)
        } else if (daily) {
            val t = Days.millis(today, minute)
            if (t > now) t else Days.millis(Days.offset(today, 1), minute)
        } else {
            val d = day ?: return null
            Days.millis(d, minute).takeIf { it > now }
        }
    }

    companion object {
        fun fromJson(o: JSONObject) = Memo(
            o.getString("id"), o.optString("text"), o.optInt("minute"), o.optBoolean("daily", true),
            o.optString("day").takeIf { it.isNotEmpty() }, o.optBoolean("voice"), o.optBoolean("on", true),
            o.optInt("everyMin", o.optInt("everyH") * 60), o.optInt("untilMin", 23 * 60), o.optString("audio").takeIf { it.isNotEmpty() }
        )
    }
}

object Memos {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("tasks", Context.MODE_PRIVATE)

    fun load(ctx: Context): MutableList<Memo> {
        val arr = runCatching { JSONArray(prefs(ctx).getString("memos", "[]")) }.getOrDefault(JSONArray())
        return (0 until arr.length()).mapNotNull { runCatching { Memo.fromJson(arr.getJSONObject(it)) }.getOrNull() }.toMutableList()
    }

    fun save(ctx: Context, list: List<Memo>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs(ctx).edit().putString("memos", arr.toString()).apply()
        scheduleAll(ctx, list)
    }

    fun scheduleAll(ctx: Context, given: List<Memo>? = null) {
        (given ?: load(ctx)).forEach { m ->
            Reminders.cancelMemo(ctx, m.id)
            m.nextAt()?.let { Reminders.scheduleMemo(ctx, m.id, it) }
        }
    }

    /** Called by the alarm. */
    fun fire(ctx: Context, id: String) {
        val list = load(ctx)
        val m = list.firstOrNull { it.id == id } ?: return
        if (!m.on) return
        Reminders.notify(ctx, id.hashCode() + 12, Lang.t("🤍 ذكّرني", "🤍 Reminder"), m.text)
        val file = m.audio?.let { java.io.File(dir(ctx), it) }?.takeIf { it.exists() }
        if (file != null) playFile(ctx, file) else if (m.voice) speak(ctx, m.text)
        if (!m.daily) m.on = false
        save(ctx, list)
    }

    fun dir(ctx: Context) = java.io.File(ctx.filesDir, "memos").apply { mkdirs() }

    /** Copies a picked audio file into the app and returns its name. */
    fun addAudio(ctx: Context, uri: android.net.Uri): String? {
        var name = "memo_${System.currentTimeMillis()}.mp3"
        ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() }?.let { name = System.currentTimeMillis().toString() + "_" + it.replace("/", "_") }
        }
        val f = java.io.File(dir(ctx), name)
        ctx.contentResolver.openInputStream(uri)?.use { i -> f.outputStream().use { i.copyTo(it) } } ?: return null
        return name
    }

    fun playFile(ctx: Context, f: java.io.File) {
        val i = Intent(ctx, AdhanService::class.java).putExtra("path", f.path).putExtra("limitMs", 90_000L)
        try {
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        } catch (e: Exception) { }
    }

    /** Reads text out loud with the phone's voice, even with the app closed. */
    fun speak(ctx: Context, text: String) {
        val i = Intent(ctx, AdhanService::class.java).putExtra("say", text)
        try {
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        } catch (e: Exception) { }
    }
}
