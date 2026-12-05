package com.todoapp.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

class MainActivity : Activity() {

    private val reqVoice = 11
    private val reqImage = 12
    private val reqNotify = 13

    private lateinit var store: TaskStore
    private var tasks: MutableList<Task> = mutableListOf()
    private var today: String = Days.today()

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

    private val blue = Color.parseColor("#0B57D0")
    private val dark = Color.parseColor("#1F1F1F")
    private val grey = Color.parseColor("#5F6368")
    private val red = Color.parseColor("#D93025")
    private val green = Color.parseColor("#188038")

    // ---------------- Lifecycle ----------------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
        val tomorrow = Days.offset(today, 1)
        val a = store.createRepeatsFor(today, tasks)
        val b = store.createRepeatsFor(tomorrow, tasks)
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
            .setTitle("المهام دي مخلصتش قبل كده.\nتنقلها للنهارده؟")
            .setMultiChoiceItems(names, picked) { _, i, checked -> picked[i] = checked }
            .setPositiveButton("انقل المختار") { _, _ ->
                left.forEachIndexed { i, t ->
                    if (picked[i]) {
                        val copy = t.copyFor(today).apply { deadlineMin = null }
                        tasks.add(copy)
                        Reminders.schedule(this, copy)
                    }
                }
                save(); refresh()
            }
            .setNegativeButton("لأ، سيبهم", null)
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
        val title = if (allMarked) "خلصت مهام النهارده 👏" else "الديدلاين خلص ⌛"
        if (options.isEmpty()) {
            Toast.makeText(this, title, Toast.LENGTH_LONG).show()
            return
        }
        val names = options.map { it.title }.toTypedArray()
        val picked = BooleanArray(options.size)
        AlertDialog.Builder(this)
            .setTitle("$title\nأنهي مهام تتكرر بكرة؟")
            .setMultiChoiceItems(names, picked) { _, i, checked -> picked[i] = checked }
            .setPositiveButton("تمام") { _, _ ->
                options.forEachIndexed { i, t ->
                    if (picked[i]) {
                        val copy = t.copyFor(tomorrow).apply { deadlineMin = null }
                        tasks.add(copy)
                        Reminders.schedule(this, copy)
                    }
                }
                save()
            }
            .setNegativeButton("ولا حاجة", null)
            .show()
    }

    // ---------------- Screen ----------------

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun text(s: String, sp: Float, color: Int = dark, bold: Boolean = false) =
        TextView(this).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun rounded(fill: Int, stroke: Int? = null, radius: Int = 18) = GradientDrawable().apply {
        cornerRadius = dp(radius).toFloat()
        setColor(fill)
        if (stroke != null) setStroke(dp(2), stroke)
    }

    private fun pillButton(label: String, fill: Int, textColor: Int, onTap: () -> Unit) =
        text(label, 19f, textColor, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(14), dp(18), dp(14))
            background = rounded(fill, radius = 28)
            isClickable = true
            setOnClickListener { onTap() }
        }

    private fun matchWrap(top: Int = 0) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(top) }

    private fun buildScreen(): View {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#F1F4F9")) }
        bgImage = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        root.addView(bgImage, FrameLayout.LayoutParams(-1, -1))

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(24), dp(16), dp(40))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        root.addView(ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        }, FrameLayout.LayoutParams(-1, -1))
        return root
    }

    private fun refresh() {
        content.removeAllViews()
        val todays = tasks.filter { it.day == today }
            .sortedWith(
                compareBy<Task>({ it.done == true }, { !it.important }, { it.reminderMin ?: 9999 }, { it.createdAt })
            )

        // Header card: title, deadline, progress
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(18))
            background = rounded(Color.argb(235, 255, 255, 255))
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(text("مهام النهارده", 28f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(text("🖼", 26f).apply {
            setPadding(dp(10), dp(4), dp(10), dp(4))
            contentDescription = "تغيير الخلفية"
            setOnClickListener { backgroundMenu() }
        })
        header.addView(top)

        val dl = store.dayDeadline(today)
        val dlText = if (dl == null) "⏳ لسه محددتش الديدلاين (دوس هنا)" else "⏳ الديدلاين: ${Days.timeLabel(dl)}  ✎"
        header.addView(text(dlText, 19f, if (dl == null) blue else dark).apply {
            setPadding(0, dp(8), 0, dp(8))
            setOnClickListener { askDayDeadline() }
        })

        val doneCount = todays.count { it.done == true }
        header.addView(text("خلصت $doneCount من ${todays.size}", 18f, grey))
        header.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = maxOf(todays.size, 1)
            progress = doneCount
            scaleY = 2.2f
        }, matchWrap(8))
        content.addView(header, matchWrap())

        content.addView(pillButton("+ مهمة جديدة", blue, Color.WHITE) { openTaskDialog(null) }, matchWrap(16))

        if (todays.isEmpty()) {
            content.addView(text("مفيش مهام لسه.\nدوس \"مهمة جديدة\" عشان تبدأ.", 20f, grey).apply {
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(28), dp(12), dp(28))
                background = rounded(Color.argb(210, 255, 255, 255))
            }, matchWrap(16))
        }
        todays.forEach { content.addView(taskRow(it), matchWrap(12)) }
    }

    private fun taskRow(t: Task): View {
        val late = store.isLate(t)
        val fill = when {
            late -> Color.argb(245, 255, 228, 225)
            t.done == true -> Color.argb(235, 230, 244, 234)
            else -> Color.argb(240, 255, 255, 255)
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(12), dp(10), dp(12))
            background = rounded(fill, if (late) red else null)
        }

        row.addView(text(if (t.important) "⭐" else "☆", 26f, if (t.important) Color.parseColor("#F9AB00") else grey).apply {
            setPadding(dp(6), 0, dp(6), 0)
            contentDescription = "مهمة مهمة"
            setOnClickListener { t.important = !t.important; save(); refresh() }
        })

        val middle = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), 0, dp(6), 0)
            setOnClickListener { openTaskDialog(t) }
        }
        middle.addView(text(t.title, 21f, if (late) red else dark, bold = true).apply {
            if (t.done == true) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
        })
        val info = mutableListOf<String>()
        t.reminderMin?.let { info.add("⏰ ${Days.timeLabel(it)}") }
        t.deadlineMin?.let { info.add("⏳ ديدلاين خاص ${Days.timeLabel(it)}") }
        when (t.repeat) {
            Repeat.DAILY -> info.add("🔁 كل يوم")
            Repeat.WEEKLY -> info.add("🔁 كل أسبوع")
            Repeat.NONE -> {}
        }
        if (late) info.add("فات معادها")
        if (t.done == false && !late) info.add("✘ مخلصتش")
        if (info.isNotEmpty()) middle.addView(text(info.joinToString("  ·  "), 15f, if (late) red else grey))
        row.addView(middle, LinearLayout.LayoutParams(0, -2, 1f))

        fun mark(value: Boolean) {
            t.done = if (t.done == value) null else value // tap again to undo
            if (t.done == null) Reminders.schedule(this, t) else Reminders.cancel(this, t)
            save(); refresh(); maybeAskEndOfDay()
        }
        row.addView(markButton("✔", t.done == true, green) { mark(true) })
        row.addView(markButton("✘", t.done == false, red) { mark(false) })
        row.addView(text("🗑", 22f).apply {
            setPadding(dp(8), dp(8), dp(4), dp(8))
            contentDescription = "حذف"
            setOnClickListener { confirmDelete(t) }
        })
        return row
    }

    private fun markButton(symbol: String, active: Boolean, color: Int, onTap: () -> Unit) =
        text(symbol, 22f, if (active) Color.WHITE else color, bold = true).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (active) color else Color.TRANSPARENT)
                setStroke(dp(2), color)
            }
            setOnClickListener { onTap() }
            layoutParams = LinearLayout.LayoutParams(dp(46), dp(46)).apply { marginStart = dp(6) }
        }

    // ---------------- Deadline ----------------

    private fun pickTime(title: String, initial: Int?, onPicked: (Int) -> Unit) {
        val start = initial ?: (Days.nowMinute() + 60).coerceAtMost(23 * 60 + 59)
        TimePickerDialog(this, { _, h, m -> onPicked(h * 60 + m) }, start / 60, start % 60, false).apply {
            setTitle(title)
            show()
        }
    }

    private fun askDayDeadline() {
        pickTime("معاد الديدلاين لكل مهام النهارده", store.dayDeadline(today)) { min ->
            store.setDayDeadline(today, min)
            Reminders.scheduleDeadlineWarning(this, today, min)
            refresh()
        }
    }

    // ---------------- Add / edit ----------------

    private fun openTaskDialog(existing: Task?) {
        var reminder: Int? = existing?.reminderMin
        var ownDeadline: Int? = existing?.deadlineMin

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }

        val inputRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val input = EditText(this).apply {
            hint = "اكتب المهمة..."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setText(existing?.title ?: "")
        }
        inputRow.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        inputRow.addView(text("🎤", 26f).apply {
            setPadding(dp(10), dp(6), dp(4), dp(6))
            contentDescription = "اكتب بصوتك"
            setOnClickListener { listenInto(input) }
        })
        box.addView(inputRow)

        val reminderBtn = text("", 18f, blue).apply { setPadding(0, dp(16), 0, dp(8)) }
        fun showReminder() {
            reminderBtn.text = if (reminder == null) "⏰ من غير وقت (دوس عشان تحدد)" else "⏰ فكّرني الساعة ${Days.timeLabel(reminder!!)}"
        }
        showReminder()
        reminderBtn.setOnClickListener {
            AlertDialog.Builder(this).setItems(arrayOf("حدد وقت للتذكير", "من غير وقت")) { _, which ->
                if (which == 0) pickTime("وقت التذكير", reminder) { reminder = it; showReminder() }
                else { reminder = null; showReminder() }
            }.show()
        }
        box.addView(reminderBtn)

        val deadlineBtn = text("", 18f, blue).apply { setPadding(0, dp(8), 0, dp(8)) }
        fun showDeadline() {
            deadlineBtn.text = if (ownDeadline == null) "⏳ الديدلاين: زي باقي المهام" else "⏳ ديدلاين خاص: ${Days.timeLabel(ownDeadline!!)}"
        }
        showDeadline()
        deadlineBtn.setOnClickListener {
            AlertDialog.Builder(this).setItems(arrayOf("ديدلاين خاص بالمهمة دي", "زي باقي المهام")) { _, which ->
                if (which == 0) pickTime("ديدلاين المهمة دي", ownDeadline) { ownDeadline = it; showDeadline() }
                else { ownDeadline = null; showDeadline() }
            }.show()
        }
        box.addView(deadlineBtn)

        box.addView(text("🔁 تتكرر؟", 18f, dark, bold = true).apply { setPadding(0, dp(12), 0, 0) })
        val group = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val labels = listOf(Repeat.NONE to "لأ", Repeat.DAILY to "كل يوم", Repeat.WEEKLY to "كل أسبوع")
        val radioIds = mutableMapOf<Int, Repeat>()
        labels.forEach { (rep, label) ->
            val rb = RadioButton(this).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                id = View.generateViewId()
            }
            radioIds[rb.id] = rep
            group.addView(rb)
            if (rep == (existing?.repeat ?: Repeat.NONE)) rb.isChecked = true
        }
        box.addView(group)

        val star = CheckBox(this).apply {
            text = "⭐ مهمة مهمة"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            isChecked = existing?.important ?: false
        }
        box.addView(star, matchWrap(8))

        val dialog = AlertDialog.Builder(this)
            .setTitle(if (existing == null) "مهمة جديدة" else "تعديل المهمة")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("حفظ", null)
            .setNegativeButton("إلغاء", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val title = input.text.toString().trim()
                if (title.isEmpty()) {
                    input.error = "اكتب المهمة الأول"
                    return@setOnClickListener
                }
                val repeat = radioIds[group.checkedRadioButtonId] ?: Repeat.NONE
                val t = existing ?: Task(title = title, day = today).also { tasks.add(it) }
                t.title = title
                t.reminderMin = reminder
                t.deadlineMin = ownDeadline
                t.repeat = repeat
                t.important = star.isChecked
                save()
                Reminders.schedule(this, t)
                if (reminder != null && Days.millis(t.day, reminder!!) <= System.currentTimeMillis()) {
                    Toast.makeText(this, "وقت التذكير ده عدّى خلاص", Toast.LENGTH_LONG).show()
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
            .setTitle("تضيف مهمة تانية؟")
            .setPositiveButton("أيوه") { _, _ -> openTaskDialog(null) }
            .setNegativeButton("لأ، خلصت") { _, _ ->
                if (store.dayDeadline(today) == null) askDayDeadline()
            }
            .show()
    }

    private fun confirmDelete(t: Task) {
        if (t.repeat == Repeat.NONE) {
            AlertDialog.Builder(this)
                .setTitle("تمسح \"${t.title}\"؟")
                .setPositiveButton("امسح") { _, _ -> deleteTasks(listOf(t)) }
                .setNegativeButton("لأ", null)
                .show()
        } else {
            AlertDialog.Builder(this)
                .setTitle("\"${t.title}\" بتتكرر")
                .setItems(arrayOf("امسحها النهارده بس", "امسحها ووقّف تكرارها", "إلغاء")) { _, which ->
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
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-EG")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "قول المهمة")
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, reqVoice)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "الموبايل محتاج تطبيق Google عشان الكتابة بالصوت", Toast.LENGTH_LONG).show()
        }
    }

    // ---------------- Background picture ----------------

    private fun bgFile() = File(filesDir, "background.jpg")

    private fun backgroundMenu() {
        AlertDialog.Builder(this)
            .setTitle("خلفية التطبيق")
            .setItems(arrayOf("اختار صورة من الموبايل", "رجّع الخلفية العادية")) { _, which ->
                if (which == 0) {
                    val pick = Intent(Intent.ACTION_GET_CONTENT).apply {
                        type = "image/*"
                        addCategory(Intent.CATEGORY_OPENABLE)
                    }
                    try {
                        @Suppress("DEPRECATION")
                        startActivityForResult(Intent.createChooser(pick, "اختار صورة"), reqImage)
                    } catch (e: ActivityNotFoundException) {
                        Toast.makeText(this, "مش لاقي معرض صور", Toast.LENGTH_LONG).show()
                    }
                } else {
                    bgFile().delete()
                    loadBackground()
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
        val bmp = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
        bgImage.setImageBitmap(bmp)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return
        when (requestCode) {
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
                } catch (e: Exception) {
                    Toast.makeText(this, "مقدرتش أفتح الصورة دي", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}
