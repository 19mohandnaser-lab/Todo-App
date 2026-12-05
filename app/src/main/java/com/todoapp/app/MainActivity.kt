package com.todoapp.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.Calendar
import java.util.Locale

class MainActivity : Activity() {

    private val reqVoice = 11
    private val reqImage = 12
    private val reqNotify = 13
    private val reqReminderSound = 14
    private val reqAlarmSound = 15

    private lateinit var store: TaskStore
    private var tasks: MutableList<Task> = mutableListOf()
    private var today: String = Days.today()
    private var viewDay: String = today   // the day shown on screen

    private lateinit var bgImage: ImageView
    private lateinit var content: LinearLayout
    private var voiceTarget: EditText? = null

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            checkNewDay()
            refresh()
            maybeAskEndOfDay()
            handler.postDelayed(this, 30_000)
        }
    }

    // Dark, calm colors
    private val white = Color.parseColor("#F1F3F4")
    private val sub = Color.parseColor("#9AA0A6")
    private val accent = Color.parseColor("#8AB4F8")
    private val red = Color.parseColor("#F28B82")
    private val green = Color.parseColor("#81C995")
    private val gold = Color.parseColor("#FDD663")
    private val starOff = Color.parseColor("#5F6368")

    private fun L(ar: String, en: String) = Lang.t(ar, en)

    // ---------------- Lifecycle ----------------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Lang.load(this)
        store = TaskStore(this)
        Reminders.ensureChannel(this)
        setContentView(buildScreen())
        loadBackground()

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), reqNotify)
        }
    }

    override fun onResume() {
        super.onResume()
        tasks = store.load()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    private fun save() = store.save(tasks)

    // ---------------- New day ----------------

    private fun checkNewDay() {
        today = Days.today()
        if (viewDay < today) viewDay = today
        val a = store.createRepeatsFor(today, tasks)
        val b = store.createRepeatsFor(Days.offset(today, 1), tasks)
        if (a || b) {
            save()
            Reminders.rescheduleAll(this)
        }
        if (store.lastOpenedDay == today) return
        store.lastOpenedDay = today
        Reminders.rescheduleAll(this)

        // Unfinished one-time tasks from earlier days: ask before moving them.
        val left = tasks.filter {
            it.day < today && it.done != true && it.repeat == Repeat.NONE && !store.wasAsked("carry_${it.id}")
        }
        if (left.isEmpty()) return
        left.forEach { store.markAsked("carry_${it.id}") }

        val names = left.map { it.title }.toTypedArray()
        val picked = BooleanArray(left.size) { true }
        AlertDialog.Builder(this)
            .setTitle(L("المهام دي مخلصتش. تنقلها للنهارده؟", "These weren't finished. Move them to today?"))
            .setMultiChoiceItems(names, picked) { _, i, checked -> picked[i] = checked }
            .setPositiveButton(L("انقل", "Move")) { _, _ ->
                left.forEachIndexed { i, t ->
                    if (picked[i]) {
                        val copy = t.copyFor(today).apply { deadlineMin = null }
                        tasks.add(copy)
                        Reminders.schedule(this, copy)
                    }
                }
                save(); refresh()
            }
            .setNegativeButton(L("لأ", "No"), null)
            .show()
    }

    // ---------------- End of day ----------------

    private fun maybeAskEndOfDay() {
        val todays = tasks.filter { it.day == today }
        if (todays.isEmpty()) return
        val allMarked = todays.all { it.done != null }
        val dl = store.dayDeadline(today)
        val deadlinePassed = dl != null && System.currentTimeMillis() > Days.millis(today, dl)
        if (!allMarked && !deadlinePassed) return

        val key = "repeat_$today"
        if (store.wasAsked(key)) return
        store.markAsked(key)

        val tomorrow = Days.offset(today, 1)
        val alreadyTomorrow = tasks.filter { it.day == tomorrow }.map { it.seriesId }.toSet()
        val options = todays.filter { it.repeat == Repeat.NONE && it.seriesId !in alreadyTomorrow }
        val title = if (allMarked) L("خلصت مهام النهارده 👏", "All done for today 👏")
                    else L("الديدلاين خلص", "Deadline is over")
        if (options.isEmpty()) {
            Toast.makeText(this, title, Toast.LENGTH_LONG).show()
            return
        }
        val names = options.map { it.title }.toTypedArray()
        val picked = BooleanArray(options.size)
        AlertDialog.Builder(this)
            .setTitle("$title\n" + L("أنهي مهام تتكرر بكرة؟", "Which tasks repeat tomorrow?"))
            .setMultiChoiceItems(names, picked) { _, i, checked -> picked[i] = checked }
            .setPositiveButton(L("تمام", "OK")) { _, _ ->
                options.forEachIndexed { i, t ->
                    if (picked[i]) {
                        val copy = t.copyFor(tomorrow).apply { deadlineMin = null }
                        tasks.add(copy)
                        Reminders.schedule(this, copy)
                    }
                }
                save(); refresh()
            }
            .setNegativeButton(L("ولا حاجة", "None"), null)
            .show()
    }

    // ---------------- Screen helpers ----------------

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun label(s: String, sp: Float, color: Int = white, bold: Boolean = false) =
        TextView(this).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun rounded(fill: Int, stroke: Int? = null, radius: Int = 14) = GradientDrawable().apply {
        cornerRadius = dp(radius).toFloat()
        setColor(fill)
        if (stroke != null) setStroke(dp(1), stroke)
    }

    private fun hasBackground() = bgFile().exists()

    /** Card color: a little see-through when a photo is behind. */
    private fun cardColor() = if (hasBackground()) Color.argb(215, 28, 28, 30) else Color.parseColor("#1C1C1E")

    private fun matchWrap(top: Int = 0) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(top) }

    private fun direction() = if (Lang.isArabic) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR

    private fun buildScreen(): View {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        bgImage = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        root.addView(bgImage, FrameLayout.LayoutParams(-1, -1))

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(40))
            layoutDirection = direction()
        }
        root.addView(ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        }, FrameLayout.LayoutParams(-1, -1))
        return root
    }

    // ---------------- Main list ----------------

    private fun refresh() {
        content.removeAllViews()
        val dayTasks = tasks.filter { it.day == viewDay }
            .sortedWith(compareBy<Task>({ it.done == true }, { !it.important }, { it.reminderMin ?: 9999 }, { it.createdAt }))

        // Title row: day name + ⋮ menu
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(label(Days.dayLabel(viewDay), 24f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(label("⋮", 26f, white, bold = true).apply {
            setPadding(dp(14), dp(2), dp(6), dp(2))
            contentDescription = L("القايمة", "Menu")
            setOnClickListener { mainMenu() }
        })
        content.addView(top)

        if (viewDay != today) {
            content.addView(label(L("← رجوع للنهارده", "← Back to today"), 14f, accent).apply {
                setPadding(0, dp(4), 0, dp(4))
                setOnClickListener { viewDay = today; refresh() }
            })
        }

        // Deadline
        val dl = store.dayDeadline(viewDay)
        val dlText = if (dl == null) L("حدد الديدلاين", "Set deadline")
                     else L("الديدلاين ", "Deadline ") + Days.timeLabel(dl)
        content.addView(label(dlText, 14f, if (dl == null) accent else sub).apply {
            setPadding(0, dp(6), 0, dp(6))
            setOnClickListener { askDayDeadline() }
        })

        // Progress
        if (dayTasks.isNotEmpty()) {
            val doneCount = dayTasks.count { it.done == true }
            val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            bar.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = dayTasks.size
                progress = doneCount
            }, LinearLayout.LayoutParams(0, -2, 1f))
            bar.addView(label("$doneCount/${dayTasks.size}", 13f, sub).apply { setPadding(dp(10), 0, dp(10), 0) })
            content.addView(bar, matchWrap(2))
        }

        // Upcoming planned days (only on today's screen)
        if (viewDay == today) {
            val upcoming = tasks.map { it.day }.filter { it > today }.distinct().sorted().take(6)
            if (upcoming.isNotEmpty()) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutDirection = direction()
                }
                row.addView(label(L("جاي: ", "Next: "), 13f, sub))
                upcoming.forEach { d ->
                    row.addView(label(Days.shortDate(d), 13f, accent).apply {
                        setPadding(dp(10), dp(5), dp(10), dp(5))
                        background = rounded(cardColor(), radius = 20)
                        setOnClickListener { viewDay = d; refresh() }
                    }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) })
                }
                content.addView(HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(row)
                }, matchWrap(8))
            }
        }

        // Add button
        content.addView(label(L("+  مهمة جديدة", "+  New task"), 16f, accent).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(13), dp(12), dp(13))
            background = rounded(cardColor())
            setOnClickListener { openTaskDialog(null) }
        }, matchWrap(14))

        if (dayTasks.isEmpty()) {
            content.addView(label(L("مفيش مهام", "No tasks"), 15f, sub).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(30), 0, 0)
            }, matchWrap())
        }
        dayTasks.forEach { content.addView(taskRow(it), matchWrap(8)) }
    }

    private fun taskRow(t: Task): View {
        val late = store.isLate(t)
        val outer = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

        // Star outside the card: grey when off, lights up when tapped.
        outer.addView(label("★", 22f, if (t.important) gold else starOff).apply {
            gravity = Gravity.CENTER
            contentDescription = L("مهمة", "Important")
            setOnClickListener { t.important = !t.important; save(); refresh() }
        }, LinearLayout.LayoutParams(dp(36), dp(44)))

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(10), dp(10))
            background = rounded(
                if (late) Color.argb(230, 60, 30, 30) else cardColor(),
                if (late) red else null
            )
            setOnClickListener { openTaskDialog(t) }
        }

        val middle = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val titleColor = when {
            late -> red
            t.done == true -> sub
            else -> white
        }
        middle.addView(label(t.title, 16f, titleColor).apply {
            if (t.done == true) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
        })
        val info = mutableListOf<String>()
        t.reminderMin?.let { info.add((if (t.alarm) "🔔 " else "⏰ ") + Days.timeLabel(it)) }
        t.deadlineMin?.let { info.add(L("ديدلاين ", "Due ") + Days.timeLabel(it)) }
        when (t.repeat) {
            Repeat.DAILY -> info.add(L("كل يوم", "Daily"))
            Repeat.WEEKLY -> info.add(L("كل أسبوع", "Weekly"))
            Repeat.NONE -> {}
        }
        if (late) info.add(L("فات معادها", "Overdue"))
        if (info.isNotEmpty()) middle.addView(label(info.joinToString(" · "), 12f, if (late) red else sub))
        card.addView(middle, LinearLayout.LayoutParams(0, -2, 1f))

        fun mark(value: Boolean) {
            t.done = if (t.done == value) null else value // tap again to undo
            if (t.done == null) Reminders.schedule(this, t) else Reminders.cancel(this, t)
            save(); refresh(); maybeAskEndOfDay()
        }
        card.addView(markButton("✓", t.done == true, green) { mark(true) })
        card.addView(markButton("✕", t.done == false, red) { mark(false) })

        outer.addView(card, LinearLayout.LayoutParams(0, -2, 1f))
        return outer
    }

    private fun markButton(symbol: String, active: Boolean, color: Int, onTap: () -> Unit) =
        label(symbol, 16f, if (active) Color.BLACK else color, bold = true).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (active) color else Color.TRANSPARENT)
                setStroke(dp(1), color)
            }
            setOnClickListener { onTap() }
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginStart = dp(8) }
        }

    // ---------------- ⋮ menu ----------------

    private fun mainMenu() {
        val items = arrayOf(
            L("خطط ليوم تاني", "Plan another day"),
            L("الخلفية", "Background"),
            L("اللغة", "Language"),
            L("الإعدادات", "Settings")
        )
        AlertDialog.Builder(this).setItems(items) { _, which ->
            when (which) {
                0 -> pickDay()
                1 -> backgroundMenu()
                2 -> languageMenu()
                3 -> settingsMenu()
            }
        }.show()
    }

    // ---------------- Settings ----------------

    private fun settingsMenu() {
        val warnOn = AppSettings.deadlineWarning(this)
        val items = arrayOf(
            L("صوت التذكير: ", "Reminder sound: ") + AppSettings.soundName(this, AppSettings.reminderSound(this), false),
            L("صوت المنبه: ", "Alarm sound: ") + AppSettings.soundName(this, AppSettings.alarmSound(this), true),
            L("تنبيه قبل الديدلاين: ", "Warning before deadline: ") + if (warnOn) L("شغال", "On") else L("مقفول", "Off")
        )
        AlertDialog.Builder(this)
            .setTitle(L("الإعدادات", "Settings"))
            .setItems(items) { _, which ->
                when (which) {
                    0 -> AlertDialog.Builder(this).setItems(arrayOf(
                        L("الصوت العادي", "Default sound"),
                        L("اختار من أصوات الموبايل", "Choose from phone sounds"),
                        L("صامت", "Silent")
                    )) { _, w ->
                        when (w) {
                            0 -> { AppSettings.setReminderSound(this, AppSettings.DEFAULT); settingsMenu() }
                            1 -> pickSound(reqReminderSound, RingtoneManager.TYPE_NOTIFICATION, AppSettings.reminderSound(this))
                            2 -> { AppSettings.setReminderSound(this, AppSettings.SILENT); settingsMenu() }
                        }
                    }.show()
                    1 -> AlertDialog.Builder(this).setItems(arrayOf(
                        L("صوت المنبه العادي", "Default alarm sound"),
                        L("اختار من أصوات الموبايل", "Choose from phone sounds")
                    )) { _, w ->
                        if (w == 0) { AppSettings.setAlarmSound(this, AppSettings.DEFAULT); settingsMenu() }
                        else pickSound(reqAlarmSound, RingtoneManager.TYPE_ALARM or RingtoneManager.TYPE_RINGTONE, AppSettings.alarmSound(this))
                    }.show()
                    2 -> {
                        AppSettings.setDeadlineWarning(this, !warnOn)
                        val dl = store.dayDeadline(today)
                        if (!warnOn && dl != null) Reminders.scheduleDeadlineWarning(this, today, dl)
                        else Reminders.cancelDeadlineWarning(this)
                        settingsMenu()
                    }
                }
            }
            .setNegativeButton(L("قفل", "Close"), null)
            .show()
    }

    private fun pickSound(req: Int, type: Int, current: String) {
        val i = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, type)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, false)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            if (current != AppSettings.DEFAULT && current != AppSettings.SILENT) {
                putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(current))
            }
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(i, req)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, L("مش لاقي أصوات", "No sound picker found"), Toast.LENGTH_LONG).show()
        }
    }

    private fun pickDay() {
        val cal = Days.calendarOf(viewDay)
        val dialog = DatePickerDialog(this, { _, y, m, d ->
            viewDay = "%04d-%02d-%02d".format(Locale.US, y, m + 1, d)
            refresh()
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH))
        dialog.datePicker.minDate = Days.calendarOf(today).timeInMillis
        dialog.show()
    }

    private fun languageMenu() {
        AlertDialog.Builder(this).setItems(arrayOf("العربية", "English")) { _, which ->
            val arabic = which == 0
            if (arabic != Lang.isArabic) {
                Lang.set(this, arabic)
                recreate()
            }
        }.show()
    }

    // ---------------- Deadline ----------------

    private fun pickTime(title: String, initial: Int?, onPicked: (Int) -> Unit) {
        val start = initial ?: (Days.nowMinute() + 60).coerceAtMost(23 * 60 + 59)
        val dialog = TimePickerDialog(this, { _, h, m -> onPicked(h * 60 + m) }, start / 60, start % 60, false)
        dialog.setTitle(title)
        dialog.show()
    }

    private fun askDayDeadline() {
        val day = viewDay
        pickTime(L("ديدلاين كل المهام", "Deadline for all tasks"), store.dayDeadline(day)) { min ->
            store.setDayDeadline(day, min)
            if (day == today) Reminders.scheduleDeadlineWarning(this, day, min)
            refresh()
        }
    }

    // ---------------- Add / edit ----------------

    private fun openTaskDialog(existing: Task?) {
        var reminder: Int? = existing?.reminderMin
        var ownDeadline: Int? = existing?.deadlineMin

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), dp(4))
            layoutDirection = direction()
        }

        val inputRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val input = EditText(this).apply {
            hint = L("اكتب المهمة", "Task")
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setText(existing?.title ?: "")
        }
        inputRow.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        inputRow.addView(label("🎤", 20f).apply {
            setPadding(dp(10), dp(6), dp(4), dp(6))
            contentDescription = L("اكتب بصوتك", "Voice typing")
            setOnClickListener { listenInto(input) }
        })
        box.addView(inputRow)

        val reminderBtn = label("", 15f, accent).apply { setPadding(0, dp(14), 0, dp(8)) }
        fun showReminder() {
            val r = reminder
            reminderBtn.text = if (r == null) L("⏰ من غير وقت", "⏰ No time")
                               else L("⏰ فكّرني ", "⏰ Remind at ") + Days.timeLabel(r)
        }
        showReminder()
        reminderBtn.setOnClickListener {
            AlertDialog.Builder(this).setItems(arrayOf(L("حدد وقت", "Pick a time"), L("من غير وقت", "No time"))) { _, which ->
                if (which == 0) pickTime(L("وقت التذكير", "Reminder time"), reminder) { reminder = it; showReminder() }
                else { reminder = null; showReminder() }
            }.show()
        }
        box.addView(reminderBtn)

        val alarmBox = CheckBox(this).apply {
            text = L("🔔 يرن زي المنبه", "🔔 Ring like an alarm")
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            isChecked = existing?.alarm ?: false
            setOnCheckedChangeListener { _, checked ->
                // An alarm needs a time: ask for one right away.
                if (checked && reminder == null) {
                    pickTime(L("وقت المنبه", "Alarm time"), null) { reminder = it; showReminder() }
                }
            }
        }
        box.addView(alarmBox)

        val deadlineBtn = label("", 15f, accent).apply { setPadding(0, dp(8), 0, dp(8)) }
        fun showDeadline() {
            val d = ownDeadline
            deadlineBtn.text = if (d == null) L("⏳ الديدلاين زي الباقي", "⏳ Same deadline as others")
                               else L("⏳ ديدلاين خاص ", "⏳ Own deadline ") + Days.timeLabel(d)
        }
        showDeadline()
        deadlineBtn.setOnClickListener {
            AlertDialog.Builder(this).setItems(
                arrayOf(L("ديدلاين خاص بيها", "Own deadline"), L("زي الباقي", "Same as others"))
            ) { _, which ->
                if (which == 0) pickTime(L("ديدلاين المهمة دي", "Deadline for this task"), ownDeadline) { ownDeadline = it; showDeadline() }
                else { ownDeadline = null; showDeadline() }
            }.show()
        }
        box.addView(deadlineBtn)

        box.addView(label(L("تتكرر", "Repeat"), 14f, sub).apply { setPadding(0, dp(10), 0, 0) })
        val group = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val choices = listOf(
            Repeat.NONE to L("لأ", "No"),
            Repeat.DAILY to L("كل يوم", "Daily"),
            Repeat.WEEKLY to L("كل أسبوع", "Weekly")
        )
        val radioIds = mutableMapOf<Int, Repeat>()
        choices.forEach { (rep, choiceText) ->
            val rb = RadioButton(this).apply {
                text = choiceText
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                id = View.generateViewId()
            }
            radioIds[rb.id] = rep
            group.addView(rb)
            if (rep == (existing?.repeat ?: Repeat.NONE)) rb.isChecked = true
        }
        box.addView(group)

        val builder = AlertDialog.Builder(this)
            .setTitle(if (existing == null) L("مهمة جديدة", "New task") else L("تعديل", "Edit"))
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton(L("حفظ", "Save"), null)
            .setNegativeButton(L("إلغاء", "Cancel"), null)
        if (existing != null) builder.setNeutralButton(L("حذف", "Delete"), null)
        val dialog = builder.create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.let { del ->
                del.setTextColor(red)
                del.setOnClickListener {
                    dialog.dismiss()
                    if (existing != null) confirmDelete(existing)
                }
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val title = input.text.toString().trim()
                if (title.isEmpty()) {
                    input.error = L("اكتب المهمة الأول", "Type the task first")
                    return@setOnClickListener
                }
                val t = existing ?: Task(title = title, day = viewDay).also { tasks.add(it) }
                t.title = title
                t.reminderMin = reminder
                t.deadlineMin = ownDeadline
                t.alarm = alarmBox.isChecked && reminder != null
                t.repeat = radioIds[group.checkedRadioButtonId] ?: Repeat.NONE
                save()
                Reminders.schedule(this, t)
                val r = reminder
                if (r != null && Days.millis(t.day, r) <= System.currentTimeMillis()) {
                    Toast.makeText(this, L("وقت التذكير ده عدّى", "That reminder time has passed"), Toast.LENGTH_LONG).show()
                }
                dialog.dismiss()
                refresh()
                if (existing == null) askAddAnother()
            }
        }
        dialog.show()
    }

    private fun askAddAnother() {
        AlertDialog.Builder(this)
            .setTitle(L("تضيف مهمة تانية؟", "Add another task?"))
            .setPositiveButton(L("أيوه", "Yes")) { _, _ -> openTaskDialog(null) }
            .setNegativeButton(L("لأ، خلصت", "No, done")) { _, _ ->
                if (store.dayDeadline(viewDay) == null) askDayDeadline()
            }
            .show()
    }

    private fun confirmDelete(t: Task) {
        if (t.repeat == Repeat.NONE) {
            AlertDialog.Builder(this)
                .setTitle(L("تمسح \"${t.title}\"؟", "Delete \"${t.title}\"?"))
                .setPositiveButton(L("امسح", "Delete")) { _, _ -> deleteTasks(listOf(t)) }
                .setNegativeButton(L("لأ", "No"), null)
                .show()
        } else {
            AlertDialog.Builder(this)
                .setTitle("\"${t.title}\"")
                .setItems(arrayOf(
                    L("امسحها اليوم ده بس", "Delete this day only"),
                    L("امسحها ووقّف تكرارها", "Delete and stop repeating"),
                    L("إلغاء", "Cancel")
                )) { _, which ->
                    when (which) {
                        0 -> deleteTasks(listOf(t))
                        1 -> {
                            deleteTasks(tasks.filter { it.seriesId == t.seriesId && it.day >= today })
                            tasks.filter { it.seriesId == t.seriesId }.forEach { it.repeat = Repeat.NONE }
                            save(); refresh()
                        }
                    }
                }.show()
        }
    }

    private fun deleteTasks(list: List<Task>) {
        list.forEach { Reminders.cancel(this, it) }
        val ids = list.map { it.id }.toSet()
        tasks.removeAll { it.id in ids }
        save(); refresh()
    }

    // ---------------- Voice typing ----------------

    private fun listenInto(target: EditText) {
        voiceTarget = target
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (Lang.isArabic) "ar-EG" else "en-US")
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, reqVoice)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, L("محتاج تطبيق Google للكتابة بالصوت", "Google app is needed for voice typing"), Toast.LENGTH_LONG).show()
        }
    }

    // ---------------- Background picture ----------------

    private fun bgFile() = File(filesDir, "background.jpg")

    private fun backgroundMenu() {
        AlertDialog.Builder(this)
            .setItems(arrayOf(L("اختار صورة", "Choose a photo"), L("رجّع الخلفية السودا", "Back to black"))) { _, which ->
                if (which == 0) {
                    val pick = Intent(Intent.ACTION_GET_CONTENT).apply {
                        type = "image/*"
                        addCategory(Intent.CATEGORY_OPENABLE)
                    }
                    try {
                        @Suppress("DEPRECATION")
                        startActivityForResult(Intent.createChooser(pick, null), reqImage)
                    } catch (e: ActivityNotFoundException) {
                        Toast.makeText(this, L("مش لاقي معرض صور", "No gallery found"), Toast.LENGTH_LONG).show()
                    }
                } else {
                    bgFile().delete()
                    loadBackground()
                    refresh()
                }
            }.show()
    }

    private fun loadBackground() {
        val f = bgFile()
        if (!f.exists()) { bgImage.setImageDrawable(null); return }
        // Load a smaller copy so big photos don't use too much memory.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        val target = maxOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= target) sample *= 2
        bgImage.setImageBitmap(BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample }))
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return
        when (requestCode) {
            reqReminderSound, reqAlarmSound -> {
                @Suppress("DEPRECATION")
                val uri = data.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
                if (uri != null) {
                    if (requestCode == reqReminderSound) AppSettings.setReminderSound(this, uri.toString())
                    else AppSettings.setAlarmSound(this, uri.toString())
                }
                settingsMenu()
            }
            reqVoice -> {
                val said = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: return
                voiceTarget?.let { et ->
                    val old = et.text.toString().trim()
                    et.setText(if (old.isEmpty()) said else "$old $said")
                    et.setSelection(et.text.length)
                }
            }
            reqImage -> {
                val uri = data.data ?: return
                try {
                    contentResolver.openInputStream(uri)?.use { input ->
                        bgFile().outputStream().use { out -> input.copyTo(out) }
                    }
                    loadBackground()
                    refresh()
                } catch (e: Exception) {
                    Toast.makeText(this, L("مقدرتش أفتح الصورة دي", "Couldn't open that photo"), Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}
