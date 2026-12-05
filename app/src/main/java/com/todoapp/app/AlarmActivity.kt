package com.todoapp.app

import android.animation.ValueAnimator
import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Full-screen alarm page: the time, the task, a pulsing bell, and clear Stop / Snooze buttons. */
class AlarmActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private val animators = mutableListOf<ValueAnimator>()
    private lateinit var clock: TextView
    private lateinit var date: TextView

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun text(s: String, sp: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        gravity = Gravity.CENTER
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private val tick = object : Runnable {
        override fun run() {
            val now = Date()
            clock.text = SimpleDateFormat("h:mm", Locale.US).format(now)
            date.text = SimpleDateFormat("EEEE d MMMM", if (Lang.isArabic) Locale("ar", "EG") else Locale.ENGLISH).format(now)
            handler.postDelayed(this, 5_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Lang.load(this)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val id = intent.getStringExtra(Reminders.EXTRA_ID) ?: run { finish(); return }
        val title = intent.getStringExtra(Reminders.EXTRA_TITLE) ?: ""
        val orange = Color.parseColor("#FFB74D")
        val sub = Color.parseColor("#9AA0A6")

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#05070A"), Color.parseColor("#161B26"), Color.parseColor("#1F1A12"))
            )
            setPadding(dp(24), dp(48), dp(24), dp(32))
            layoutDirection = if (Lang.isArabic) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }

        clock = text("", 64f, Color.WHITE).apply { typeface = Typeface.create("sans-serif-light", Typeface.NORMAL) }
        date = text("", 15f, sub)
        root.addView(clock)
        root.addView(date)

        // Pulsing bell with rings that spread out
        val bellBox = FrameLayout(this)
        val ringSize = dp(220)
        repeat(3) { i ->
            val ring = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.argb(30, 255, 183, 77))
                    setStroke(dp(2), Color.argb(150, 255, 183, 77))
                }
                alpha = 0f
            }
            bellBox.addView(ring, FrameLayout.LayoutParams(ringSize, ringSize, Gravity.CENTER))
            animators.add(ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 2400
                startDelay = i * 800L
                repeatCount = ValueAnimator.INFINITE
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    val f = it.animatedValue as Float
                    ring.scaleX = 0.35f + f * 0.65f; ring.scaleY = ring.scaleX
                    ring.alpha = 1f - f
                }
                start()
            })
        }
        val core = text("🔔", 46f, Color.WHITE).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(60, 255, 183, 77))
                setStroke(dp(2), orange)
            }
        }
        bellBox.addView(core, FrameLayout.LayoutParams(dp(104), dp(104), Gravity.CENTER))
        animators.add(ValueAnimator.ofFloat(-12f, 12f).apply {
            duration = 300
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { core.rotation = it.animatedValue as Float }
            start()
        })
        root.addView(bellBox, LinearLayout.LayoutParams(ringSize, ringSize).apply { topMargin = dp(28) })

        root.addView(text(Lang.t("منبه", "Alarm"), 14f, orange, bold = true).apply { setPadding(0, dp(16), 0, 0) })
        root.addView(text(title, 28f, Color.WHITE, bold = true).apply { setPadding(0, dp(6), 0, dp(4)) })
        if (id != Reminders.TIMER_ID) root.addView(text(Cheer.task(title).first, 15f, sub))

        root.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))

        fun pill(label: String, fill: Int, stroke: Int?, textColor: Int, onTap: () -> Unit) = text(label, 18f, textColor, bold = true).apply {
            setPadding(dp(16), dp(18), dp(16), dp(18))
            background = GradientDrawable().apply {
                cornerRadius = dp(40).toFloat()
                setColor(fill)
                if (stroke != null) setStroke(dp(2), stroke)
            }
            setOnClickListener { onTap() }
        }

        root.addView(pill("💤  " + Lang.t("كمان ${Reminders.SNOOZE_MINUTES} دقايق", "${Reminders.SNOOZE_MINUTES} more minutes"),
            Color.TRANSPARENT, Color.parseColor("#5F6368"), Color.WHITE) {
            Reminders.snooze(this, id, title)
            finish()
        }, LinearLayout.LayoutParams(-1, -2))
        root.addView(pill("■  " + Lang.t("إيقاف", "Stop"), orange, null, Color.BLACK) {
            Reminders.dismiss(this, id)
            finish()
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })

        setContentView(root)
        handler.post(tick)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        animators.forEach { it.cancel() }
        super.onDestroy()
    }
}
