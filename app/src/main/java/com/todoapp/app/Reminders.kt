package com.todoapp.app

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Build

/** Sets and cancels the phone alarms that show reminders, and shows the notifications. */
object Reminders {
    const val ACTION_REMIND = "com.todoapp.app.REMIND"
    const val ACTION_SNOOZE = "com.todoapp.app.SNOOZE"
    const val ACTION_STOP = "com.todoapp.app.STOP"
    const val ACTION_DEADLINE = "com.todoapp.app.DEADLINE"
    const val ACTION_DAILY = "com.todoapp.app.DAILY"
    const val ACTION_EXAM = "com.todoapp.app.EXAM"
    const val ACTION_DIARY = "com.todoapp.app.DIARY"
    const val ACTION_CAPSULE = "com.todoapp.app.CAPSULE"
    const val ACTION_WEEKLY = "com.todoapp.app.WEEKLY"
    const val ACTION_MORNING = "com.todoapp.app.MORNING"
    const val ACTION_TIMER = "com.todoapp.app.TIMER"
    const val TIMER_ID = "study_timer"
    const val ACTION_APPT = "com.todoapp.app.APPT"
    const val ACTION_PRE = "com.todoapp.app.PRAYER_PRE"
    const val ACTION_TRACK = "com.todoapp.app.PRAYER_TRACK"
    const val ACTION_PRAYED = "com.todoapp.app.PRAYER_DONE"
    const val EXTRA_ID = "id"
    const val EXTRA_TITLE = "title"
    const val SNOOZE_MINUTES = 10
    const val WARN_BEFORE_MINUTES = 30
    private const val DEADLINE_CODE = 770001
    private const val DAILY_CODE = 770003
    private const val MORNING_CODE = 770004
    private const val TIMER_CODE = 770005

    // ---------- Channels (one for normal reminders, one that rings like an alarm) ----------

    private fun reminderChannelId(ctx: Context) = "rem_" + AppSettings.channelVersion(ctx)
    private fun alarmChannelId(ctx: Context) = "alarm_" + AppSettings.channelVersion(ctx)
    private fun timerChannelId(ctx: Context) = "timer_" + AppSettings.channelVersion(ctx)
    const val PRAYER_CHANNEL = "prayer_1" // silent: the adhan sound is played by AdhanService

    fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java)

        val remId = reminderChannelId(ctx)
        if (nm.getNotificationChannel(remId) == null) {
            val ch = NotificationChannel(remId, Lang.t("تذكير المهام", "Task reminders"), NotificationManager.IMPORTANCE_HIGH)
            val uri = AppSettings.reminderUri(ctx)
            if (uri == null) ch.setSound(null, null)
            else ch.setSound(uri, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build())
            nm.createNotificationChannel(ch)
        }

        val alarmId = alarmChannelId(ctx)
        if (nm.getNotificationChannel(alarmId) == null) {
            val ch = NotificationChannel(alarmId, Lang.t("منبه المهام", "Task alarms"), NotificationManager.IMPORTANCE_HIGH)
            ch.setSound(
                AppSettings.alarmUri(ctx),
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            ch.enableVibration(true)
            nm.createNotificationChannel(ch)
        }

        val timerId = timerChannelId(ctx)
        if (nm.getNotificationChannel(timerId) == null) {
            val ch = NotificationChannel(timerId, Lang.t("منبه المذاكرة", "Study timer alarm"), NotificationManager.IMPORTANCE_HIGH)
            ch.setSound(
                AppSettings.timerUri(ctx),
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            ch.enableVibration(true)
            nm.createNotificationChannel(ch)
        }

        if (nm.getNotificationChannel(PRAYER_CHANNEL) == null) {
            val ch = NotificationChannel(PRAYER_CHANNEL, Lang.t("مواعيد الصلاة", "Prayer times"), NotificationManager.IMPORTANCE_HIGH)
            ch.setSound(null, null)
            ch.enableVibration(true)
            nm.createNotificationChannel(ch)
        }
    }

    /** Called when a sound changes: drop the old channels and make new ones. */
    fun resetChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.deleteNotificationChannel(reminderChannelId(ctx))
            nm.deleteNotificationChannel(alarmChannelId(ctx))
            nm.deleteNotificationChannel(timerChannelId(ctx))
        }
        AppSettings.bumpChannelVersion(ctx)
        ensureChannel(ctx)
    }

    // ---------- Scheduling ----------

    private fun setAlarm(ctx: Context, at: Long, pi: PendingIntent) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val canExact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (canExact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    /** Like an alarm clock: the most reliable kind, the phone won't delay it to save battery. */
    private fun setAlarmClock(ctx: Context, at: Long, pi: PendingIntent) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val canExact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (!canExact) { setAlarm(ctx, at, pi); return }
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(at, openApp(ctx)), pi)
        } catch (e: Exception) {
            setAlarm(ctx, at, pi)
        }
    }

    const val ACTION_TEST = "com.todoapp.app.TEST"
    const val ACTION_CHEER = "com.todoapp.app.CHEER"
    const val ACTION_MEMO = "com.todoapp.app.MEMO"

    private fun memoIntent(ctx: Context, id: String) = broadcast(ctx, ACTION_MEMO, id, "", id.hashCode() + 11)
    fun scheduleMemo(ctx: Context, id: String, at: Long) = setAlarmClock(ctx, at, memoIntent(ctx, id))
    fun cancelMemo(ctx: Context, id: String) {
        (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(memoIntent(ctx, id))
    }

    /** Keeps the encouraging messages going without pushing the next one later every time the app opens. */
    fun scheduleCheerIfMissing(ctx: Context) {
        val i = Intent(ctx, ReminderReceiver::class.java).apply { action = ACTION_CHEER }
        val exists = PendingIntent.getBroadcast(ctx, 770007, i, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE) != null
        if (!exists) scheduleCheer(ctx)
    }

    /** Next encouraging message, every N hours within the chosen hours of the day. */
    fun scheduleCheer(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = simple(ctx, ACTION_CHEER, 770007)
        am.cancel(pi)
        val hours = AppSettings.cheerHours(ctx)
        if (hours <= 0) return
        val from = AppSettings.cheerFrom(ctx)
        val to = AppSettings.cheerTo(ctx)
        var at = System.currentTimeMillis() + hours * 3_600_000L
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = at }
        val minute = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
        val inside = if (from <= to) minute in from..to else (minute >= from || minute <= to)
        if (!inside) {
            val day = Days.of(cal)
            val startToday = Days.millis(day, from)
            at = if (startToday > at) startToday else Days.millis(Days.offset(day, 1), from)
        }
        setAlarm(ctx, at, pi)
    }

    /** Sends a test notification in one minute, so you can close the app and check it arrives. */
    fun scheduleTest(ctx: Context) {
        setAlarm(ctx, System.currentTimeMillis() + 60_000L, simple(ctx, ACTION_TEST, 770006))
    }

    private val examKinds = listOf("eve", "soon", "today")

    /** An exam alert; [kind] is "eve", "soon" or "today". */
    fun scheduleExam(ctx: Context, id: String, kind: String, at: Long) =
        setAlarm(ctx, at, broadcast(ctx, ACTION_EXAM, id, kind, id.hashCode() + 30 + examKinds.indexOf(kind)))

    fun scheduleCapsule(ctx: Context, id: String, at: Long) =
        setAlarm(ctx, at, broadcast(ctx, ACTION_CAPSULE, id, "", id.hashCode() + 60))

    fun cancelCapsule(ctx: Context, id: String) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(broadcast(ctx, ACTION_CAPSULE, id, "", id.hashCode() + 60))
    }

    fun cancelExam(ctx: Context, id: String) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        examKinds.forEach { am.cancel(broadcast(ctx, ACTION_EXAM, id, it, id.hashCode() + 30 + examKinds.indexOf(it))) }
    }

    fun broadcast(ctx: Context, action: String, id: String, title: String, code: Int): PendingIntent {
        val i = Intent(ctx, ReminderReceiver::class.java).apply {
            this.action = action
            putExtra(EXTRA_ID, id)
            putExtra(EXTRA_TITLE, title)
        }
        return PendingIntent.getBroadcast(ctx, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun schedule(ctx: Context, t: Task) {
        cancel(ctx, t)
        val min = t.reminderMin ?: return
        if (t.done) return
        val at = Days.millis(t.day, min)
        if (at <= System.currentTimeMillis()) return
        val pi = broadcast(ctx, ACTION_REMIND, t.id, t.title, t.id.hashCode())
        val isPrayer = t.fixedKey in Prayer.prayers
        if (t.alarm || isPrayer) setAlarmClock(ctx, at, pi) else setAlarm(ctx, at, pi)
        if (isPrayer) {
            // Heads-up before the adhan, and "did you pray?" after it.
            val pre = AppSettings.preMin(ctx)
            if (pre > 0 && Adhan.modeFor(ctx, t.fixedKey!!) != Adhan.MODE_OFF && at - pre * 60_000L > System.currentTimeMillis())
                setAlarm(ctx, at - pre * 60_000L, broadcast(ctx, ACTION_PRE, t.id, t.title, t.id.hashCode() + 4))
            val track = AppSettings.trackMin(ctx)
            if (track > 0 && at + track * 60_000L > System.currentTimeMillis())
                setAlarm(ctx, at + track * 60_000L, broadcast(ctx, ACTION_TRACK, t.id, t.title, t.id.hashCode() + 5))
        }
    }

    fun cancel(ctx: Context, t: Task) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(broadcast(ctx, ACTION_REMIND, t.id, t.title, t.id.hashCode()))
        am.cancel(broadcast(ctx, ACTION_REMIND, t.id, t.title, t.id.hashCode() + 1))
        am.cancel(broadcast(ctx, ACTION_PRE, t.id, t.title, t.id.hashCode() + 4))
        am.cancel(broadcast(ctx, ACTION_TRACK, t.id, t.title, t.id.hashCode() + 5))
        dismiss(ctx, t.id)
    }

    fun dismiss(ctx: Context, id: String) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(id.hashCode())
    }

    fun snooze(ctx: Context, id: String, title: String) {
        dismiss(ctx, id)
        val at = System.currentTimeMillis() + SNOOZE_MINUTES * 60_000L
        setAlarm(ctx, at, broadcast(ctx, ACTION_REMIND, id, title, id.hashCode() + 1))
    }

    private fun deadlineIntent(ctx: Context): PendingIntent {
        val i = Intent(ctx, ReminderReceiver::class.java).apply { action = ACTION_DEADLINE }
        return PendingIntent.getBroadcast(ctx, DEADLINE_CODE, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** Warns some minutes before today's shared deadline if tasks are left. */
    fun scheduleDeadlineWarning(ctx: Context, day: String, deadlineMin: Int) {
        cancelDeadlineWarning(ctx)
        if (!AppSettings.deadlineWarning(ctx)) return
        val at = Days.millis(day, deadlineMin) - WARN_BEFORE_MINUTES * 60_000L
        if (at > System.currentTimeMillis()) setAlarm(ctx, at, deadlineIntent(ctx))
    }

    fun cancelDeadlineWarning(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(deadlineIntent(ctx))
    }

    /** After a restart or a new day: set every alarm again. */
    fun rescheduleAll(ctx: Context, tasks: List<Task>? = null) {
        val store = TaskStore(ctx)
        val today = Days.today()
        (tasks ?: store.load()).filter { it.day >= today }.forEach { schedule(ctx, it) }
        store.dayDeadline(today)?.let { scheduleDeadlineWarning(ctx, today, it) }
    }

    private fun simple(ctx: Context, action: String, code: Int): PendingIntent {
        val i = Intent(ctx, ReminderReceiver::class.java).apply { this.action = action }
        return PendingIntent.getBroadcast(ctx, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** Runs Daily.ensure a few minutes after midnight, so prayer reminders exist even if the app isn't opened. */
    fun scheduleDaily(ctx: Context) {
        val at = Days.millis(Days.offset(Days.today(), 1), 5)
        setAlarm(ctx, at, simple(ctx, ACTION_DAILY, DAILY_CODE))
    }

    fun scheduleMorning(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = simple(ctx, ACTION_MORNING, MORNING_CODE)
        am.cancel(pi)
        if (!AppSettings.morningOn(ctx)) return
        val min = AppSettings.morningMin(ctx)
        var at = Days.millis(Days.today(), min)
        if (at <= System.currentTimeMillis()) at = Days.millis(Days.offset(Days.today(), 1), min)
        setAlarm(ctx, at, pi)
    }

    /** The week summary: next Friday at 8 pm (on or off by the setting). */
    fun scheduleWeekly(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = simple(ctx, ACTION_WEEKLY, 770031)
        am.cancel(pi)
        if (!AppSettings.weeklyReport(ctx)) return
        var day = Days.today()
        while (Days.weekday(day) != java.util.Calendar.FRIDAY || Days.millis(day, 20 * 60) <= System.currentTimeMillis())
            day = Days.offset(day, 1)
        setAlarm(ctx, Days.millis(day, 20 * 60), pi)
    }

    /** The evening review: the next time the chosen hour comes (on or off by the setting). */
    fun scheduleDiary(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = simple(ctx, ACTION_DIARY, 770041)
        am.cancel(pi)
        if (!AppSettings.diaryOn(ctx)) return
        var day = Days.today()
        while (Days.millis(day, AppSettings.diaryMin(ctx)) <= System.currentTimeMillis()) day = Days.offset(day, 1)
        setAlarm(ctx, Days.millis(day, AppSettings.diaryMin(ctx)), pi)
    }

    private fun apptIntent(ctx: Context, a: Appointment): PendingIntent =
        broadcast(ctx, ACTION_APPT, a.id, a.title, a.id.hashCode() + 7)

    fun scheduleAppointment(ctx: Context, a: Appointment, at: Long) =
        if (a.ring) setAlarmClock(ctx, at, apptIntent(ctx, a)) else setAlarm(ctx, at, apptIntent(ctx, a))

    fun cancelAppointment(ctx: Context, a: Appointment) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(apptIntent(ctx, a))
    }

    fun scheduleTimer(ctx: Context, at: Long) = setAlarmClock(ctx, at, simple(ctx, ACTION_TIMER, TIMER_CODE))

    fun cancelTimer(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(simple(ctx, ACTION_TIMER, TIMER_CODE))
    }

    // ---------- Notifications ----------

    private fun openApp(ctx: Context) = PendingIntent.getActivity(
        ctx, 0, Intent(ctx, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    @Suppress("DEPRECATION")
    private fun builder(ctx: Context, channel: String): Notification.Builder =
        if (Build.VERSION.SDK_INT >= 26) Notification.Builder(ctx, channel)
        else Notification.Builder(ctx).setPriority(Notification.PRIORITY_HIGH)

    @Suppress("DEPRECATION")
    private fun action(icon: Int, text: String, pi: PendingIntent) =
        Notification.Action.Builder(icon, text, pi).build()

    private fun post(ctx: Context, code: Int, n: Notification) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try { nm.notify(code, n) } catch (e: SecurityException) { }
    }

    /** Normal reminder, with the sound chosen in settings. */
    @Suppress("DEPRECATION")
    fun notify(ctx: Context, code: Int, title: String, text: String, snoozeId: String? = null) {
        ensureChannel(ctx)
        val b = builder(ctx, reminderChannelId(ctx))
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(openApp(ctx))
            .setAutoCancel(true)
        if (Build.VERSION.SDK_INT < 26) {
            b.setDefaults(Notification.DEFAULT_VIBRATE)
            AppSettings.reminderUri(ctx)?.let { b.setSound(it) }
        }
        if (snoozeId != null) {
            b.addAction(action(
                android.R.drawable.ic_lock_idle_alarm,
                Lang.t("فكّرني كمان $SNOOZE_MINUTES دقايق", "Remind me in $SNOOZE_MINUTES min"),
                broadcast(ctx, ACTION_SNOOZE, snoozeId, text, snoozeId.hashCode() + 2)
            ))
        }
        post(ctx, code, b.build())
    }

    /** "Did you pray?" with a one-tap "Yes" that ticks the prayer. */
    @Suppress("DEPRECATION")
    fun askPrayed(ctx: Context, id: String, key: String) {
        ensureChannel(ctx)
        val pn = Prayer.name(key)
        val b = builder(ctx, reminderChannelId(ctx))
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("🕌 " + Lang.t("صلّيت $pn؟", "Did you pray $pn?"))
            .setContentText(Lang.t("دوس صلّيت وهعلّمهالك", "Tap Prayed and I'll tick it for you"))
            .setContentIntent(openApp(ctx))
            .setAutoCancel(true)
        b.addAction(action(android.R.drawable.checkbox_on_background, "✔ " + Lang.t("صلّيت", "Prayed"),
            broadcast(ctx, ACTION_PRAYED, id, key, id.hashCode() + 8)))
        post(ctx, id.hashCode() + 7, b.build())
    }

    /** Ask the home-screen widgets to redraw. */
    fun refreshWidgets(ctx: Context) {
        try { TodoWidget.updateAll(ctx, null) } catch (e: Exception) { }
    }

    /** Prayer time: text notification, plus "الله أكبر" out loud if turned on in settings. */
    @Suppress("DEPRECATION")
    fun notifyPrayer(ctx: Context, id: String, key: String) {
        ensureChannel(ctx)
        val name = Lang.t(
            when (key) {
                "fajr" -> "الفجر"; "dhuhr" -> "الظهر"; "asr" -> "العصر"; "maghrib" -> "المغرب"; else -> "العشاء"
            },
            Prayer.name(key)
        )
        val b = builder(ctx, PRAYER_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("🕌 " + Lang.t("صلاة $name", "$name prayer"))
            .setContentText(Lang.t("حان الآن وقت أذان $name", "It's time for $name prayer"))
            .setContentIntent(openApp(ctx))
            .setAutoCancel(true)
        if (Build.VERSION.SDK_INT < 26) b.setDefaults(Notification.DEFAULT_VIBRATE)
        post(ctx, id.hashCode(), b.build())
    }

    /** Rings like an alarm clock until stopped or snoozed. */
    @Suppress("DEPRECATION")
    fun ringAlarm(ctx: Context, id: String, title: String) {
        ensureChannel(ctx)
        val full = PendingIntent.getActivity(
            ctx, id.hashCode() + 3,
            Intent(ctx, AlarmActivity::class.java).apply {
                putExtra(EXTRA_ID, id)
                putExtra(EXTRA_TITLE, title)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val b = builder(ctx, if (id == TIMER_ID) timerChannelId(ctx) else alarmChannelId(ctx))
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(Lang.t("🔔 منبه", "🔔 Alarm"))
            .setContentText(title)
            .setCategory(Notification.CATEGORY_ALARM)
            .setContentIntent(full)
            .setFullScreenIntent(full, true)
            .setOngoing(true)
            .addAction(action(
                android.R.drawable.ic_menu_close_clear_cancel, Lang.t("إيقاف", "Stop"),
                broadcast(ctx, ACTION_STOP, id, title, id.hashCode() + 4)
            ))
            .addAction(action(
                android.R.drawable.ic_lock_idle_alarm,
                Lang.t("كمان $SNOOZE_MINUTES دقايق", "$SNOOZE_MINUTES more min"),
                broadcast(ctx, ACTION_SNOOZE, id, title, id.hashCode() + 2)
            ))
        if (Build.VERSION.SDK_INT < 26) {
            b.setSound(if (id == TIMER_ID) AppSettings.timerUri(ctx) else AppSettings.alarmUri(ctx), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
            b.setDefaults(Notification.DEFAULT_VIBRATE)
        }
        val n = b.build()
        n.flags = n.flags or Notification.FLAG_INSISTENT // keep ringing
        post(ctx, id.hashCode(), n)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Lang.load(ctx)
        val id = intent.getStringExtra(Reminders.EXTRA_ID)
        val title = intent.getStringExtra(Reminders.EXTRA_TITLE)
        when (intent.action) {
            Reminders.ACTION_REMIND -> {
                if (id == null) return
                if (id == Reminders.TIMER_ID) {
                    Reminders.ringAlarm(ctx, id, title ?: "")
                    return
                }
                // Keep the chain going even if the app is never opened.
                if (id != Reminders.TIMER_ID) try { Reminders.scheduleDaily(ctx) } catch (e: Exception) { }
                // Skip if the task was marked or deleted in the meantime.
                val task = TaskStore(ctx).load().firstOrNull { it.id == id } ?: return
                if (task.done) return
                val name = task.displayTitle()
                if (task.alarm) Reminders.ringAlarm(ctx, id, name)
                else if (task.catId == Cats.PRAYER && task.fixedKey in Prayer.prayers) {
                    Adhan.onPrayerTime(ctx, id, task.fixedKey!!)
                }
                else {
                    val (t, text) = Cheer.task(name)
                    Reminders.notify(ctx, id.hashCode(), t, text, snoozeId = id)
                }
            }
            Reminders.ACTION_SNOOZE -> {
                if (id == null || title == null) return
                Reminders.snooze(ctx, id, title)
            }
            Reminders.ACTION_STOP -> {
                if (id != null) Reminders.dismiss(ctx, id)
            }
            Reminders.ACTION_PRE -> {
                val task = TaskStore(ctx).load().firstOrNull { it.id == id } ?: return
                val key = task.fixedKey ?: return
                if (task.done) return
                val n = AppSettings.preMin(ctx)
                val pn = Prayer.name(key)
                Reminders.notify(ctx, id.hashCode() + 6, "🕌 " + Lang.t("قرّب أذان $pn", "$pn is coming up"),
                    Lang.t("باقي $n دقيقة على أذان $pn", "$n minutes to $pn"))
            }
            Reminders.ACTION_TRACK -> {
                val task = TaskStore(ctx).load().firstOrNull { it.id == id } ?: return
                val key = task.fixedKey ?: return
                if (task.done) return
                Reminders.askPrayed(ctx, task.id, key)
            }
            Reminders.ACTION_PRAYED -> {
                if (id == null) return
                val store = TaskStore(ctx)
                val all = store.load()
                all.firstOrNull { it.id == id }?.let { it.done = true; Reminders.cancel(ctx, it) }
                store.save(all)
                Reminders.dismiss(ctx, id)
                (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(id.hashCode() + 7)
                Reminders.refreshWidgets(ctx)
            }
            Reminders.ACTION_EXAM -> {
                val e = Exams.load(ctx).firstOrNull { it.id == id } ?: return
                val kind = intent.getStringExtra(Reminders.EXTRA_TITLE) ?: "eve"
                val (t, text) = when (kind) {
                    "eve" -> ("📝 " + Lang.t("امتحان ${e.subject} بكرة", "${e.subject} exam tomorrow")) to
                        Lang.t("راجع آخر حاجة وارتاح بدري النهارده", "Do a last review and rest early tonight")
                    "soon" -> ("⏰ " + Lang.t("امتحان ${e.subject} كمان ساعتين", "${e.subject} exam in 2 hours")) to
                        Lang.t("الساعة ${Days.timeLabel(e.minute)}. جهّز حاجتك واتحرك بدري", "At ${Days.timeLabel(e.minute)}. Get your things ready")
                    else -> ("📝 " + Lang.t("امتحان ${e.subject} النهارده", "${e.subject} exam today")) to
                        Lang.t("بالتوفيق! ركّز وهتعدّيها", "Good luck! You've got this")
                }
                Reminders.notify(ctx, id.hashCode() + 40 + kind.length, t, text)
            }
            Reminders.ACTION_CAPSULE -> {
                val c = Capsules.load(ctx).firstOrNull { it.id == id } ?: return
                Reminders.notify(
                    ctx, id.hashCode() + 61, "⏳ " + Lang.t("كبسولة الزمن اتفتحت", "Your time capsule is open"),
                    Lang.t("رسالة كتبتها لنفسك يوم ${Days.dayLabel(c.created)}. افتحها وشوفها", "A message you wrote to yourself on ${Days.dayLabel(c.created)}")
                )
            }
            Reminders.ACTION_DIARY -> {
                if (AppSettings.diaryOn(ctx) && !Diary.has(ctx, Days.today()))
                    Reminders.notify(ctx, 770042, "🌙 " + Lang.t("يلا نقفل اليوم", "Let's close the day"),
                        Lang.t("٣ أسئلة بسيطة قبل النوم. افتح التطبيق واكتب إجاباتك في دفتري", "Three quick questions before bed. Open the app and answer in your diary"))
                Reminders.scheduleDiary(ctx)
            }
            Reminders.ACTION_WEEKLY -> {
                if (AppSettings.weeklyReport(ctx))
                    Reminders.notify(ctx, 770032, "📊 " + Lang.t("ملخص أسبوعك", "Your week"), Daily.weeklyText(ctx))
                Reminders.scheduleWeekly(ctx)
            }
            Reminders.ACTION_DAILY -> Daily.ensure(ctx)
            Reminders.ACTION_APPT -> {
                val a = Appointments.load(ctx).firstOrNull { it.id == id } ?: return
                val (t, text) = Cheer.appointment(a.title, Days.timeLabel(a.minute), a.special, a.before)
                if (a.ring) Reminders.ringAlarm(ctx, a.id, t + " · " + a.title)
                else Reminders.notify(ctx, a.id.hashCode() + 8, t, text)
                Appointments.scheduleAll(ctx)
            }
            Reminders.ACTION_TIMER -> StudyTimer.onPhaseEnd(ctx)
            Reminders.ACTION_MEMO -> if (id != null) Memos.fire(ctx, id)
            Reminders.ACTION_CHEER -> {
                val today = Days.today()
                val open = TaskStore(ctx).load().filter { it.day == today && !it.done && it.fixedKey == null }
                val (t, text) = if (open.isNotEmpty()) Cheer.task(open.random().title) else Cheer.general()
                Reminders.notify(ctx, 770013, t, text)
                Reminders.scheduleCheer(ctx)
            }
            Reminders.ACTION_TEST -> Reminders.notify(
                ctx, 770012, Lang.t("✅ الإشعارات شغالة", "✅ Notifications work"),
                Lang.t("الإشعار ده وصلك والتطبيق مقفول، يبقى كله تمام 👌", "This arrived with the app closed, all good 👌")
            )
            Reminders.ACTION_MORNING -> {
                Daily.morningText(ctx)?.let {
                    Reminders.notify(ctx, 770011, Cheer.morningTitle(), it)
                }
                Reminders.scheduleMorning(ctx)
            }
            Reminders.ACTION_DEADLINE -> {
                if (!AppSettings.deadlineWarning(ctx)) return
                val store = TaskStore(ctx)
                val today = Days.today()
                val cats = store.loadCats()
                val dl = store.dayDeadline(today)
                val left = store.load().count { it.day == today && !it.done && store.effectiveDeadline(it, cats) == dl }
                if (left > 0) {
                    val (t, text) = Cheer.deadline(Reminders.WARN_BEFORE_MINUTES, left)
                    Reminders.notify(ctx, 770002, t, text)
                }
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Lang.load(ctx)
        Daily.ensure(ctx)
        if (StudyTimer.phase(ctx) != StudyTimer.IDLE && !StudyTimer.isPaused(ctx)) Reminders.scheduleTimer(ctx, maxOf(StudyTimer.endAt(ctx), System.currentTimeMillis() + 5_000))
    }
}
