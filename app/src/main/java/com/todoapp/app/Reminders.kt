package com.todoapp.app

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/** Sets and cancels the phone alarms that show reminder notifications. */
object Reminders {
    const val CHANNEL = "reminders"
    const val ACTION_REMIND = "com.todoapp.app.REMIND"
    const val ACTION_SNOOZE = "com.todoapp.app.SNOOZE"
    const val ACTION_DEADLINE = "com.todoapp.app.DEADLINE"
    const val EXTRA_ID = "id"
    const val EXTRA_TITLE = "title"
    const val SNOOZE_MINUTES = 10
    const val WARN_BEFORE_MINUTES = 30
    private const val DEADLINE_CODE = 770001

    fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, Lang.t("تذكير المهام", "Task reminders"), NotificationManager.IMPORTANCE_HIGH)
                )
            }
        }
    }

    private fun setAlarm(ctx: Context, at: Long, pi: PendingIntent) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val canExact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (canExact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    private fun taskIntent(ctx: Context, action: String, id: String, title: String, code: Int): PendingIntent {
        val i = Intent(ctx, ReminderReceiver::class.java).apply {
            this.action = action
            putExtra(EXTRA_ID, id)
            putExtra(EXTRA_TITLE, title)
        }
        return PendingIntent.getBroadcast(
            ctx, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun schedule(ctx: Context, t: Task) {
        cancel(ctx, t)
        val min = t.reminderMin ?: return
        if (t.done != null) return
        val at = Days.millis(t.day, min)
        if (at <= System.currentTimeMillis()) return
        setAlarm(ctx, at, taskIntent(ctx, ACTION_REMIND, t.id, t.title, t.id.hashCode()))
    }

    fun cancel(ctx: Context, t: Task) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(taskIntent(ctx, ACTION_REMIND, t.id, t.title, t.id.hashCode()))
        am.cancel(taskIntent(ctx, ACTION_REMIND, t.id, t.title, t.id.hashCode() + 1))
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(t.id.hashCode())
    }

    fun snooze(ctx: Context, id: String, title: String) {
        val at = System.currentTimeMillis() + SNOOZE_MINUTES * 60_000L
        setAlarm(ctx, at, taskIntent(ctx, ACTION_REMIND, id, title, id.hashCode() + 1))
    }

    /** Warns some minutes before today's shared deadline if tasks are left. */
    fun scheduleDeadlineWarning(ctx: Context, day: String, deadlineMin: Int) {
        val i = Intent(ctx, ReminderReceiver::class.java).apply { action = ACTION_DEADLINE }
        val pi = PendingIntent.getBroadcast(
            ctx, DEADLINE_CODE, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val at = Days.millis(day, deadlineMin) - WARN_BEFORE_MINUTES * 60_000L
        if (at > System.currentTimeMillis()) setAlarm(ctx, at, pi)
    }

    /** After a restart or a new day: set every alarm again. */
    fun rescheduleAll(ctx: Context) {
        val store = TaskStore(ctx)
        val today = Days.today()
        store.load().filter { it.day >= today }.forEach { schedule(ctx, it) }
        store.dayDeadline(today)?.let { scheduleDeadlineWarning(ctx, today, it) }
    }

    fun notify(ctx: Context, code: Int, title: String, text: String, snoozeId: String? = null) {
        ensureChannel(ctx)
        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        @Suppress("DEPRECATION")
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(ctx, CHANNEL)
                else Notification.Builder(ctx).setPriority(Notification.PRIORITY_HIGH)
        b.setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setDefaults(Notification.DEFAULT_ALL)
        if (snoozeId != null) {
            val snooze = taskIntent(ctx, ACTION_SNOOZE, snoozeId, text, snoozeId.hashCode() + 2)
            @Suppress("DEPRECATION")
            b.addAction(Notification.Action.Builder(
                android.R.drawable.ic_lock_idle_alarm, Lang.t("فكّرني كمان $SNOOZE_MINUTES دقايق", "Remind me in $SNOOZE_MINUTES min"), snooze
            ).build())
        }
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try { nm.notify(code, b.build()) } catch (e: SecurityException) { }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Lang.load(ctx)
        when (intent.action) {
            Reminders.ACTION_REMIND -> {
                val id = intent.getStringExtra(Reminders.EXTRA_ID) ?: return
                val title = intent.getStringExtra(Reminders.EXTRA_TITLE) ?: return
                // Skip if the task was marked or deleted in the meantime.
                val task = TaskStore(ctx).load().firstOrNull { it.id == id } ?: return
                if (task.done != null) return
                Reminders.notify(ctx, id.hashCode(), Lang.t("⏰ تذكير", "⏰ Reminder"), title, snoozeId = id)
            }
            Reminders.ACTION_SNOOZE -> {
                val id = intent.getStringExtra(Reminders.EXTRA_ID) ?: return
                val title = intent.getStringExtra(Reminders.EXTRA_TITLE) ?: return
                val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(id.hashCode())
                Reminders.snooze(ctx, id, title)
            }
            Reminders.ACTION_DEADLINE -> {
                val store = TaskStore(ctx)
                val today = Days.today()
                val left = store.load().count { it.day == today && it.done != true && it.deadlineMin == null }
                if (left > 0) {
                    Reminders.notify(
                        ctx, 770002, Lang.t("⌛ الديدلاين قرّب", "⌛ Deadline is close"),
                        Lang.t(
                            "فاضل ${Reminders.WARN_BEFORE_MINUTES} دقيقة، ولسه عندك $left مهام",
                            "${Reminders.WARN_BEFORE_MINUTES} minutes left and $left tasks still open"
                        )
                    )
                }
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Lang.load(ctx)
        Reminders.rescheduleAll(ctx)
    }
}
