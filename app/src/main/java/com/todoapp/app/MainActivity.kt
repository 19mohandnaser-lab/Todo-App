package com.todoapp.app

import android.Manifest
import android.app.Activity
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Canvas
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
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.Calendar
import java.util.Locale

object ListContinuerHook {
    /** Runs [action] after the text of [field] changes. */
    fun after(field: EditText, action: () -> Unit) {
        field.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: android.text.Editable?) { action() }
        })
    }
}

class MainActivity : Activity() {

    // ---------------- Navigation ----------------

    private data class Screen(val kind: String, val arg: String? = null)

    private val HOME = "home"
    private val CAT = "cat"
    private val TODAY = "today"
    private val TASK = "task"
    private val STATS = "stats"
    private val SETTINGS = "settings"
    private val EDIT = "edit" // one setting of a task, arg = "taskId|field"
    private val SETUP = "setup" // making sure notifications arrive with the app closed
    private val TRASH = "trash"
    private val SCHEDULE = "schedule"
    private val EXAMS = "exams"
    private val CAPSULES = "capsules"
    private val GOALS = "goals"
    private val DIARY = "diary"
    private val ACHIEVE = "achieve"
    private val DECKS = "decks"
    private val DECK = "deck"
    private val REVIEW = "review"
    private val ARRANGE = "arrange"
    private val NOTES = "notes"
    private val NFOLDER = "nfolder" // arg = folder id
    private val NOTE = "note"       // arg = note id
    private val MEMOS = "memos"
    private val MEMO = "memo" // edit one, arg = id or "new"

    private val stack = ArrayList<Screen>()
    private val screen get() = stack.last()

    private val reqVoice = 11
    private val reqImage = 12
    private val reqNotify = 13
    private val reqReminderSound = 14
    private val reqAlarmSound = 15
    private val reqTimerSound = 24
    private val reqBackupSave = 16
    private val reqBackupLoad = 17
    private val reqLocation = 18
    private val reqNoteImage = 19
    private val reqNotePdf = 20
    private val reqMemoAudio = 21
    private val reqStatsExport = 22
    private val reqMic = 23
    private var pdfFolderId: String? = null

    private lateinit var store: TaskStore
    private var tasks: MutableList<Task> = mutableListOf()
    private var cats: MutableList<Category> = mutableListOf()
    private var appts: MutableList<Appointment> = mutableListOf()
    private var today: String = Days.today()
    private var viewDay: String = today

    private lateinit var rootFrame: FrameLayout
    private lateinit var bgImage: ImageView
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private lateinit var nav: LinearLayout
    private var voiceTarget: EditText? = null

    // Fields of the open task page, saved when leaving it.
    private var editingTask: Task? = null
    private var editTitle: EditText? = null
    private var editNote: EditText? = null

    private var timerLabel: TextView? = null
    private var shownTimerPhase: String? = null

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            if (screen.kind !in listOf(TASK, EDIT, MEMO, NOTE, TODAY)) {
                checkNewDay()
                render()
                maybeAskEndOfDay()
            }
            handler.postDelayed(this, 30_000)
        }
    }
    private val secondTicker = object : Runnable {
        override fun run() {
            if (timerLabel != null) {
                val p = StudyTimer.phase(this@MainActivity) + StudyTimer.isPaused(this@MainActivity)
                if (p != shownTimerPhase) render() else updateTimerLabel()
            }
            handler.postDelayed(this, 1000)
        }
    }

    // Colors
    private val white = Color.parseColor("#F1F3F4")
    private val sub = Color.parseColor("#9AA0A6")
    private val accent get() = Ui.LIME
    private val red = Color.parseColor("#F28B82")
    private val green = Color.parseColor("#81C995")
    private val gold = Color.parseColor("#FDD663")
    private val starOff = Color.parseColor("#5F6368")

    private fun L(ar: String, en: String) = Lang.t(ar, en)

    // ---------------- Lifecycle ----------------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Lang.load(this)
        Ui.loadTheme(this)
        store = TaskStore(this)
        Reminders.ensureChannel(this)
        setContentView(buildScreen())
        loadBackground()
        stack.add(Screen(HOME))

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.ACCESS_COARSE_LOCATION), reqNotify)
        } else if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), reqLocation)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        updateLocation()
    }

    override fun onResume() {
        super.onResume()
        updateLocation()
        tasks = Daily.ensure(this)
        cats = store.loadCats()
        appts = Appointments.load(this)
        Challenge.check(this).forEach { Toast.makeText(this, "⚡ " + L("خلّصت التحدي: ", "Challenge done: ") + it.title, Toast.LENGTH_LONG).show() }
        Badges.check(this).forEach { Toast.makeText(this, "🏅 " + L("شارة جديدة: ", "New badge: ") + it.title, Toast.LENGTH_LONG).show() }
        handler.removeCallbacks(ticker)
        handler.removeCallbacks(secondTicker)
        handler.post(ticker)
        handler.post(secondTicker)
        if (screen.kind in listOf(TASK, EDIT, SETUP, NOTE, MEMO, NFOLDER, NOTES, TODAY)) render()
        maybeOfferSetup()
    }

    /** Once: if the phone may stop our notifications, offer the setup page. */
    private fun maybeOfferSetup() {
        if (store.wasAsked("setup_offer")) return
        if (setupProblems() == 0) return
        store.markAsked("setup_offer")
        Sheet.Builder(this)
            .setTitle(L("عشان الإشعارات توصلك والتطبيق مقفول", "So notifications arrive with the app closed"))
            .setMessage(L("محتاجين نظبط حاجتين في الموبايل، دقيقة واحدة بس.", "A couple of phone settings need a quick change."))
            .setPositiveButton(L("يلا نظبطها", "Set it up")) { _, _ -> go(Screen(SETUP)) }
            .setNegativeButton(L("بعدين", "Later"), null)
            .show()
    }

    private fun notificationsOn(): Boolean =
        (getSystemService(NOTIFICATION_SERVICE) as android.app.NotificationManager).areNotificationsEnabled()

    private fun exactAlarmsOn(): Boolean =
        Build.VERSION.SDK_INT < 31 || (getSystemService(ALARM_SERVICE) as android.app.AlarmManager).canScheduleExactAlarms()

    private fun batteryFree(): Boolean =
        (getSystemService(POWER_SERVICE) as android.os.PowerManager).isIgnoringBatteryOptimizations(packageName)

    private fun fullScreenOn(): Boolean =
        Build.VERSION.SDK_INT < 34 || (getSystemService(NOTIFICATION_SERVICE) as android.app.NotificationManager).canUseFullScreenIntent()

    private fun setupProblems() = listOf(notificationsOn(), exactAlarmsOn(), batteryFree()).count { !it }

    private fun openSettings(vararg intents: Intent) {
        for (i in intents) {
            try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (e: Exception) { }
        }
        Toast.makeText(this, L("افتح إعدادات الموبايل ← التطبيقات ← With Me", "Open phone settings › Apps › this app"), Toast.LENGTH_LONG).show()
    }

    private fun appDetails() = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))

    private fun renderSetup() {
        header(L("الإشعارات توصل دايماً", "Reliable notifications"), showBack = true)
        content.addView(label(L(
            "الإشعارات بتتجدول جوا الموبايل نفسه، فبتوصل حتى لو التطبيق مقفول. بس بعض الموبايلات بتقفل التطبيقات عشان توفّر البطارية، فظبّط الحاجات دي:",
            "Notifications are scheduled by the phone itself, so they arrive with the app closed. Some phones stop apps to save battery, so check these:"
        ), 13f, sub).apply { setPadding(0, dp(6), 0, dp(6)) })

        fun step(ok: Boolean, title: String, desc: String, action: () -> Unit) {
            val card = row().apply {
                setPadding(dp(14), dp(14), dp(14), dp(14))
                background = rounded(cardColor(), if (ok) null else gold, radius = 16)
                setOnClickListener { action() }
            }
            card.addView(label(if (ok) "✅" else "⚠️", 20f).apply { setPadding(0, 0, dp(12), 0) })
            val col = column()
            col.addView(label(title, 15f, bold = true))
            col.addView(label(desc, 12f, sub))
            card.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(label(if (ok) L("تمام", "OK") else L("ظبّط", "Fix"), 14f, if (ok) green else gold, bold = true))
            content.addView(card, matchWrap(8))
        }

        step(notificationsOn(), L("السماح بالإشعارات", "Allow notifications"), L("من غيرها مفيش أي إشعار هيظهر", "Without it nothing shows")) {
            if (Build.VERSION.SDK_INT >= 26) openSettings(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName), appDetails())
            else openSettings(appDetails())
        }
        step(batteryFree(), L("من غير توفير بطارية", "No battery limits"), L("عشان الموبايل ميقفلش التطبيق وهو في الخلفية", "So the phone doesn't stop the app")) {
            @Suppress("BatteryLife")
            openSettings(
                Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")),
                Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), appDetails()
            )
        }
        step(exactAlarmsOn(), L("المنبهات في معادها بالظبط", "Exact alarms"), L("عشان الصلاة والمهام توصل في الدقيقة نفسها", "So reminders arrive on the minute")) {
            if (Build.VERSION.SDK_INT >= 31) openSettings(Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")), appDetails())
        }
        step(fullScreenOn(), L("المنبه يظهر على الشاشة", "Full-screen alarm"), L("عشان صفحة المنبه تفتح والشاشة مقفولة", "So the alarm page opens on the lock screen")) {
            if (Build.VERSION.SDK_INT >= 34) openSettings(Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")), appDetails())
        }

        val brand = Build.MANUFACTURER.lowercase(Locale.US)
        val autoStart = listOf(
            "xiaomi" to Intent().setClassName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
            "redmi" to Intent().setClassName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
            "poco" to Intent().setClassName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
            "oppo" to Intent().setClassName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
            "realme" to Intent().setClassName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
            "vivo" to Intent().setClassName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
            "huawei" to Intent().setClassName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            "honor" to Intent().setClassName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            "infinix" to Intent().setClassName("com.transsion.phonemanager", "com.itel.autobootmanager.activity.AutoBootMgrActivity"),
            "tecno" to Intent().setClassName("com.transsion.phonemanager", "com.itel.autobootmanager.activity.AutoBootMgrActivity")
        ).firstOrNull { brand.contains(it.first) }?.second
        if (autoStart != null) {
            optionRow("🚀 " + L("التشغيل التلقائي (فعّله للتطبيق)", "Autostart (turn it on for this app)"), null) { openSettings(autoStart, appDetails()) }
        }
        content.addView(label(L(
            "ومتقفلش التطبيق بالسحب من قايمة التطبيقات المفتوحة لو موبايلك بيعمل \"إيقاف إجباري\" ساعتها.",
            "Also avoid force-stopping the app from recent apps."
        ), 12f, sub).apply { setPadding(dp(4), dp(10), dp(4), 0) })

        content.addView(label("🧪  " + L("جرّب: ابعتلي إشعار بعد دقيقة", "Test: send a notification in 1 minute"), 15f, Color.BLACK, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(14), dp(12), dp(14))
            background = rounded(accent, radius = 40)
            setOnClickListener {
                Reminders.scheduleTest(this@MainActivity)
                Toast.makeText(this@MainActivity, L("اقفل التطبيق واستنى دقيقة 👌", "Close the app and wait a minute 👌"), Toast.LENGTH_LONG).show()
            }
        }, matchWrap(18))
    }

    override fun onPause() {
        finishRecording(redraw = false)
        stopNotePlayback()
        stopAdhanPreview()
        try { previewing?.stop() } catch (e: Exception) { }
        commitTaskEdits()
        handler.removeCallbacks(ticker)
        handler.removeCallbacks(secondTicker)
        super.onPause()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (stack.size > 1) {
            stack.removeAt(stack.size - 1)
            render(); scroll.scrollTo(0, 0)
            slideIn(forward = false)
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    private fun go(s: Screen) {
        stack.add(s)
        render(); scroll.scrollTo(0, 0)
        slideIn(forward = true)
    }

    /** Pages slide in from the side like a real app: new pages from the end, going back from the start. */
    private fun slideIn(forward: Boolean) {
        val w = resources.displayMetrics.widthPixels.toFloat()
        val towardEnd = if (Lang.isArabic) -1f else 1f
        content.animate().cancel()
        content.translationX = (if (forward) towardEnd else -towardEnd) * w * 0.35f
        content.alpha = 0f
        content.animate().translationX(0f).alpha(1f).setDuration(240)
            .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
    }

    private fun back() {
        @Suppress("DEPRECATION")
        onBackPressed()
    }

    private fun tab(kind: String) {
        stack.clear()
        stack.add(Screen(kind))
        render(); scroll.scrollTo(0, 0)
    }

    private fun save() = store.save(tasks)
    private fun saveCats() = store.saveCats(cats)

    private fun cat(id: String) = cats.firstOrNull { it.id == id }

    // ---------------- New day / end of day ----------------

    private fun checkNewDay() {
        val before = today
        today = Days.today()
        if (before != today && viewDay == before) viewDay = today // the day changed while open
        if (store.lastOpenedDay == today) return
        store.lastOpenedDay = today
        tasks = Daily.ensure(this)

        // Unfinished one-time tasks from earlier days: ask before moving them.
        val left = tasks.filter {
            it.day < today && !it.done && it.fixedKey == null && it.repeat == Repeat.NONE &&
                !store.wasAsked("carry_${it.id}")
        }
        if (left.isEmpty()) return
        left.forEach { store.markAsked("carry_${it.id}") }

        val names = left.map { it.title }.toTypedArray()
        val picked = BooleanArray(left.size) { true }
        Sheet.Builder(this)
            .setTitle(L("المهام دي متنفذتش. تنقلها للنهارده؟", "These weren't done. Move them to today?"))
            .setMultiChoiceItems(names, picked) { _, i, checked -> picked[i] = checked }
            .setPositiveButton(L("انقل", "Move")) { _, _ ->
                left.forEachIndexed { i, t ->
                    if (picked[i]) {
                        val copy = t.copyFor(today).apply { deadlineMin = null }
                        tasks.add(copy)
                        Reminders.schedule(this, copy)
                    }
                }
                save(); render()
            }
            .setNegativeButton(L("لأ", "No"), null)
            .show()
    }

    private fun maybeAskEndOfDay() {
        val todays = tasks.filter { it.day == today && it.fixedKey == null }
        if (todays.isEmpty()) return
        val allDone = todays.all { it.done }
        val dl = store.dayDeadline(today)
        val deadlinePassed = dl != null && System.currentTimeMillis() > Days.millis(today, dl)
        if (!allDone && !deadlinePassed) return

        val key = "repeat_$today"
        if (store.wasAsked(key)) return
        store.markAsked(key)

        val tomorrow = Days.offset(today, 1)
        val alreadyTomorrow = tasks.filter { it.day == tomorrow }.map { it.seriesId }.toSet()
        val options = todays.filter { it.repeat == Repeat.NONE && it.seriesId !in alreadyTomorrow }
        val title = if (allDone) L("خلصت مهام النهارده 👏", "All done for today 👏") else L("الديدلاين خلص", "Deadline is over")
        if (options.isEmpty()) {
            Toast.makeText(this, title, Toast.LENGTH_LONG).show()
            return
        }
        val names = options.map { it.title }.toTypedArray()
        val picked = BooleanArray(options.size)
        Sheet.Builder(this)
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
                save(); render()
            }
            .setNegativeButton(L("ولا حاجة", "None"), null)
            .show()
    }

    // ---------------- View helpers ----------------

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun label(s: String, sp: Float, color: Int = white, bold: Boolean = false) =
        TextView(this).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun rounded(fill: Int, stroke: Int? = null, radius: Int = 14, dashed: Boolean = false) = GradientDrawable().apply {
        cornerRadius = dp(radius).toFloat()
        setColor(fill)
        // Glass cards get a fine light edge.
        val edge = stroke ?: if (fill == cardColor()) Ui.GLASS_STROKE else null
        if (edge != null) {
            if (dashed) setStroke(dp(1), edge, dp(5).toFloat(), dp(4).toFloat()) else setStroke(dp(1), edge)
        }
    }

    private fun hasBackground() = bgFile().exists()

    private fun cardColor() = if (hasBackground()) Color.argb(170, 14, 14, 16) else Ui.GLASS_FILL

    /** A dark card lightly tinted with a section's color. */
    private fun tinted(c: Int, strength: Float = 0.12f): Int {
        // Tinted glass: the section color, see-through, over the dark background.
        val a = (strength * 300).toInt().coerceIn(24, 120) + if (hasBackground()) 70 else 0
        return Color.argb(a.coerceAtMost(220), Color.red(c), Color.green(c), Color.blue(c))
    }

    private fun withAlpha(c: Int, a: Float) = (c and 0x00FFFFFF) or ((a * 255).toInt() shl 24)

    private fun matchWrap(top: Int = 0) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(top) }

    private fun direction() = if (Lang.isArabic) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR

    private fun row(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun column(): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun buildScreen(): View {
        val root = FrameLayout(this).apply { setBackgroundColor(Ui.BG) }
        rootFrame = root
        bgImage = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        root.addView(bgImage, FrameLayout.LayoutParams(-1, -1))
        root.addView(GlowView(this), FrameLayout.LayoutParams(-1, -1))

        val vertical = column().apply { layoutDirection = direction() }
        content = column().apply {
            setPadding(dp(16), dp(20), dp(16), dp(24))
            layoutDirection = direction()
        }
        scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        }
        vertical.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        nav = row().apply {
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = rounded(Color.argb(238, 14, 14, 16), Color.argb(60, 163, 230, 53), radius = 30)
        }
        vertical.addView(nav, LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(dp(14), dp(4), dp(14), dp(14))
        })
        root.addView(vertical, FrameLayout.LayoutParams(-1, -1))
        return root
    }

    private fun renderNav() {
        nav.removeAllViews()
        val selected = when (screen.kind) { STATS -> STATS; SETTINGS, SETUP, TRASH, SCHEDULE -> SETTINGS; MEMOS, MEMO -> MEMOS; NOTES, NFOLDER, NOTE -> NOTES; else -> HOME }
        val items = listOf(
            Triple(HOME, "▦", L("الرئيسية", "Home")),
            Triple(NOTES, "📝", L("ملاحظات", "Notes")),
            Triple(MEMOS, "🤍", L("ذكّرني", "Remind")),
            Triple(STATS, "▮▮", L("الإحصائيات", "Stats")),
            Triple(SETTINGS, "⚙", L("الإعدادات", "Settings"))
        )
        for ((kind, icon, name) in items) {
            val on = kind == selected
            val item = column().apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(6), 0, dp(6))
                if (on) background = rounded(accent, radius = 40)
                setOnClickListener { tab(kind) }
            }
            item.addView(label(icon, 17f, if (on) Color.BLACK else sub).apply { gravity = Gravity.CENTER })
            item.addView(label(name, 11f, if (on) Color.BLACK else sub, bold = on).apply { gravity = Gravity.CENTER })
            nav.addView(item, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    /** Title row with an optional back arrow and ⋮ menu. */
    private fun header(title: String, color: Int = white, showBack: Boolean = false, menu: (() -> Unit)? = null) {
        val r = row()
        if (showBack) {
            r.addView(label(if (Lang.isArabic) "→" else "←", 24f, white).apply {
                setPadding(0, 0, dp(12), 0)
                contentDescription = L("رجوع", "Back")
                setOnClickListener { back() }
            })
        }
        r.addView(label(title, 23f, color, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        if (menu != null) {
            r.addView(label("⋮", 26f, white, bold = true).apply {
                setPadding(dp(14), dp(2), dp(6), dp(2))
                contentDescription = L("القايمة", "Menu")
                setOnClickListener { menu() }
            })
        }
        content.addView(r)
    }

    private fun sectionTitle(text: String) {
        content.addView(label(text, 13f, sub).apply { setPadding(dp(4), dp(18), dp(4), dp(6)) })
    }

    /** A tappable settings-style row: title and current value. */
    private fun optionRow(title: String, value: String?, onTap: () -> Unit) {
        val r = row().apply {
            setPadding(dp(14), dp(13), dp(14), dp(13))
            background = rounded(cardColor())
            setOnClickListener { onTap() }
        }
        r.addView(label(title, 15f), LinearLayout.LayoutParams(0, -2, 1f))
        if (value != null) r.addView(label(value, 14f, accent))
        content.addView(r, matchWrap(6))
    }

    private fun checkBox(checked: Boolean, color: Int = accent, onTap: () -> Unit) =
        label(if (checked) "✓" else "", 15f, Color.BLACK, bold = true).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = dp(6).toFloat()
                setColor(if (checked) color else Color.TRANSPARENT)
                setStroke(dp(2), if (checked) color else sub)
            }
            contentDescription = L("اتنفذت", "Done")
            setOnClickListener { onTap() }
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
        }

    // ---------------- Render ----------------

    private fun render() {
        commitTaskEdits()
        content.removeAllViews()
        timerLabel = null
        when (screen.kind) {
            HOME -> renderHome()
            CAT -> renderCategory(screen.arg ?: Cats.STUDY)
            TODAY -> renderToday()
            TASK -> renderTask(screen.arg ?: "")
            EDIT -> renderEditor(screen.arg ?: "")
            SETUP -> renderSetup()
            TRASH -> renderTrash()
            SCHEDULE -> renderSchedule()
            EXAMS -> renderExams()
            CAPSULES -> renderCapsules()
            GOALS -> renderGoals()
            DIARY -> renderDiary()
            ACHIEVE -> renderAchievements()
            DECKS -> renderDecks()
            DECK -> renderDeck(screen.arg ?: "")
            REVIEW -> renderReview(screen.arg ?: "")
            MEMOS -> renderMemos()
            ARRANGE -> renderArrange()
            NOTES -> renderNotes()
            NFOLDER -> renderFolder(screen.arg ?: "")
            NOTE -> renderNote(screen.arg ?: "")
            MEMO -> renderMemoEditor(screen.arg ?: "new")
            STATS -> renderStats()
            SETTINGS -> renderSettings()
        }
        Ui.styleFields(content)
        renderNav()
    }

    // ---------------- Home ----------------

    private fun renderHome() {
        val top = row()
        top.addView(label("\u200EWith Me - تذكّر", 20f, bold = true).apply { maxLines = 1 }, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(label("📅 " + Days.dayLabel(viewDay) + " ▾", 14f, accent).apply {
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = rounded(cardColor(), radius = 18)
            setOnClickListener { pickDay() }
        })
        content.addView(top)

        if (viewDay != today) {
            content.addView(label(L("← رجوع للنهارده", "← Back to today"), 14f, accent).apply {
                setPadding(0, dp(6), 0, 0)
                setOnClickListener { viewDay = today; render() }
            })
        }

        val dl = store.dayDeadline(viewDay)
        content.addView(label(
            if (dl == null) L("حدد ديدلاين اليوم", "Set the day's deadline") else L("ديدلاين اليوم ", "Day deadline ") + Days.timeLabel(dl),
            13f, if (dl == null) accent else sub
        ).apply {
            setPadding(0, dp(6), 0, dp(4))
            setOnClickListener { askDayDeadline() }
        })

        appointmentStrip()

        if (viewDay == today) moodCard()

        dateStrip()

        // Today card
        val dayTasks = tasks.filter { it.day == viewDay }
        val doneCount = dayTasks.count { it.done }
        val todayCard = column().apply {
            setPadding(dp(14), dp(12), dp(14), dp(14))
            background = rounded(cardColor(), radius = 18)
            setOnClickListener { go(Screen(TODAY)) }
        }
        val tr = row()
        tr.addView(label(L("كل مهام ", "All tasks · ") + Days.dayLabel(viewDay), 16f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        tr.addView(label(L("$doneCount من ${dayTasks.size}", "$doneCount of ${dayTasks.size}"), 13f, sub))
        todayCard.addView(tr)
        todayCard.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = maxOf(dayTasks.size, 1); progress = doneCount
        }, matchWrap(6))
        val dn = store.dayNote(viewDay)
        todayCard.addView(label(
            if (dn.isBlank()) "📝 " + L("ملاحظات اليوم", "Notes for the day") else "📝 " + dn.lineSequence().first(),
            12f, if (dn.isBlank()) starOff else sub).apply { maxLines = 1; setPadding(0, dp(8), 0, 0) })
        content.addView(todayCard, matchWrap(12))

        lifeRow()

        // Cards in the order you arranged them; wide ones take a full row, the others sit two side by side.
        val arrangeRow = row().apply { setPadding(0, dp(14), 0, 0) }
        arrangeRow.addView(label(L("الأقسام", "Sections"), 13f, sub), LinearLayout.LayoutParams(0, -2, 1f))
        arrangeRow.addView(label("✥ " + L("رتّب", "Arrange"), 13f, accent).apply {
            setPadding(dp(10), dp(4), dp(4), dp(4))
            setOnClickListener { go(Screen(ARRANGE)) }
        })
        content.addView(arrangeRow)

        val cells = orderedCats().map { c -> (if (c.fixed) artCard(c.id, c.wide) else categoryCard(c)) to c.wide } +
            (newCategoryCard() to false)
        var pending: View? = null
        fun flushHalf() {
            val p = pending ?: return
            val r = row().apply { gravity = Gravity.TOP }
            r.addView(p, LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(10) })
            content.addView(r, matchWrap(10))
            pending = null
        }
        for ((v, wide) in cells) {
            if (wide) { flushHalf(); content.addView(v, matchWrap(10)); continue }
            val p = pending
            if (p == null) { pending = v; continue }
            val r = row().apply { gravity = Gravity.TOP }
            r.addView(p, LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(v, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(10) })
            content.addView(r, matchWrap(10))
            pending = null
        }
        flushHalf()
    }

    /** Unfinished first; those with a bell/reminder time first by that time, then by deadline, then the rest. */
    private fun taskOrder() = compareBy<Task>(
        { it.done },
        { if (it.reminderMin != null) 0 else if (store.effectiveDeadline(it, cats) != null) 1 else 2 },
        { it.reminderMin ?: 9999 },
        { store.effectiveDeadline(it, cats) ?: 9999 },
        { !it.important },
        { it.createdAt }
    )

    private fun orderedCats() = cats.sortedWith(compareBy<Category>({ it.order }, { !it.fixed }))

    private fun moveCat(c: Category, by: Int) {
        val list = orderedCats().toMutableList()
        val i = list.indexOf(c)
        val j = i + by
        if (i < 0 || j !in list.indices) return
        list[i] = list[j]; list[j] = c
        list.forEachIndexed { k, cc -> cc.order = k + 1 }
        saveCats(); render()
    }

    private fun cardMenu(c: Category) {
        val items = mutableListOf<Pair<String, () -> Unit>>()
        items.add(L("حرّكه لقدام", "Move earlier") to { moveCat(c, -1) })
        items.add(L("حرّكه لورا", "Move later") to { moveCat(c, 1) })
        items.add((if (c.wide) L("خليه نص الشاشة (جنب قسم تاني)", "Half width (side by side)") else L("خليه بعرض الشاشة", "Full width")) to {
            c.wide = !c.wide; saveCats(); render()
        })
        items.add(L("رتّب كل الأقسام", "Arrange all sections") to { go(Screen(ARRANGE)) })
        if (c.id == Cats.PRAYER) items.add(L("رسمة الصلاة", "Prayer drawing") to { posePicker() })
        if (!c.fixed) items.add(0, L("تعديل، ديدلاين، أو مسح القسم", "Edit, deadline or delete") to { categoryMenu(c) })
        Sheet.Builder(this)
            .setTitle(c.displayName())
            .setItems(items.map { it.first }.toTypedArray()) { _, w -> items[w].second() }
            .show()
    }

    /** Arrange the Home cards: order with arrows, and full or half width. */
    private fun renderArrange() {
        header(L("رتّب الأقسام", "Arrange sections"), showBack = true)
        content.addView(label(L("حرّك الأقسام بالأسهم، واختار كل قسم ياخد عرض الشاشة ولا نصها عشان يبقى جنب قسم تاني، زي Keep.",
            "Move sections with the arrows and choose full or half width, like Keep."), 13f, sub).apply { setPadding(0, dp(6), 0, dp(8)) })
        val list = orderedCats()
        list.forEachIndexed { i, c ->
            val color = Cats.colorOf(c)
            val r = row().apply {
                setPadding(dp(12), dp(10), dp(8), dp(10))
                background = rounded(tinted(color, 0.15f), withAlpha(color, 0.3f), radius = 14)
            }
            r.addView(label((if (c.fixed) (if (c.id == Cats.PRAYER) "🕌" else "📖") else c.icon) + "  " + c.displayName(), 15f, color, bold = true),
                LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(label(if (c.wide) "▭ " + L("كامل", "Full") else "◫ " + L("نص", "Half"), 13f, white).apply {
                setPadding(dp(10), dp(6), dp(10), dp(6))
                background = rounded(Color.TRANSPARENT, sub, radius = 14)
                setOnClickListener { c.wide = !c.wide; saveCats(); render() }
            })
            r.addView(label("▲", 18f, if (i > 0) white else starOff).apply {
                setPadding(dp(12), dp(4), dp(6), dp(4))
                setOnClickListener { moveCat(c, -1) }
            })
            r.addView(label("▼", 18f, if (i < list.size - 1) white else starOff).apply {
                setPadding(dp(6), dp(4), dp(6), dp(4))
                setOnClickListener { moveCat(c, 1) }
            })
            content.addView(r, matchWrap(8))
        }

        // Small preview of the layout
        sectionTitle(L("شكلها في الرئيسية", "How it looks"))
        var half = 0
        val preview = column()
        var pendingName: Pair<String, Int>? = null
        fun box(name: String, color: Int) = label(name, 12f, color, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(12), dp(6), dp(12))
            maxLines = 1
            background = rounded(tinted(color, 0.15f), withAlpha(color, 0.4f), radius = 10)
        }
        fun flush() {
            val p = pendingName ?: return
            val r = row(); r.addView(box(p.first, p.second), LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(6) })
            preview.addView(r, matchWrap(6)); pendingName = null
        }
        for (c in list) {
            val color = Cats.colorOf(c)
            if (c.wide) { flush(); preview.addView(box(c.displayName(), color), matchWrap(6)); continue }
            val p = pendingName
            if (p == null) { pendingName = c.displayName() to color; continue }
            val r = row()
            r.addView(box(p.first, p.second), LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(box(c.displayName(), color), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(6) })
            preview.addView(r, matchWrap(6)); pendingName = null
            half++
        }
        flush()
        content.addView(preview, matchWrap())
    }

    // ---------------- Date strip ----------------

    /** Days around today: go back to see what you had, or ahead to plan. */
    private fun dateStrip() {
        val strip = row().apply { layoutDirection = direction() }
        val days = (-21..21).map { Days.offset(today, it) }
        val withTasks = tasks.filter { it.fixedKey == null }.map { it.day }.toSet()
        var selectedView: View? = null
        val locale = if (Lang.isArabic) Locale("ar", "EG") else Locale.ENGLISH
        for (d in days) {
            val cal = Days.calendarOf(d)
            val sel = d == viewDay
            val isToday = d == today
            val past = d < today
            val chip = column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(10), dp(8), dp(10), dp(8))
                background = rounded(
                    if (sel) accent else cardColor(),
                    if (isToday && !sel) accent else null, radius = 16
                )
                alpha = if (past && !sel) 0.7f else 1f
                setOnClickListener { commitDayNote(); viewDay = d; render() }
            }
            chip.addView(label(java.text.SimpleDateFormat("EEE", locale).format(cal.time), 11f, if (sel) Color.BLACK else sub).apply { gravity = Gravity.CENTER })
            chip.addView(label(cal.get(Calendar.DAY_OF_MONTH).toString(), 17f, if (sel) Color.BLACK else white, bold = true).apply { gravity = Gravity.CENTER })
            chip.addView(label(if (d in withTasks || store.dayNote(d).isNotBlank()) "•" else " ", 12f, if (sel) Color.BLACK else gold).apply { gravity = Gravity.CENTER })
            strip.addView(chip, LinearLayout.LayoutParams(dp(52), -2).apply { marginEnd = dp(6) })
            if (sel) selectedView = chip
        }
        val hs = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(strip)
        }
        content.addView(hs, matchWrap(10))
        hs.post {
            selectedView?.let { v -> hs.scrollTo((v.left + v.width / 2 - hs.width / 2).coerceAtLeast(0), 0) }
        }
    }

    // ---------------- Appointments strip ----------------

    private fun appointmentStrip() {
        val list = Appointments.on(appts, viewDay)
        val apHead = row().apply { setPadding(dp(4), dp(10), dp(4), dp(6)) }
        apHead.addView(label(L("المواعيد", "Appointments"), 13f, sub), LinearLayout.LayoutParams(0, -2, 1f))
        apHead.addView(label("📅 " + L("جدول الحصص", "Class schedule"), 13f, accent).apply { setOnClickListener { go(Screen(SCHEDULE)) } })
        content.addView(apHead, matchWrap())
        val strip = row().apply { layoutDirection = direction(); gravity = Gravity.TOP }
        val now = Days.nowMinute()
        for (a in list) {
            val passed = viewDay == today && a.minute < now
            val chip = column().apply {
                setPadding(dp(12), dp(8), dp(14), dp(8))
                background = rounded(if (a.special) tinted(gold, 0.2f) else cardColor(), if (a.special) gold else null, radius = 14)
                alpha = if (passed) 0.5f else 1f
                setOnClickListener { appointmentDialog(a) }
            }
            chip.addView(label(Days.timeLabel(a.minute), 12f, if (a.special) gold else accent, bold = true))
            chip.addView(label((if (a.special) "⭐ " else "") + a.title, 14f).apply { maxLines = 1 })
            if (a.weekly) chip.addView(label("🔁 " + L("كل أسبوع", "Weekly"), 10f, sub))
            strip.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
        }
        strip.addView(label("+  " + if (list.isEmpty()) L("ضيف معاد", "Add appointment") else L("معاد", "Add"), 13f, sub).apply {
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = rounded(Color.TRANSPARENT, starOff, radius = 14, dashed = true)
            setOnClickListener { appointmentDialog(null) }
        })
        content.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(strip)
        }, matchWrap())
    }

    /** Weekly class timetable: every weekly appointment under its day. Tap to edit; each rings before it starts. */
    private fun renderSchedule() {
        header(L("جدول الحصص", "Class schedule"), showBack = true)
        content.addView(label(L("اللي بتحطه هنا بيتكرر كل أسبوع، والمنبه بيرن قبل الحصة (نص ساعة تلقائي).",
            "Everything here repeats weekly and rings before it starts (30 min by default)."), 13f, sub).apply { setPadding(0, dp(6), 0, dp(4)) })
        val order = listOf(Calendar.SATURDAY, Calendar.SUNDAY, Calendar.MONDAY, Calendar.TUESDAY,
            Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY)
        for (d in order) {
            val list = appts.filter { it.weekly && d in it.weekdays }.sortedBy { it.minute }
            val head = row().apply { setPadding(dp(4), dp(16), dp(4), dp(6)) }
            head.addView(label(weekdayFull(d), 14f, accent, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            head.addView(label("+ " + L("حصة", "Class"), 13f, sub).apply {
                setOnClickListener { newClassOn(d) }
            })
            content.addView(head, matchWrap())
            if (list.isEmpty()) content.addView(label(L("مفيش حصص", "No classes"), 12f, sub).apply { setPadding(dp(4), 0, 0, 0) })
            for (a in list) {
                val r = row().apply {
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    background = rounded(cardColor())
                    setOnClickListener { appointmentDialog(a) }
                }
                r.addView(label(Days.timeLabel(a.minute), 14f, accent, bold = true).apply { setPadding(0, 0, dp(12), 0) })
                r.addView(label(a.title, 15f), LinearLayout.LayoutParams(0, -2, 1f))
                r.addView(label(if (!a.remind) "🔕" else (if (a.ring) "⏰ " else "🔔 ") + a.before + L(" د", "m"), 12f, sub))
                content.addView(r, matchWrap(6))
            }
        }
    }

    private fun weekdayFull(d: Int) = when (d) {
        Calendar.SATURDAY -> L("السبت", "Saturday"); Calendar.SUNDAY -> L("الحد", "Sunday"); Calendar.MONDAY -> L("الاتنين", "Monday")
        Calendar.TUESDAY -> L("التلات", "Tuesday"); Calendar.WEDNESDAY -> L("الأربع", "Wednesday"); Calendar.THURSDAY -> L("الخميس", "Thursday")
        else -> L("الجمعة", "Friday")
    }

    /** A new weekly class pre-set to that weekday. */
    private fun newClassOn(weekday: Int) {
        appointmentDialog(null, presetWeekday = weekday)
    }

    // ---------------- Exams ----------------

    /** On the Study page: the next exam's countdown, and the doors to Exams and Flashcards. */
    private fun studyExtrasRow() {
        val next = Exams.load(this).firstOrNull { Exams.daysLeft(it.day) >= 0 }
        val r = row().apply { setPadding(0, dp(10), 0, 0) }
        fun door(text: String, sub: String?, target: String) = column().apply {
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = rounded(cardColor())
            addView(label(text, 15f, bold = true))
            if (sub != null) addView(label(sub, 12f, accent))
            setOnClickListener { go(Screen(target)) }
        }
        val examSub = next?.let { e -> Exams.daysLeft(e.day).let { d ->
            e.subject + " · " + if (d == 0) L("النهارده!", "Today!") else L("باقي $d يوم", "$d days left") } }
        r.addView(door("📝 " + L("الامتحانات", "Exams"), examSub, EXAMS), LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        r.addView(door("🃏 " + L("فلاش كاردز", "Flashcards"), Flash.cards(this).size.let { if (it == 0) null else L("$it كارت", "$it cards") }, DECKS),
            LinearLayout.LayoutParams(0, -2, 1f))
        content.addView(r, matchWrap())
    }

    /** Small doors on the home screen to the personal extras. */
    private fun lifeRow() {
        val doors = mutableListOf<Triple<String, String?, String>>()
        val chal = Challenge.forWeek(WeekGoals.weekStart(today))
        val chalNow = Challenge.progress(this, chal, WeekGoals.weekStart(today)).coerceAtMost(chal.target)
        doors.add(Triple("🏅 " + L("إنجازاتي", "Achievements"), chal.icon + " " + (if (chal.id == "study") "${chalNow / 60}/${chal.target / 60}" + L(" ساعة", " h") else "$chalNow/${chal.target}"), ACHIEVE))
        doors.add(Triple("🌙 " + L("دفتري", "My diary"), if (Diary.has(this, today)) "✅ " + L("كتبت النهارده", "Written today") else null, DIARY))
        val wg = WeekGoals.forWeek(this, WeekGoals.weekStart(today))
        doors.add(Triple("🎯 " + L("أهداف الأسبوع", "Weekly goals"), if (wg.isEmpty()) null else L("${wg.count { it.done }} من ${wg.size}", "${wg.count { it.done }} of ${wg.size}"), GOALS))
        val locked = Capsules.load(this).count { !it.isOpen() }
        doors.add(Triple("⏳ " + L("كبسولة الزمن", "Time capsule"), if (locked == 0) null else L("$locked مقفولة", "$locked locked"), CAPSULES))
        for (pair in doors.chunked(2)) {
            val r = row().apply { setPadding(0, dp(10), 0, 0) }
            for ((i, d) in pair.withIndex()) {
                r.addView(column().apply {
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    background = rounded(cardColor())
                    addView(label(d.first, 15f, bold = true))
                    if (d.second != null) addView(label(d.second!!, 12f, accent))
                    setOnClickListener { go(Screen(d.third)) }
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i == 0) marginEnd = dp(8) })
            }
            if (pair.size == 1) r.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            content.addView(r, matchWrap())
        }
    }

    private fun renderAchievements() {
        header(L("إنجازاتي", "Achievements"), showBack = true)
        val week = WeekGoals.weekStart(today)
        val chal = Challenge.forWeek(week)
        val now = Challenge.progress(this, chal, week)
        val doneIt = week in Challenge.doneWeeks(this) || now >= chal.target
        sectionTitle(L("تحدي الأسبوع", "This week's challenge"))
        val card = column().apply {
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = rounded(cardColor(), if (doneIt) accent else null)
        }
        card.addView(label(chal.icon + "  " + chal.title + if (doneIt) "  🎉" else "", 17f, bold = true))
        val shown = now.coerceAtMost(chal.target)
        card.addView(label(if (chal.id == "study") L("${shown / 60} ساعة و${shown % 60} دقيقة من ${chal.target / 60} ساعات", "${shown / 60} h ${shown % 60} min of ${chal.target / 60} h")
            else "$shown / ${chal.target} " + chal.unit, 13f, sub).apply { setPadding(0, dp(4), 0, dp(6)) })
        card.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = chal.target; progress = shown }, matchWrap(4))
        card.addView(label(L("بينتهي يوم الجمعة. خلصت ${Challenge.doneWeeks(this).size} تحدي قبل كده.", "Ends Friday. You've finished ${Challenge.doneWeeks(this).size} so far."), 12f, sub).apply { setPadding(0, dp(8), 0, 0) })
        content.addView(card, matchWrap(4))

        val got = Badges.unlocked(this)
        sectionTitle(L("الشارات", "Badges") + "  ${got.size}/${Badges.all.size}")
        for (b in Badges.all) {
            val has = b.id in got
            val r = row().apply {
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = rounded(cardColor(), if (has) accent else null)
                gravity = Gravity.CENTER_VERTICAL
                alpha = if (has) 1f else 0.5f
            }
            r.addView(label(if (has) b.icon else "🔒", 26f).apply { setPadding(0, 0, dp(14), 0) })
            r.addView(column().apply {
                addView(label(b.title, 15f, bold = true))
                addView(label(if (has) L("اتفتحت ", "Earned ") + Days.dayLabel(got[b.id]!!) else b.hint, 12f, if (has) accent else sub))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            content.addView(r, matchWrap(8))
        }
    }

    private fun renderDiary() {
        header(L("دفتري", "My diary"), showBack = true)
        val todays = Diary.get(this, today)
        content.addView(label(if (todays == null) "✍️ " + L("اكتب مراجعة النهارده", "Write today's review") else "✎ " + L("عدّل مراجعة النهارده", "Edit today's review"), 15f, accent).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(13), dp(12), dp(13))
            background = rounded(cardColor())
            setOnClickListener { diaryDialog(today) }
        }, matchWrap(8))
        val days = Diary.days(this)
        if (days.isEmpty()) content.addView(label(L("لسه مفيش حاجة مكتوبة. كل ليلة ٣ أسئلة بسيطة وبتتحفظ هنا.", "Nothing yet. Three quick questions each night, saved here."), 14f, sub).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(24), 0, 0)
        }, matchWrap())
        for (d in days) {
            val a = Diary.get(this, d) ?: continue
            val card = column().apply {
                setPadding(dp(16), dp(14), dp(16), dp(14))
                background = rounded(cardColor())
                setOnClickListener { diaryDialog(d) }
            }
            val mood = Mood.get(this, d)
            card.addView(label(Days.dayLabel(d) + if (mood != 0) "  " + Mood.faces[mood] else "", 15f, accent, bold = true))
            Diary.questions.forEachIndexed { i, q ->
                val ans = a.getOrNull(i)?.trim().orEmpty()
                if (ans.isNotEmpty()) {
                    card.addView(label(q, 12f, sub).apply { setPadding(0, dp(8), 0, 0) })
                    card.addView(label(ans, 15f))
                }
            }
            content.addView(card, matchWrap(10))
        }
    }

    private fun diaryDialog(day: String) {
        val old = Diary.get(this, day)
        val box = column().apply { setPadding(dp(22), dp(8), dp(22), dp(4)); layoutDirection = direction() }
        val fields = Diary.questions.mapIndexed { i, q ->
            box.addView(label(q, 13f, sub).apply { setPadding(0, if (i == 0) 0 else dp(12), 0, dp(4)) })
            EditText(this).apply {
                setText(old?.getOrNull(i) ?: "")
                minLines = 2
                gravity = Gravity.TOP or Gravity.START
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            }.also { box.addView(it) }
        }
        val dialog = Sheet.Builder(this)
            .setTitle("🌙 " + Days.dayLabel(day))
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton(L("حفظ", "Save"), null)
            .setNegativeButton(L("إلغاء", "Cancel"), null).create()
        dialog.setOnShowListener {
            dialog.getButton(Sheet.BUTTON_POSITIVE).setOnClickListener {
                Diary.save(this, day, fields.map { it.text.toString().trim() })
                dialog.dismiss(); render()
            }
        }
        dialog.show()
    }

    private fun renderGoals() {
        header(L("أهداف الأسبوع", "Weekly goals"), showBack = true)
        val week = WeekGoals.weekStart(today)
        content.addView(label(Days.dayLabel(week) + "  →  " + Days.dayLabel(Days.offset(week, 6)), 13f, sub), matchWrap(0))
        val all = WeekGoals.load(this)
        val mine = all.filter { it.week == week }
        val doneCount = mine.count { it.done }
        if (mine.isNotEmpty()) {
            content.addView(label(L("$doneCount من ${mine.size} اتحققوا", "$doneCount of ${mine.size} done") + if (doneCount == mine.size) " 🎉" else "", 15f, accent, bold = true), matchWrap(10))
            content.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = mine.size; progress = doneCount
            }, matchWrap(6))
        }
        content.addView(label("+  " + L("هدف جديد", "New goal"), 15f, accent).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(13), dp(12), dp(13))
            background = rounded(cardColor())
            setOnClickListener { goalDialog(null, week) }
        }, matchWrap(12))

        val lastWeek = Days.offset(week, -7)
        val carry = all.filter { it.week == lastWeek && !it.done }
        if (carry.isNotEmpty()) {
            content.addView(label("↪ " + L("رحّل ${carry.size} هدف مخلصش من الأسبوع اللي فات", "Carry over ${carry.size} unfinished from last week"), 14f, white).apply {
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(11), dp(12), dp(11))
                background = Ui.shape(Color.TRANSPARENT, Color.argb(110, 154, 160, 166), Ui.pill(this@MainActivity), 1.5f)
                setOnClickListener {
                    val now = WeekGoals.load(this@MainActivity)
                    carry.forEach { c -> if (now.none { it.week == week && it.text == c.text }) now.add(WeekGoal(text = c.text, week = week)) }
                    WeekGoals.save(this@MainActivity, now); render()
                }
            }, matchWrap(8))
        }

        if (mine.isEmpty()) content.addView(label(L("مفيش أهداف للأسبوع ده. ضيف أهدافك وعلّم عليها وانت بتخلصها.", "No goals for this week yet. Add some and tick them off."), 14f, sub).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(24), 0, 0)
        }, matchWrap())
        for (g in mine) {
            val r = row().apply {
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = rounded(cardColor())
                gravity = Gravity.CENTER_VERTICAL
            }
            r.addView(label(if (g.done) "☑" else "☐", 22f, if (g.done) accent else sub).apply { setPadding(0, 0, dp(12), 0) })
            r.addView(label(g.text, 16f, if (g.done) sub else white).apply {
                if (g.done) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            }, LinearLayout.LayoutParams(0, -2, 1f))
            r.setOnClickListener {
                val list = WeekGoals.load(this); list.firstOrNull { it.id == g.id }?.let { it.done = !it.done }
                WeekGoals.save(this, list); render()
            }
            r.setOnLongClickListener { goalDialog(g, week); true }
            content.addView(r, matchWrap(8))
        }

        // Earlier weeks, newest first.
        val past = all.filter { it.week < week }.groupBy { it.week }.toSortedMap(compareByDescending { it }).entries.take(4)
        if (past.isNotEmpty()) {
            sectionTitle(L("أسابيع فاتت", "Earlier weeks"))
            for ((w, gs) in past) {
                content.addView(label(Days.dayLabel(w) + " · " + L("${gs.count { it.done }} من ${gs.size}", "${gs.count { it.done }} of ${gs.size}"), 13f, sub).apply {
                    setPadding(dp(4), dp(2), 0, dp(2))
                })
            }
        }
    }

    private fun goalDialog(existing: WeekGoal?, week: String) {
        val box = column().apply { setPadding(dp(22), dp(8), dp(22), dp(4)); layoutDirection = direction() }
        val text = EditText(this).apply {
            hint = L("الهدف (مثلاً: أخلّص باب الفيزيا)", "Goal (e.g. finish the physics chapter)")
            setText(existing?.text ?: "")
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        box.addView(text)
        val b = Sheet.Builder(this)
            .setTitle(if (existing == null) L("هدف جديد", "New goal") else L("تعديل الهدف", "Edit goal"))
            .setView(box)
            .setPositiveButton(L("حفظ", "Save"), null)
            .setNegativeButton(L("إلغاء", "Cancel"), null)
        if (existing != null) b.setNeutralButton(L("امسح", "Delete"), null)
        val dialog = b.create()
        dialog.setOnShowListener {
            dialog.getButton(Sheet.BUTTON_NEUTRAL)?.let { del ->
                del.setTextColor(red)
                del.setOnClickListener {
                    WeekGoals.save(this, WeekGoals.load(this).filter { it.id != existing?.id })
                    dialog.dismiss(); render()
                }
            }
            dialog.getButton(Sheet.BUTTON_POSITIVE).setOnClickListener {
                val t = text.text.toString().trim()
                if (t.isEmpty()) { text.error = L("اكتب الهدف", "Enter the goal"); return@setOnClickListener }
                val list = WeekGoals.load(this)
                if (existing == null) list.add(WeekGoal(text = t, week = week))
                else list.firstOrNull { it.id == existing.id }?.text = t
                WeekGoals.save(this, list)
                dialog.dismiss(); render()
            }
        }
        dialog.show()
        text.requestFocus()
    }

    private fun renderCapsules() {
        header(L("كبسولة الزمن", "Time capsule"), showBack = true)
        content.addView(label(L("اكتب رسالة لنفسك وتتقفل لحد يوم تحدده. يوم ما تتفتح هيجيلك إشعار.",
            "Write a message to your future self. It stays locked until the day you pick, then you get a notification."), 13f, sub), matchWrap(0))
        content.addView(label("+  " + L("كبسولة جديدة", "New capsule"), 15f, accent).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(13), dp(12), dp(13))
            background = rounded(cardColor())
            setOnClickListener { capsuleDialog() }
        }, matchWrap(12))
        val list = Capsules.load(this)
        if (list.isEmpty()) content.addView(label(L("مفيش كبسولات لسه.", "No capsules yet."), 14f, sub).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(24), 0, 0)
        }, matchWrap())
        for (c in list) {
            val open = c.isOpen()
            val card = column().apply {
                setPadding(dp(16), dp(14), dp(16), dp(14))
                background = rounded(cardColor(), if (open) accent else null)
            }
            card.addView(label(if (open) "📬 " + L("اتفتحت", "Opened") else "🔒 " + L("باقي ${Capsules.daysLeft(c)} يوم", "${Capsules.daysLeft(c)} days left"), 15f, if (open) accent else white, bold = true))
            card.addView(label(L("كتبتها: ", "Written: ") + Days.dayLabel(c.created) + "  ·  " + L("تتفتح: ", "Opens: ") + Days.dayLabel(c.open), 12f, sub).apply { setPadding(0, dp(2), 0, 0) })
            if (open) card.addView(label(c.text, 15f).apply { setPadding(0, dp(10), 0, 0) })
            card.setOnClickListener {
                if (!open) Toast.makeText(this, L("لسه مقفولة لحد ${Days.dayLabel(c.open)} 🔒", "Locked until ${Days.dayLabel(c.open)} 🔒"), Toast.LENGTH_SHORT).show()
            }
            card.setOnLongClickListener {
                Sheet.Builder(this).setTitle(L("تمسح الكبسولة دي؟", "Delete this capsule?"))
                    .setPositiveButton(L("امسح", "Delete")) { _, _ -> Capsules.save(this, Capsules.load(this).filter { it.id != c.id }); render() }
                    .setNegativeButton(L("إلغاء", "Cancel"), null).show()
                true
            }
            content.addView(card, matchWrap(10))
        }
    }

    private fun capsuleDialog() {
        var openDay = Days.offset(today, 30)
        val box = column().apply { setPadding(dp(22), dp(8), dp(22), dp(4)); layoutDirection = direction() }
        val text = EditText(this).apply {
            hint = L("اكتب رسالتك لنفسك...", "Write to your future self...")
            minLines = 5
            gravity = Gravity.TOP or Gravity.START
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        box.addView(text)
        val dateBtn = label("", 15f, accent).apply { setPadding(0, dp(14), 0, dp(8)) }
        fun showDate() { dateBtn.text = "🔒 " + L("تتفتح: ", "Opens: ") + Days.dayLabel(openDay) + "  ✎" }
        showDate()
        dateBtn.setOnClickListener {
            val cal = Days.calendarOf(openDay)
            DatePickerDialog(this, android.R.style.Theme_DeviceDefault_Dialog_Alert, { _, y, mo, d ->
                val picked = "%04d-%02d-%02d".format(Locale.US, y, mo + 1, d)
                openDay = if (picked <= today) Days.offset(today, 1) else picked
                showDate()
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).also { Ui.skinPicker(it) }
        }
        box.addView(dateBtn)
        val quick = row()
        for ((label, days) in listOf(L("شهر", "1 month") to 30, L("٣ شهور", "3 months") to 90, L("٦ شهور", "6 months") to 180, L("سنة", "1 year") to 365)) {
            quick.addView(Ui.chip(this, label, false) { openDay = Days.offset(today, days); showDate() },
                LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) })
        }
        box.addView(HorizontalScrollView(this).apply { addView(quick); isHorizontalScrollBarEnabled = false })
        val dialog = Sheet.Builder(this)
            .setTitle(L("كبسولة جديدة", "New capsule"))
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton(L("اقفلها", "Lock it"), null)
            .setNegativeButton(L("إلغاء", "Cancel"), null).create()
        dialog.setOnShowListener {
            dialog.getButton(Sheet.BUTTON_POSITIVE).setOnClickListener {
                val t = text.text.toString().trim()
                if (t.isEmpty()) { text.error = L("اكتب رسالة", "Write something"); return@setOnClickListener }
                Capsules.save(this, Capsules.load(this).also { it.add(Capsule(text = t, created = today, open = openDay)) })
                dialog.dismiss(); render()
            }
        }
        dialog.show()
    }

    private fun countdownText(day: String): String {
        val d = Exams.daysLeft(day)
        return when {
            d < 0 -> L("عدّى", "Passed")
            d == 0 -> L("النهارده!", "Today!")
            d == 1 -> L("بكرة", "Tomorrow")
            else -> L("باقي $d يوم", "$d days left")
        }
    }

    private fun renderExams() {
        header(L("الامتحانات", "Exams"), showBack = true)
        val list = Exams.load(this)
        content.addView(label("+  " + L("امتحان جديد", "New exam"), 15f, accent).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(13), dp(12), dp(13))
            background = rounded(cardColor())
            setOnClickListener { examDialog(null) }
        }, matchWrap(12))
        if (list.isEmpty()) {
            content.addView(label(L("مفيش امتحانات. ضيف امتحان وهتشوف العدّاد والخطة.", "No exams yet. Add one to see the countdown and a plan."), 14f, sub).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(24), 0, 0)
            }, matchWrap())
        }
        for (e in list) {
            val left = Exams.daysLeft(e.day)
            val color = when { left < 0 -> sub; left <= 3 -> red; left <= 7 -> gold; else -> accent }
            val card = column().apply {
                setPadding(dp(16), dp(14), dp(16), dp(14))
                background = rounded(cardColor())
                alpha = if (left < 0) 0.55f else 1f
            }
            val top = row()
            top.addView(column().apply {
                addView(label(e.subject, 17f, bold = true))
                addView(label(Days.dayLabel(e.day) + if (e.minute >= 0) " · " + Days.timeLabel(e.minute) else "", 12f, sub))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            top.addView(label(countdownText(e.day), 14f, Color.BLACK, bold = true).apply {
                setPadding(dp(12), dp(6), dp(12), dp(6))
                background = Ui.shape(color, null, Ui.pill(this@MainActivity))
            })
            card.addView(top)
            val plan = Exams.plan(e)
            if (left >= 0 && plan.isNotEmpty()) {
                val todays = plan.firstOrNull { it.first == Days.today() }
                card.addView(label("📋 " + if (todays != null) L("النهارده: ", "Today: ") + todays.second.joinToString("، ")
                    else L("الخطة جاهزة (${e.topicList().size} درس)", "Plan ready (${e.topicList().size} lessons)"), 13f, sub).apply { setPadding(0, dp(8), 0, 0) })
            }
            val btns = row().apply { setPadding(0, dp(10), 0, 0) }
            if (e.topicList().isNotEmpty() && left >= 0)
                btns.addView(Ui.chip(this, "📋 " + L("خطة المراجعة", "Revision plan"), false) { planDialog(e) },
                    LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
            btns.addView(Ui.chip(this, "✎ " + L("تعديل", "Edit"), false) { examDialog(e) })
            card.addView(btns)
            content.addView(card, matchWrap(10))
        }
    }

    private fun examDialog(existing: Exam?) {
        var day = existing?.day ?: Days.offset(Days.today(), 14)
        val box = column().apply { setPadding(dp(22), dp(8), dp(22), dp(4)); layoutDirection = direction() }
        val subject = EditText(this).apply {
            hint = L("المادة (فيزيا، عربي...)", "Subject (Physics, Arabic...)")
            setText(existing?.subject ?: "")
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        box.addView(subject)
        val dateBtn = label("", 15f, accent).apply { setPadding(0, dp(14), 0, dp(8)) }
        fun showDate() { dateBtn.text = "📅 " + Days.dayLabel(day) + " · " + countdownText(day) }
        showDate()
        dateBtn.setOnClickListener {
            val cal = Days.calendarOf(day)
            DatePickerDialog(this, android.R.style.Theme_DeviceDefault_Dialog_Alert, { _, y, mo, d ->
                day = "%04d-%02d-%02d".format(Locale.US, y, mo + 1, d); showDate()
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).also { Ui.skinPicker(it) }
        }
        box.addView(dateBtn)
        var examMin = existing?.minute ?: -1
        val timeBtn = label("", 15f, accent).apply { setPadding(0, dp(4), 0, dp(10)) }
        fun showTime() { timeBtn.text = "🕐 " + if (examMin < 0) L("الساعة (اختياري)", "Time (optional)") else Days.timeLabel(examMin) + "  ✎" }
        showTime()
        timeBtn.setOnClickListener {
            pickTime(L("ميعاد الامتحان", "Exam time"), if (examMin < 0) 9 * 60 else examMin) { examMin = it; showTime() }
        }
        timeBtn.setOnLongClickListener { examMin = -1; showTime(); true }
        box.addView(timeBtn)
        box.addView(label(L("الدروس اللي هتراجعها (كل درس في سطر)", "Lessons to revise (one per line)"), 13f, sub).apply { setPadding(0, dp(6), 0, dp(4)) })
        val topics = EditText(this).apply {
            setText(existing?.topics ?: "")
            hint = L("الباب الأول\nالباب التاني\n...", "Chapter 1\nChapter 2\n...")
            minLines = 4
            gravity = Gravity.TOP or Gravity.START
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        box.addView(topics)
        val b = Sheet.Builder(this)
            .setTitle(if (existing == null) L("امتحان جديد", "New exam") else L("تعديل الامتحان", "Edit exam"))
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton(L("حفظ", "Save"), null)
            .setNegativeButton(L("إلغاء", "Cancel"), null)
        if (existing != null) b.setNeutralButton(L("امسح", "Delete"), null)
        val dialog = b.create()
        dialog.setOnShowListener {
            dialog.getButton(Sheet.BUTTON_NEUTRAL)?.let { del ->
                del.setTextColor(red)
                del.setOnClickListener {
                    val all = Exams.load(this); all.removeAll { it.id == existing?.id }; Exams.save(this, all)
                    dialog.dismiss(); render()
                }
            }
            dialog.getButton(Sheet.BUTTON_POSITIVE).setOnClickListener {
                val s = subject.text.toString().trim()
                if (s.isEmpty()) { subject.error = L("اكتب المادة", "Enter the subject"); return@setOnClickListener }
                val all = Exams.load(this)
                val e = existing?.let { ex -> all.firstOrNull { it.id == ex.id } } ?: Exam(subject = s, day = day).also { all.add(it) }
                e.subject = s; e.day = day; e.topics = topics.text.toString(); e.minute = examMin
                Exams.save(this, all)
                dialog.dismiss(); render()
            }
        }
        dialog.show()
    }

    private fun planDialog(e: Exam) {
        val plan = Exams.plan(e)
        val text = plan.joinToString("\n\n") { (d, l) -> "📅 " + Days.dayLabel(d) + "\n" + l.joinToString("\n") { "• $it" } }
        Sheet.Builder(this)
            .setTitle("📋 " + e.subject)
            .setMessage(text)
            .setPositiveButton(L("ضيفها كمهام في المذاكرة", "Add to Study tasks")) { _, _ ->
                var added = 0
                for ((d, lessons) in plan) for (lesson in lessons) {
                    val title = "📖 $lesson (${e.subject})"
                    if (tasks.none { it.day == d && it.title == title }) {
                        tasks.add(Task(title = title, day = d, catId = Cats.STUDY)); added++
                    }
                }
                save()
                Toast.makeText(this, L("اتضافت $added مهمة ✔", "$added tasks added ✔"), Toast.LENGTH_LONG).show()
                render()
            }
            .setNegativeButton(L("قفل", "Close"), null)
            .show()
    }

    // ---------------- Flashcards ----------------

    private var reviewQueue = mutableListOf<String>()
    private var reviewReveal = false
    private var reviewTotal = 0

    private fun renderDecks() {
        header(L("فلاش كاردز", "Flashcards"), showBack = true)
        val decks = Flash.decks(this); val cards = Flash.cards(this)
        content.addView(label("+  " + L("مجموعة جديدة", "New deck"), 15f, accent).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(13), dp(12), dp(13))
            background = rounded(cardColor())
            setOnClickListener { deckNameDialog(null) }
        }, matchWrap(12))
        if (decks.isEmpty()) content.addView(label(L("اعمل مجموعة لكل مادة، وحط فيها أسئلة وإجاباتها.", "Make a deck per subject and add question / answer cards."), 14f, sub).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(24), 0, 0)
        }, matchWrap())
        for (d in decks) {
            val dc = cards.filter { it.deckId == d.id }
            val known = dc.count { it.known }
            val r = row().apply {
                setPadding(dp(16), dp(14), dp(16), dp(14))
                background = rounded(cardColor())
                setOnClickListener { go(Screen(DECK, d.id)) }
            }
            r.addView(label("🃏  " + d.name, 16f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(label(L("${dc.size} كارت · $known معروف", "${dc.size} cards · $known known"), 12f, sub))
            content.addView(r, matchWrap(8))
        }
    }

    private fun deckNameDialog(existing: FlashDeck?) {
        val input = EditText(this).apply {
            hint = L("اسم المادة", "Deck name")
            setText(existing?.name ?: "")
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        val box = column().apply { setPadding(dp(22), dp(8), dp(22), dp(4)); addView(input) }
        val dlg = Sheet.Builder(this)
            .setTitle(if (existing == null) L("مجموعة جديدة", "New deck") else L("غيّر الاسم", "Rename"))
            .setView(box)
            .setPositiveButton(L("حفظ", "Save"), null)
            .setNegativeButton(L("إلغاء", "Cancel"), null)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(Sheet.BUTTON_POSITIVE).setOnClickListener {
                val n = input.text.toString().trim()
                if (n.isEmpty()) { input.error = L("اكتب الاسم", "Enter a name"); return@setOnClickListener }
                val all = Flash.decks(this)
                val d = existing?.let { ex -> all.firstOrNull { it.id == ex.id } } ?: FlashDeck(name = n).also { all.add(it) }
                d.name = n
                Flash.saveDecks(this, all)
                dlg.dismiss(); render()
            }
        }
        dlg.show()
    }

    private fun renderDeck(id: String) {
        val deck = Flash.decks(this).firstOrNull { it.id == id } ?: run { back(); return }
        header("🃏  " + deck.name, showBack = true) {
            Sheet.Builder(this).setItems(arrayOf("✎ " + L("غيّر الاسم", "Rename"), "🗑 " + L("امسح المجموعة", "Delete deck"))) { _, w ->
                if (w == 0) deckNameDialog(deck)
                else Sheet.Builder(this).setTitle(L("تمسح المجموعة وكل كروتها؟", "Delete this deck and its cards?"))
                    .setPositiveButton(L("امسح", "Delete")) { _, _ ->
                        Flash.saveDecks(this, Flash.decks(this).filter { it.id != id })
                        Flash.saveCards(this, Flash.cards(this).filter { it.deckId != id })
                        back()
                    }.setNegativeButton(L("لأ", "No"), null).show()
            }.show()
        }
        val cards = Flash.cards(this).filter { it.deckId == id }
        val unknown = cards.count { !it.known }
        content.addView(label(L("${cards.size} كارت · ${cards.size - unknown} معروف · $unknown لسه", "${cards.size} cards · ${cards.size - unknown} known · $unknown to learn"), 13f, sub).apply {
            setPadding(0, dp(6), 0, dp(10))
        })
        if (cards.isNotEmpty()) {
            content.addView(Ui.primaryButton(this, "▶  " + if (unknown > 0) L("ابدأ المراجعة ($unknown)", "Start review ($unknown)") else L("راجع الكل من الأول", "Review everything again")).apply {
                setOnClickListener { startReview(id) }
            }, matchWrap(8))
        }
        content.addView(label("+  " + L("كارت جديد", "New card"), 15f, accent).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(13), dp(12), dp(13))
            background = rounded(cardColor())
            setOnClickListener { cardDialog(id, null) }
        }, matchWrap(8))
        for (c in cards) {
            val col = column().apply {
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = rounded(cardColor())
                setOnClickListener { cardDialog(id, c) }
            }
            col.addView(label((if (c.info) "⭐ " else "") + (if (c.known) "✓ " else "") + c.q, 15f, if (c.known) green else white, bold = true))
            val shown = c.id in shownAnswers
            if (shown) col.addView(label(c.a.ifBlank { "—" }, 14f, accent).apply { setPadding(0, dp(6), 0, 0) })
            col.addView(label(if (shown) "🙈 " + L("إخفاء الإجابة", "Hide answer") else "👁 " + L("إظهار الإجابة", "Show answer"), 13f, sub).apply {
                setPadding(0, dp(8), dp(8), dp(2))
                setOnClickListener { if (shown) shownAnswers.remove(c.id) else shownAnswers.add(c.id); render() }
            })
            content.addView(col, matchWrap(6))
        }
    }

    private val shownAnswers = mutableSetOf<String>()

    private fun cardDialog(deckId: String, existing: FlashCard?) {
        var info = existing?.info ?: false
        val box = column().apply { setPadding(dp(22), dp(8), dp(22), dp(4)); layoutDirection = direction() }
        val q = EditText(this).apply {
            setText(existing?.q ?: "")
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        val a = EditText(this).apply {
            setText(existing?.a ?: "")
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        val types = row().apply { setPadding(0, 0, 0, dp(10)) }
        fun paint() {
            types.removeAllViews()
            types.addView(Ui.chip(this, "❓ " + L("سؤال وجواب", "Question & answer"), !info) { info = false; paint() },
                LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
            types.addView(Ui.chip(this, "⭐ " + L("معلومة مهمة", "Important fact"), info) { info = true; paint() })
            q.hint = if (info) L("عنوان المعلومة (اللي هتفتكره)", "Fact title (what you'll recall)") else L("السؤال", "Question")
            a.hint = if (info) L("المعلومة", "The fact") else L("الإجابة", "Answer")
        }
        paint()
        box.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(types) })
        box.addView(q); box.addView(a, matchWrap(10))
        val b = Sheet.Builder(this)
            .setTitle(if (existing == null) L("كارت جديد", "New card") else L("تعديل الكارت", "Edit card"))
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton(L("حفظ", "Save"), null)
            .setNegativeButton(L("إلغاء", "Cancel"), null)
        if (existing != null) b.setNeutralButton(L("امسح", "Delete"), null)
        val dlg = b.create()
        dlg.setOnShowListener {
            dlg.getButton(Sheet.BUTTON_NEUTRAL)?.let { del ->
                del.setTextColor(red)
                del.setOnClickListener {
                    Flash.saveCards(this, Flash.cards(this).filter { it.id != existing?.id })
                    dlg.dismiss(); render()
                }
            }
            dlg.getButton(Sheet.BUTTON_POSITIVE).setOnClickListener {
                val qt = q.text.toString().trim(); val at = a.text.toString().trim()
                if (qt.isEmpty()) { q.error = if (info) L("اكتب العنوان", "Enter the title") else L("اكتب السؤال", "Enter the question"); return@setOnClickListener }
                val all = Flash.cards(this)
                val c = existing?.let { ex -> all.firstOrNull { it.id == ex.id } } ?: FlashCard(deckId = deckId, q = qt, a = at).also { all.add(it) }
                c.q = qt; c.a = at; c.info = info
                Flash.saveCards(this, all)
                dlg.dismiss(); render()
            }
        }
        dlg.show()
    }

    /** Review the cards not yet known (or everything again if all are known). */
    private fun startReview(deckId: String) {
        var cards = Flash.cards(this)
        var mine = cards.filter { it.deckId == deckId }
        if (mine.none { !it.known }) { mine.forEach { it.known = false }; Flash.saveCards(this, cards) }
        cards = Flash.cards(this); mine = cards.filter { it.deckId == deckId && !it.known }
        reviewQueue = mine.shuffled().map { it.id }.toMutableList()
        reviewTotal = reviewQueue.size
        reviewReveal = false
        go(Screen(REVIEW, deckId))
    }

    private fun renderReview(deckId: String) {
        val deck = Flash.decks(this).firstOrNull { it.id == deckId }
        header("🃏  " + (deck?.name ?: ""), showBack = true)
        val cards = Flash.cards(this)
        val cur = reviewQueue.firstOrNull()?.let { id -> cards.firstOrNull { it.id == id } }
        if (cur == null) {
            content.addView(label("🎉", 56f).apply { gravity = Gravity.CENTER; setPadding(0, dp(40), 0, dp(8)) }, matchWrap())
            content.addView(label(L("خلصت المراجعة!", "Review done!"), 20f, accent, bold = true).apply { gravity = Gravity.CENTER }, matchWrap())
            content.addView(label(L("عرفت $reviewTotal كارت", "You knew $reviewTotal cards"), 14f, sub).apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, dp(20)) }, matchWrap())
            content.addView(Ui.primaryButton(this, L("رجوع للمجموعة", "Back to the deck")).apply { setOnClickListener { back() } }, matchWrap())
            return
        }
        val done = reviewTotal - reviewQueue.size
        content.addView(label(L("${done + 1} من $reviewTotal", "${done + 1} of $reviewTotal"), 13f, sub).apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, dp(6)) }, matchWrap())
        content.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; progress = if (reviewTotal == 0) 0 else done * 100 / reviewTotal
        }, matchWrap(10))
        val card = column().apply {
            gravity = Gravity.CENTER
            setPadding(dp(22), dp(40), dp(22), dp(40))
            background = rounded(cardColor(), Color.argb(70, 163, 230, 53), radius = 24)
            minimumHeight = dp(260)
        }
        card.addView(label((if (cur.info) "⭐ " else "") + cur.q, 22f, bold = true).apply { gravity = Gravity.CENTER })
        if (reviewReveal) {
            card.addView(View(this).apply { setBackgroundColor(Color.argb(60, 255, 255, 255)) }, LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(22); bottomMargin = dp(22) })
            card.addView(label(cur.a.ifBlank { "—" }, 19f, accent).apply { gravity = Gravity.CENTER })
        }
        content.addView(card, matchWrap(14))
        if (!reviewReveal) {
            content.addView(Ui.primaryButton(this, "👁 " + L("اعرض الإجابة", "Show answer")).apply {
                setOnClickListener { reviewReveal = true; render() }
            }, matchWrap())
        } else {
            val r = row().apply { layoutDirection = View.LAYOUT_DIRECTION_LTR }
            r.addView(Ui.secondaryButton(this, "✗ " + L("لسه", "Not yet")).apply {
                setOnClickListener {
                    reviewQueue.removeAt(0); reviewQueue.add(cur.id); reviewReveal = false; render()
                }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(Ui.primaryButton(this, "✔ " + L("عرفتها", "Got it")).apply {
                setOnClickListener {
                    val all = Flash.cards(this@MainActivity)
                    all.firstOrNull { it.id == cur.id }?.known = true
                    Flash.saveCards(this@MainActivity, all)
                    reviewQueue.removeAt(0); reviewReveal = false; render()
                }
            }, LinearLayout.LayoutParams(0, -2, 1.3f).apply { marginStart = dp(10) })
            content.addView(r, matchWrap())
        }
    }

    /** "Every half hour", "Every hour", "Every 2 hours"... */
    private fun repeatText(min: Int): String = when {
        min == 30 -> L("كل نص ساعة", "Every 30 min")
        min == 60 -> L("كل ساعة", "Every hour")
        min == 90 -> L("كل ساعة ونص", "Every 1.5 h")
        min == 120 -> L("كل ساعتين", "Every 2 hours")
        min % 60 == 0 -> L("كل ${min / 60} ساعات", "Every ${min / 60} hours")
        else -> L("كل $min دقيقة", "Every $min min")
    }

    private fun weekdayName(d: Int) = when (d) {
        Calendar.SATURDAY -> L("سبت", "Sat"); Calendar.SUNDAY -> L("حد", "Sun"); Calendar.MONDAY -> L("اتنين", "Mon")
        Calendar.TUESDAY -> L("تلات", "Tue"); Calendar.WEDNESDAY -> L("أربع", "Wed"); Calendar.THURSDAY -> L("خميس", "Thu")
        else -> L("جمعة", "Fri")
    }

    private fun appointmentDialog(existing: Appointment?, presetWeekday: Int? = null) {
        var minute = existing?.minute ?: ((Days.nowMinute() / 60 + 1) * 60).coerceAtMost(23 * 60)
        var onceDay = existing?.day ?: viewDay
        val weekdays = existing?.weekdays?.toMutableSet() ?: mutableSetOf(presetWeekday ?: Days.weekday(viewDay))
        var weekly = existing?.weekly ?: (presetWeekday != null)

        val box = column().apply {
            setPadding(dp(22), dp(8), dp(22), dp(4))
            layoutDirection = direction()
        }
        val name = EditText(this).apply {
            hint = L("درس فيزيا، ميتنج، المدرس...", "Physics lesson, meeting...")
            setText(existing?.title ?: "")
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        box.addView(name)

        val timeBtn = label("", 15f, accent).apply { setPadding(0, dp(14), 0, dp(8)) }
        fun showTime() { timeBtn.text = "🕐 " + L("الساعة ", "At ") + Days.timeLabel(minute) }
        showTime()
        timeBtn.setOnClickListener { pickTime(L("وقت المعاد", "Time"), minute) { minute = it; showTime() } }
        box.addView(timeBtn)

        val typeRow = row().apply { setPadding(0, dp(4), 0, dp(4)) }
        var onTypeChange: () -> Unit = {}
        fun paintType() {
            typeRow.removeAllViews()
            typeRow.addView(Ui.chip(this, L("مرة واحدة", "Once"), !weekly) { weekly = false; paintType(); onTypeChange() },
                LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
            typeRow.addView(Ui.chip(this, L("كل أسبوع", "Every week"), weekly) { weekly = true; paintType(); onTypeChange() })
        }
        box.addView(typeRow)

        val dateBtn = label("", 15f, accent).apply { setPadding(0, dp(8), 0, dp(8)) }
        fun showDate() { dateBtn.text = "📅 " + Days.dayLabel(onceDay) }
        showDate()
        dateBtn.setOnClickListener {
            val cal = Days.calendarOf(onceDay)
            DatePickerDialog(this, android.R.style.Theme_DeviceDefault_Dialog_Alert, { _, y, m, d ->
                onceDay = "%04d-%02d-%02d".format(Locale.US, y, m + 1, d); showDate()
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).also { Ui.skinPicker(it) }
        }
        box.addView(dateBtn)

        val daysRow = row()
        val order = listOf(Calendar.SATURDAY, Calendar.SUNDAY, Calendar.MONDAY, Calendar.TUESDAY,
            Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY)
        val dayViews = mutableListOf<TextView>()
        fun paintDays() = dayViews.forEachIndexed { i, v ->
            val on = order[i] in weekdays
            v.setTextColor(if (on) Color.BLACK else white)
            v.background = rounded(if (on) accent else Color.TRANSPARENT, if (on) null else starOff, radius = 16)
        }
        order.forEach { d ->
            val v = label(weekdayName(d), 12f).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(8), 0, dp(8))
                setOnClickListener {
                    if (d in weekdays) { if (weekdays.size > 1) weekdays.remove(d) } else weekdays.add(d)
                    paintDays()
                }
            }
            dayViews.add(v)
            daysRow.addView(v, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(3) })
        }
        paintDays()
        box.addView(daysRow, matchWrap(4))
        fun showType() {
            dateBtn.visibility = if (weekly) View.GONE else View.VISIBLE
            daysRow.visibility = if (weekly) View.VISIBLE else View.GONE
        }

        onTypeChange = { showType() }
        showType()
        paintType()

        var specialOn = existing?.special ?: false
        var remindOn = existing?.remind ?: true
        var beforeMin = existing?.before ?: 30
        var ringOn = existing?.ring ?: true
        val flags = row().apply { setPadding(0, dp(12), 0, 0) }
        val beforeRow = row().apply { setPadding(0, dp(8), 0, 0) }
        fun paintFlags() {
            flags.removeAllViews()
            flags.addView(Ui.chip(this, "⭐ " + L("معاد مميز", "Special"), specialOn) { specialOn = !specialOn; paintFlags() },
                LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
            flags.addView(Ui.chip(this, "🔔 " + L("فكّرني قبلها", "Remind before"), remindOn) { remindOn = !remindOn; paintFlags() },
                LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
            flags.addView(Ui.chip(this, "⏰ " + L("يرن زي المنبه", "Ring like an alarm"), ringOn) { ringOn = !ringOn; paintFlags() })
            beforeRow.removeAllViews()
            beforeRow.visibility = if (remindOn) View.VISIBLE else View.GONE
            listOf(5, 15, 30, 60).forEach { v ->
                beforeRow.addView(Ui.chip(this, if (v == 60) L("ساعة", "1 hour") else L("$v د", "$v min"), beforeMin == v) { beforeMin = v; paintFlags() },
                    LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
            }
        }
        paintFlags()
        box.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(flags) })
        box.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(beforeRow) })

        val builder = Sheet.Builder(this)
            .setTitle(if (existing == null) L("معاد جديد", "New appointment") else L("تعديل المعاد", "Edit appointment"))
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton(L("حفظ", "Save"), null)
            .setNegativeButton(L("إلغاء", "Cancel"), null)
        if (existing != null) builder.setNeutralButton(L("امسح", "Delete"), null)
        val dialog = builder.create()
        dialog.setOnShowListener {
            dialog.getButton(Sheet.BUTTON_NEUTRAL)?.let { del ->
                del.setTextColor(red)
                del.setOnClickListener {
                    if (existing != null) {
                        Trash.add(this, TrashItem(kind = "appt", label = existing.title, data = existing.toJson()))
                        Appointments.cancelAll(this, existing)
                        appts.remove(existing)
                        Appointments.save(this, appts)
                    }
                    dialog.dismiss(); render()
                }
            }
            dialog.getButton(Sheet.BUTTON_POSITIVE).setOnClickListener {
                val n = name.text.toString().trim()
                if (n.isEmpty()) { name.error = L("اكتب اسم المعاد", "Enter a name"); return@setOnClickListener }
                val a = existing ?: Appointment(title = n, minute = minute).also { appts.add(it) }
                a.title = n
                a.minute = minute
                a.special = specialOn
                a.remind = remindOn
                a.before = beforeMin
                a.ring = ringOn
                if (weekly) { a.weekdays = weekdays.toMutableSet(); a.day = null }
                else { a.weekdays = mutableSetOf(); a.day = onceDay }
                Appointments.save(this, appts)
                dialog.dismiss(); render()
            }
        }
        dialog.show()
    }

    // ---------------- Cards ----------------

    private fun artCard(catId: String, wide: Boolean = true): View {
        val c = cat(catId)!!
        val color = Cats.colorOf(c)
        val card = column().apply {
            background = rounded(tinted(color), withAlpha(color, 0.25f), radius = 18)
            clipToOutline = true
            setOnClickListener { go(Screen(CAT, catId)) }
        }
        val pose = AppSettings.prayerPose(this)
        card.addView(ConstellationView(this, if (catId == Cats.PRAYER) "prayer" else "study", pose, color), matchWrap())
        card.setOnLongClickListener { cardMenu(c); true }

        val footer = (if (wide) row() else column()).apply { setPadding(dp(14), 0, dp(14), dp(12)) }
        footer.addView(label(c.displayName(), 16f, color, bold = true), if (wide) LinearLayout.LayoutParams(0, -2, 1f) else LinearLayout.LayoutParams(-2, -2))
        val inCat = tasks.filter { it.day == viewDay && it.catId == catId }
        val left = inCat.count { !it.done }
        val status = if (catId == Cats.PRAYER) {
            val next = inCat.filter { it.fixedKey in Prayer.prayers && !it.done }
                .filter { viewDay != today || it.deadlineMin == null || Days.nowMinute() < it.deadlineMin!! }
                .minByOrNull { it.reminderMin ?: 0 }
            (next?.let { it.displayTitle() + " " + Days.timeLabel(it.reminderMin ?: 0) + " · " } ?: "") +
                L("فاضل $left", "$left left")
        } else {
            val phase = StudyTimer.phase(this)
            val t = if (phase != StudyTimer.IDLE) "⏱ " + L("شغال", "running") + " · "
                    else "⏱ " + Days.minutesLabel(store.studyMinutes(viewDay)) + " · "
            t + L("فاضل $left", "$left left")
        }
        footer.addView(label(status, 12f, sub).apply { if (!wide) maxLines = 2 })
        card.addView(footer)
        return card
    }

    private fun categoryCard(c: Category): View {
        val color = Cats.colorOf(c)
        val card = column().apply {
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = rounded(tinted(color), withAlpha(color, 0.25f), radius = 16)
            minimumHeight = dp(96)
            setOnClickListener { go(Screen(CAT, c.id)) }
            setOnLongClickListener { cardMenu(c); true }
        }
        card.addView(label(c.icon + "  " + c.displayName(), 15f, color, bold = true).apply { maxLines = 1 })
        val inCat = tasks.filter { it.day == viewDay && it.catId == c.id }
        inCat.filter { !it.done }.take(3).forEach {
            card.addView(label("○ " + it.title, 12f, sub).apply { maxLines = 1; setPadding(0, dp(3), 0, 0) })
        }
        val left = inCat.count { !it.done }
        card.addView(label(if (inCat.isEmpty()) L("مفيش مهام", "No tasks") else L("فاضل $left", "$left left"), 11f, color).apply {
            setPadding(0, dp(6), 0, 0)
        })
        return card
    }

    private fun newCategoryCard(): View =
        label("+  " + L("قسم جديد", "New section"), 14f, sub).apply {
            gravity = Gravity.CENTER
            minimumHeight = dp(96)
            background = rounded(Color.TRANSPARENT, starOff, radius = 16, dashed = true)
            setOnClickListener { categoryDialog(null) }
        }

    // ---------------- Section page ----------------

    private fun renderCategory(id: String) {
        val c = cat(id) ?: run { tab(HOME); return }
        val color = Cats.colorOf(c)
        val menu: (() -> Unit)? = when {
            c.id == Cats.PRAYER -> { { posePicker() } }
            !c.fixed -> { { categoryMenu(c) } }
            else -> null
        }
        header((if (c.fixed) "" else c.icon + "  ") + c.displayName(), color, showBack = true, menu = menu)

        if (viewDay != today) content.addView(label(Days.dayLabel(viewDay), 13f, accent).apply { setPadding(0, dp(4), 0, 0) })

        if (c.id == Cats.PRAYER) {
            content.addView(label("📍 " + PrayerTimes.placeName(), 13f, sub).apply { setPadding(0, dp(6), 0, 0) })
            val streak = Prayer.streak(tasks)
            val s = row().apply {
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = rounded(tinted(color, 0.18f), radius = 14)
            }
            val flame = FlameView(this, streak)
            s.addView(flame, LinearLayout.LayoutParams(dp(64), dp(64)).apply { marginEnd = dp(8) })
            val col = column()
            col.addView(label(L("$streak يوم ورا بعض", "$streak days in a row"), 16f, bold = true))
            col.addView(label(L("مصلي الخمس صلوات", "All five prayers"), 12f, sub))
            val nextGoal = when {
                streak < 10 -> 10; streak < 20 -> 20; streak < 40 -> 40
                else -> (streak / 100 + 1) * 100
            }
            col.addView(label(
                if (streak < 40) L("الشعلة هتنوّر أكتر عند $nextGoal يوم", "Brighter at $nextGoal days")
                else L("لونها هيتغير عند $nextGoal يوم", "New color at $nextGoal days"),
                11f, gold).apply { setPadding(0, dp(3), 0, 0) })
            s.addView(col)
            content.addView(s, matchWrap(10))
        } else {
            val dl = c.deadlineMin
            content.addView(label(
                if (dl == null) L("حدد ديدلاين للقسم", "Set a section deadline") else L("ديدلاين القسم ", "Section deadline ") + Days.timeLabel(dl),
                13f, if (dl == null) accent else sub
            ).apply {
                setPadding(0, dp(6), 0, 0)
                setOnClickListener { categoryDeadline(c) }
            })
        }

        if (c.id == Cats.STUDY) timerCard(color)
        if (c.id == Cats.STUDY) studyExtrasRow()

        content.addView(label("+  " + L("مهمة جديدة", "New task"), 15f, color).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(13), dp(12), dp(13))
            background = rounded(cardColor())
            setOnClickListener { newTaskDialog(c.id) }
        }, matchWrap(12))

        val list = tasks.filter { it.day == viewDay && it.catId == c.id }.let { l ->
            if (c.id == Cats.PRAYER) l.sortedWith(compareBy<Task>({ it.fixedKey == null }, { it.reminderMin ?: it.deadlineMin ?: 9999 }))
            else l.sortedWith(taskOrder())
        }
        if (list.isEmpty()) {
            content.addView(label(L("مفيش مهام", "No tasks"), 14f, sub).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(24), 0, 0)
            }, matchWrap())
        }
        list.forEach { content.addView(taskRow(it), matchWrap(8)) }
    }

    private var dayNoteField: EditText? = null
    private var dayNoteDay: String? = null

    private fun commitDayNote() {
        val f = dayNoteField ?: return
        val d = dayNoteDay ?: return
        dayNoteField = null; dayNoteDay = null
        val text = f.text.toString()
        if (text != store.dayNote(d)) store.setDayNote(d, text)
    }

    private fun renderToday() {
        header(Days.dayLabel(viewDay), showBack = true)
        val dayTasks = tasks.filter { it.day == viewDay }
        if (viewDay < today && dayTasks.isNotEmpty()) {
            val done = dayTasks.count { it.done }
            content.addView(label(L("خلصت $done من ${dayTasks.size} مهمة في اليوم ده", "You finished $done of ${dayTasks.size} tasks that day"), 14f,
                if (done == dayTasks.size) green else gold).apply { setPadding(0, dp(6), 0, 0) })
        }

        sectionTitle("📝 " + L("ملاحظات اليوم", "Notes for the day"))
        val note = EditText(this).apply {
            setText(store.dayNote(viewDay))
            hint = L("حصل إيه النهارده؟ عايز تفتكر إيه؟", "What happened? Anything to remember?")
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(white); setHintTextColor(sub)
            minLines = 3
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = rounded(cardColor())
        }
        ListContinuer.attach(note)
        dayNoteField = note; dayNoteDay = viewDay
        content.addView(note, matchWrap())

        // Notes written inside that day's tasks
        val taskNotes = dayTasks.filter { it.note.isNotBlank() }
        if (taskNotes.isNotEmpty()) {
            sectionTitle(L("ملاحظات المهام", "Task notes"))
            taskNotes.forEach { t ->
                val c = column().apply {
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    background = rounded(cardColor())
                    setOnClickListener { go(Screen(TASK, t.id)) }
                }
                c.addView(label(t.displayTitle(), 14f, bold = true))
                c.addView(label(t.note, 13f, sub).apply { maxLines = 4 })
                content.addView(c, matchWrap(6))
            }
        }
        sectionTitle(L("المهام", "Tasks"))
        if (dayTasks.isEmpty()) {
            content.addView(label(L("مفيش مهام", "No tasks"), 14f, sub).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(24), 0, 0)
            }, matchWrap())
        }
        val order = listOfNotNull(cat(Cats.PRAYER), cat(Cats.STUDY)) + cats.filter { !it.fixed }.sortedBy { it.order }
        for (c in order) {
            val inCat = dayTasks.filter { it.catId == c.id }
                .sortedWith(taskOrder())
            if (inCat.isEmpty()) continue
            content.addView(label((if (c.fixed) "" else c.icon + "  ") + c.displayName(), 14f, Cats.colorOf(c), bold = true).apply {
                setPadding(dp(4), dp(16), dp(4), dp(4))
            })
            inCat.forEach { content.addView(taskRow(it), matchWrap(8)) }
        }
    }

    private fun taskRow(t: Task): View {
        val late = store.isLate(t, cats)
        val outer = row()

        if (t.fixedKey == null) {
            outer.addView(label("★", 20f, if (t.important) gold else starOff).apply {
                gravity = Gravity.CENTER
                contentDescription = L("مهمة", "Important")
                setOnClickListener { v ->
                    t.important = !t.important
                    if (t.important) glow(v, "★", gold)
                    save(); render()
                }
            }, LinearLayout.LayoutParams(dp(32), dp(44)))
        }

        val card = row().apply {
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = rounded(if (late) Color.argb(230, 60, 30, 30) else cardColor(), if (late) red else null)
            setOnClickListener { go(Screen(TASK, t.id)) }
        }
        card.addView(checkBox(t.done) { toggle(t) })

        val middle = column().apply { setPadding(dp(12), 0, 0, 0) }
        middle.addView(label(t.displayTitle(), 15f, when { late -> red; t.done -> sub; else -> white }).apply {
            if (t.done) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
        })
        val info = mutableListOf<String>()
        t.reminderMin?.let { info.add((if (t.alarm) "🔔 " else "⏰ ") + Days.timeLabel(it)) }
        if (t.fixedKey == null) t.deadlineMin?.let { info.add(L("ديدلاين ", "Due ") + Days.timeLabel(it)) }
        when (t.repeat) {
            Repeat.DAILY -> info.add(L("كل يوم", "Daily"))
            Repeat.WEEKLY -> info.add(L("كل أسبوع", "Weekly"))
            Repeat.NONE -> {}
        }
        if (t.subs.isNotEmpty()) info.add("☑ ${t.subs.count { it.done }}/${t.subs.size}")
        if (t.note.isNotBlank()) info.add("📝")
        if (late) info.add(L("متنفذتش", "Not done"))
        if (info.isNotEmpty()) middle.addView(label(info.joinToString(" · "), 12f, if (late) red else sub))
        if (t.subs.isNotEmpty()) middle.addView(stepsBar(t, accent), LinearLayout.LayoutParams(-1, dp(4)).apply { topMargin = dp(6) })
        card.addView(middle, LinearLayout.LayoutParams(0, -2, 1f))

        // Bell: tasks with a time can ring like an alarm clock.
        if (t.fixedKey == null && t.reminderMin != null && !t.done) {
            val bellOn = Color.parseColor("#FFB74D")
            card.addView(label("🔔", 18f).apply {
                gravity = Gravity.CENTER
                alpha = if (t.alarm) 1f else 0.3f
                contentDescription = L("يرن زي المنبه", "Ring like an alarm")
                setOnClickListener { v ->
                    t.alarm = !t.alarm
                    if (t.alarm) glow(v, "🔔", bellOn)
                    save(); Reminders.schedule(this@MainActivity, t); render()
                }
            }, LinearLayout.LayoutParams(dp(36), dp(36)))
        }

        outer.addView(card, LinearLayout.LayoutParams(0, -2, 1f))
        return outer
    }

    /** Thin progress bar for a task's steps; only shown when the task has steps. */
    private fun stepsBar(t: Task, color: Int) = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 100
        progress = if (t.subs.isEmpty()) 0 else t.subs.count { it.done } * 100 / t.subs.size
        progressTintList = android.content.res.ColorStateList.valueOf(color)
        progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.argb(50, 255, 255, 255))
    }

    private fun toggle(t: Task) {
        t.done = !t.done
        if (t.done) Reminders.cancel(this, t) else Reminders.schedule(this, t)
        save(); render()
        val sectionDone = t.done && tasks.filter { it.day == t.day && it.catId == t.catId }.all { it.done }
        if (sectionDone) cheer() else maybeAskEndOfDay()
    }

    /**
     * Makes an icon light up from the inside out: a soft light spreads from its center
     * and a ring grows outward, while a copy of the icon pops on top.
     */
    private fun glow(anchor: View, glyph: String, color: Int) {
        val at = IntArray(2); anchor.getLocationInWindow(at)
        val base = IntArray(2); rootFrame.getLocationInWindow(base)
        val cx = at[0] - base[0] + anchor.width / 2
        val cy = at[1] - base[1] + anchor.height / 2
        val size = dp(120)

        fun place(v: View, w: Int) = FrameLayout.LayoutParams(w, w).apply {
            leftMargin = cx - w / 2; topMargin = cy - w / 2
        }

        val light = View(this).apply {
            background = GradientDrawable().apply {
                gradientType = GradientDrawable.RADIAL_GRADIENT
                gradientRadius = size / 2f
                colors = intArrayOf(withAlpha(color, 0.75f), withAlpha(color, 0.25f), Color.TRANSPARENT)
            }
            scaleX = 0.15f; scaleY = 0.15f; alpha = 1f
        }
        val ring = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(dp(2), color)
            }
            scaleX = 0.2f; scaleY = 0.2f
        }
        val icon = label(glyph, 22f, color).apply { gravity = Gravity.CENTER }

        rootFrame.addView(light, place(light, size))
        rootFrame.addView(ring, place(ring, size))
        rootFrame.addView(icon, place(icon, dp(44)))

        light.animate().scaleX(1f).scaleY(1f).alpha(0f).setDuration(650).withEndAction { rootFrame.removeView(light) }.start()
        ring.animate().scaleX(1f).scaleY(1f).alpha(0f).setDuration(700).withEndAction { rootFrame.removeView(ring) }.start()
        icon.animate().scaleX(1.7f).scaleY(1.7f).setDuration(180).withEndAction {
            icon.animate().scaleX(1f).scaleY(1f).alpha(0f).setDuration(380).withEndAction { rootFrame.removeView(icon) }.start()
        }.start()
    }

    /** A small, short "well done" in the middle of the screen when a whole section is finished. */
    private fun cheer() {
        val words = if (Lang.isArabic) listOf("عاش 💪", "جامد 👏", "عاش يا بطل ✨", "تمام كده 👌")
                    else listOf("Nice 💪", "Well done 👏", "Great ✨")
        val v = label(words.random(), 26f, white, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(16), dp(28), dp(16))
            background = rounded(Color.argb(235, 32, 33, 36), radius = 24)
            alpha = 0f; scaleX = 0.85f; scaleY = 0.85f
        }
        rootFrame.addView(v, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        v.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).withEndAction {
            v.animate().alpha(0f).setStartDelay(1100).setDuration(350).withEndAction {
                rootFrame.removeView(v)
                maybeAskEndOfDay()
            }.start()
        }.start()
    }

    // ---------------- Study timer ----------------

    private fun clock(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        return "%d:%02d:%02d".format(Locale.US, total / 3600, (total % 3600) / 60, total % 60)
    }

    private fun updateTimerLabel() {
        val l = timerLabel ?: return
        val phase = StudyTimer.phase(this)
        l.text = if (phase == StudyTimer.IDLE) clock(StudyTimer.studyMin(this) * 60_000L)
                 else clock(StudyTimer.remainingMs(this))
    }

    private fun timerCard(color: Int) {
        val phase = StudyTimer.phase(this)
        shownTimerPhase = phase + StudyTimer.isPaused(this)
        val card = column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = rounded(tinted(color, 0.14f), radius = 18)
        }
        card.addView(label(when (phase) {
            StudyTimer.STUDY -> L("مذاكرة", "Studying") + StudyTimer.subject(this).let { if (it.isBlank()) "" else " · $it" } +
                StudyTimer.taskTitle(this).let { if (it.isBlank()) "" else " · $it" }
            StudyTimer.BREAK -> L("راحة ☕", "Break ☕")
            else -> L("مؤقت المذاكرة", "Study timer")
        }, 14f, sub).apply { gravity = Gravity.CENTER })

        val circle = label("", 30f, white, bold = true).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(dp(5), if (phase == StudyTimer.BREAK) gold else color)
            }
        }
        timerLabel = circle
        updateTimerLabel()
        card.addView(circle, LinearLayout.LayoutParams(dp(170), dp(170)).apply { topMargin = dp(10); bottomMargin = dp(10) })
        card.addView(label(L("ذاكرت النهارده ", "Studied today ") + Days.minutesLabel(store.studyMinutes(today)), 13f, sub))
        AppSettings.studyGoal(this).takeIf { it > 0 }?.let { g ->
            card.addView(label("🎯 " + L("هدف الأسبوع: ${Days.minutesLabel(weekStudyMinutes())} من $g ساعة", "Week goal: ${Days.minutesLabel(weekStudyMinutes())} of $g h"), 12f, accent))
        }

        if (phase == StudyTimer.IDLE) {
            val subj = StudyTimer.subject(this)
            card.addView(label("📚 " + (if (subj.isBlank()) L("اختار المادة", "Choose the subject") else L("المادة: ", "Subject: ") + subj) + "  ✎", 14f, accent).apply {
                gravity = Gravity.CENTER
                setPadding(dp(14), dp(8), dp(14), dp(8))
                background = rounded(Color.TRANSPARENT, withAlpha(color, 0.5f), radius = 18)
                setOnClickListener { subjectPicker() }
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(10) })
            card.addView(slider(L("وقت المذاكرة", "Study time"), StudyTimer.studyMin(this), StudyTimer.MAX_STUDY) {
                StudyTimer.setStudyMin(this, it); updateTimerLabel()
            }, matchWrap(14))
            card.addView(slider(L("وقت الراحة", "Break time"), StudyTimer.breakMin(this), StudyTimer.MAX_BREAK) {
                StudyTimer.setBreakMin(this, it)
            }, matchWrap(8))
            val tName = if (AppSettings.timerSound(this) == AppSettings.DEFAULT) L("زي المنبه العادي", "Same as alarm")
                else AppSettings.soundName(this, AppSettings.timerSound(this), true)
            card.addView(label("🔔 " + L("صوت منبه المذاكرة: ", "Study alarm sound: ") + tName + "  ✎", 14f, accent).apply {
                gravity = Gravity.CENTER
                setPadding(dp(14), dp(8), dp(14), dp(8))
                background = rounded(Color.TRANSPARENT, withAlpha(color, 0.5f), radius = 18)
                setOnClickListener { timerSoundMenu() }
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(10); gravity = Gravity.CENTER_HORIZONTAL })
        }

        fun timerButton(text: String, fill: Int, onTap: () -> Unit) = label(text, 16f, Color.BLACK, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = rounded(fill, radius = 40)
            setOnClickListener { onTap(); render() }
        }
        if (phase == StudyTimer.IDLE) {
            card.addView(timerButton("▶  " + L("ابدأ", "Start"), accent) { StudyTimer.start(this@MainActivity) }, matchWrap(14))
            card.addView(label("🎯 " + L("ابدأ بوضع التركيز", "Start in focus mode"), 14f, white).apply {
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(11), dp(12), dp(11))
                background = Ui.shape(Color.TRANSPARENT, Color.argb(110, 154, 160, 166), Ui.pill(this@MainActivity), 1.5f)
                setOnClickListener { StudyTimer.start(this@MainActivity); focusMode() }
            }, matchWrap(8))
        } else {
            val paused = StudyTimer.isPaused(this)
            if (paused) card.addView(label("⏸ " + L("متوقف مؤقتاً", "Paused"), 13f, gold).apply { gravity = Gravity.CENTER }, matchWrap(8))
            val btns = row()
            btns.addView(
                if (paused) timerButton("▶  " + L("كمّل", "Resume"), accent) { StudyTimer.resume(this@MainActivity) }
                else timerButton("⏸  " + L("إيقاف مؤقت", "Pause"), gold) { StudyTimer.pause(this@MainActivity) },
                LinearLayout.LayoutParams(0, -2, 1f)
            )
            btns.addView(timerButton("■  " + L("إنهاء", "End"), red) { StudyTimer.stop(this@MainActivity) },
                LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(10) })
            card.addView(btns, matchWrap(14))
            card.addView(label("🎯 " + L("وضع التركيز", "Focus mode"), 14f, white).apply {
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(11), dp(12), dp(11))
                background = Ui.shape(Color.TRANSPARENT, Color.argb(110, 154, 160, 166), Ui.pill(this@MainActivity), 1.5f)
                setOnClickListener { focusMode() }
            }, matchWrap(8))
        }
        content.addView(card, matchWrap(12))
    }

    /** Focus mode: its own landscape screen with a flip clock (FocusActivity). */
    private fun focusMode() {
        startActivity(Intent(this, FocusActivity::class.java))
    }

    /** Slider in 5-minute steps from 5 up to max. */
    private fun slider(title: String, value: Int, max: Int, onChange: (Int) -> Unit): View {
        val box = column()
        val top = row()
        top.addView(label(title, 13f, sub), LinearLayout.LayoutParams(0, -2, 1f))
        val valueLabel = label(Days.minutesLabel(value), 13f, white)
        top.addView(valueLabel)
        box.addView(top)
        box.addView(SeekBar(this).apply {
            this.max = (max - 5) / 5
            progress = (value - 5) / 5
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = 5 + p * 5
                    valueLabel.text = Days.minutesLabel(v)
                    onChange(v)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }, matchWrap(2))
        return box
    }

    // ---------------- Task page ----------------

    private fun commitTaskEdits() {
        commitNoteEdits()
        commitDayNote()
        val t = editingTask ?: return
        var changed = false
        editTitle?.text?.toString()?.trim()?.let { if (it.isNotEmpty() && it != t.title) { t.title = it; changed = true } }
        editNote?.text?.toString()?.let { if (it != t.note) { t.note = it; changed = true } }
        editingTask = null; editTitle = null; editNote = null
        if (changed) { save(); Reminders.schedule(this, t) }
    }

    private fun renderTask(id: String) {
        val t = tasks.firstOrNull { it.id == id } ?: run { stack.removeAt(stack.size - 1); render(); return }
        val c = cat(t.catId)
        val color = c?.let { Cats.colorOf(it) } ?: accent
        val fixed = t.fixedKey != null
        header(c?.displayName() ?: "", color, showBack = true)

        if (fixed) {
            content.addView(label(t.displayTitle(), 22f, bold = true).apply { setPadding(0, dp(14), 0, 0) })
        } else {
            val title = EditText(this).apply {
                setText(t.title)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
                setTextColor(white)
                setTypeface(typeface, Typeface.BOLD)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                background = null
                setPadding(0, dp(12), 0, dp(4))
            }
            editTitle = title
            content.addView(title, matchWrap())
        }
        editingTask = t

        val doneRow = row().apply {
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = rounded(cardColor())
            setOnClickListener { toggle(t) }
        }
        doneRow.addView(checkBox(t.done) { toggle(t) })
        doneRow.addView(label(if (t.done) L("اتنفذت ✔", "Done ✔") else L("لسه متنفذتش", "Not done yet"), 15f, if (t.done) green else white).apply {
            setPadding(dp(12), 0, dp(12), 0)
        })
        if (store.isLate(t, cats)) doneRow.addView(label(L("فات معادها", "Overdue"), 13f, red))
        content.addView(doneRow, matchWrap(10))

        sectionTitle(L("المعاد", "Timing"))
        if (fixed) {
            t.reminderMin?.let { optionRow(L("الوقت", "Time"), Days.timeLabel(it)) {} }
            t.deadlineMin?.let { optionRow(L("لحد", "Until"), Days.timeLabel(it)) {} }
        } else {
            fun open(field: String) { draftFor = null; go(Screen(EDIT, "${t.id}|$field")) }
            optionRow(if (t.alarm) "🔔 " + L("منبه", "Alarm") else "⏰ " + L("تذكير", "Reminder"),
                t.reminderMin?.let { Days.timeLabel(it) + if (t.alarm) " · " + L("بيرن", "rings") else "" } ?: L("من غير وقت", "None")) { open("time") }
            optionRow("⏳ " + L("الديدلاين", "Deadline"),
                t.deadlineMin?.let { L("خاص ", "Own ") + Days.timeLabel(it) } ?: L("زي القسم واليوم", "Same as section/day")) { open("deadline") }
            optionRow("🔁 " + L("تتكرر", "Repeat"), repeatName(t.repeat)) { open("repeat") }
        }

        // Steps
        sectionTitle(if (t.subs.isEmpty()) L("خطوات", "Steps") else L("خطوات · ${t.subs.count { it.done }} من ${t.subs.size}", "Steps · ${t.subs.count { it.done }} of ${t.subs.size}"))
        val steps = column().apply {
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = rounded(cardColor())
        }
        if (t.subs.isNotEmpty()) steps.addView(stepsBar(t, color), LinearLayout.LayoutParams(-1, dp(6)).apply { topMargin = dp(6); bottomMargin = dp(4) })
        t.subs.forEachIndexed { i, s ->
            val r = row().apply { setPadding(0, dp(6), 0, dp(6)) }
            r.addView(checkBox(s.done, color) { s.done = !s.done; save(); render() })
            r.addView(label(s.text, 14f, if (s.done) sub else white).apply {
                setPadding(dp(10), 0, dp(10), 0)
                if (s.done) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            }, LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(label("✕", 15f, sub).apply {
                setPadding(dp(8), dp(4), dp(4), dp(4))
                contentDescription = L("امسح الخطوة", "Delete step")
                setOnClickListener { t.subs.removeAt(i); save(); render() }
            })
            steps.addView(r)
        }
        val addRow = row()
        val stepInput = EditText(this).apply {
            hint = L("خطوة جديدة", "New step")
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(white)
            setHintTextColor(sub)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            background = null
        }
        addRow.addView(stepInput, LinearLayout.LayoutParams(0, -2, 1f))
        addRow.addView(label("+", 22f, color, bold = true).apply {
            setPadding(dp(12), 0, dp(4), 0)
            contentDescription = L("ضيف خطوة", "Add step")
            setOnClickListener {
                val text = stepInput.text.toString().trim()
                if (text.isNotEmpty()) { t.subs.add(SubTask(text)); save(); render() }
            }
        })
        steps.addView(addRow)
        content.addView(steps, matchWrap())

        // Note
        sectionTitle(L("ملاحظة", "Note"))
        val note = EditText(this).apply {
            setText(t.note)
            hint = L("اكتب أي تفاصيل هنا", "Write any details here")
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(white)
            setHintTextColor(sub)
            minLines = 3
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = rounded(cardColor())
        }
        editNote = note
        ListContinuer.attach(note)
        content.addView(note, matchWrap())

        if (t.catId == Cats.STUDY && !t.done) {
            content.addView(label("▶  " + L("ابدأ مؤقت المذاكرة", "Start study timer"), 15f, Color.BLACK, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(13), dp(12), dp(13))
                background = rounded(accent, radius = 40)
                setOnClickListener {
                    commitTaskEdits()
                    StudyTimer.start(this@MainActivity, t.title)
                    stack.removeAt(stack.size - 1)
                    if (screen.kind != CAT || screen.arg != Cats.STUDY) stack.add(Screen(CAT, Cats.STUDY))
                    render(); scroll.scrollTo(0, 0)
                }
            }, matchWrap(16))
        }

        if (!fixed) {
            content.addView(label(L("امسح المهمة", "Delete task"), 14f, red).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(18), 0, dp(8))
                setOnClickListener { confirmDelete(t) }
            }, matchWrap(8))
        }
    }

    private fun repeatName(r: Repeat) = when (r) {
        Repeat.NONE -> L("لأ", "No"); Repeat.DAILY -> L("كل يوم", "Daily"); Repeat.WEEKLY -> L("كل أسبوع", "Weekly")
    }

    // ---------------- One task setting, as its own page ----------------

    // Changes on the setting page stay here until "Save".
    private var draftFor: String? = null
    private var draftTime: Int? = null
    private var draftAlarm = false
    private var draftDeadline: Int? = null
    private var draftRepeat = Repeat.NONE
    private var tappedIcon: View? = null

    private fun choiceCard(icon: String, title: String, subtitle: String?, selected: Boolean, color: Int, onTap: () -> Unit): View {
        val r = row().apply {
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = rounded(if (selected) Ui.LIME else cardColor(), null, radius = 24)
        }
        val iconView = label(icon, 22f).apply { setPadding(0, 0, dp(14), 0) }
        r.setOnClickListener { tappedIcon = iconView; onTap() }
        r.addView(iconView)
        val col = column()
        col.addView(label(title, 16f, if (selected) Color.BLACK else white, bold = selected))
        if (subtitle != null) col.addView(label(subtitle, 12f, if (selected) Color.argb(200, 0, 0, 0) else sub))
        r.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        r.addView(label(if (selected) "●" else "○", 18f, if (selected) Color.BLACK else sub))
        return r
    }

    /** Inline time picker: the same three wheels as the alarm sheet (Hour / Minute / AM-PM). */
    private fun timePickerView(initial: Int, onChange: (Int) -> Unit): View {
        val h24 = initial / 60
        val hourW = WheelView(this, (1..12).map { it.toString() }, true, (if (h24 % 12 == 0) 12 else h24 % 12) - 1)
        val minW = WheelView(this, (0..59).map { "%02d".format(it) }, true, initial % 60)
        val apW = WheelView(this, listOf("AM", "PM"), false, if (h24 >= 12) 1 else 0)
        fun report() { onChange(((hourW.selected() + 1) % 12 + if (apW.selected() == 1) 12 else 0) * 60 + minW.selected()) }
        listOf(hourW, minW, apW).forEach { it.onSettled = { report() } }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(cardColor(), radius = 18)
            setPadding(dp(8), dp(6), dp(8), dp(6))
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        listOf(hourW, minW, apW).forEach { box.addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
        return box
    }

    private fun renderEditor(arg: String) {
        val (id, field) = arg.split("|").let { it[0] to it.getOrElse(1) { "time" } }
        val t = tasks.firstOrNull { it.id == id } ?: run { stack.removeAt(stack.size - 1); render(); return }
        val color = cat(t.catId)?.let { Cats.colorOf(it) } ?: accent
        if (draftFor != arg) {
            draftFor = arg
            draftTime = t.reminderMin; draftAlarm = t.alarm; draftDeadline = t.deadlineMin; draftRepeat = t.repeat
        }

        header(when (field) {
            "deadline" -> L("الديدلاين", "Deadline")
            "repeat" -> L("التكرار", "Repeat")
            else -> L("المعاد والتنبيه", "Time and alert")
        }, showBack = true)
        content.addView(label(t.displayTitle(), 14f, sub).apply { setPadding(0, dp(4), 0, dp(8)) })

        val defaultTime = ((Days.nowMinute() / 60 + 1) * 60).coerceAtMost(23 * 60)
        when (field) {
            "time" -> {
                content.addView(choiceCard("🚫", L("من غير وقت", "No time"), L("مش هيوصلك تنبيه", "No notification"),
                    draftTime == null, color) { draftTime = null; draftAlarm = false; render() }, matchWrap(6))
                content.addView(choiceCard("⏰", L("في وقت محدد", "At a set time"), draftTime?.let { Days.timeLabel(it) },
                    draftTime != null, color) { if (draftTime == null) draftTime = defaultTime; render() }, matchWrap(8))
                if (draftTime != null) {
                    content.addView(timePickerView(draftTime!!) { draftTime = it }, matchWrap(12))
                    sectionTitle(L("نوع التنبيه", "Alert type"))
                    content.addView(choiceCard("🔕", L("إشعار عادي", "Notification"), L("رسالة تشجيعية بصوت التذكير", "With the reminder sound"),
                        !draftAlarm, color) { draftAlarm = false; render() }, matchWrap(6))
                    val bellColor = Color.parseColor("#FFB74D")
                    content.addView(choiceCard("🔔", L("يرن زي المنبه", "Ring like an alarm"), L("صفحة كاملة لحد ما توقفه", "Full screen until you stop it"),
                        draftAlarm, bellColor) {
                        if (!draftAlarm) {
                            draftAlarm = true
                            tappedIcon?.let { glow(it, "🔔", bellColor) }
                        }
                        render()
                    }, matchWrap(6))
                }
            }
            "deadline" -> {
                val inherited = store.effectiveDeadline(Task(title = "", day = t.day, catId = t.catId), cats)
                content.addView(choiceCard("📅", L("زي القسم واليوم", "Same as section/day"),
                    inherited?.let { L("لحد ", "Until ") + Days.timeLabel(it) } ?: L("مفيش ديدلاين متحدد", "No deadline set"),
                    draftDeadline == null, color) { draftDeadline = null; render() }, matchWrap(6))
                content.addView(choiceCard("⏳", L("ديدلاين خاص بالمهمة دي", "Own deadline"), draftDeadline?.let { Days.timeLabel(it) },
                    draftDeadline != null, color) { if (draftDeadline == null) draftDeadline = inherited ?: defaultTime; render() }, matchWrap(8))
                if (draftDeadline != null) content.addView(timePickerView(draftDeadline!!) { draftDeadline = it }, matchWrap(12))
            }
            else -> {
                listOf(
                    Triple(Repeat.NONE, "1️⃣", L("مرة واحدة بس", "Just once")),
                    Triple(Repeat.DAILY, "🔁", L("كل يوم", "Every day")),
                    Triple(Repeat.WEEKLY, "📆", L("كل أسبوع في نفس اليوم", "Every week, same day"))
                ).forEach { (r, icon, name) ->
                    content.addView(choiceCard(icon, name, null, draftRepeat == r, color) { draftRepeat = r; render() }, matchWrap(6))
                }
            }
        }

        // Clear save button
        content.addView(label("✔  " + L("حفظ", "Save"), 17f, Color.BLACK, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(15), dp(12), dp(15))
            background = rounded(accent, radius = 40)
            setOnClickListener {
                when (field) {
                    "time" -> { t.reminderMin = draftTime; t.alarm = draftAlarm && draftTime != null }
                    "deadline" -> t.deadlineMin = draftDeadline
                    else -> t.repeat = draftRepeat
                }
                save(); Reminders.schedule(this@MainActivity, t)
                draftFor = null
                Toast.makeText(this@MainActivity, L("اتحفظ ✔", "Saved ✔"), Toast.LENGTH_SHORT).show()
                back()
            }
        }, matchWrap(22))
        content.addView(Ui.secondaryButton(this, L("إلغاء", "Cancel")).apply {
            setOnClickListener { draftFor = null; back() }
        }, matchWrap(10))
    }

    // ---------------- Stats ----------------

    /** Minutes studied in the last 7 days (today included). */
    private fun weekStudyMinutes(): Int = (0..6).sumOf { store.studyMinutes(Days.offset(today, -it)) }

    private fun goalCard(): View? {
        val goal = AppSettings.studyGoal(this)
        if (goal <= 0) return null
        val mins = weekStudyMinutes()
        val pct = (mins * 100 / (goal * 60)).coerceIn(0, 100)
        val box = column().apply {
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = rounded(cardColor())
        }
        val top = row()
        top.addView(label("🎯 " + L("هدف المذاكرة الأسبوعي", "Weekly study goal"), 15f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(label("$pct%", 14f, if (pct >= 100) green else accent, bold = true))
        box.addView(top)
        box.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; progress = pct }, matchWrap(8))
        val left = goal * 60 - mins
        box.addView(label(
            if (left <= 0) L("حققت هدفك! 🎉 ذاكرت ${Days.minutesLabel(mins)}", "Goal reached! 🎉 ${Days.minutesLabel(mins)}")
            else L("ذاكرت ${Days.minutesLabel(mins)} من ${goal} ساعة، فاضل ${Days.minutesLabel(left)}",
                   "${Days.minutesLabel(mins)} of $goal h, ${Days.minutesLabel(left)} to go"), 12f, sub).apply { setPadding(0, dp(6), 0, 0) })
        return box
    }

    /** Pick what you're studying: the minutes then count for that subject. */
    private fun subjectPicker() {
        val list = StudyTimer.knownSubjects(this)
        val cur = StudyTimer.subject(this)
        val items = mutableListOf<String>()
        list.forEach { items.add((if (it == cur) "✔  " else "") + it) }
        items.add("+ " + L("مادة جديدة", "New subject"))
        items.add("— " + L("من غير مادة", "No subject"))
        Sheet.Builder(this)
            .setTitle("📚 " + L("بتذاكر إيه؟", "What are you studying?"))
            .setItems(items.toTypedArray()) { _, w ->
                when {
                    w < list.size -> { StudyTimer.setSubject(this, list[w]); render() }
                    w == list.size -> {
                        val input = EditText(this).apply {
                            hint = L("اسم المادة", "Subject name"); setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                        }
                        val box = column().apply { setPadding(dp(22), dp(8), dp(22), dp(4)); addView(input) }
                        val dlg = Sheet.Builder(this).setTitle(L("مادة جديدة", "New subject")).setView(box)
                            .setPositiveButton(L("حفظ", "Save"), null).setNegativeButton(L("إلغاء", "Cancel"), null).create()
                        dlg.setOnShowListener {
                            dlg.getButton(Sheet.BUTTON_POSITIVE).setOnClickListener {
                                val n = input.text.toString().trim()
                                if (n.isEmpty()) { input.error = L("اكتب الاسم", "Enter a name"); return@setOnClickListener }
                                StudyTimer.addSubject(this, n); StudyTimer.setSubject(this, n)
                                dlg.dismiss(); render()
                            }
                        }
                        dlg.show()
                    }
                    else -> { StudyTimer.setSubject(this, ""); render() }
                }
            }.show()
    }

    private fun goalPicker() {
        val opts = listOf(0, 5, 10, 15, 20, 25, 30, 40)
        val cur = AppSettings.studyGoal(this)
        Sheet.Builder(this)
            .setTitle(L("هدف المذاكرة في الأسبوع", "Weekly study goal"))
            .setItems(opts.map { (if (it == cur) "✔  " else "") + if (it == 0) L("من غير هدف", "No goal") else L("$it ساعة", "$it hours") }.toTypedArray()) { _, w ->
                AppSettings.setStudyGoal(this, opts[w]); render()
            }.show()
    }

    /** Home card: ask how you feel today, then show a line to match. Tap the faces again to change it. */
    private fun moodCard() {
        val cur = Mood.get(this, today)
        val tint = when (cur) { 3 -> green; 2 -> gold; 1 -> Color.parseColor("#7DD3FC"); else -> null }
        val card = column().apply {
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = rounded(cardColor(), tint, radius = 18)
        }
        val r = row()
        r.addView(label(if (cur == 0) L("إزاي مزاجك النهارده؟", "How do you feel today?") else Mood.greeting(cur), 14f, bold = cur == 0),
            LinearLayout.LayoutParams(0, -2, 1f))
        for ((v, face) in Mood.faces) {
            r.addView(TextView(this).apply {
                text = face
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
                gravity = Gravity.CENTER
                alpha = if (cur == 0 || cur == v) 1f else 0.35f
                setPadding(dp(8), dp(2), dp(8), dp(2))
                setOnClickListener { Mood.set(this@MainActivity, today, v); render() }
            })
        }
        card.addView(r)
        content.addView(card, matchWrap(8))
    }

    /** Stats: one face per day for the last 30 days. */
    private fun moodMonth() {
        val days = (29 downTo 0).map { Days.offset(today, -it) }
        if (days.all { Mood.get(this, it) == 0 }) return
        sectionTitle(L("مزاجك آخر ٣٠ يوم", "Your mood, last 30 days"))
        val card = column().apply {
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = rounded(cardColor(), radius = 18)
        }
        for (week in days.chunked(10)) {
            val r = row().apply { gravity = Gravity.CENTER }
            for (d in week) {
                val m = Mood.get(this, d)
                r.addView(TextView(this).apply {
                    text = if (m == 0) "·" else Mood.faces[m]
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (m == 0) 18f else 20f)
                    setTextColor(starOff)
                    gravity = Gravity.CENTER
                }, LinearLayout.LayoutParams(0, dp(34), 1f))
            }
            card.addView(r)
        }
        val good = days.count { Mood.get(this, it) == 3 }
        val low = days.count { Mood.get(this, it) == 1 }
        card.addView(label("😊 $good   😔 $low", 12f, sub).apply { setPadding(dp(4), dp(6), 0, 0) })
        content.addView(card, matchWrap(4))
    }

    private fun renderStats() {
        header(L("الإحصائيات", "Stats"))
        val days = (6 downTo 0).map { Days.offset(today, -it) }

        goalCard()?.let { content.addView(it, matchWrap(8)) }
        moodMonth()
        // Weekly summary: tiles, then a bar for each day of studying and of prayers.
        val weekT = tasks.filter { it.day in days }
        val studyMins = days.map { store.studyMinutes(it) }
        val prayed = weekT.count { it.fixedKey in Prayer.prayers && it.done }
        val doneAll = weekT.count { it.fixedKey == null && it.done }
        sectionTitle(L("ملخص الأسبوع", "Week summary"))
        val tiles = row()
        fun tile(icon: String, big: String, small: String) = column().apply {
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(14), dp(8), dp(14))
            background = rounded(cardColor())
            addView(label(icon, 20f).apply { gravity = Gravity.CENTER })
            addView(label(big, 20f, accent, bold = true).apply { gravity = Gravity.CENTER })
            addView(label(small, 11f, sub).apply { gravity = Gravity.CENTER })
        }
        tiles.addView(tile("📚", Days.minutesLabel(studyMins.sum()), L("مذاكرة", "Studied")), LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        tiles.addView(tile("✅", "$doneAll", L("مهمة خلصت", "Tasks done")), LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        tiles.addView(tile("🕌", "$prayed/35", L("صلاة", "Prayers")), LinearLayout.LayoutParams(0, -2, 1f))
        content.addView(tiles, matchWrap(4))

        fun dayBars(title: String, values: List<Int>, valueText: (Int) -> String) {
            sectionTitle(title)
            val card = column().apply {
                setPadding(dp(14), dp(14), dp(14), dp(10))
                background = rounded(cardColor())
            }
            val bars = row().apply { gravity = Gravity.BOTTOM }
            val labels = row()
            val top = maxOf(1, values.maxOrNull() ?: 1)
            val barMax = dp(90)
            days.forEachIndexed { i, d ->
                val v = values[i]
                val cell = column().apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL }
                cell.addView(label(if (v > 0) valueText(v) else "", 10f, sub).apply { gravity = Gravity.CENTER })
                cell.addView(View(this).apply {
                    background = rounded(if (d == today) accent else withAlpha(accent, 0.55f), radius = 4)
                }, LinearLayout.LayoutParams(dp(18), maxOf(dp(3), barMax * v / top)).apply { topMargin = dp(3) })
                bars.addView(cell, LinearLayout.LayoutParams(0, barMax + dp(18), 1f))
                val wd = java.text.SimpleDateFormat("EEE", if (Lang.isArabic) Locale("ar", "EG") else Locale.ENGLISH)
                    .format(Days.calendarOf(d).time)
                labels.addView(label(wd, 10f, sub).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(0, -2, 1f))
            }
            card.addView(bars, matchWrap()); card.addView(labels, matchWrap(6))
            content.addView(card, matchWrap())
        }
        dayBars(L("المذاكرة كل يوم", "Study each day"), studyMins) { Days.minutesLabel(it) }
        val perSubject = mutableMapOf<String, Int>()
        days.forEach { d -> store.subjectMinutes(d).forEach { (k, v) -> perSubject[k] = (perSubject[k] ?: 0) + v } }
        if (perSubject.isNotEmpty()) {
            sectionTitle(L("المذاكرة حسب المادة", "Study by subject"))
            val box = column().apply { setPadding(dp(14), dp(12), dp(14), dp(12)); background = rounded(cardColor()) }
            val top = perSubject.values.max()
            perSubject.entries.sortedByDescending { it.value }.forEach { (name, mins) ->
                val r = row().apply { setPadding(0, dp(5), 0, dp(5)); gravity = Gravity.CENTER_VERTICAL }
                r.addView(label(name, 14f), LinearLayout.LayoutParams(dp(90), -2))
                val barBox = FrameLayout(this)
                barBox.addView(View(this).apply { background = rounded(accent, radius = 5) },
                    FrameLayout.LayoutParams(0, dp(10)).also { lp -> barBox.post { lp.width = maxOf(dp(6), barBox.width * mins / top); barBox.requestLayout() } })
                r.addView(barBox, LinearLayout.LayoutParams(0, dp(10), 1f).apply { marginStart = dp(8); marginEnd = dp(8) })
                r.addView(label(Days.minutesLabel(mins), 12f, sub))
                box.addView(r)
            }
            content.addView(box, matchWrap(6))
        }
        dayBars(L("الصلوات كل يوم (من 5)", "Prayers each day (of 5)"),
            days.map { d -> tasks.count { it.day == d && it.fixedKey in Prayer.prayers && it.done } }) { "$it" }

        sectionTitle(L("آخر 7 أيام", "Last 7 days"))
        val chart = column().apply {
            setPadding(dp(14), dp(14), dp(14), dp(10))
            background = rounded(cardColor())
        }
        val bars = row().apply { gravity = Gravity.BOTTOM }
        val labels = row()
        val maxH = dp(110)
        for (d in days) {
            val dt = tasks.filter { it.day == d }
            val pct = if (dt.isEmpty()) 0f else dt.count { it.done }.toFloat() / dt.size
            val cell = column().apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL }
            cell.addView(label("${(pct * 100).toInt()}%", 10f, sub).apply { gravity = Gravity.CENTER })
            cell.addView(View(this).apply {
                background = rounded(if (d == today) gold else withAlpha(gold, 0.6f), radius = 4)
            }, LinearLayout.LayoutParams(dp(18), maxOf(dp(3), (maxH * pct).toInt())).apply { topMargin = dp(3) })
            bars.addView(cell, LinearLayout.LayoutParams(0, maxH + dp(18), 1f))
            val wd = java.text.SimpleDateFormat("EEE", if (Lang.isArabic) Locale("ar", "EG") else Locale.ENGLISH)
                .format(Days.calendarOf(d).time)
            labels.addView(label(wd, 10f, sub).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        chart.addView(bars, matchWrap())
        chart.addView(labels, matchWrap(6))
        content.addView(chart, matchWrap())

        sectionTitle(L("الأقسام في الأسبوع ده", "Sections this week"))
        val weekTasks = tasks.filter { it.day in days }
        val order = listOfNotNull(cat(Cats.PRAYER), cat(Cats.STUDY)) + cats.filter { !it.fixed }.sortedBy { it.order }
        for (c in order) {
            val ct = weekTasks.filter { it.catId == c.id }
            val color = Cats.colorOf(c)
            val pct = if (ct.isEmpty()) 0 else ct.count { it.done } * 100 / ct.size
            val box = column().apply {
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = rounded(cardColor())
            }
            val top = row()
            top.addView(label((if (c.fixed) "" else c.icon + "  ") + c.displayName(), 15f, color, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            top.addView(label("$pct% · ${ct.count { it.done }}/${ct.size}", 13f, sub))
            box.addView(top)
            box.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100; progress = pct
            }, matchWrap(6))
            if (c.id == Cats.STUDY) {
                val mins = days.sumOf { store.studyMinutes(it) }
                box.addView(label(L("ذاكرت ", "Studied ") + Days.minutesLabel(mins), 12f, sub).apply { setPadding(0, dp(4), 0, 0) })
            }
            if (c.id == Cats.PRAYER) {
                box.addView(label("🔥 " + L("${Prayer.streak(tasks)} يوم ورا بعض", "${Prayer.streak(tasks)} days in a row"), 12f, sub).apply { setPadding(0, dp(4), 0, 0) })
            }
            content.addView(box, matchWrap(8))
        }

        val exportBtn = label("📤 " + L("احفظ الإحصائيات", "Save these stats"), 15f, Color.BLACK, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(14), dp(12), dp(14))
            background = Ui.shape(Ui.LIME, null, Ui.pill(this@MainActivity))
        }
        exportBtn.setOnClickListener {
            Sheet.Builder(this)
                .setTitle(L("احفظ الإحصائيات", "Save stats"))
                .setItems(arrayOf("🖼 " + L("صورة (PNG)", "Image (PNG)"), "📄 PDF")) { _, w -> exportStats(w == 1, exportBtn) }
                .show()
        }
        content.addView(exportBtn, matchWrap(16))
    }

    private var statsBitmap: android.graphics.Bitmap? = null
    private var statsAsPdf = false

    /** A picture of the whole stats page, ready to save as an image or a PDF. */
    private fun captureStats(hide: View): android.graphics.Bitmap? {
        return try {
            hide.visibility = View.INVISIBLE
            val bmp = android.graphics.Bitmap.createBitmap(content.width, content.height, android.graphics.Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(bmp)
            c.drawColor(Ui.BG)
            content.draw(c)
            bmp
        } catch (e: Throwable) { null } finally { hide.visibility = View.VISIBLE }
    }

    private fun exportStats(pdf: Boolean, hide: View) {
        statsBitmap = captureStats(hide)
        if (statsBitmap == null) { Toast.makeText(this, L("مقدرتش أصوّر الصفحة", "Couldn't capture the page"), Toast.LENGTH_LONG).show(); return }
        statsAsPdf = pdf
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = if (pdf) "application/pdf" else "image/png"
            putExtra(Intent.EXTRA_TITLE, L("احصائيات", "stats") + (if (pdf) ".pdf" else ".png"))
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(i, reqStatsExport)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, L("مش لاقي مكان أحفظ فيه", "No place to save"), Toast.LENGTH_LONG).show()
        }
    }

    // ---------------- Settings ----------------

    private fun onOff(v: Boolean) = if (v) L("شغال", "On") else L("مقفول", "Off")

    private fun renderSettings() {
        header(L("الإعدادات", "Settings"))

        sectionTitle(L("عام", "General"))
        optionRow(L("اللغة", "Language"), if (Lang.isArabic) "العربية" else "English") { languageMenu() }
        optionRow(L("الخلفية", "Background"), if (hasBackground()) L("صورة", "Photo") else L("سودا", "Black")) { backgroundMenu() }
        optionRow("🎨 " + L("لون التطبيق", "App color"), Ui.THEMES.firstOrNull { Color.parseColor(it.first) == Ui.LIME }?.second?.let { L(it.first, it.second) } ?: "") { themeMenu() }

        val problems = setupProblems()
        optionRow("🔔 " + L("الإشعارات توصل والتطبيق مقفول", "Notifications with the app closed"),
            if (problems == 0) "✅" else "⚠️ " + L("محتاج ظبط", "Needs setup")) { go(Screen(SETUP)) }

        val binCount = Trash.load(this).size
        optionRow("🗑 " + L("سلة المهملات", "Recycle bin"), if (binCount == 0) L("فاضية", "Empty") else "$binCount") { go(Screen(TRASH)) }

        sectionTitle(L("حفظ المهام", "Keep your tasks"))
        optionRow("💾 " + L("احفظ نسخة من مهامك", "Save a backup"), null) {
            val i = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/json"
                putExtra(Intent.EXTRA_TITLE, "with-me-backup-$today.json")
            }
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(i, reqBackupSave)
            } catch (e: ActivityNotFoundException) { }
        }
        optionRow("📂 " + L("رجّع نسخة محفوظة", "Restore a backup"), null) {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(i, reqBackupLoad)
            } catch (e: ActivityNotFoundException) { }
        }
        content.addView(label(L(
            "النسخ الجديدة بتتسطّب فوق القديمة ومهامك بتفضل زي ما هي. النسخة الاحتياطية للاحتياط لو مسحت التطبيق أو غيّرت الموبايل.",
            "New versions install over the old one and keep your tasks. A backup is for when you uninstall or change phones."
        ), 12f, sub).apply { setPadding(dp(4), dp(6), dp(4), 0) })

        sectionTitle(L("التنبيهات", "Notifications"))
        optionRow(L("صوت التذكير", "Reminder sound"), AppSettings.soundName(this, AppSettings.reminderSound(this), false)) { reminderSoundMenu() }
        optionRow("🗣 " + L("صوت قراءة التذكير", "Voice reading reminders"),
            if (AppSettings.voiceGender(this) == 0) L("ذكر", "Male") else L("أنثى", "Female")) {
            Sheet.Builder(this)
                .setTitle(L("مين يقرأ التذكير؟", "Who reads the reminder?"))
                .setItems(arrayOf(L("صوت ذكر", "Male voice"), L("صوت أنثى", "Female voice"))) { _, w ->
                    AppSettings.setVoiceGender(this, w)
                    Memos.speak(this, L("ده اختبار للصوت", "This is a voice test"))
                    render()
                }.show()
        }
        optionRow(L("صوت المنبه", "Alarm sound"), AppSettings.soundName(this, AppSettings.alarmSound(this), true)) { alarmSoundMenu() }
        optionRow(L("تنبيه قبل الديدلاين بنص ساعة", "Warn 30 min before deadline"), onOff(AppSettings.deadlineWarning(this))) {
            val on = !AppSettings.deadlineWarning(this)
            AppSettings.setDeadlineWarning(this, on)
            val dl = store.dayDeadline(today)
            if (on && dl != null) Reminders.scheduleDeadlineWarning(this, today, dl) else Reminders.cancelDeadlineWarning(this)
            render()
        }
        val ch = AppSettings.cheerHours(this)
        optionRow("💬 " + L("رسائل تشجيعية", "Encouraging messages"),
            if (ch == 0) L("مقفولة", "Off") else L("كل $ch ساعة", "Every $ch h")) {
            val opts = listOf(0, 1, 2, 3, 4, 6)
            Sheet.Builder(this)
                .setTitle(L("تتكرر كل قد إيه؟", "How often?"))
                .setItems(opts.map { if (it == 0) L("مقفولة", "Off") else if (it == 1) L("كل ساعة", "Every hour") else L("كل $it ساعات", "Every $it hours") }.toTypedArray()) { _, w ->
                    AppSettings.setCheerHours(this, opts[w]); Reminders.scheduleCheer(this); render()
                }.show()
        }
        if (ch > 0) {
            optionRow(L("الرسائل من الساعة", "Messages from"), Days.timeLabel(AppSettings.cheerFrom(this))) {
                pickTime(L("تبدأ من الساعة", "Start at"), AppSettings.cheerFrom(this)) { AppSettings.setCheerFrom(this, it); Reminders.scheduleCheer(this); render() }
            }
            optionRow(L("لحد الساعة", "Until"), Days.timeLabel(AppSettings.cheerTo(this))) {
                pickTime(L("تقف الساعة", "Stop at"), AppSettings.cheerTo(this)) { AppSettings.setCheerTo(this, it); Reminders.scheduleCheer(this); render() }
            }
        }
        val cd = AppSettings.cleanupDays(this)
        optionRow("🧹 " + L("مسح السجلات القديمة تلقائي", "Auto-delete old records"),
            when (cd) { 7 -> L("كل أسبوع", "Weekly"); 30 -> L("كل شهر", "Monthly"); else -> L("لا تمسح", "Never") }) {
            Sheet.Builder(this)
                .setTitle(L("امسح المهام والملاحظات الأقدم من...", "Delete records older than..."))
                .setItems(arrayOf(L("لا تمسح", "Never"), L("أسبوع", "A week"), L("شهر", "A month"))) { _, w ->
                    AppSettings.setCleanupDays(this, intArrayOf(0, 7, 30)[w])
                    if (w > 0) tasks = Daily.ensure(this)
                    render()
                }.show()
        }
        if (cd > 0) content.addView(label(L("بيمسح مهام اليوم اللي فات وملاحظات الأيام وأوقات المذاكرة القديمة. المهام المتكررة وعدّاد الصلاة مش بيتأثروا، وملاحظات قسم \"ملاحظات\" مش بتتمسح.",
            "Removes old tasks, day notes and study times. Repeating tasks and the prayer streak are kept, and the Notes tab is untouched."), 11f, sub).apply { setPadding(dp(4), dp(4), dp(4), 0) })
        optionRow("🌙 " + L("مراجعة آخر اليوم", "Evening review"), onOff(AppSettings.diaryOn(this))) {
            AppSettings.setDiaryOn(this, !AppSettings.diaryOn(this))
            Reminders.scheduleDiary(this); render()
        }
        if (AppSettings.diaryOn(this)) optionRow(L("ميعاد المراجعة", "Review time"), Days.timeLabel(AppSettings.diaryMin(this))) {
            pickTime(L("ميعاد مراجعة اليوم", "Evening review time"), AppSettings.diaryMin(this)) {
                AppSettings.setDiaryMin(this, it); Reminders.scheduleDiary(this); render()
            }
        }
        optionRow("📊 " + L("تقرير آخر الأسبوع (الجمعة 8 مساءً)", "Weekly report (Friday 8 pm)"), onOff(AppSettings.weeklyReport(this))) {
            AppSettings.setWeeklyReport(this, !AppSettings.weeklyReport(this))
            Reminders.scheduleWeekly(this); render()
        }
        optionRow(L("ملخص الصبح", "Morning summary"), onOff(AppSettings.morningOn(this))) {
            AppSettings.setMorningOn(this, !AppSettings.morningOn(this)); Reminders.scheduleMorning(this); render()
        }
        if (AppSettings.morningOn(this)) {
            optionRow(L("وقت ملخص الصبح", "Morning summary time"), Days.timeLabel(AppSettings.morningMin(this))) {
                pickTime(L("وقت ملخص الصبح", "Morning summary time"), AppSettings.morningMin(this)) {
                    AppSettings.setMorningMin(this, it); Reminders.scheduleMorning(this); render()
                }
            }
        }

        adhanSection()
        sectionTitle(L("الصلاة", "Prayer"))
        optionRow("📍 " + L("المدينة", "City"), PrayerTimes.placeName()) { cityPicker() }
        optionRow("📅 " + L("جدول الحصص", "Class schedule"), null) { go(Screen(SCHEDULE)) }
        optionRow("🎯 " + L("هدف المذاكرة الأسبوعي", "Weekly study goal"),
            AppSettings.studyGoal(this).let { if (it == 0) L("مفيش", "None") else L("$it ساعة", "$it h") }) { goalPicker() }
        optionRow(L("رسمة الصلاة", "Prayer drawing"), poseName(AppSettings.prayerPose(this))) { posePicker() }
        optionRow(L("أذكار الصباح والمسا", "Morning and evening azkar"), onOff(AppSettings.azkar(this))) {
            AppSettings.setAzkar(this, !AppSettings.azkar(this)); tasks = Daily.ensure(this); render()
        }
        optionRow(L("سورة الكهف يوم الجمعة", "Surat Al-Kahf on Friday"), onOff(AppSettings.kahf(this))) {
            AppSettings.setKahf(this, !AppSettings.kahf(this)); tasks = Daily.ensure(this); render()
        }
    }

    private var adhanPreview: android.media.MediaPlayer? = null
    private var adhanPreviewFile: String? = null

    private fun stopAdhanPreview() {
        try { adhanPreview?.stop() } catch (e: Exception) { }
        try { adhanPreview?.release() } catch (e: Exception) { }
        adhanPreview = null; adhanPreviewFile = null
    }

    private fun toggleAdhanPreview(file: String) {
        val wasThis = adhanPreviewFile == file
        stopAdhanPreview()
        if (!wasThis) {
            try {
                val afd = Adhan.open(this, file)
                adhanPreview = android.media.MediaPlayer().apply {
                    setAudioAttributes(android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                    afd.close()
                    setOnCompletionListener { stopAdhanPreview(); render() }
                    prepare(); start()
                }
                adhanPreviewFile = file
            } catch (e: Exception) { stopAdhanPreview() }
        }
        render()
    }

    private fun modeChips(title: String, cur: Int, onPick: (Int) -> Unit) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = rounded(cardColor())
        }
        card.addView(label(title, 15f))
        val names = listOf(L("صوت + اشعار", "Sound + notification"),
            L("اشعار بس من غير صوت", "Notification only, no sound"), L("مقفول خالص", "Completely off"))
        names.forEachIndexed { i, n ->
            card.addView(Ui.chip(this, n, i == cur) { onPick(i); render() },
                LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8) })
        }
        content.addView(card, matchWrap(6))
    }

    private fun adhanSection() {
        sectionTitle(L("تنبيه الأذان", "Adhan alert"))
        modeChips(L("الأذان (الضهر والعصر والمغرب والعشاء)", "Adhan (Dhuhr, Asr, Maghrib, Isha)"), AppSettings.adhanMode(this)) {
            AppSettings.setAdhanMode(this, it)
        }
        modeChips(L("الفجر", "Fajr"), AppSettings.fajrMode(this)) { AppSettings.setFajrMode(this, it) }
        fun minutesCard(title: String, values: List<Int>, cur: Int, offLabel: String, unit: (Int) -> String, onPick: (Int) -> Unit) {
            val c = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = rounded(cardColor())
            }
            c.addView(label(title, 15f))
            val chipsRow = row().apply { setPadding(0, dp(8), 0, 0) }
            values.forEach { v ->
                chipsRow.addView(Ui.chip(this, if (v == 0) offLabel else unit(v), v == cur) { onPick(v); tasks = Daily.ensure(this); render() },
                    LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
            }
            c.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chipsRow) })
            content.addView(c, matchWrap(6))
        }
        minutesCard(L("تنبيه قبل الأذان", "Heads-up before the adhan"), listOf(0, 5, 10, 15, 30), AppSettings.preMin(this),
            L("مقفول", "Off"), { L("قبل $it د", "$it min before") }) { AppSettings.setPreMin(this, it) }
        minutesCard(L("تتبع الصلاة (يسألك صلّيت؟)", "Prayer tracking (asks if you prayed)"), listOf(0, 15, 30, 60), AppSettings.trackMin(this),
            L("مقفول", "Off"), { L("بعد $it د", "$it min after") }) { AppSettings.setTrackMin(this, it) }
        val lenCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = rounded(cardColor())
        }
        lenCard.addView(label(L("طول الأذان", "Adhan length"), 15f))
        listOf(L("الأذان كامل", "Full adhan"), L("10 ثواني بس (التكبير)", "10 seconds only (the takbeer)")).forEachIndexed { i, n ->
            lenCard.addView(Ui.chip(this, n, AppSettings.adhanLen(this) == i) { AppSettings.setAdhanLen(this, i); render() },
                LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8) })
        }
        content.addView(lenCard, matchWrap(6))
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = rounded(cardColor())
        }
        card.addView(label(L("صوت الأذان", "Adhan sound"), 15f))
        val cur = Adhan.current(this)
        Adhan.sounds.forEach { snd ->
            val r = row().apply { setPadding(0, dp(8), 0, 0); gravity = Gravity.CENTER_VERTICAL }
            r.addView(Ui.chip(this, L(snd.ar, snd.en), snd.file == cur) {
                AppSettings.setAdhanAsset(this, snd.file); render()
            }, LinearLayout.LayoutParams(0, -2, 1f))
            val playing = adhanPreviewFile == snd.file
            r.addView(Ui.secondaryButton(this, if (playing) L("إيقاف", "Stop") else "▶ " + L("اسمع الصوت", "Listen")).apply {
                setOnClickListener { toggleAdhanPreview(snd.file) }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
            card.addView(r)
        }
        content.addView(card, matchWrap(6))
    }

    /** Choose "by my location" or a city by hand. */
    private fun cityPicker() {
        val auto = PrayerTimes.auto(this)
        val names = mutableListOf("📍 " + (if (auto) "✔  " else "") + L("حسب موقعي (تلقائي)", "By my location (automatic)"))
        PrayerTimes.cities.forEach { c ->
            names.add((if (!auto && PrayerTimes.cityId(this) == c.id) "✔  " else "") + L(c.ar, c.en))
        }
        Sheet.Builder(this)
            .setTitle(L("مواعيد الصلاة", "Prayer times"))
            .setItems(names.toTypedArray()) { _, w ->
                if (w == 0) {
                    PrayerTimes.setCity(this, "auto")
                    tasks = Daily.ensure(this)
                    updateLocation(true)
                } else {
                    PrayerTimes.setCity(this, PrayerTimes.cities[w - 1].id)
                    tasks = Daily.ensure(this)
                }
                render()
            }.show()
    }

    /** Applies a location: recalculates prayer times if it moved. */
    private fun applyLocation(lat: Double, lng: Double, say: Boolean) {
        if (PrayerTimes.setLocation(this, lat, lng)) {
            tasks = Daily.ensure(this)
            if (say) Toast.makeText(this, L("اتحدّث موقعك ✔", "Location updated ✔"), Toast.LENGTH_SHORT).show()
            render()
        } else if (say) Toast.makeText(this, L("موقعك زي ما هو ✔", "Location unchanged ✔"), Toast.LENGTH_SHORT).show()
    }

    /**
     * Gets a FRESH coarse location (an old saved one could be from another city) and recalculates
     * prayer times. A last-known fix is used only if it is recent, or if nothing is saved yet.
     */
    @Suppress("DEPRECATION")
    private fun updateLocation(ask: Boolean = false) {
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            if (ask) requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), reqLocation)
            return
        }
        try {
            val lm = getSystemService(LOCATION_SERVICE) as android.location.LocationManager
            val last = lm.getProviders(true).mapNotNull { try { lm.getLastKnownLocation(it) } catch (e: SecurityException) { null } }
                .maxByOrNull { it.time }
            val fresh = last != null && System.currentTimeMillis() - last.time < 3 * 3_600_000L
            if (last != null && (fresh || !PrayerTimes.hasLocation(this))) applyLocation(last.latitude, last.longitude, ask && fresh)
            if (!fresh) {
                val provider = listOf(android.location.LocationManager.NETWORK_PROVIDER, android.location.LocationManager.GPS_PROVIDER)
                    .firstOrNull { try { lm.isProviderEnabled(it) } catch (e: Exception) { false } }
                if (provider != null) {
                    lm.requestSingleUpdate(provider, object : android.location.LocationListener {
                        override fun onLocationChanged(l: android.location.Location) { applyLocation(l.latitude, l.longitude, ask) }
                        override fun onProviderEnabled(p: String) {}
                        override fun onProviderDisabled(p: String) {}
                        @Deprecated("Deprecated in Java")
                        override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
                    }, mainLooper)
                } else if (ask && last == null) Toast.makeText(this, L("مقدرتش أعرف موقعك دلوقتي", "Couldn't get your location"), Toast.LENGTH_LONG).show()
            }
        } catch (e: Exception) { }
    }

    private fun poseName(p: Int) = when (p) { 0 -> L("قيام", "Standing"); 1 -> L("ركوع", "Bowing"); else -> L("سجود", "Prostrating") }

    private fun posePicker() {
        Sheet.Builder(this)
            .setTitle(L("رسمة الصلاة", "Prayer drawing"))
            .setItems(arrayOf(poseName(0), poseName(1), poseName(2))) { _, w -> AppSettings.setPrayerPose(this, w); render() }
            .show()
    }

    private fun reminderSoundMenu() {
        Sheet.Builder(this).setItems(arrayOf(
            L("الصوت العادي", "Default sound"), L("اختار من أصوات الموبايل", "Choose from phone sounds"), L("صامت", "Silent")
        )) { _, w ->
            when (w) {
                0 -> { AppSettings.setReminderSound(this, AppSettings.DEFAULT); previewSound(AppSettings.reminderUri(this)); render() }
                1 -> pickSound(reqReminderSound, RingtoneManager.TYPE_NOTIFICATION, AppSettings.reminderSound(this))
                2 -> { AppSettings.setReminderSound(this, AppSettings.SILENT); render() }
            }
        }.show()
    }

    private fun timerSoundMenu() {
        Sheet.Builder(this).setTitle(L("صوت منبه المذاكرة والراحة", "Study and break alarm sound")).setItems(arrayOf(
            L("زي صوت المنبه العادي", "Same as the normal alarm"), L("اختار من أصوات الموبايل", "Choose from phone sounds")
        )) { _, w ->
            if (w == 0) { AppSettings.setTimerSound(this, AppSettings.DEFAULT); previewSound(AppSettings.timerUri(this)); render() }
            else pickSound(reqTimerSound, RingtoneManager.TYPE_ALARM or RingtoneManager.TYPE_RINGTONE, AppSettings.timerSound(this))
        }.show()
    }

    private fun alarmSoundMenu() {
        Sheet.Builder(this).setItems(arrayOf(
            L("صوت المنبه العادي", "Default alarm sound"), L("اختار من أصوات الموبايل", "Choose from phone sounds")
        )) { _, w ->
            if (w == 0) { AppSettings.setAlarmSound(this, AppSettings.DEFAULT); previewSound(AppSettings.alarmUri(this)); render() }
            else pickSound(reqAlarmSound, RingtoneManager.TYPE_ALARM or RingtoneManager.TYPE_RINGTONE, AppSettings.alarmSound(this))
        }.show()
    }

    private var previewing: android.media.Ringtone? = null

    /** Plays a chosen sound for a few seconds so you hear what you picked. */
    private fun previewSound(uri: Uri?) {
        try { previewing?.stop() } catch (e: Exception) { }
        if (uri == null) return
        val r = try { RingtoneManager.getRingtone(this, uri) } catch (e: Exception) { null } ?: return
        previewing = r
        try { r.play() } catch (e: Exception) { return }
        Toast.makeText(this, "🔊 " + (r.getTitle(this) ?: ""), Toast.LENGTH_SHORT).show()
        handler.postDelayed({ try { r.stop() } catch (e: Exception) { } }, 4000)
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

    private fun languageMenu() {
        Sheet.Builder(this).setItems(arrayOf("العربية", "English")) { _, which ->
            val arabic = which == 0
            if (arabic != Lang.isArabic) {
                Lang.set(this, arabic)
                Reminders.resetChannels(this)
                recreate()
            }
        }.show()
    }

    // ---------------- Sections: add / edit / delete ----------------

    private fun categoryDialog(existing: Category?) {
        var color = existing?.color ?: (cats.count { !it.fixed } + 2) % Cats.colors.size
        var icon = existing?.icon ?: Cats.icons[0]

        val box = column().apply {
            setPadding(dp(22), dp(8), dp(22), dp(4))
            layoutDirection = direction()
        }
        val name = EditText(this).apply {
            hint = L("اسم القسم", "Section name")
            setText(existing?.name ?: "")
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        box.addView(name)

        box.addView(label(L("اللون", "Color"), 13f, sub).apply { setPadding(0, dp(12), 0, dp(6)) })
        val colorRow = row()
        val colorViews = mutableListOf<View>()
        fun paintColors() = colorViews.forEachIndexed { i, v ->
            v.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Cats.colors[i])
                if (i == color) setStroke(dp(3), white)
            }
        }
        Cats.colors.forEachIndexed { i, _ ->
            val v = View(this).apply { setOnClickListener { color = i; paintColors() } }
            colorViews.add(v)
            colorRow.addView(v, LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginEnd = dp(6) })
        }
        paintColors()
        box.addView(HorizontalScrollView(this).apply { addView(colorRow) })

        box.addView(label(L("الأيقونة", "Icon"), 13f, sub).apply { setPadding(0, dp(12), 0, dp(6)) })
        val iconViews = mutableListOf<TextView>()
        fun paintIcons() = iconViews.forEach { v ->
            v.background = if (v.text.toString() == icon) rounded(Color.parseColor("#3C4043"), radius = 10) else null
        }
        Cats.icons.toList().chunked(6).forEach { chunk ->
            val r = row()
            chunk.forEach { ic ->
                val v = label(ic, 22f).apply {
                    gravity = Gravity.CENTER
                    setOnClickListener { icon = ic; paintIcons() }
                }
                iconViews.add(v)
                r.addView(v, LinearLayout.LayoutParams(0, dp(42), 1f))
            }
            box.addView(r)
        }
        paintIcons()

        val dialog = Sheet.Builder(this)
            .setTitle(if (existing == null) L("قسم جديد", "New section") else L("تعديل القسم", "Edit section"))
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton(L("حفظ", "Save"), null)
            .setNegativeButton(L("إلغاء", "Cancel"), null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(Sheet.BUTTON_POSITIVE).setOnClickListener {
                val n = name.text.toString().trim()
                if (n.isEmpty()) { name.error = L("اكتب اسم القسم", "Enter a name"); return@setOnClickListener }
                if (existing == null) {
                    cats.add(Category(name = n, color = color, icon = icon, order = (cats.maxOfOrNull { it.order } ?: 0) + 1))
                } else {
                    existing.name = n; existing.color = color; existing.icon = icon
                }
                saveCats(); dialog.dismiss(); render()
            }
        }
        dialog.show()
    }

    private fun categoryMenu(c: Category) {
        Sheet.Builder(this)
            .setTitle(c.icon + "  " + c.displayName())
            .setItems(arrayOf(
                L("تعديل الاسم واللون", "Edit name and color"),
                L("ديدلاين القسم", "Section deadline"),
                L("حرّكه لقدام", "Move earlier"),
                L("حرّكه لورا", "Move later"),
                L("امسح القسم", "Delete section")
            )) { _, w ->
                when (w) {
                    0 -> categoryDialog(c)
                    1 -> categoryDeadline(c)
                    2, 3 -> moveCat(c, if (w == 2) -1 else 1)
                    4 -> Sheet.Builder(this)
                        .setTitle(L("تمسح \"${c.name}\" وكل مهامه؟", "Delete \"${c.name}\" and all its tasks?"))
                        .setPositiveButton(L("امسح", "Delete")) { _, _ ->
                            val arr = org.json.JSONArray(); tasks.filter { it.catId == c.id }.forEach { arr.put(it.toJson()) }
                            Trash.add(this, TrashItem(kind = "section", label = c.icon + " " + c.name,
                                data = org.json.JSONObject().put("cat", c.toJson()).put("tasks", arr)))
                            tasks.filter { it.catId == c.id }.forEach { Reminders.cancel(this, it) }
                            tasks.removeAll { it.catId == c.id }
                            cats.remove(c)
                            save(); saveCats(); tab(HOME)
                        }
                        .setNegativeButton(L("لأ", "No"), null)
                        .show()
                }
            }.show()
    }

    private fun categoryDeadline(c: Category) {
        Sheet.Builder(this).setItems(arrayOf(L("حدد ديدلاين للقسم", "Set section deadline"), L("من غير ديدلاين للقسم", "No section deadline"))) { _, w ->
            if (w == 0) pickTime(L("ديدلاين القسم كل يوم", "Section deadline (daily)"), c.deadlineMin) { m -> c.deadlineMin = m; saveCats(); render() }
            else { c.deadlineMin = null; saveCats(); render() }
        }.show()
    }

    // ---------------- Day and deadline ----------------

    private fun pickDay() {
        val cal = Days.calendarOf(viewDay)
        val dialog = DatePickerDialog(this, android.R.style.Theme_DeviceDefault_Dialog_Alert, { _, y, m, d ->
            viewDay = "%04d-%02d-%02d".format(Locale.US, y, m + 1, d)
            if (viewDay > Days.offset(today, 1) && Prayer.ensureDay(this, viewDay, tasks)) save()
            render()
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH))
        Ui.skinPicker(dialog)
    }

    private fun pickTime(title: String, initial: Int?, onPicked: (Int) -> Unit) {
        val start = initial ?: (Days.nowMinute() + 60).coerceAtMost(23 * 60 + 59)
        AlarmTimeSheet(this, title, start, onPicked).show()
    }

    private fun askDayDeadline() {
        val day = viewDay
        pickTime(L("ديدلاين اليوم كله", "Deadline for the whole day"), store.dayDeadline(day)) { min ->
            store.setDayDeadline(day, min)
            if (day == today) Reminders.scheduleDeadlineWarning(this, day, min)
            render()
        }
    }

    // ---------------- New task ----------------

    private fun newTaskDialog(catId: String) {
        var reminder: Int? = null
        var alarm = false
        var ownDeadline: Int? = null

        val box = column().apply {
            setPadding(dp(22), dp(8), dp(22), dp(4))
            layoutDirection = direction()
        }
        val inputRow = row()
        val input = EditText(this).apply {
            hint = L("اكتب المهمة", "Task")
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        inputRow.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        inputRow.addView(label("🎤", 20f).apply {
            setPadding(dp(10), dp(6), dp(4), dp(6))
            contentDescription = L("اكتب بصوتك", "Voice typing")
            setOnClickListener { listenInto(input) }
        })
        box.addView(inputRow)

        val reminderBtn = label("", 15f, accent).apply { setPadding(0, dp(14), 0, dp(8)) }
        val alarmBtn = label("", 15f, accent).apply { setPadding(0, dp(8), 0, dp(8)) }
        fun showTimes() {
            val r = reminder
            reminderBtn.text = if (r == null) L("⏰ من غير وقت", "⏰ No time") else L("⏰ فكّرني ", "⏰ Remind at ") + Days.timeLabel(r)
            alarmBtn.text = "🔔 " + L("يرن زي المنبه: ", "Ring like an alarm: ") + onOff(alarm)
        }
        showTimes()
        reminderBtn.setOnClickListener {
            Sheet.Builder(this).setItems(arrayOf(L("حدد وقت", "Pick a time"), L("من غير وقت", "No time"))) { _, w ->
                if (w == 0) pickTime(L("وقت التذكير", "Reminder time"), reminder) { reminder = it; showTimes() }
                else { reminder = null; alarm = false; showTimes() }
            }.show()
        }
        alarmBtn.setOnClickListener {
            if (!alarm && reminder == null) pickTime(L("وقت المنبه", "Alarm time"), null) { reminder = it; alarm = true; showTimes() }
            else { alarm = !alarm; showTimes() }
        }
        box.addView(reminderBtn)
        box.addView(alarmBtn)

        val deadlineBtn = label("", 15f, accent).apply { setPadding(0, dp(8), 0, dp(8)) }
        fun showDeadline() {
            val d = ownDeadline
            deadlineBtn.text = if (d == null) L("⏳ الديدلاين زي الباقي", "⏳ Same deadline as others")
                               else L("⏳ ديدلاين خاص ", "⏳ Own deadline ") + Days.timeLabel(d)
        }
        showDeadline()
        deadlineBtn.setOnClickListener {
            Sheet.Builder(this).setItems(arrayOf(L("ديدلاين خاص بيها", "Own deadline"), L("زي الباقي", "Same as others"))) { _, w ->
                if (w == 0) pickTime(L("ديدلاين المهمة دي", "Deadline for this task"), ownDeadline) { ownDeadline = it; showDeadline() }
                else { ownDeadline = null; showDeadline() }
            }.show()
        }
        box.addView(deadlineBtn)

        box.addView(label(L("تتكرر", "Repeat"), 14f, sub).apply { setPadding(0, dp(10), 0, 0) })
        var chosenRepeat = Repeat.NONE
        val repeatRow = row().apply { setPadding(0, dp(6), 0, dp(4)) }
        fun paintRepeat() {
            repeatRow.removeAllViews()
            listOf(Repeat.NONE to L("لأ", "No"), Repeat.DAILY to L("كل يوم", "Daily"), Repeat.WEEKLY to L("كل أسبوع", "Weekly"))
                .forEach { (rep, name) ->
                    repeatRow.addView(Ui.chip(this, name, chosenRepeat == rep) { chosenRepeat = rep; paintRepeat() },
                        LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
                }
        }
        paintRepeat()
        box.addView(repeatRow)

        val dialog = Sheet.Builder(this)
            .setTitle(L("مهمة جديدة", "New task"))
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton(L("حفظ", "Save"), null)
            .setNegativeButton(L("إلغاء", "Cancel"), null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(Sheet.BUTTON_POSITIVE).setOnClickListener {
                val title = input.text.toString().trim()
                if (title.isEmpty()) { input.error = L("اكتب المهمة الأول", "Type the task first"); return@setOnClickListener }
                val t = Task(
                    title = title, day = viewDay, catId = catId, reminderMin = reminder, deadlineMin = ownDeadline,
                    alarm = alarm && reminder != null, repeat = chosenRepeat
                )
                tasks.add(t)
                save()
                Reminders.schedule(this, t)
                val r = reminder
                if (r != null && Days.millis(t.day, r) <= System.currentTimeMillis()) {
                    Toast.makeText(this, L("وقت التذكير ده عدّى", "That reminder time has passed"), Toast.LENGTH_LONG).show()
                }
                dialog.dismiss()
                render()
                askAddAnother(catId)
            }
        }
        dialog.show()
    }

    private fun askAddAnother(catId: String) {
        Sheet.Builder(this)
            .setTitle(L("تضيف مهمة تانية؟", "Add another task?"))
            .setPositiveButton(L("أيوه", "Yes")) { _, _ -> newTaskDialog(catId) }
            .setNegativeButton(L("لأ، خلصت", "No, done")) { _, _ ->
                if (store.dayDeadline(viewDay) == null && cat(catId)?.deadlineMin == null) askDayDeadline()
            }
            .show()
    }

    private fun confirmDelete(t: Task) {
        fun remove(list: List<Task>) {
            if (list.isNotEmpty()) {
                val arr = org.json.JSONArray(); list.forEach { arr.put(it.toJson()) }
                Trash.add(this, TrashItem(kind = "task", label = t.title, data = org.json.JSONObject().put("tasks", arr)))
                Toast.makeText(this, L("اتنقلت لسلة المهملات 🗑", "Moved to the bin 🗑"), Toast.LENGTH_SHORT).show()
            }
            list.forEach { Reminders.cancel(this, it) }
            val ids = list.map { it.id }.toSet()
            editingTask = null; editTitle = null; editNote = null
            tasks.removeAll { it.id in ids }
            save()
            if (screen.kind == TASK) stack.removeAt(stack.size - 1)
            render()
        }
        if (t.repeat == Repeat.NONE) {
            Sheet.Builder(this)
                .setTitle(L("تمسح \"${t.title}\"؟", "Delete \"${t.title}\"?"))
                .setPositiveButton(L("امسح", "Delete")) { _, _ -> remove(listOf(t)) }
                .setNegativeButton(L("لأ", "No"), null)
                .show()
        } else {
            Sheet.Builder(this)
                .setTitle("\"${t.title}\"")
                .setItems(arrayOf(
                    L("امسحها اليوم ده بس", "Delete this day only"),
                    L("امسحها ووقّف تكرارها", "Delete and stop repeating"),
                    L("إلغاء", "Cancel")
                )) { _, w ->
                    when (w) {
                        0 -> remove(listOf(t))
                        1 -> {
                            tasks.filter { it.seriesId == t.seriesId }.forEach { it.repeat = Repeat.NONE }
                            remove(tasks.filter { it.seriesId == t.seriesId && it.day >= today })
                        }
                    }
                }.show()
        }
    }

    // ---------------- ذكّرني ----------------

    private var memoDraft: Memo? = null
    private var memoText: EditText? = null

    private fun renderMemos() {
        header(L("ذكّرني", "Remind me"))
        content.addView(label(L("ذكر أو معلومة توصلك في معاد بتحدده، كل يوم أو مرة واحدة، ولو حابب تتقري بصوت. بتوصل حتى والتطبيق مقفول.",
            "A dhikr or a fact at a time you choose, daily or once, optionally read aloud. Works with the app closed."), 13f, sub).apply {
            setPadding(0, dp(6), 0, dp(4))
        })
        val pink = Color.parseColor("#FF8BCB")
        content.addView(label("+  " + L("تذكرة جديدة", "New reminder"), 15f, pink).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(13), dp(12), dp(13))
            background = rounded(cardColor())
            setOnClickListener { memoDraft = null; go(Screen(MEMO, "new")) }
        }, matchWrap(12))

        val list = Memos.load(this).sortedWith(compareBy<Memo>({ !it.on }, { it.minute }))
        if (list.isEmpty()) {
            content.addView(label("🤍\n" + L("مفيش تذكرات لسه", "No reminders yet"), 15f, sub).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(36), 0, 0)
            }, matchWrap())
        }
        for (m in list) {
            val card = row().apply {
                setPadding(dp(14), dp(12), dp(10), dp(12))
                background = rounded(cardColor(), radius = 16)
                alpha = if (m.on) 1f else 0.5f
                setOnClickListener { memoDraft = null; go(Screen(MEMO, m.id)) }
            }
            val col = column()
            col.addView(label(m.text, 15f).apply { maxLines = 3 })
            val info = Days.timeLabel(m.minute) + " · " + (if (m.daily && m.everyMin > 0) repeatText(m.everyMin) + L(" لحد ", " until ") + Days.timeLabel(maxOf(m.untilMin, m.minute))
                    else if (m.daily) L("كل يوم", "Daily") else (m.day?.let { Days.dayLabel(it) } ?: "")) +
                (if (m.audio != null) " · 🎵" else if (m.voice) " · 🔊" else "")
            col.addView(label(info, 12f, pink).apply { setPadding(0, dp(4), 0, 0) })
            card.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(label(if (m.on) "●" else "○", 22f, if (m.on) green else sub).apply {
                setPadding(dp(12), dp(4), dp(6), dp(4))
                contentDescription = L("شغّال/مقفول", "On/off")
                setOnClickListener {
                    val all = Memos.load(this@MainActivity)
                    all.firstOrNull { it.id == m.id }?.let { x ->
                        x.on = !x.on
                        if (x.on && !x.daily && (x.nextAt() == null)) x.day = Days.today().let { d -> if (Days.millis(d, x.minute) > System.currentTimeMillis()) d else Days.offset(d, 1) }
                    }
                    Memos.save(this@MainActivity, all); render()
                }
            })
            content.addView(card, matchWrap(8))
        }
    }

    private fun renderMemoEditor(id: String) {
        val pink = Color.parseColor("#FF8BCB")
        val existing = Memos.load(this).firstOrNull { it.id == id }
        if (memoDraft == null) {
            memoDraft = existing?.let { Memo.fromJson(it.toJson()) }
                ?: Memo(text = "", minute = ((Days.nowMinute() / 60 + 1) * 60).coerceAtMost(23 * 60), daily = true)
        }
        val m = memoDraft!!
        memoText?.text?.toString()?.let { m.text = it }

        header(if (existing == null) L("تذكرة جديدة", "New reminder") else L("تعديل التذكرة", "Edit reminder"), showBack = true)

        sectionTitle(L("تفكّرني بإيه؟", "Remind me of"))
        val textRow = row().apply { gravity = Gravity.TOP }
        val input = EditText(this).apply {
            setText(m.text)
            hint = L("ذكر، آية، معلومة، أي حاجة...", "A dhikr, a fact, anything...")
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(white); setHintTextColor(sub)
            minLines = 2
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = rounded(cardColor())
        }
        memoText = input
        textRow.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        textRow.addView(label("🎤", 20f).apply {
            setPadding(dp(10), dp(10), dp(4), dp(6))
            setOnClickListener { listenInto(input) }
        })
        content.addView(textRow, matchWrap())

        // Quick picks
        val picks = listOf("سبحان الله وبحمده، سبحان الله العظيم", "اللهم صلِّ وسلم على نبينا محمد", "أستغفر الله وأتوب إليه",
            "لا حول ولا قوة إلا بالله", "اشرب مية 💧")
        val chips = row()
        picks.forEach { p ->
            chips.addView(label(p, 12f, pink).apply {
                setPadding(dp(10), dp(6), dp(10), dp(6))
                background = rounded(Color.TRANSPARENT, withAlpha(pink, 0.5f), radius = 16)
                setOnClickListener { input.setText(p); input.setSelection(p.length) }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) })
        }
        content.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) }, matchWrap(8))

        sectionTitle(L("الساعة كام؟", "What time?"))
        content.addView(timePickerView(m.minute) { m.minute = it }, matchWrap())

        sectionTitle(L("تتكرر؟", "Repeat?"))
        fun keep() { m.text = input.text.toString() }
        content.addView(choiceCard("1️⃣", L("لا تتكرر (مرة واحدة)", "Don't repeat (once)"),
            if (!m.daily) Days.dayLabel(m.day ?: today) + L(" · دوس تاني تغيّر اليوم", " · tap again to change the day") else null, !m.daily, pink) {
            keep()
            if (m.daily) { m.daily = false; m.everyMin = 0; if (m.day == null) m.day = today; render() }
            else {
                val cal = Days.calendarOf(m.day ?: today)
                val dlg = DatePickerDialog(this, android.R.style.Theme_DeviceDefault_Dialog_Alert, { _, y, mo, d ->
                    m.day = "%04d-%02d-%02d".format(Locale.US, y, mo + 1, d); render()
                }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH))
                dlg.datePicker.minDate = Days.calendarOf(today).timeInMillis
                Ui.skinPicker(dlg)
            }
        }, matchWrap(6))
        content.addView(choiceCard("🔁", L("كل يوم في الميعاد ده", "Every day at this time"), null, m.daily && m.everyMin == 0, pink) {
            keep(); m.daily = true; m.everyMin = 0; render()
        }, matchWrap(6))
        content.addView(choiceCard("⏱", L("تتكرر في اليوم (من كل نص ساعة)", "Repeats during the day (from every 30 min)"),
            if (m.everyMin > 0) repeatText(m.everyMin) + L("، من ", ", from ") + Days.timeLabel(m.minute) + L(" لحد ", " until ") + Days.timeLabel(maxOf(m.untilMin, m.minute)) else null,
            m.daily && m.everyMin > 0, pink) {
            keep(); m.daily = true; if (m.everyMin == 0) m.everyMin = 30; render()
        }, matchWrap(6))
        if (m.daily && m.everyMin > 0) {
            val chips = row()
            listOf(30, 60, 90, 120, 180, 240, 360).forEach { h ->
                val on = m.everyMin == h
                chips.addView(label(repeatText(h), 13f, if (on) Color.BLACK else white).apply {
                    setPadding(dp(14), dp(8), dp(14), dp(8))
                    background = rounded(if (on) pink else Color.TRANSPARENT, if (on) null else sub, radius = 18)
                    setOnClickListener { keep(); m.everyMin = h; render() }
                }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) })
            }
            content.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) }, matchWrap(8))
            content.addView(label("⏰ " + L("آخر تذكير الساعة ", "Last one at ") + Days.timeLabel(maxOf(m.untilMin, m.minute)) + "  ✎", 14f, pink).apply {
                setPadding(dp(4), dp(10), dp(4), dp(4))
                setOnClickListener { keep(); pickTime(L("آخر تذكير", "Last reminder"), maxOf(m.untilMin, m.minute)) { m.untilMin = it; render() } }
            })
        }

        sectionTitle(L("الصوت", "Sound"))
        content.addView(choiceCard("🔔", L("إشعار مكتوب بس", "Text notification only"), null, !m.voice && m.audio == null, pink) {
            keep(); m.voice = false; m.audio = null; render()
        }, matchWrap(6))
        content.addView(choiceCard("🔊", L("وكمان تتقري بصوت", "Also read it out loud"), L("بصوت الموبايل، حتى والتطبيق مقفول", "Phone voice, even with the app closed"), m.voice, pink) {
            keep(); m.voice = true; m.audio = null; render()
        }, matchWrap(6))
        content.addView(choiceCard("🎵", L("ملف صوت من الموبايل", "A sound file from the phone"),
            m.audio?.let { it.substringAfter("_").substringBeforeLast(".") + L(" · دوس لتغييره", " · tap to change") } ?: L("mp3 أو أي ملف صوت، زي ذكر مسجّل", "mp3 or any audio, like a recorded dhikr"),
            m.audio != null, pink) {
            keep()
            val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "audio/*" }
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(pick, reqMemoAudio)
            } catch (e: ActivityNotFoundException) { Toast.makeText(this, L("مش لاقي ملفات", "No file picker"), Toast.LENGTH_LONG).show() }
        }, matchWrap(6))
        if (m.voice || m.audio != null) {
            content.addView(label("▶  " + L("اسمعها", "Listen"), 14f, pink).apply {
                setPadding(dp(4), dp(8), dp(4), dp(4))
                setOnClickListener {
                    val f = m.audio?.let { java.io.File(Memos.dir(this@MainActivity), it) }?.takeIf { it.exists() }
                    if (f != null) Memos.playFile(this@MainActivity, f)
                    else { val t = input.text.toString().trim(); if (t.isNotEmpty()) Memos.speak(this@MainActivity, t) }
                }
            })
        }

        content.addView(label("✔  " + L("حفظ", "Save"), 17f, Color.BLACK, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(15), dp(12), dp(15))
            background = rounded(accent, radius = 40)
            setOnClickListener {
                val text = input.text.toString().trim()
                if (text.isEmpty()) { input.error = L("اكتب التذكرة الأول", "Write the reminder first"); return@setOnClickListener }
                m.text = text
                m.on = true
                if (!m.daily && m.nextAt() == null) {
                    Toast.makeText(this@MainActivity, L("الوقت ده عدّى، اختار وقت أو يوم تاني", "That time has passed"), Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                val all = Memos.load(this@MainActivity)
                val i = all.indexOfFirst { it.id == m.id }
                if (i >= 0) all[i] = m else all.add(m)
                Memos.save(this@MainActivity, all)
                memoDraft = null; memoText = null
                Toast.makeText(this@MainActivity, L("اتحفظت ✔", "Saved ✔"), Toast.LENGTH_SHORT).show()
                back()
            }
        }, matchWrap(22))
        if (existing != null) {
            content.addView(label(L("امسح التذكرة", "Delete reminder"), 14f, red).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(16), 0, dp(6))
                setOnClickListener {
                    Trash.add(this@MainActivity, TrashItem(kind = "memo", label = existing.text, data = existing.toJson()))
                    Reminders.cancelMemo(this@MainActivity, existing.id)
                    Memos.save(this@MainActivity, Memos.load(this@MainActivity).filter { it.id != existing.id })
                    memoDraft = null; memoText = null
                    Toast.makeText(this@MainActivity, L("اتنقلت لسلة المهملات 🗑", "Moved to the bin 🗑"), Toast.LENGTH_SHORT).show()
                    back()
                }
            }, matchWrap())
        }
    }

    // ---------------- Recycle bin ----------------

    private fun renderTrash() {
        header(L("سلة المهملات", "Recycle bin"), showBack = true)
        content.addView(label(L("اللي بتمسحه بيفضل هنا ${Trash.KEEP_DAYS} أيام، ولو مرجّعتهوش بيتمسح نهائي.",
            "Deleted things stay here ${Trash.KEEP_DAYS} days, then they're gone for good."), 13f, sub).apply { setPadding(0, dp(6), 0, dp(6)) })
        val items = Trash.load(this)
        if (items.isEmpty()) {
            content.addView(label("🗑\n" + L("السلة فاضية", "The bin is empty"), 15f, sub).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(40), 0, 0)
            }, matchWrap())
            return
        }
        for (item in items) {
            val icon = when (item.kind) { "section" -> "🗂"; "appt" -> "📅"; "memo" -> "🤍"; "note" -> "📝"; "folder" -> "📒"; else -> "☑" }
            val kindName = when (item.kind) {
                "section" -> L("قسم ومهامه", "Section"); "appt" -> L("معاد", "Appointment"); "memo" -> L("تذكرة", "Reminder")
                "note" -> L("ملاحظة", "Note"); "folder" -> L("قسم ملاحظات", "Notes folder"); else -> L("مهمة", "Task")
            }
            val card = column().apply {
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = rounded(cardColor(), radius = 16)
            }
            val top = row()
            top.addView(label(icon, 20f).apply { setPadding(0, 0, dp(10), 0) })
            val col = column()
            col.addView(label(item.label, 15f, bold = true).apply { maxLines = 2 })
            col.addView(label(kindName + " · " + L("هتتمسح بعد ${item.daysLeft()} يوم", "gone in ${item.daysLeft()} days"), 12f, sub))
            top.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(top)
            val actions = row().apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL; setPadding(0, dp(8), 0, 0) }
            actions.addView(label(L("امسح نهائي", "Delete forever"), 13f, red).apply {
                setPadding(dp(10), dp(8), dp(10), dp(8))
                setOnClickListener {
                    Sheet.Builder(this@MainActivity)
                        .setTitle(L("تمسحها نهائي؟", "Delete forever?"))
                        .setPositiveButton(L("امسح", "Delete")) { _, _ -> Trash.remove(this@MainActivity, item.id, true); render() }
                        .setNegativeButton(L("لأ", "No"), null).show()
                }
            })
            actions.addView(label("↩  " + L("رجّع", "Restore"), 14f, Color.BLACK, bold = true).apply {
                setPadding(dp(16), dp(8), dp(16), dp(8))
                background = rounded(accent, radius = 40)
                setOnClickListener { restore(item) }
            })
            card.addView(actions, matchWrap())
            content.addView(card, matchWrap(8))
        }
        content.addView(label(L("فضّي السلة", "Empty the bin"), 14f, red).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(18), 0, dp(8))
            setOnClickListener {
                Sheet.Builder(this@MainActivity)
                    .setTitle(L("تمسح كل اللي في السلة نهائي؟", "Delete everything in the bin?"))
                    .setPositiveButton(L("امسح", "Delete")) { _, _ -> Trash.empty(this@MainActivity); render() }
                    .setNegativeButton(L("لأ", "No"), null).show()
            }
        }, matchWrap())
    }

    private fun restore(item: TrashItem) {
        val d = item.data
        fun tasksFrom(key: String) = d.optJSONArray(key)?.let { a -> (0 until a.length()).map { Task.fromJson(a.getJSONObject(it)) } } ?: emptyList()
        when (item.kind) {
            "task" -> {
                val back = tasksFrom("tasks").filter { b -> tasks.none { it.id == b.id } }
                tasks.addAll(back); save(); back.forEach { Reminders.schedule(this, it) }
            }
            "section" -> {
                val c = Category.fromJson(d.getJSONObject("cat"))
                if (cats.none { it.id == c.id }) { cats.add(c); saveCats() }
                val back = tasksFrom("tasks").filter { b -> tasks.none { it.id == b.id } }
                tasks.addAll(back); save(); back.forEach { Reminders.schedule(this, it) }
            }
            "memo" -> {
                val m = Memo.fromJson(d)
                val all = Memos.load(this)
                if (all.none { it.id == m.id }) { all.add(m); Memos.save(this, all) }
            }
            "appt" -> {
                val a = Appointment.fromJson(d)
                if (appts.none { it.id == a.id }) { appts.add(a); Appointments.save(this, appts) }
            }
            else -> if (!restoreNotes(item)) return
        }
        Trash.remove(this, item.id, false)
        Toast.makeText(this, L("رجعت ✔", "Restored ✔"), Toast.LENGTH_SHORT).show()
        render()
    }

    private fun restoreNotes(item: TrashItem): Boolean {
        val d = item.data
        val folders = Notes.folders(this)
        val notes = Notes.notes(this)
        when (item.kind) {
            "note" -> {
                val n = Note.fromJson(d)
                if (folders.none { it.id == n.folderId }) {
                    // Its folder is gone: put it in a new one.
                    val f = NoteFolder(name = L("ملاحظات راجعة", "Restored notes"), order = folders.size + 1)
                    folders.add(f); Notes.saveFolders(this, folders); n.folderId = f.id
                }
                if (notes.none { it.id == n.id }) notes.add(n)
            }
            "folder" -> {
                val f = NoteFolder.fromJson(d.getJSONObject("folder"))
                if (folders.none { it.id == f.id }) { folders.add(f); Notes.saveFolders(this, folders) }
                val arr = d.optJSONArray("notes") ?: org.json.JSONArray()
                for (i in 0 until arr.length()) {
                    val n = Note.fromJson(arr.getJSONObject(i))
                    if (notes.none { it.id == n.id }) notes.add(n)
                }
            }
            else -> return false
        }
        Notes.saveNotes(this, notes)
        return true
    }

    // ---------------- Notes ----------------

    private var editingNoteId: String? = null
    private var noteTitleField: EditText? = null
    private var noteBodyField: EditText? = null

    private fun commitNoteEdits() {
        val id = editingNoteId ?: return
        val title = noteTitleField?.text?.toString()
        val body = noteBodyField?.text?.toString()
        editingNoteId = null; noteTitleField = null; noteBodyField = null
        val all = Notes.notes(this)
        val n = all.firstOrNull { it.id == id } ?: return
        if (title != null && body != null && (title != n.title || body != n.body)) {
            n.title = title; n.body = body; n.updatedAt = System.currentTimeMillis()
            Notes.saveNotes(this, all)
        }
    }

    private fun folderColor(f: NoteFolder) = Cats.colors[f.color.coerceIn(0, Cats.colors.size - 1)]

    private fun renderNotes() {
        header(L("ملاحظاتي", "My notes"))
        val folders = Notes.folders(this)
        val notes = Notes.notes(this)
        content.addView(label(L("أقسام للملاحظات: اكتب، ضيف صور، وحوّل أي قسم لـ PDF.", "Folders for notes: write, add pictures, export any folder as PDF."), 13f, sub).apply {
            setPadding(0, dp(6), 0, dp(4))
        })
        val cells = folders.map { f ->
            val color = folderColor(f)
            val inF = notes.filter { it.folderId == f.id }.sortedByDescending { it.updatedAt }
            column().apply {
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = rounded(tinted(color), withAlpha(color, 0.25f), radius = 16)
                minimumHeight = dp(110)
                setOnClickListener { go(Screen(NFOLDER, f.id)) }
                setOnLongClickListener { folderMenu(f); true }
                addView(label(f.icon + "  " + f.name, 15f, color, bold = true).apply { maxLines = 1 })
                inF.take(3).forEach { n ->
                    addView(label("• " + n.title.ifBlank { n.body.lineSequence().firstOrNull() ?: "" }.ifBlank { "🖼" }, 12f, sub).apply {
                        maxLines = 1; setPadding(0, dp(3), 0, 0)
                    })
                }
                addView(label(L("${inF.size} ملاحظة", "${inF.size} notes"), 11f, color).apply { setPadding(0, dp(6), 0, 0) })
            } as View
        } + label("+  " + L("قسم جديد", "New folder"), 14f, sub).apply {
            gravity = Gravity.CENTER
            minimumHeight = dp(110)
            background = rounded(Color.TRANSPARENT, starOff, radius = 16, dashed = true)
            setOnClickListener { folderDialog(null) }
        }
        cells.chunked(2).forEach { pair ->
            val r = row().apply { gravity = Gravity.TOP }
            pair.forEachIndexed { i, v -> r.addView(v, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i == 1) marginStart = dp(10) }) }
            if (pair.size == 1) r.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(10) })
            content.addView(r, matchWrap(10))
        }
    }

    private fun folderDialog(existing: NoteFolder?) {
        var color = existing?.color ?: 2
        var icon = existing?.icon ?: Notes.folderIcons[0]
        val box = column().apply { setPadding(dp(22), dp(8), dp(22), dp(4)); layoutDirection = direction() }
        val name = EditText(this).apply {
            hint = L("اسم القسم (فيزيا، كيميا، أفكار...)", "Folder name")
            setText(existing?.name ?: "")
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        box.addView(name)
        val colorRow = row()
        val colorViews = mutableListOf<View>()
        fun paint() = colorViews.forEachIndexed { i, v ->
            v.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Cats.colors[i]); if (i == color) setStroke(dp(3), white) }
        }
        Cats.colors.forEachIndexed { i, _ ->
            val v = View(this).apply { setOnClickListener { color = i; paint() } }
            colorViews.add(v); colorRow.addView(v, LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginEnd = dp(6) })
        }
        paint()
        box.addView(HorizontalScrollView(this).apply { addView(colorRow) }, matchWrap(12))
        val iconViews = mutableListOf<TextView>()
        fun paintIcons() = iconViews.forEach { v -> v.background = if (v.text.toString() == icon) rounded(Color.parseColor("#3C4043"), radius = 10) else null }
        Notes.folderIcons.toList().chunked(6).forEach { chunk ->
            val r = row()
            chunk.forEach { ic ->
                val v = label(ic, 22f).apply { gravity = Gravity.CENTER; setOnClickListener { icon = ic; paintIcons() } }
                iconViews.add(v); r.addView(v, LinearLayout.LayoutParams(0, dp(42), 1f))
            }
            box.addView(r)
        }
        paintIcons()
        val dialog = Sheet.Builder(this)
            .setTitle(if (existing == null) L("قسم ملاحظات جديد", "New notes folder") else L("تعديل القسم", "Edit folder"))
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton(L("حفظ", "Save"), null)
            .setNegativeButton(L("إلغاء", "Cancel"), null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(Sheet.BUTTON_POSITIVE).setOnClickListener {
                val n = name.text.toString().trim()
                if (n.isEmpty()) { name.error = L("اكتب اسم القسم", "Enter a name"); return@setOnClickListener }
                val all = Notes.folders(this)
                if (existing == null) all.add(NoteFolder(name = n, color = color, icon = icon, order = (all.maxOfOrNull { it.order } ?: 0) + 1))
                else all.firstOrNull { it.id == existing.id }?.let { it.name = n; it.color = color; it.icon = icon }
                Notes.saveFolders(this, all)
                dialog.dismiss(); render()
            }
        }
        dialog.show()
    }

    private fun exportPdf(f: NoteFolder) {
        pdfFolderId = f.id
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/pdf"
            putExtra(Intent.EXTRA_TITLE, f.name.replace(Regex("[\\\\/:*?\"<>|]"), " ") + ".pdf")
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(i, reqNotePdf)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, L("مش لاقي مكان أحفظ فيه", "No place to save"), Toast.LENGTH_LONG).show()
        }
    }

    private fun folderMenu(f: NoteFolder) {
        Sheet.Builder(this)
            .setTitle(f.icon + "  " + f.name)
            .setItems(arrayOf(
                L("تعديل الاسم واللون", "Edit name and color"),
                "📄 " + L("حوّله PDF ونزّله", "Export as PDF"),
                L("حرّكه لقدام", "Move earlier"), L("حرّكه لورا", "Move later"),
                "🗑 " + L("امسح القسم وملاحظاته", "Delete folder and notes")
            )) { _, w ->
                when (w) {
                    0 -> folderDialog(f)
                    1 -> exportPdf(f)
                    2, 3 -> {
                        val all = Notes.folders(this)
                        val i = all.indexOfFirst { it.id == f.id }
                        val j = if (w == 2) i - 1 else i + 1
                        if (i >= 0 && j in all.indices) {
                            val tmp = all[i]; all[i] = all[j]; all[j] = tmp
                            all.forEachIndexed { k, x -> x.order = k + 1 }
                            Notes.saveFolders(this, all); render()
                        }
                    }
                    4 -> Sheet.Builder(this)
                        .setTitle(L("تمسح \"${f.name}\" وملاحظاته؟", "Delete \"${f.name}\" and its notes?"))
                        .setMessage(L("هيروح لسلة المهملات ${Trash.KEEP_DAYS} أيام", "It goes to the bin for ${Trash.KEEP_DAYS} days"))
                        .setPositiveButton(L("امسح", "Delete")) { _, _ ->
                            val notes = Notes.notes(this)
                            val arr = org.json.JSONArray(); notes.filter { it.folderId == f.id }.forEach { arr.put(it.toJson()) }
                            Trash.add(this, TrashItem(kind = "folder", label = f.icon + " " + f.name,
                                data = org.json.JSONObject().put("folder", f.toJson()).put("notes", arr)))
                            Notes.saveNotes(this, notes.filter { it.folderId != f.id })
                            Notes.saveFolders(this, Notes.folders(this).filter { it.id != f.id })
                            if (screen.kind == NFOLDER) tab(NOTES) else render()
                        }
                        .setNegativeButton(L("لأ", "No"), null).show()
                }
            }.show()
    }

    private fun renderFolder(id: String) {
        val f = Notes.folders(this).firstOrNull { it.id == id } ?: run { tab(NOTES); return }
        val color = folderColor(f)
        header(f.icon + "  " + f.name, color, showBack = true) { folderMenu(f) }
        // Notes opened and left empty aren't kept.
        Notes.notes(this).let { all -> if (all.any { it.isEmpty() }) Notes.saveNotes(this, all.filter { !it.isEmpty() }) }
        val notes = Notes.notes(this).filter { it.folderId == f.id }.sortedByDescending { it.updatedAt }

        val actions = row()
        actions.addView(label("+  " + L("ملاحظة جديدة", "New note"), 15f, color).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(13), dp(12), dp(13))
            background = rounded(cardColor())
            setOnClickListener {
                val all = Notes.notes(this@MainActivity)
                val n = Note(folderId = f.id)
                all.add(n); Notes.saveNotes(this@MainActivity, all)
                go(Screen(NOTE, n.id))
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        actions.addView(label("📄 PDF", 15f, white).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(13), dp(16), dp(13))
            background = rounded(cardColor())
            setOnClickListener { exportPdf(f) }
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        content.addView(actions, matchWrap(12))

        if (notes.isEmpty()) {
            content.addView(label("📝\n" + L("مفيش ملاحظات لسه", "No notes yet"), 15f, sub).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(36), 0, 0)
            }, matchWrap())
            return
        }
        // Two columns like Keep: each note goes under the shorter column.
        val cols = row().apply { gravity = Gravity.TOP }
        val left = column(); val right = column()
        cols.addView(left, LinearLayout.LayoutParams(0, -2, 1f))
        cols.addView(right, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(10) })
        var hl = 0; var hr = 0
        for (n in notes) {
            val card = column().apply {
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = rounded(cardColor(), withAlpha(color, 0.2f), radius = 14)
                setOnClickListener { go(Screen(NOTE, n.id)) }
            }
            var weight = 2
            n.images.firstOrNull()?.let { img ->
                Notes.thumb(this, img, 400)?.let { bmp ->
                    card.addView(ImageView(this).apply {
                        setImageBitmap(bmp); adjustViewBounds = true; scaleType = ImageView.ScaleType.CENTER_CROP
                        clipToOutline = true; background = rounded(Color.TRANSPARENT, radius = 10)
                        maxHeight = dp(160)
                    }, matchWrap())
                    weight += 5
                }
            }
            if (n.title.isNotBlank()) card.addView(label(n.title, 15f, bold = true).apply { setPadding(0, dp(6), 0, dp(2)) })
            if (n.body.isNotBlank()) {
                card.addView(label(n.body, 13f, sub).apply { maxLines = 8 })
                weight += minOf(8, n.body.lines().size + n.body.length / 40)
            }
            if (n.images.size > 1) card.addView(label("🖼 ${n.images.size}", 11f, sub).apply { setPadding(0, dp(4), 0, 0) })
            if (hl <= hr) { left.addView(card, matchWrap(if (left.childCount == 0) 0 else 10)); hl += weight }
            else { right.addView(card, matchWrap(if (right.childCount == 0) 0 else 10)); hr += weight }
        }
        content.addView(cols, matchWrap())
    }

    // ---- Voice recordings inside a note ----
    private var recorder: android.media.MediaRecorder? = null
    private var recFile: String? = null
    private var recNoteId: String? = null
    private var recStartedAt = 0L
    private var recLabel: TextView? = null
    private var notePlayer: android.media.MediaPlayer? = null
    private var playingAudio: String? = null

    private fun audioLength(name: String): String = try {
        val r = android.media.MediaMetadataRetriever()
        r.setDataSource(Notes.image(this, name).absolutePath)
        val ms = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        r.release()
        "%d:%02d".format(Locale.US, ms / 60000, (ms / 1000) % 60)
    } catch (e: Exception) { "" }

    private fun stopNotePlayback() {
        try { notePlayer?.stop() } catch (e: Exception) { }
        try { notePlayer?.release() } catch (e: Exception) { }
        notePlayer = null; playingAudio = null
    }

    private fun startRecording(noteId: String) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), reqMic)
            Toast.makeText(this, L("اسمح بالميكروفون وبعدين دوس سجّل", "Allow the microphone, then tap Record"), Toast.LENGTH_LONG).show()
            return
        }
        stopNotePlayback()
        val name = "rec_" + System.currentTimeMillis() + ".m4a"
        try {
            val r = if (Build.VERSION.SDK_INT >= 31) android.media.MediaRecorder(this) else @Suppress("DEPRECATION") android.media.MediaRecorder()
            r.setAudioSource(android.media.MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(android.media.MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(android.media.MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(96_000)
            r.setOutputFile(Notes.image(this, name).absolutePath)
            r.prepare(); r.start()
            recorder = r; recFile = name; recNoteId = noteId; recStartedAt = System.currentTimeMillis()
            handler.post(recTicker)
        } catch (e: Exception) {
            try { recorder?.release() } catch (x: Exception) { }
            recorder = null; recFile = null
            Notes.image(this, name).delete()
            Toast.makeText(this, L("مقدرتش أبدأ التسجيل", "Couldn't start recording"), Toast.LENGTH_LONG).show()
        }
    }

    private val recTicker = object : Runnable {
        override fun run() {
            if (recorder == null) return
            val s = (System.currentTimeMillis() - recStartedAt) / 1000
            recLabel?.text = "⏹ " + L("إيقاف التسجيل", "Stop") + "  ·  %d:%02d".format(Locale.US, s / 60, s % 60)
            handler.postDelayed(this, 500)
        }
    }

    /** Stops the recording and attaches it to its note. */
    private fun finishRecording(redraw: Boolean = true) {
        val r = recorder ?: return
        val name = recFile; val id = recNoteId
        recorder = null; recFile = null
        handler.removeCallbacks(recTicker)
        var ok = true
        try { r.stop() } catch (e: Exception) { ok = false }
        try { r.release() } catch (e: Exception) { }
        if (name == null || id == null) return
        if (!ok || System.currentTimeMillis() - recStartedAt < 800) { Notes.image(this, name).delete() }
        else {
            commitNoteEdits()
            val all = Notes.notes(this)
            all.firstOrNull { it.id == id }?.let { it.audios.add(name); it.updatedAt = System.currentTimeMillis() }
            Notes.saveNotes(this, all)
        }
        if (redraw) render()
    }

    private fun noteVoiceSection(n: Note) {
        val box = column().apply { setPadding(0, dp(8), 0, 0) }
        n.audios.forEachIndexed { i, a ->
            val r = row().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(10), dp(14), dp(10))
                background = rounded(cardColor())
            }
            val playing = playingAudio == a
            r.addView(label(if (playing) "⏸" else "▶", 20f, accent).apply {
                setPadding(0, 0, dp(12), 0)
                setOnClickListener {
                    val was = playing
                    stopNotePlayback()
                    if (!was) {
                        try {
                            notePlayer = android.media.MediaPlayer().apply {
                                setDataSource(Notes.image(this@MainActivity, a).absolutePath)
                                setOnCompletionListener { stopNotePlayback(); render() }
                                prepare(); start()
                            }
                            playingAudio = a
                        } catch (e: Exception) { stopNotePlayback() }
                    }
                    commitNoteEdits(); render()
                }
            })
            r.addView(label("🎙 " + L("تسجيل ${i + 1}", "Recording ${i + 1}") + "  ·  " + audioLength(a), 14f), LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(label("✕", 16f, sub).apply {
                setPadding(dp(10), 0, 0, 0)
                setOnClickListener {
                    Sheet.Builder(this@MainActivity).setTitle(L("تمسح التسجيل ده؟", "Delete this recording?"))
                        .setPositiveButton(L("امسح", "Delete")) { _, _ ->
                            commitNoteEdits(); stopNotePlayback()
                            val all = Notes.notes(this@MainActivity)
                            all.firstOrNull { it.id == n.id }?.let { it.audios.remove(a); it.updatedAt = System.currentTimeMillis() }
                            Notes.saveNotes(this@MainActivity, all)
                            Notes.image(this@MainActivity, a).delete()
                            render()
                        }.setNegativeButton(L("لأ", "No"), null).show()
                }
            })
            box.addView(r, matchWrap(6))
        }
        val recording = recorder != null && recNoteId == n.id
        val btn = label(if (recording) "⏹ " + L("إيقاف التسجيل", "Stop") else "🎙 " + L("سجّل صوتك", "Record your voice"), 15f,
            if (recording) Color.BLACK else white, bold = recording).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(13), dp(12), dp(13))
            background = if (recording) Ui.shape(Ui.RED, null, Ui.pill(this@MainActivity))
                         else Ui.shape(Color.TRANSPARENT, Color.argb(110, 154, 160, 166), Ui.pill(this@MainActivity), 1.5f)
            setOnClickListener { if (recorder != null) finishRecording() else { commitNoteEdits(); startRecording(n.id); render() } }
        }
        recLabel = if (recording) btn else null
        box.addView(btn, matchWrap(6))
        content.addView(box, matchWrap())
    }

    private fun renderNote(id: String) {
        val n = Notes.notes(this).firstOrNull { it.id == id } ?: run { back(); return }
        val f = Notes.folders(this).firstOrNull { it.id == n.folderId }
        val color = f?.let { folderColor(it) } ?: accent
        header(f?.let { it.icon + "  " + it.name } ?: "", color, showBack = true) {
            Sheet.Builder(this).setItems(arrayOf(
                "🗑 " + L("امسح الملاحظة", "Delete note"), "📂 " + L("انقلها لقسم تاني", "Move to another folder")
            )) { _, w ->
                if (w == 0) {
                    commitNoteEdits()
                    val all = Notes.notes(this)
                    all.firstOrNull { it.id == n.id }?.let { cur ->
                        if (!cur.isEmpty()) Trash.add(this, TrashItem(kind = "note", label = cur.title.ifBlank { cur.body.take(40) }.ifBlank { "🖼" }, data = cur.toJson()))
                    }
                    Notes.saveNotes(this, all.filter { it.id != n.id })
                    Toast.makeText(this, L("اتنقلت لسلة المهملات 🗑", "Moved to the bin 🗑"), Toast.LENGTH_SHORT).show()
                    back()
                } else {
                    val folders = Notes.folders(this)
                    Sheet.Builder(this).setItems(folders.map { it.icon + " " + it.name }.toTypedArray()) { _, i ->
                        commitNoteEdits()
                        val all = Notes.notes(this)
                        all.firstOrNull { it.id == n.id }?.folderId = folders[i].id
                        Notes.saveNotes(this, all)
                        stack.removeAt(stack.size - 1)
                        if (screen.kind == NFOLDER) stack[stack.size - 1] = Screen(NFOLDER, folders[i].id)
                        stack.add(Screen(NOTE, n.id))
                        render()
                    }.show()
                }
            }.show()
        }

        val title = EditText(this).apply {
            setText(n.title)
            tag = "plain"
            hint = L("العنوان", "Title")
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
            setTextColor(white); setHintTextColor(starOff)
            setTypeface(typeface, Typeface.BOLD)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            background = null
            setPadding(0, dp(12), 0, dp(4))
        }
        content.addView(title, matchWrap())
        val body = EditText(this).apply {
            setText(n.body)
            tag = "plain"
            hint = L("اكتب ملاحظتك... (اكتب 1. في أول السطر وهتبقى قايمة مرقّمة)", "Write your note... (start a line with 1. for a numbered list)")
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(white); setHintTextColor(starOff)
            minLines = 6
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            background = null
            setPadding(0, dp(4), 0, dp(4))
        }
        ListContinuer.attach(body)
        editingNoteId = n.id; noteTitleField = title; noteBodyField = body

        val full = resources.displayMetrics.widthPixels - dp(32)
        fun pictureFrame(i: Int, img: String): FrameLayout? {
            val bmp = Notes.thumb(this, img, 1200) ?: return null
            val frame = FrameLayout(this)
            frame.addView(ImageView(this).apply {
                setImageBitmap(bmp); adjustViewBounds = true
                clipToOutline = true; background = rounded(Color.TRANSPARENT, radius = 14)
                setOnClickListener { showImage(img) }
                setOnLongClickListener { pictureMenu(n.id, i); true }
            }, FrameLayout.LayoutParams(-1, -2))
            frame.addView(label("✕", 14f, white, bold = true).apply {
                gravity = Gravity.CENTER
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(170, 0, 0, 0)) }
                contentDescription = L("شيل الصورة", "Remove picture")
                setOnClickListener {
                    Sheet.Builder(this@MainActivity).setTitle(L("تشيل الصورة دي؟", "Remove this picture?"))
                        .setPositiveButton(L("شيل", "Remove")) { _, _ ->
                            commitNoteEdits()
                            val all = Notes.notes(this@MainActivity)
                            all.firstOrNull { it.id == n.id }?.let { it.images.removeAt(i); it.sizes.remove(img); it.positions.remove(img); it.updatedAt = System.currentTimeMillis() }
                            Notes.saveNotes(this@MainActivity, all)
                            Notes.image(this@MainActivity, img).delete()
                            render()
                        }.setNegativeButton(L("لأ", "No"), null).show()
                }
            }, FrameLayout.LayoutParams(dp(28), dp(28), Gravity.TOP or Gravity.END).apply { setMargins(dp(6), dp(6), dp(6), dp(6)) })
            return frame
        }

        // Pictures "beside the text" float inside the text itself: the text runs around them and
        // continues under them, like in a Word or PDF page.
        val sideImgs = n.images.withIndex().filter { (n.positions[it.value] ?: 0) != 0 }
        var bodyView: View = body
        if (sideImgs.isNotEmpty()) {
            val wrapOnRight = (n.positions[sideImgs.first().value] ?: 2) == 2
            val naturalIsRight = Lang.isArabic
            val flip = wrapOnRight != naturalIsRight
            val pct = minOf(55, sideImgs.maxOf { n.sizes[it.value] ?: 40 })
            val width = full * pct / 100
            val wrapCol = column()
            sideImgs.forEach { (i, img) ->
                pictureFrame(i, img)?.let { wrapCol.addView(it, matchWrap(if (wrapCol.childCount == 0) 0 else 8)) }
            }
            val gap = dp(12)
            // Physical left/right, whatever the app language is.
            val frame = FrameLayout(this).apply { layoutDirection = View.LAYOUT_DIRECTION_LTR }
            frame.addView(body, FrameLayout.LayoutParams(-1, -2))
            frame.addView(wrapCol, FrameLayout.LayoutParams(width, -2, Gravity.TOP or (if (wrapOnRight) Gravity.RIGHT else Gravity.LEFT)))
            fun apply() {
                if (wrapCol.height <= 0) return
                val lineH = body.lineHeight.coerceAtLeast(1)
                val need = wrapCol.height + dp(8)
                body.minHeight = need
                applyTextWrap(body, (need + lineH - 1) / lineH, width + gap, flip)
            }
            ListContinuerHook.after(body) { body.post { apply() } }
            frame.post { apply(); body.post { apply() } }
            bodyView = frame
        }
        content.addView(bodyView, matchWrap())
        noteVoiceSection(n)

        // Pictures under the text
        n.images.forEachIndexed { i, img ->
            if ((n.positions[img] ?: 0) != 0) return@forEachIndexed
            val frame = pictureFrame(i, img) ?: return@forEachIndexed
            val pct = n.sizes[img] ?: 100
            content.addView(frame, LinearLayout.LayoutParams(full * pct / 100, -2).apply {
                topMargin = dp(10); gravity = Gravity.CENTER_HORIZONTAL
            })
        }
        if (n.images.isNotEmpty()) content.addView(label(L("اضغط ضغطة طويلة على أي صورة عشان تحطها جنب الكلام أو تغيّر حجمها أو مكانها", "Long-press a picture to put it beside the text, resize or move it"), 11f, sub).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0)
        }, matchWrap())

        val tools = row()
        tools.addView(label("🖼  " + L("ضيف صورة", "Add picture"), 14f, color).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = rounded(cardColor())
            setOnClickListener {
                commitNoteEdits()
                editingNoteId = n.id; noteTitleField = title; noteBodyField = body
                val pick = Intent(Intent.ACTION_GET_CONTENT).apply { type = "image/*"; addCategory(Intent.CATEGORY_OPENABLE) }
                try {
                    @Suppress("DEPRECATION")
                    startActivityForResult(Intent.createChooser(pick, null), reqNoteImage)
                } catch (e: ActivityNotFoundException) { }
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        tools.addView(label("🎤  " + L("اكتب بصوتك", "Voice"), 14f, color).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = rounded(cardColor())
            setOnClickListener { listenInto(body) }
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        content.addView(tools, matchWrap(14))
        content.addView(label(L("بتتحفظ لوحدها", "Saved automatically"), 11f, sub).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, 0) }, matchWrap())
    }

    // UpdateLayout makes the text re-flow right away when this span is added or removed.
    private class WrapSpan(private val lines: Int, private val margin: Int) :
        android.text.style.LeadingMarginSpan.LeadingMarginSpan2, android.text.style.UpdateLayout {
        override fun getLeadingMargin(first: Boolean) = margin
        override fun getLeadingMarginLineCount() = lines
        override fun drawLeadingMargin(c: Canvas, p: Paint, x: Int, dir: Int, top: Int, baseline: Int, bottom: Int,
                                       text: CharSequence, start: Int, end: Int, first: Boolean, layout: android.text.Layout) {}
    }

    /** Makes the first [totalLines] lines of the text leave [margin] pixels free, so a picture can sit there. */
    private fun applyTextWrap(body: EditText, totalLines: Int, margin: Int, flip: Boolean) {
        val ed = body.text ?: return
        ed.getSpans(0, ed.length, WrapSpan::class.java).forEach { ed.removeSpan(it) }
        ed.getSpans(0, ed.length, android.text.style.AlignmentSpan::class.java).forEach { ed.removeSpan(it) }
        // Picture on the side opposite to where lines start: lines start on the other side, aligned back to this one.
        body.textDirection = if (!flip) View.TEXT_DIRECTION_FIRST_STRONG
            else if (Lang.isArabic) View.TEXT_DIRECTION_LTR else View.TEXT_DIRECTION_RTL
        if (flip && ed.isNotEmpty()) {
            ed.setSpan(android.text.style.AlignmentSpan.Standard(android.text.Layout.Alignment.ALIGN_OPPOSITE), 0, ed.length,
                android.text.Spannable.SPAN_PARAGRAPH)
        }
        val layout = body.layout
        var remaining = totalLines
        var start = 0
        val text = ed.toString()
        while (remaining > 0 && start <= text.length) {
            val nl = text.indexOf('\n', start)
            val end = if (nl < 0) text.length else nl + 1
            if (end > start) ed.setSpan(WrapSpan(remaining, margin), start, end, android.text.Spannable.SPAN_PARAGRAPH)
            val used = if (layout != null && end > start) {
                layout.getLineForOffset((end - 1).coerceAtLeast(start)) - layout.getLineForOffset(start) + 1
            } else 1
            remaining -= maxOf(1, used)
            if (nl < 0) break
            start = end
        }
    }

    /** Long-press on a picture in a note: move it up or down, or change its size. */
    private fun pictureMenu(noteId: String, index: Int) {
        commitNoteEdits()
        val items = mutableListOf<Pair<String, (Note, String) -> Unit>>()
        val count = Notes.notes(this).firstOrNull { it.id == noteId }?.images?.size ?: return
        if (index > 0) items.add("⬆  " + L("حرّكها لفوق", "Move up") to { n, _ -> java.util.Collections.swap(n.images, index, index - 1) })
        if (index < count - 1) items.add("⬇  " + L("حرّكها لتحت", "Move down") to { n, _ -> java.util.Collections.swap(n.images, index, index + 1) })
        items.add("◧  " + L("جنب الكلام (على الشمال)", "Beside the text (left)") to { n, img -> n.positions[img] = 1; n.sizes[img] = minOf(n.sizes[img] ?: 40, 55) })
        items.add("◨  " + L("جنب الكلام (على اليمين)", "Beside the text (right)") to { n, img -> n.positions[img] = 2; n.sizes[img] = minOf(n.sizes[img] ?: 40, 55) })
        items.add("▭  " + L("تحت الكلام بعرض الصفحة", "Below the text, full width") to { n, img -> n.positions[img] = 0; n.sizes[img] = 100 })
        listOf(40 to L("صغيرة", "Small"), 60 to L("متوسطة", "Medium"), 80 to L("كبيرة", "Large"), 100 to L("بعرض الصفحة", "Full width")).forEach { (p, name) ->
            items.add("↔  " + L("الحجم: ", "Size: ") + name + " ($p%)" to { n, img ->
                n.sizes[img] = if ((n.positions[img] ?: 0) != 0) minOf(p, 55) else p
            })
        }
        Sheet.Builder(this).setItems(items.map { it.first }.toTypedArray()) { _, w ->
            val all = Notes.notes(this)
            val n = all.firstOrNull { it.id == noteId } ?: return@setItems
            val img = n.images.getOrNull(index) ?: return@setItems
            items[w].second(n, img)
            n.updatedAt = System.currentTimeMillis()
            Notes.saveNotes(this, all)
            render()
        }.show()
    }

    private fun showImage(name: String) {
        val bmp = Notes.thumb(this, name, 2000) ?: return
        val d = android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        d.setContentView(ImageView(this).apply {
            setImageBitmap(bmp); scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.BLACK)
            setOnClickListener { d.dismiss() }
        })
        d.show()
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

    private fun themeMenu() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(4), dp(8), dp(4)) }
        var dialog: Sheet? = null
        for (rowItems in Ui.THEMES.chunked(4)) {
            val r = LinearLayout(this).apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, dp(8)) }
            for ((hex, names) in rowItems) {
                val c = Color.parseColor(hex)
                val col = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    setOnClickListener {
                        Ui.saveTheme(this@MainActivity, hex)
                        dialog?.dismiss()
                        render()
                    }
                }
                col.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
                    background = Ui.shape(c, if (c == Ui.LIME) Color.WHITE else null, dp(23).toFloat(), 3f)
                })
                col.addView(label(L(names.first, names.second), 11f, sub).apply { setPadding(0, dp(4), 0, 0) })
                r.addView(col)
            }
            box.addView(r)
        }
        dialog = Sheet.Builder(this).setTitle(L("لون التطبيق", "App color")).setView(box).show()
    }

    private fun backgroundMenu() {
        Sheet.Builder(this)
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
                    render()
                }
            }.show()
    }

    private fun loadBackground() {
        val f = bgFile()
        if (!f.exists()) { bgImage.setImageDrawable(null); return }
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
            reqReminderSound, reqAlarmSound, reqTimerSound -> {
                @Suppress("DEPRECATION")
                val uri = data.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
                if (uri != null) {
                    if (requestCode == reqReminderSound) AppSettings.setReminderSound(this, uri.toString())
                    else if (requestCode == reqTimerSound) AppSettings.setTimerSound(this, uri.toString())
                    else AppSettings.setAlarmSound(this, uri.toString())
                    previewSound(uri)
                }
                render()
            }
            reqMemoAudio -> {
                val uri = data.data ?: return
                val name = try { Memos.addAudio(this, uri) } catch (e: Exception) { null }
                if (name == null) Toast.makeText(this, L("مقدرتش أفتح الملف ده", "Couldn't open that file"), Toast.LENGTH_LONG).show()
                else { memoDraft?.audio = name; memoDraft?.voice = false; render() }
            }
            reqNoteImage -> {
                val uri = data.data ?: return
                val n = Notes.notes(this).firstOrNull { it.id == screen.arg } ?: return
                commitNoteEdits()
                val name = try { Notes.addImage(this, uri) } catch (e: Exception) { null }
                if (name == null) { Toast.makeText(this, L("مقدرتش أفتح الصورة", "Couldn't open the picture"), Toast.LENGTH_LONG).show(); return }
                val all = Notes.notes(this)
                all.firstOrNull { it.id == n.id }?.let { it.images.add(name); it.updatedAt = System.currentTimeMillis() }
                Notes.saveNotes(this, all)
                render()
            }
            reqNotePdf -> {
                val uri = data.data ?: return
                val f = Notes.folders(this).firstOrNull { it.id == pdfFolderId } ?: return
                try {
                    contentResolver.openOutputStream(uri, "wt")?.use { out ->
                        Notes.writePdf(this, f, Notes.notes(this).filter { it.folderId == f.id }.sortedByDescending { it.updatedAt }, out)
                    }
                    Toast.makeText(this, L("اتحفظ الـ PDF ✔", "PDF saved ✔"), Toast.LENGTH_LONG).show()
                } catch (e: Exception) {
                    Toast.makeText(this, L("مقدرتش أعمل الـ PDF", "Couldn't make the PDF"), Toast.LENGTH_LONG).show()
                }
            }
            reqStatsExport -> {
                val uri = data.data ?: return
                val bmp = statsBitmap ?: return
                try {
                    contentResolver.openOutputStream(uri, "wt")?.use { out ->
                        if (statsAsPdf) {
                            val doc = android.graphics.pdf.PdfDocument()
                            val page = doc.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(bmp.width, bmp.height, 1).create())
                            page.canvas.drawBitmap(bmp, 0f, 0f, null)
                            doc.finishPage(page)
                            doc.writeTo(out); doc.close()
                        } else bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
                    }
                    Toast.makeText(this, L("اتحفظت ✔", "Saved ✔"), Toast.LENGTH_LONG).show()
                } catch (e: Exception) {
                    Toast.makeText(this, L("مقدرتش أحفظ", "Couldn't save"), Toast.LENGTH_LONG).show()
                }
                statsBitmap = null
            }
            reqBackupSave -> {
                val uri = data.data ?: return
                try {
                    commitTaskEdits(); save()
                    Backup.export(this, uri)
                    Toast.makeText(this, L("اتحفظت النسخة ✔", "Backup saved ✔"), Toast.LENGTH_LONG).show()
                } catch (e: Exception) {
                    Toast.makeText(this, L("مقدرتش أحفظ النسخة", "Couldn't save the backup"), Toast.LENGTH_LONG).show()
                }
            }
            reqBackupLoad -> {
                val uri = data.data ?: return
                val ok = try { Backup.import(this, uri) } catch (e: Exception) { false }
                if (ok) {
                    Lang.load(this)
                    Reminders.resetChannels(this)
                    tasks = Daily.ensure(this)
                    cats = store.loadCats()
                    appts = Appointments.load(this)
                    Toast.makeText(this, L("رجعت مهامك ✔", "Tasks restored ✔"), Toast.LENGTH_LONG).show()
                    recreate()
                } else {
                    Toast.makeText(this, L("الملف ده مش نسخة من التطبيق", "That file isn't a backup from this app"), Toast.LENGTH_LONG).show()
                }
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
                    render()
                } catch (e: Exception) {
                    Toast.makeText(this, L("مقدرتش أفتح الصورة دي", "Couldn't open that photo"), Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}
