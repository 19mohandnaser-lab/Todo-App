package com.todoapp.app

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * One digit of a flip clock: the lower half folds up onto the upper half, and the new digit shows.
 */
class FlipDigitView(context: Context) : View(context) {
    private var cur = '0'
    private var nxt = '0'
    private var p = 0f
    private var anim: ValueAnimator? = null

    private val card = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#161616") }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val line = Paint().apply { color = Color.parseColor("#0A0A0A") }
    private val shade = Paint().apply { color = Color.BLACK }
    var accentLine: Int = Color.parseColor("#0A0A0A")

    fun set(c: Char) {
        if (c == nxt) return                // already showing, or flipping to it
        anim?.cancel()                      // finishes the previous flip (cur = nxt)
        if (c == cur) return
        nxt = c
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 460
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { p = it.animatedValue as Float; invalidate() }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) { cur = nxt; p = 0f; anim = null; invalidate() }
            })
            start()
        }
    }

    /** Sets a digit right away, without the fold (first draw). */
    fun setNow(c: Char) { anim?.cancel(); cur = c; nxt = c; p = 0f; invalidate() }

    private fun face(canvas: Canvas, ch: Char, top: Boolean, shadeAlpha: Int) {
        val w = width.toFloat(); val h = height.toFloat(); val mid = h / 2
        val r = h * 0.07f
        canvas.save()
        val path = Path().apply { addRoundRect(RectF(0f, 0f, w, h), r, r, Path.Direction.CW) }
        canvas.clipPath(path)
        if (top) canvas.clipRect(0f, 0f, w, mid) else canvas.clipRect(0f, mid, w, h)
        canvas.drawRect(0f, 0f, w, h, card)
        text.textSize = h * 0.78f
        canvas.drawText(ch.toString(), w / 2, mid - (text.ascent() + text.descent()) / 2, text)
        if (shadeAlpha > 0) { shade.alpha = shadeAlpha; canvas.drawRect(0f, 0f, w, h, shade) }
        canvas.restore()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val mid = h / 2
        face(canvas, cur, true, 0)                       // upper half (old digit, covered at the end)
        face(canvas, if (p > 0f) nxt else cur, false, 0) // lower half (new digit, revealed as the flap rises)
        if (p > 0f) {
            val theta = p * Math.PI.toFloat()
            val c = cos(theta)
            val s = (70 * sin(theta)).toInt()
            canvas.save()
            canvas.translate(0f, mid)
            if (p < 0.5f) {
                canvas.scale(1f, c)
                canvas.translate(0f, -mid)
                face(canvas, cur, false, s)              // old lower half, folding up
            } else {
                canvas.scale(1f, -c)
                canvas.translate(0f, -mid)
                face(canvas, nxt, true, s)               // back of the flap = new upper half, landing
            }
            canvas.restore()
        }
        canvas.drawRect(0f, mid - h * 0.006f, w, mid + h * 0.006f, line)
    }
}

/** A thin rounded bar for how far through the session you are. */
private class SessionBar(context: Context) : View(context) {
    var fraction = 0f
    var color = Color.parseColor("#A3E635")
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        val h = height.toFloat(); val w = width.toFloat()
        p.color = Color.argb(40, 255, 255, 255); c.drawRoundRect(0f, 0f, w, h, h / 2, h / 2, p)
        p.color = color; c.drawRoundRect(0f, 0f, max(h, w * fraction.coerceIn(0f, 1f)), h, h / 2, h / 2, p)
    }
}

/**
 * Focus mode: landscape, black, nothing but the countdown as a flip clock. Tap to show or hide the buttons
 * (they fade away by themselves after a few seconds). Reads the study timer, which keeps running on its own.
 */
class FocusActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val digits = mutableListOf<FlipDigitView>()
    private lateinit var label: TextView
    private lateinit var bar: SessionBar
    private lateinit var pause: TextView
    private lateinit var controls: View
    private var first = true
    private val lime get() = Ui.LIME
    private val sky = Color.parseColor("#7DD3FC")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Lang.load(this)
        Ui.loadTheme(this)
        if (StudyTimer.phase(this) == StudyTimer.IDLE) { finish(); return }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.parseColor("#0A0A0A")))
        // Draw under the notch, the status bar and the navigation bar: the picture fills the whole screen.
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode = if (android.os.Build.VERSION.SDK_INT >= 30)
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = lp
        }
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let {
                it.hide(android.view.WindowInsets.Type.systemBars())
                it.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
        fun dp(v: Int) = Ui.dp(this, v)

        val dm = resources.displayMetrics
        val shortSide = min(dm.widthPixels, dm.heightPixels).toFloat()
        val screenW = max(dm.widthPixels, dm.heightPixels)
        // H:MM:SS, like the timer card: five flip digits and two colons, all centered on the screen.
        var dh = shortSide * 0.44f
        var dw = dh * 0.62f
        var gap = dh * 0.04f
        var colonW = dw * 0.42f
        val total = dw * 5 + gap * 10 + colonW * 2
        if (total > screenW * 0.9f) { val k = screenW * 0.9f / total; dh *= k; dw *= k; gap *= k; colonW *= k }

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#0A0A0A"))
            fitsSystemWindows = false
        }
        root.addView(StarsView(this), FrameLayout.LayoutParams(-1, -1))

        val clock = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        fun addDigit() {
            val d = FlipDigitView(this)
            digits.add(d)
            clock.addView(d, LinearLayout.LayoutParams(dw.toInt(), dh.toInt()).apply { marginStart = (gap / 2).toInt(); marginEnd = (gap / 2).toInt() })
        }
        fun addColon() {
            clock.addView(TextView(this).apply {
                text = ":"; setTextColor(Color.argb(190, 255, 255, 255)); gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_PX, dh * 0.5f); setTypeface(typeface, Typeface.BOLD)
                includeFontPadding = false
            }, LinearLayout.LayoutParams(colonW.toInt(), -2))
        }
        addDigit(); addColon(); addDigit(); addDigit(); addColon(); addDigit(); addDigit()
        // The clock sits exactly in the middle; the rest is placed around it.
        root.addView(clock, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        label = TextView(this).apply {
            setTextColor(Color.parseColor("#A0A0A0")); setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f); gravity = Gravity.CENTER
            layoutDirection = if (Lang.isArabic) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            translationY = -(dh / 2 + dp(34))
        }
        root.addView(label, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        bar = SessionBar(this).apply { translationY = dh / 2 + dp(24) }
        root.addView(bar, FrameLayout.LayoutParams((dw * 5 + gap * 5 + colonW * 2).toInt(), dp(4), Gravity.CENTER))

        val btns = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_LTR
            translationY = dh / 2 + dp(78)
        }
        pause = Ui.secondaryButton(this, "").apply { setOnClickListener { togglePause() } }
        val end = Ui.primaryButton(this, Lang.t("إنهاء", "End")).apply { setOnClickListener { StudyTimer.stop(this@FocusActivity); finish() } }
        btns.addView(pause, LinearLayout.LayoutParams(dp(150), -2))
        btns.addView(end, LinearLayout.LayoutParams(dp(150), -2).apply { marginStart = dp(12) })
        controls = btns
        root.addView(btns, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        val close = TextView(this).apply {
            text = "✕"; setTextColor(Color.parseColor("#A0A0A0")); setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setPadding(dp(20), dp(14), dp(20), dp(14)); setOnClickListener { finish() }
        }
        root.addView(close, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END))
        root.setOnClickListener { showControls(controls.alpha < 0.5f) }
        setContentView(root)
        showControls(true)
        tick.run()
    }

    private val hideLater = Runnable { showControls(false) }

    private fun showControls(show: Boolean) {
        handler.removeCallbacks(hideLater)
        controls.animate().alpha(if (show) 1f else 0f).setDuration(250).start()
        controls.isEnabled = show
        if (show) handler.postDelayed(hideLater, 4000)
    }

    private fun togglePause() {
        if (StudyTimer.isPaused(this)) StudyTimer.resume(this) else StudyTimer.pause(this)
        showControls(true)
    }

    private val tick = object : Runnable {
        override fun run() {
            val phase = StudyTimer.phase(this@FocusActivity)
            if (phase == StudyTimer.IDLE) { finish(); return }
            val paused = StudyTimer.isPaused(this@FocusActivity)
            val ms = StudyTimer.remainingMs(this@FocusActivity)
            val sec = ((ms + 999) / 1000).toInt()
            val s = "%d%02d%02d".format(java.util.Locale.US, min(9, sec / 3600), (sec / 60) % 60, sec % 60)
            digits.forEachIndexed { i, d -> if (first) d.setNow(s[i]) else d.set(s[i]) }
            first = false
            val isBreak = phase == StudyTimer.BREAK
            val totalMs = (if (isBreak) StudyTimer.breakMin(this@FocusActivity) else StudyTimer.studyMin(this@FocusActivity)) * 60_000L
            bar.color = if (isBreak) sky else lime
            bar.fraction = if (totalMs <= 0) 0f else 1f - ms.toFloat() / totalMs
            bar.invalidate()
            val title = StudyTimer.taskTitle(this@FocusActivity)
            label.text = (if (isBreak) Lang.t("راحة ☕", "Break ☕") else Lang.t("مذاكرة", "Studying") +
                StudyTimer.subject(this@FocusActivity).let { if (it.isBlank()) "" else " · $it" } +
                (if (title.isBlank()) "" else " · $title")) + (if (paused) "   ⏸" else "")
            pause.text = if (paused) Lang.t("كمّل", "Resume") else Lang.t("إيقاف مؤقت", "Pause")
            handler.postDelayed(this, 250)
        }
    }

    override fun onDestroy() { handler.removeCallbacksAndMessages(null); super.onDestroy() }
}
