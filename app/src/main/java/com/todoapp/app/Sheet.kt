package com.todoapp.app

import android.app.Dialog
import android.content.Context
import android.content.DialogInterface
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** The look shared by every screen and popup: deep black glass, lime accent, big round corners. */
object Ui {
    /** The accent color. The user picks it in Settings; it is kept in the "settings" prefs. */
    var LIME = Color.parseColor("#A3E635")
    val THEMES = listOf(
        "#A3E635" to ("ليموني" to "Lime"), "#7DD3FC" to ("سماوي" to "Sky"), "#C4B5FD" to ("بنفسجي" to "Violet"),
        "#F9A8D4" to ("وردي" to "Pink"), "#FDBA74" to ("برتقالي" to "Orange"), "#6EE7B7" to ("نعناعي" to "Mint"),
        "#FCA5A5" to ("أحمر فاتح" to "Coral"), "#FDE047" to ("أصفر" to "Yellow")
    )
    fun loadTheme(ctx: Context) {
        val hex = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).getString("theme", "#A3E635") ?: "#A3E635"
        LIME = try { Color.parseColor(hex) } catch (e: Exception) { Color.parseColor("#A3E635") }
    }
    fun saveTheme(ctx: Context, hex: String) {
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putString("theme", hex).apply()
        loadTheme(ctx)
    }
    val BG = Color.parseColor("#060607")
    val GLASS_FILL = Color.argb(22, 255, 255, 255)
    val GLASS_STROKE = Color.argb(40, 255, 255, 255)
    val SHEET_FILL = Color.parseColor("#F0101113")
    val WHITE = Color.parseColor("#F1F3F4")
    val SUB = Color.parseColor("#9AA0A6")
    val RED = Color.parseColor("#F28B82")

    fun dp(ctx: Context, v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    fun shape(fill: Int, stroke: Int? = null, radius: Float, strokeW: Float = 1f, dashed: Boolean = false) = GradientDrawable().apply {
        cornerRadius = radius
        setColor(fill)
        if (stroke != null) {
            if (dashed) setStroke(strokeW.toInt().coerceAtLeast(1), stroke, 14f, 10f) else setStroke(strokeW.toInt().coerceAtLeast(1), stroke)
        }
    }

    fun pill(ctx: Context) = dp(ctx, 40).toFloat()

    /** A round chip: lime with black text when picked, grey outline with white text when not. */
    fun chip(ctx: Context, text: String, selected: Boolean, onTap: () -> Unit): TextView = TextView(ctx).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        gravity = Gravity.CENTER
        setTextColor(if (selected) Color.BLACK else WHITE)
        if (selected) setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(ctx, 16), dp(ctx, 9), dp(ctx, 16), dp(ctx, 9))
        background = if (selected) shape(LIME, null, pill(ctx)) else shape(Color.TRANSPARENT, Color.argb(110, 154, 160, 166), pill(ctx), 1.5f)
        setOnClickListener { onTap() }
    }

    fun primaryButton(ctx: Context, text: String): TextView = TextView(ctx).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setTextColor(Color.BLACK)
        setTypeface(typeface, Typeface.BOLD)
        gravity = Gravity.CENTER
        setPadding(dp(ctx, 16), dp(ctx, 14), dp(ctx, 16), dp(ctx, 14))
        background = shape(LIME, null, pill(ctx))
    }

    fun secondaryButton(ctx: Context, text: String, color: Int = WHITE): TextView = TextView(ctx).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setTextColor(color)
        gravity = Gravity.CENTER
        setPadding(dp(ctx, 16), dp(ctx, 14), dp(ctx, 16), dp(ctx, 14))
        background = shape(Color.TRANSPARENT, Color.argb(130, 154, 160, 166), pill(ctx), 1.5f)
    }

    /** Input fields become round capsules instead of a bare underline. Views tagged "plain" are left alone. */
    fun styleFields(root: View) {
        val ctx = root.context
        if (root is EditText) {
            if (root.tag == "plain") return
            val multi = (root.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
            root.setTextColor(WHITE)
            root.setHintTextColor(Color.argb(150, 154, 160, 166))
            root.background = shape(GLASS_FILL, Color.argb(60, 255, 255, 255), if (multi) dp(ctx, 22).toFloat() else pill(ctx), 1f)
            root.setPadding(dp(ctx, 18), dp(ctx, 12), dp(ctx, 18), dp(ctx, 12))
            return
        }
        if (root is ViewGroup) for (i in 0 until root.childCount) styleFields(root.getChildAt(i))
    }

    /** A system picker (date or time) shown as a rounded sheet at the bottom. */
    fun skinPicker(d: Dialog) {
        d.show()
        val w = d.window ?: return
        w.setGravity(Gravity.BOTTOM)
        w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        val r = dp(d.context, 28).toFloat()
        w.setBackgroundDrawable(GradientDrawable().apply {
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            setColor(SHEET_FILL)
            setStroke(1, Color.argb(50, 255, 255, 255))
        })
        w.setWindowAnimations(0)
    }
}

/** Soft lime light along the edges of the screen, behind everything. */
class GlowView(context: Context) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private fun a(alpha: Int) = Color.argb(alpha, Color.red(Ui.LIME), Color.green(Ui.LIME), Color.blue(Ui.LIME))

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        // corners
        fun corner(cx: Float, cy: Float, r: Float, alpha: Int) {
            p.shader = RadialGradient(cx, cy, r, intArrayOf(a(alpha), a(alpha / 3), Color.TRANSPARENT), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            canvas.drawCircle(cx, cy, r, p)
        }
        corner(0f, 0f, w * 0.75f, 46)
        corner(w, h, w * 0.85f, 40)
        corner(w, 0f, w * 0.45f, 22)
        corner(0f, h, w * 0.45f, 22)
        // edges
        val e = w * 0.09f
        p.shader = LinearGradient(0f, 0f, e, 0f, a(34), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, e, h, p)
        p.shader = LinearGradient(w, 0f, w - e, 0f, a(34), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        canvas.drawRect(w - e, 0f, w, h, p)
        p.shader = null
    }
}

private class MaxHeightScroll(context: Context, private val maxH: Int) : ScrollView(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST))
    }
}

/**
 * A popup that slides up from the bottom: rounded top, small drag handle, lime main button and
 * grey outline secondary one. Same calls as AlertDialog so every popup in the app can use it.
 */
class Sheet(context: Context) : Dialog(context) {

    private var titleText: CharSequence? = null
    private var message: CharSequence? = null
    private var items: Array<out CharSequence>? = null
    private var onItem: ((DialogInterface, Int) -> Unit)? = null
    private var multiItems: Array<out CharSequence>? = null
    private var multiChecked: BooleanArray? = null
    private var onMulti: ((DialogInterface, Int, Boolean) -> Unit)? = null
    private var customView: View? = null
    private var positive: Pair<CharSequence, ((DialogInterface, Int) -> Unit)?>? = null
    private var negative: Pair<CharSequence, ((DialogInterface, Int) -> Unit)?>? = null
    private var neutral: Pair<CharSequence, ((DialogInterface, Int) -> Unit)?>? = null
    private var built = false

    private val btnPositive = Ui.primaryButton(context, "")
    private val btnNegative = Ui.secondaryButton(context, "")
    private val btnNeutral = Ui.secondaryButton(context, "", Ui.RED)
    private lateinit var sheet: LinearLayout

    fun getButton(which: Int): TextView = when (which) {
        BUTTON_POSITIVE -> btnPositive
        BUTTON_NEGATIVE -> btnNegative
        else -> btnNeutral
    }

    private fun dp(v: Int) = Ui.dp(context, v)

    private fun build() {
        if (built) return
        built = true
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            setDimAmount(0.62f)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            setWindowAnimations(0)
        }
        setCanceledOnTouchOutside(true)

        val r = dp(28).toFloat()
        sheet = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = if (Lang.isArabic) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            background = GradientDrawable().apply {
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                setColor(Ui.SHEET_FILL)
                setStroke(dp(1), Color.argb(70, 163, 230, 53))
            }
            setPadding(dp(20), 0, dp(20), dp(18))
        }

        // Drag handle: pull it down to close
        val handleBox = FrameLayout(context)
        handleBox.addView(View(context).apply {
            background = Ui.shape(Color.argb(110, 255, 255, 255), null, dp(3).toFloat())
        }, FrameLayout.LayoutParams(dp(42), dp(5), Gravity.CENTER))
        var startY = 0f
        handleBox.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { startY = e.rawY; true }
                MotionEvent.ACTION_MOVE -> { sheet.translationY = maxOf(0f, e.rawY - startY); true }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (sheet.translationY > dp(110)) dismiss()
                    else sheet.animate().translationY(0f).setDuration(160).start()
                    true
                }
                else -> false
            }
        }
        sheet.addView(handleBox, LinearLayout.LayoutParams(-1, dp(30)))

        val maxH = (context.resources.displayMetrics.heightPixels * 0.62f).toInt()
        val scroll = MaxHeightScroll(context, maxH).apply { isVerticalScrollBarEnabled = false }
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(body, FrameLayout.LayoutParams(-1, -2))
        sheet.addView(scroll, LinearLayout.LayoutParams(-1, -2))

        fun text(s: CharSequence, sp: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
            text = s; setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

        titleText?.let { body.addView(text(it, 19f, Ui.WHITE, true).apply { setPadding(dp(4), 0, dp(4), dp(10)) }) }
        message?.let { body.addView(text(it, 14f, Ui.SUB).apply { setPadding(dp(4), 0, dp(4), dp(10)) }) }

        items?.let { list ->
            list.forEachIndexed { i, label ->
                val row = text(label, 16f, Ui.WHITE).apply {
                    setPadding(dp(18), dp(15), dp(18), dp(15))
                    background = Ui.shape(Ui.GLASS_FILL, Color.argb(34, 255, 255, 255), dp(22).toFloat())
                    setOnClickListener { dismiss(); onItem?.invoke(this@Sheet, i) }
                }
                body.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(7) })
            }
        }

        multiItems?.let { list ->
            val checked = multiChecked ?: BooleanArray(list.size)
            list.forEachIndexed { i, label ->
                lateinit var row: TextView
                fun paint() {
                    val on = checked[i]
                    row.text = (if (on) "✓  " else "○  ") + label
                    row.setTextColor(if (on) Color.BLACK else Ui.WHITE)
                    row.background = if (on) Ui.shape(Ui.LIME, null, Ui.pill(context))
                    else Ui.shape(Ui.GLASS_FILL, Color.argb(60, 255, 255, 255), Ui.pill(context))
                }
                row = text(label, 15f, Ui.WHITE).apply {
                    setPadding(dp(18), dp(13), dp(18), dp(13))
                    setOnClickListener { checked[i] = !checked[i]; paint(); onMulti?.invoke(this@Sheet, i, checked[i]) }
                }
                paint()
                body.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(7) })
            }
        }

        customView?.let { v0 ->
            // A ScrollView handed to us only wraps the real content: use the content.
            val v = if (v0 is ScrollView && v0.childCount == 1) v0.getChildAt(0).also { v0.removeAllViews() } else v0
            (v.parent as? ViewGroup)?.removeView(v)
            v.setPadding(dp(2), v.paddingTop, dp(2), v.paddingBottom)
            body.addView(v, LinearLayout.LayoutParams(-1, -2))
            Ui.styleFields(v)
        }

        // Buttons: secondary outline on one side, lime main button on the other
        neutral?.let { (t, l) ->
            btnNeutral.text = t
            btnNeutral.setOnClickListener { l?.invoke(this, BUTTON_NEUTRAL); if (l != null) dismiss() }
            sheet.addView(btnNeutral, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        }
        if (positive != null || negative != null) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            negative?.let { (t, l) ->
                btnNegative.text = t
                btnNegative.setOnClickListener { l?.invoke(this, BUTTON_NEGATIVE); dismiss() }
                row.addView(btnNegative, LinearLayout.LayoutParams(0, -2, 1f))
            }
            positive?.let { (t, l) ->
                btnPositive.text = t
                btnPositive.setOnClickListener { l?.invoke(this, BUTTON_POSITIVE); dismiss() }
                row.addView(btnPositive, LinearLayout.LayoutParams(0, -2, if (negative != null) 1.5f else 1f).apply {
                    if (negative != null) marginStart = dp(10)
                })
            }
            sheet.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(if (neutral != null) 10 else 16) })
        }
        setContentView(sheet)
    }

    override fun show() {
        build()
        super.show()
        sheet.translationY = context.resources.displayMetrics.heightPixels.toFloat()
        sheet.post {
            sheet.translationY = sheet.height.toFloat().coerceAtLeast(dp(200).toFloat())
            sheet.animate().translationY(0f).setDuration(260)
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.8f)).start()
        }
    }

    override fun dismiss() {
        try { super.dismiss() } catch (e: Exception) { }
    }

    class Builder(private val ctx: Context) {
        private val s = Sheet(ctx)
        fun setTitle(t: CharSequence?) = apply { s.titleText = t }
        fun setMessage(t: CharSequence?) = apply { s.message = t }
        fun setItems(items: Array<out CharSequence>, l: (DialogInterface, Int) -> Unit) = apply { s.items = items; s.onItem = l }
        fun setMultiChoiceItems(items: Array<out CharSequence>, checked: BooleanArray, l: (DialogInterface, Int, Boolean) -> Unit) =
            apply { s.multiItems = items; s.multiChecked = checked; s.onMulti = l }
        fun setView(v: View) = apply { s.customView = v }
        fun setPositiveButton(t: CharSequence, l: ((DialogInterface, Int) -> Unit)?) = apply { s.positive = t to l }
        fun setNegativeButton(t: CharSequence, l: ((DialogInterface, Int) -> Unit)?) = apply { s.negative = t to l }
        fun setNeutralButton(t: CharSequence, l: ((DialogInterface, Int) -> Unit)?) = apply { s.neutral = t to l }
        fun create(): Sheet { s.build(); return s }
        fun show(): Sheet { s.show(); return s }
    }

    companion object {
        const val BUTTON_POSITIVE = -1
        const val BUTTON_NEGATIVE = -2
        const val BUTTON_NEUTRAL = -3
    }
}
