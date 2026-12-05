package com.todoapp.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import kotlin.math.sin

/**
 * The prayer streak flame. It glows brighter at 10, 20 and 40 days in a row,
 * and changes color every 100 days.
 */
class FlameView(context: Context, private val days: Int) : View(context) {

    /** 0 to 3: how bright it glows. */
    val level = when {
        days >= 40 -> 3
        days >= 20 -> 2
        days >= 10 -> 1
        else -> 0
    }

    /** Outer and inner colors; a new pair every 100 days. */
    private val palette: Pair<Int, Int> = when ((days / 100) % 5) {
        0 -> Color.parseColor("#FF7A1A") to Color.parseColor("#FFE082")   // orange
        1 -> Color.parseColor("#2F7BFF") to Color.parseColor("#B3E5FC")   // blue
        2 -> Color.parseColor("#A54BFF") to Color.parseColor("#E1BEE7")   // purple
        3 -> Color.parseColor("#1DB954") to Color.parseColor("#C8F7C5")   // green
        else -> Color.parseColor("#FFC400") to Color.parseColor("#FFFFFF") // gold
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var t = 0f
    private val anim = ValueAnimator.ofFloat(0f, (2 * Math.PI).toFloat()).apply {
        duration = 1600
        repeatCount = ValueAnimator.INFINITE
        addUpdateListener { t = it.animatedValue as Float; invalidate() }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }

    private fun flame(cx: Float, base: Float, w: Float, h: Float, sway: Float): Path = Path().apply {
        moveTo(cx, base)
        cubicTo(cx - w, base, cx - w * 0.9f, base - h * 0.55f, cx - w * 0.25f + sway * 0.5f, base - h * 0.75f)
        cubicTo(cx - w * 0.1f + sway, base - h * 0.85f, cx + sway, base - h * 0.95f, cx + sway * 1.2f, base - h)
        cubicTo(cx + w * 0.3f + sway, base - h * 0.8f, cx + w * 0.95f, base - h * 0.5f, cx + w * 0.8f, base - h * 0.25f)
        cubicTo(cx + w * 0.7f, base - h * 0.05f, cx + w * 0.4f, base, cx, base)
        close()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val cx = w / 2; val base = h * 0.9f
        val (outer, inner) = palette
        val flick = sin(t) * 0.04f + sin(t * 2.3f) * 0.03f
        val sway = sin(t * 1.3f) * w * 0.03f

        // Glow behind the flame grows with the level.
        val glowAlpha = intArrayOf(40, 90, 140, 200)[level]
        val glowR = w * (0.32f + level * 0.06f) * (1 + flick)
        paint.shader = RadialGradient(cx, h * 0.6f, glowR,
            intArrayOf(Color.argb(glowAlpha, Color.red(outer), Color.green(outer), Color.blue(outer)), Color.TRANSPARENT),
            null, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, h * 0.6f, glowR, paint)

        // Outer flame
        val fh = h * (0.62f + level * 0.07f) * (1 + flick)
        val fw = w * (0.2f + level * 0.02f)
        val dim = if (level == 0) 0.75f else 1f
        paint.shader = LinearGradient(cx, base - fh, cx, base,
            intArrayOf(Color.argb((255 * dim).toInt(), Color.red(outer), Color.green(outer), Color.blue(outer)),
                Color.argb((255 * dim).toInt(), Color.red(inner), Color.green(inner), Color.blue(inner))),
            null, Shader.TileMode.CLAMP)
        canvas.drawPath(flame(cx, base, fw, fh, sway), paint)

        // Inner bright core
        paint.shader = LinearGradient(cx, base - fh * 0.55f, cx, base,
            intArrayOf(inner, Color.WHITE), null, Shader.TileMode.CLAMP)
        paint.alpha = 140 + level * 35
        canvas.drawPath(flame(cx, base - h * 0.02f, fw * 0.5f, fh * 0.5f, sway * 0.6f), paint)
        paint.alpha = 255

        // Sparks at the highest level
        if (level >= 3) {
            paint.shader = null
            paint.color = inner
            for (i in 0 until 4) {
                val p = ((t / (2 * Math.PI).toFloat()) + i / 4f) % 1f
                paint.alpha = ((1 - p) * 220).toInt()
                canvas.drawCircle(cx + sin(i * 2.1f + t) * w * 0.18f, base - fh * (0.6f + p * 0.6f), w * 0.018f, paint)
            }
            paint.alpha = 255
        }
    }
}
