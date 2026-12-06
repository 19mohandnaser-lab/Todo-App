package com.todoapp.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews

/** Home-screen widget: today's tasks from every section, tap a row to tick it. */
class TodoWidget : AppWidgetProvider() {

    override fun onUpdate(ctx: Context, manager: AppWidgetManager, ids: IntArray) {
        updateAll(ctx, null)
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == ACTION_TOGGLE) {
            Lang.load(ctx)
            val id = intent.getStringExtra(EXTRA_ID) ?: return
            val store = TaskStore(ctx)
            val tasks = store.load()
            val t = tasks.firstOrNull { it.id == id } ?: return
            t.done = !t.done
            if (t.done) Reminders.cancel(ctx, t) else Reminders.schedule(ctx, t)
            store.save(tasks) // also refreshes the widget
            return
        }
        super.onReceive(ctx, intent)
    }

    companion object {
        const val ACTION_TOGGLE = "com.todoapp.app.WIDGET_TOGGLE"
        const val EXTRA_ID = "id"
        private val rowIds by lazy {
            intArrayOf(R.id.row0, R.id.row1, R.id.row2, R.id.row3, R.id.row4, R.id.row5)
        }

        /** "Next prayer: Asr 2:36 PM · in 1h 20m" from today's prayer tasks. */
        private fun nextPrayerLine(ctx: Context): String {
            PrayerTimes.load(ctx)
            val now = Days.nowMinute()
            val t = PrayerTimes.forDay(Days.today())
            val list = listOf("fajr" to t[0], "dhuhr" to t[2], "asr" to t[3], "maghrib" to t[4], "isha" to t[5])
            val next = list.firstOrNull { it.second > now }
            val (key, at, tomorrow) = if (next != null) Triple(next.first, next.second, false)
                else Triple("fajr", PrayerTimes.forDay(Days.offset(Days.today(), 1))[0], true)
            val left = at - now + if (tomorrow) 24 * 60 else 0
            val h = left / 60; val m = left % 60
            val inText = if (h > 0) Lang.t("بعد ${h}س ${m}د", "in ${h}h ${m}m") else Lang.t("بعد ${m} دقيقة", "in $m min")
            return "🕌 " + Prayer.name(key) + " " + Days.timeLabel(at) + " · " + inText
        }

        fun updateAll(ctx: Context, given: List<Task>?) {
            val manager = AppWidgetManager.getInstance(ctx)
            val ids = manager.getAppWidgetIds(ComponentName(ctx, TodoWidget::class.java))
            if (ids.isEmpty()) return
            Lang.load(ctx)
            val today = Days.today()
            val todays = (given ?: TaskStore(ctx).load()).filter { it.day == today }
                .sortedWith(compareBy<Task>({ it.done }, { it.reminderMin ?: 9999 }, { it.createdAt }))
            val done = todays.count { it.done }

            val views = RemoteViews(ctx.packageName, R.layout.widget_today)
            views.setTextViewText(R.id.widget_title, Lang.t("النهارده", "Today"))
            views.setTextViewText(R.id.widget_count, Lang.t("$done من ${todays.size}", "$done of ${todays.size}"))
            views.setTextViewText(R.id.widget_prayer, nextPrayerLine(ctx))
            val open = PendingIntent.getActivity(
                ctx, 1, Intent(ctx, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_header, open)

            val shown = todays.take(rowIds.size)
            rowIds.forEachIndexed { i, rowId ->
                val t = shown.getOrNull(i)
                if (t == null) {
                    views.setViewVisibility(rowId, View.GONE)
                } else {
                    val time = t.reminderMin?.let { "  ·  " + Days.timeLabel(it) } ?: ""
                    views.setViewVisibility(rowId, View.VISIBLE)
                    views.setTextViewText(rowId, (if (t.done) "☑  " else "☐  ") + t.displayTitle() + time)
                    views.setTextColor(rowId, if (t.done) 0xFF9AA0A6.toInt() else 0xFFF1F3F4.toInt())
                    val toggle = Intent(ctx, TodoWidget::class.java).apply {
                        action = ACTION_TOGGLE
                        putExtra(EXTRA_ID, t.id)
                    }
                    views.setOnClickPendingIntent(
                        rowId,
                        PendingIntent.getBroadcast(ctx, 900 + i, toggle, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                    )
                }
            }
            if (todays.isEmpty()) {
                views.setViewVisibility(R.id.widget_empty, View.VISIBLE)
                views.setTextViewText(R.id.widget_empty, Lang.t("مفيش مهام النهارده", "No tasks today"))
            } else views.setViewVisibility(R.id.widget_empty, View.GONE)

            manager.updateAppWidget(ids, views)
        }
    }
}
