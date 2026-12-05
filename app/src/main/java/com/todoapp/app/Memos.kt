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
    var on: Boolean = true
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("text", text).put("minute", minute)
        .put("daily", daily).put("day", day ?: "").put("voice", voice).put("on", on)

    /** When it fires next, or null if it won't. */
    fun nextAt(): Long? {
        if (!on) return null
        val now = System.currentTimeMillis()
        val today = Days.today()
        return if (daily) {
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
            o.optString("day").takeIf { it.isNotEmpty() }, o.optBoolean("voice"), o.optBoolean("on", true)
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
        if (m.voice) speak(ctx, m.text)
        if (!m.daily) m.on = false
        save(ctx, list)
    }

    /** Reads text out loud with the phone's voice, even with the app closed. */
    fun speak(ctx: Context, text: String) {
        val i = Intent(ctx, AdhanService::class.java).putExtra("say", text)
        try {
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        } catch (e: Exception) { }
    }
}
