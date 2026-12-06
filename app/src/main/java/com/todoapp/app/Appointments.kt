package com.todoapp.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * An appointment on the top strip: a lesson, a meeting, a tutor...
 * Either once on a date, or every week on the chosen weekdays.
 */
class Appointment(
    val id: String = UUID.randomUUID().toString(),
    var title: String,
    var minute: Int,                       // minute of the day
    var day: String? = null,               // one-time date "yyyy-MM-dd"
    var weekdays: MutableSet<Int> = mutableSetOf(), // Calendar.SUNDAY..SATURDAY when weekly
    var special: Boolean = false,
    var remind: Boolean = true,
    var before: Int = 15,                  // minutes before the appointment to remind
    var ring: Boolean = false              // ring like an alarm clock instead of a plain notification
) {
    val weekly get() = weekdays.isNotEmpty()

    fun occursOn(d: String): Boolean = if (weekly) Days.weekday(d) in weekdays else day == d

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("title", title); put("minute", minute); put("day", day ?: "")
        put("weekdays", JSONArray().apply { weekdays.forEach { put(it) } })
        put("special", special); put("remind", remind); put("before", before); put("ring", ring)
    }

    companion object {
        fun fromJson(o: JSONObject): Appointment {
            val wd = o.optJSONArray("weekdays") ?: JSONArray()
            return Appointment(
                id = o.getString("id"), title = o.optString("title"), minute = o.optInt("minute"),
                day = o.optString("day", "").ifEmpty { null },
                weekdays = MutableList(wd.length()) { wd.getInt(it) }.toMutableSet(),
                special = o.optBoolean("special"), remind = o.optBoolean("remind", true),
                before = o.optInt("before", 15), ring = o.optBoolean("ring", false)
            )
        }
    }
}

object Appointments {
    const val REMIND_BEFORE = 15

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("tasks", Context.MODE_PRIVATE)

    fun load(ctx: Context): MutableList<Appointment> {
        val arr = runCatching { JSONArray(prefs(ctx).getString("appts", "[]")) }.getOrDefault(JSONArray())
        return MutableList(arr.length()) { Appointment.fromJson(arr.getJSONObject(it)) }
    }

    fun save(ctx: Context, list: List<Appointment>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs(ctx).edit().putString("appts", arr.toString()).apply()
        scheduleAll(ctx, list)
    }

    fun on(list: List<Appointment>, day: String) = list.filter { it.occursOn(day) }.sortedBy { it.minute }

    /** Reminders for today's and tomorrow's appointments. */
    fun scheduleAll(ctx: Context, given: List<Appointment>? = null) {
        val list = given ?: load(ctx)
        val today = Days.today()
        for (a in list) {
            Reminders.cancelAppointment(ctx, a)
            if (!a.remind) continue
            for (d in listOf(today, Days.offset(today, 1))) {
                if (!a.occursOn(d)) continue
                val at = Days.millis(d, a.minute) - a.before * 60_000L
                if (at > System.currentTimeMillis()) { Reminders.scheduleAppointment(ctx, a, at); break }
            }
        }
    }

    fun cancelAll(ctx: Context, a: Appointment) = Reminders.cancelAppointment(ctx, a)
}
