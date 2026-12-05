package com.todoapp.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import kotlin.math.sin

/**
 * Card drawing made of dots and thin lines, like stars in the sky.
 * kind: "study", or "prayer" with pose 0 standing, 1 bowing, 2 prostrating.
 * Coordinates are on a 270 × 140 grid and scaled to the view.
 */
class ConstellationView(context: Context, private val kind: String, private val pose: Int, private val color: Int) : View(context) {

    private class Fig(val lines: List<FloatArray>, val dots: FloatArray, val head: FloatArray)

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0.9f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val thin = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0.6f }
    private val dashed = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0.7f; pathEffect = DashPathEffect(floatArrayOf(1.5f, 3f), 0f) }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val gold = 0xFFFDD663.toInt()

    private var phase = 0f
    private val animator = ValueAnimator.ofFloat(0f, (Math.PI * 2).toFloat()).apply {
        duration = 6000
        repeatCount = ValueAnimator.INFINITE
        addUpdateListener { phase = it.animatedValue as Float; invalidate() }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); animator.start() }
    override fun onDetachedFromWindow() { animator.cancel(); super.onDetachedFromWindow() }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, w * 140 / 270)
    }

    private fun withAlpha(c: Int, a: Float) = (c and 0x00FFFFFF) or ((a.coerceIn(0f, 1f) * 255).toInt() shl 24)

    // ---------------- Figures ----------------

    private val standing = Fig(
        lines = listOf(
            floatArrayOf(132f, 116f, 138f, 114f, 139f, 92f, 140f, 70f),
            floatArrayOf(146f, 116f, 142f, 114f, 142f, 92f, 140f, 70f),
            floatArrayOf(140f, 70f, 141f, 55f, 141f, 42f, 139f, 36f),
            floatArrayOf(141f, 44f, 149f, 58f, 135f, 52f),
            floatArrayOf(141f, 44f, 147f, 61f, 133f, 55f)
        ),
        dots = floatArrayOf(
            132f, 116f, 1.5f, 146f, 116f, 1.5f, 138f, 114f, 1.8f, 142f, 114f, 1.6f, 139f, 92f, 2.2f, 142f, 92f, 1.6f,
            140f, 70f, 2.8f, 141f, 55f, 2f, 141f, 42f, 2.6f, 149f, 58f, 1.8f, 147f, 61f, 1.6f, 135f, 52f, 1.8f, 133f, 55f, 1.6f
        ),
        head = floatArrayOf(138f, 28f, 6f)
    )

    private val bowing = Fig(
        lines = listOf(
            floatArrayOf(141f, 115f, 151f, 115f, 152f, 90f, 156f, 62f),
            floatArrayOf(149f, 113f, 158f, 113f, 158f, 90f, 156f, 62f),
            floatArrayOf(156f, 62f, 136f, 59f, 116f, 61f),
            floatArrayOf(118f, 63f, 130f, 77f, 153f, 89f),
            floatArrayOf(116f, 61f, 108f, 63f)
        ),
        dots = floatArrayOf(
            141f, 115f, 1.5f, 151f, 115f, 2f, 158f, 113f, 2f, 152f, 90f, 2.3f, 158f, 90f, 1.7f, 156f, 62f, 2.8f,
            136f, 59f, 2f, 116f, 61f, 2.6f, 130f, 77f, 2f, 153f, 89f, 1.6f, 108f, 63f, 1.6f
        ),
        head = floatArrayOf(98.5f, 65f, 5.5f)
    )

    private val prostrating = Fig(
        lines = listOf(
            floatArrayOf(180f, 117f, 176f, 103f, 150f, 116f),
            floatArrayOf(150f, 116f, 154f, 86f),
            floatArrayOf(154f, 86f, 137f, 90f, 121f, 99f),
            floatArrayOf(121f, 99f, 128f, 110f, 112f, 117f),
            floatArrayOf(121f, 99f, 114f, 104f)
        ),
        dots = floatArrayOf(
            180f, 117f, 1.6f, 176f, 103f, 2f, 150f, 116f, 2.4f, 154f, 86f, 2.8f, 137f, 90f, 2f, 121f, 99f, 2.6f,
            128f, 110f, 2f, 112f, 117f, 1.8f, 114f, 104f, 1.5f
        ),
        head = floatArrayOf(105f, 110f, 6f)
    )

    private val student = Fig(
        lines = listOf(
            floatArrayOf(98f, 58f, 100f, 88f, 124f, 88f), floatArrayOf(100f, 88f, 100f, 122f), floatArrayOf(124f, 88f, 124f, 122f),
            floatArrayOf(140f, 82f, 240f, 82f), floatArrayOf(146f, 82f, 146f, 122f), floatArrayOf(234f, 82f, 234f, 122f),
            floatArrayOf(112f, 86f, 110f, 70f, 114f, 54f), floatArrayOf(112f, 86f, 136f, 86f, 138f, 118f, 146f, 118f),
            floatArrayOf(116f, 56f, 130f, 70f, 152f, 76f), floatArrayOf(116f, 54f, 132f, 64f, 160f, 72f),
            floatArrayOf(114f, 54f, 118f, 48f),
            floatArrayOf(150f, 80f, 168f, 75f, 186f, 80f), floatArrayOf(150f, 80f, 168f, 81f, 186f, 80f), floatArrayOf(168f, 75f, 168f, 81f),
            floatArrayOf(222f, 82f, 222f, 54f, 208f, 46f),
            floatArrayOf(200f, 46f, 214f, 41f, 212f, 53f, 200f, 46f)
        ),
        dots = floatArrayOf(
            112f, 86f, 2.4f, 136f, 86f, 2f, 138f, 118f, 2f, 146f, 118f, 1.4f, 110f, 70f, 1.8f, 114f, 54f, 2.6f,
            130f, 70f, 1.8f, 152f, 76f, 1.8f, 132f, 64f, 1.8f, 160f, 72f, 1.8f, 150f, 80f, 1.4f, 168f, 75f, 1.6f, 186f, 80f, 1.4f,
            222f, 54f, 1.6f, 208f, 46f, 2f, 222f, 82f, 1.4f, 98f, 58f, 1.4f, 100f, 122f, 1.3f, 124f, 122f, 1.3f
        ),
        head = floatArrayOf(119.5f, 41.5f, 6f)
    )

    // Faint background stars (x, y, r) and twinkling sparkles (x, y, size).
    private val bgStars = floatArrayOf(
        18f, 16f, 1f, 48f, 44f, 1.2f, 30f, 92f, 1f, 72f, 22f, .9f, 190f, 30f, 1f, 252f, 78f, 1.2f,
        236f, 112f, 1f, 165f, 14f, .9f, 62f, 120f, 1f, 110f, 34f, .8f, 255f, 130f, .9f
    )
    private val sparkles = floatArrayOf(58f, 34f, 4f, 204f, 64f, 3.2f, 128f, 22f, 2.6f)

    // ---------------- Drawing ----------------

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val s = width / 270f
        canvas.save()
        canvas.scale(s, s)

        dot.color = withAlpha(color, 0.3f)
        for (i in bgStars.indices step 3) canvas.drawCircle(bgStars[i], bgStars[i + 1], bgStars[i + 2], dot)

        for (i in sparkles.indices step 3) {
            val a = 0.25f + 0.75f * ((sin(phase + i) + 1f) / 2f)
            dot.color = withAlpha(color, a)
            canvas.drawPath(sparkle(sparkles[i], sparkles[i + 1], sparkles[i + 2]), dot)
        }

        val fig = if (kind == "study") student else when (pose) { 0 -> standing; 1 -> bowing; else -> prostrating }

        if (kind == "prayer") {
            // Crescent
            dot.color = withAlpha(color, 0.75f)
            val outer = Path().apply { addCircle(232f, 27f, 13f, Path.Direction.CW) }
            val inner = Path().apply { addCircle(239f, 24f, 11f, Path.Direction.CW) }
            outer.op(inner, Path.Op.DIFFERENCE)
            canvas.drawPath(outer, dot)
            // Prayer mat with a mihrab arch
            dashed.color = withAlpha(color, 0.4f)
            canvas.drawRoundRect(76f, 118f, 196f, 126f, 1f, 1f, dashed)
            canvas.drawPath(Path().apply { moveTo(82f, 118f); quadTo(90f, 109f, 98f, 118f) }, dashed)
            dot.color = withAlpha(color, 0.5f)
            floatArrayOf(72f, 120f, 72f, 124f, 200f, 120f, 200f, 124f).let {
                for (i in it.indices step 2) canvas.drawCircle(it[i], it[i + 1], .9f, dot)
            }
        } else {
            // Book page lines, stack of books, light from the lamp
            thin.color = withAlpha(color, 0.35f)
            floatArrayOf(154f, 78f, 164f, 76f, 172f, 76f, 182f, 78f, 155f, 80f, 163f, 78f, 173f, 78f, 181f, 80f).let {
                for (i in it.indices step 4) canvas.drawLine(it[i], it[i + 1], it[i + 2], it[i + 3], thin)
            }
            thin.color = withAlpha(color, 0.5f)
            canvas.drawRoundRect(224f, 72f, 238f, 76f, 1f, 1f, thin)
            canvas.drawRoundRect(226f, 76f, 238f, 81f, 1f, 1f, thin)
            for ((i, p) in floatArrayOf(196f, 58f, 190f, 64f, 200f, 64f, 184f, 70f, 194f, 70f, 204f, 70f).toList().chunked(2).withIndex()) {
                dot.color = withAlpha(gold, 0.45f + 0.4f * ((sin(phase * 2 + i) + 1f) / 2f))
                canvas.drawCircle(p[0], p[1], 1f, dot)
            }
        }

        line.color = withAlpha(color, 0.55f)
        for (pts in fig.lines) {
            val path = Path().apply {
                moveTo(pts[0], pts[1])
                for (i in 2 until pts.size step 2) lineTo(pts[i], pts[i + 1])
            }
            canvas.drawPath(path, line)
        }
        dot.color = color
        for (i in fig.dots.indices step 3) canvas.drawCircle(fig.dots[i], fig.dots[i + 1], fig.dots[i + 2], dot)
        // Head: a ring of six stars
        val (hx, hy, hr) = Triple(fig.head[0], fig.head[1], fig.head[2])
        for (k in 0 until 6) {
            val ang = Math.PI * 2 * k / 6
            canvas.drawCircle(hx + (hr * Math.cos(ang)).toFloat(), hy + (hr * Math.sin(ang)).toFloat(), 1.5f, dot)
        }
        canvas.restore()
    }

    private fun sparkle(x: Float, y: Float, r: Float) = Path().apply {
        val k = r * 0.3f
        moveTo(x, y - r); lineTo(x + k, y - k); lineTo(x + r, y); lineTo(x + k, y + k)
        lineTo(x, y + r); lineTo(x - k, y + k); lineTo(x - r, y); lineTo(x - k, y - k); close()
    }
}
