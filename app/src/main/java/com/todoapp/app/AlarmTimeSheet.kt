package com.todoapp.app

import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Look of the alarm time sheet: near-black with tiny white stars and a faint green glow from the top. */
class StarsView(context: Context) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stars: List<FloatArray> = run {
        val r = java.util.Random(11)
        List(90) { floatArrayOf(r.nextFloat(), r.nextFloat(), 0.5f + r.nextFloat() * 0.8f, 70f + r.nextFloat() * 150f) }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        p.shader = RadialGradient(w / 2, 0f, w * 0.75f,
            intArrayOf(Color.argb(46, 163, 230, 53), Color.argb(14, 163, 230, 53), Color.TRANSPARENT),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, p)
        p.shader = null
        val d = resources.displayMetrics.density
        for (s in stars) {
            p.color = Color.argb(s[3].toInt(), 255, 255, 255)
            canvas.drawCircle(s[0] * w, s[1] * h, s[2] * d, p)
        }
    }
}

/** An iPhone-style wheel: drag up and down, it snaps to a row. The chosen row is big and white. */
class WheelView(context: Context, private val items: List<String>, private val loop: Boolean, initial: Int) : View(context) {
    private val d = resources.displayMetrics.density
    private val itemH = 46 * d
    private var pos = initial.toFloat()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG)
    private var anim: ValueAnimator? = null
    private var tracker: VelocityTracker? = null
    private var lastY = 0f
    private var lastTick = -1
    /** Called when the wheel comes to rest on a row. */
    var onSettled: (() -> Unit)? = null

    private fun count() = items.size
    private fun wrap(i: Int) = ((i % count()) + count()) % count()

    fun selected(): Int = if (loop) wrap(pos.roundToInt()) else pos.roundToInt().coerceIn(0, count() - 1)

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(getDefaultSize(suggestedMinimumWidth, w), (itemH * 5).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val cy = height / 2f
        val w = width.toFloat()
        // Soft band behind the chosen row
        line.style = Paint.Style.FILL
        line.color = Color.argb(16, 255, 255, 255)
        canvas.drawRoundRect(4 * d, cy - itemH / 2, w - 4 * d, cy + itemH / 2, 14 * d, 14 * d, line)
        val base = pos.roundToInt()
        for (i in -3..3) {
            val idx = base + i
            if (!loop && (idx < 0 || idx >= count())) continue
            val dist = abs(idx - pos)
            if (dist > 2.6f) continue
            val y = cy + (idx - pos) * itemH
            val t = (dist / 2f).coerceIn(0f, 1f)
            val size = 31f - 12f * t
            paint.textSize = size * resources.displayMetrics.scaledDensity
            if (dist < 0.5f) {
                paint.color = Color.WHITE
                paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            } else {
                paint.color = Color.argb((120 - 70 * t).toInt(), 160, 160, 160)
                paint.typeface = Typeface.DEFAULT
            }
            val text = items[wrap(idx)]
            canvas.drawText(text, w / 2, y - (paint.ascent() + paint.descent()) / 2, paint)
        }
    }

    private fun tick() {
        val s = selected()
        if (s != lastTick) { if (lastTick != -1) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); lastTick = s }
    }

    private fun clampPos(p: Float) = if (loop) p else p.coerceIn(0f, (count() - 1).toFloat())

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.action) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                anim?.cancel()
                tracker?.recycle(); tracker = VelocityTracker.obtain()
                tracker?.addMovement(e)
                lastY = e.y
            }
            MotionEvent.ACTION_MOVE -> {
                tracker?.addMovement(e)
                pos = clampPos(pos - (e.y - lastY) / itemH)
                lastY = e.y
                tick(); invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                tracker?.addMovement(e)
                tracker?.computeCurrentVelocity(1000)
                val vy = tracker?.yVelocity ?: 0f
                tracker?.recycle(); tracker = null
                val target = clampPos((pos - vy / itemH * 0.22f).roundToInt().toFloat())
                snapTo(target)
            }
        }
        return true
    }

    private fun snapTo(target: Float) {
        anim?.cancel()
        anim = ValueAnimator.ofFloat(pos, target).apply {
            duration = (180 + 60 * abs(target - pos)).toLong().coerceAtMost(700)
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { pos = it.animatedValue as Float; tick(); invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) { onSettled?.invoke() }
            })
            start()
        }
    }
}

/**
 * The alarm / time picker: bottom sheet, near-black with stars, three wheels (Hour / Minute / AM-PM),
 * Cancel (outline) and Save (white). Only the look; the caller still gets minutes of the day.
 */
class AlarmTimeSheet(ctx: Context, private val detail: String?, private val initial: Int, private val onPicked: (Int) -> Unit) : Dialog(ctx) {

    private lateinit var sheet: View
    private fun dp(v: Int) = Ui.dp(context, v)

    private fun text(s: String, sp: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        text = s; setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); setTextColor(color); gravity = Gravity.CENTER
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun build() {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.6f)
            setWindowAnimations(0)
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                val lp = attributes; lp.blurBehindRadius = 14; attributes = lp
            }
        }
        setCanceledOnTouchOutside(true)

        val grey = Color.parseColor("#A0A0A0")
        val r = dp(28).toFloat()
        val root = FrameLayout(context).apply {
            background = GradientDrawable().apply { setColor(Color.parseColor("#0A0A0A")) }
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height + r.toInt(), r) }
            }
        }
        root.addView(StarsView(context), FrameLayout.LayoutParams(-1, -1))

        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setPadding(dp(22), dp(10), dp(22), dp(22))
        }
        root.addView(col, FrameLayout.LayoutParams(-1, -2))

        col.addView(View(context).apply {
            background = Ui.shape(Color.argb(110, 255, 255, 255), null, dp(3).toFloat())
        }, LinearLayout.LayoutParams(dp(42), dp(5)).apply { gravity = Gravity.CENTER_HORIZONTAL })

        col.addView(text("Set Alarm Time", 20f, Color.WHITE, true), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
        if (!detail.isNullOrBlank()) col.addView(text(detail, 13f, grey), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })

        val h24 = initial / 60
        val h12 = if (h24 % 12 == 0) 12 else h24 % 12
        val hourW = WheelView(context, (1..12).map { it.toString() }, true, h12 - 1)
        val minW = WheelView(context, (0..59).map { "%02d".format(it) }, true, initial % 60)
        val apW = WheelView(context, listOf("AM", "PM"), false, if (h24 >= 12) 1 else 0)

        val heads = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("Hour", "Minute", "AM / PM").forEach {
            heads.addView(text(it, 12f, grey), LinearLayout.LayoutParams(0, -2, 1f))
        }
        col.addView(heads, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })

        val wheels = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(hourW, minW, apW).forEach { wheels.addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
        col.addView(wheels, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })

        fun btn(label: String, fill: Int, stroke: Int?, color: Int) = TextView(context).apply {
            text = label; setTextColor(color); setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, dp(14))
            background = Ui.shape(fill, stroke, Ui.pill(context), 1f)
        }
        val cancel = btn("Cancel", Color.TRANSPARENT, Color.WHITE, Color.WHITE).apply { setOnClickListener { dismiss() } }
        val save = btn("Save", Color.WHITE, null, Color.BLACK).apply {
            setOnClickListener {
                val hr = hourW.selected() + 1
                val pm = apW.selected() == 1
                onPicked((hr % 12 + if (pm) 12 else 0) * 60 + minW.selected())
                dismiss()
            }
        }
        val buttons = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.addView(cancel, LinearLayout.LayoutParams(0, -2, 1f))
        buttons.addView(save, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
        col.addView(buttons, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(22) })

        sheet = root
        setContentView(root)
    }

    override fun show() {
        build()
        super.show()
        sheet.translationY = context.resources.displayMetrics.heightPixels.toFloat()
        sheet.post {
            sheet.translationY = sheet.height.toFloat().coerceAtLeast(dp(200).toFloat())
            sheet.animate().translationY(0f).setDuration(260).setInterpolator(DecelerateInterpolator(1.8f)).start()
        }
    }

    override fun dismiss() { try { super.dismiss() } catch (e: Exception) { } }
}
