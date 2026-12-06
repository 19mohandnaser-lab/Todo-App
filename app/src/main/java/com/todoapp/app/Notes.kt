package com.todoapp.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class NoteFolder(
    val id: String = UUID.randomUUID().toString(),
    var name: String,
    var color: Int = 2,
    var icon: String = "📒",
    var order: Int = 0
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("color", color).put("icon", icon).put("order", order)

    companion object {
        fun fromJson(o: JSONObject) = NoteFolder(o.getString("id"), o.optString("name"), o.optInt("color", 2), o.optString("icon", "📒"), o.optInt("order"))
    }
}

class Note(
    val id: String = UUID.randomUUID().toString(),
    var folderId: String,
    var title: String = "",
    var body: String = "",
    val images: MutableList<String> = mutableListOf(), // file names in files/notes
    val sizes: MutableMap<String, Int> = mutableMapOf(), // picture file -> percent of the page width
    val positions: MutableMap<String, Int> = mutableMapOf(), // 0 below the text, 1 beside it on the left, 2 on the right
    var updatedAt: Long = System.currentTimeMillis(),
    val audios: MutableList<String> = mutableListOf() // voice recordings: file names in files/notes
) {
    fun isEmpty() = title.isBlank() && body.isBlank() && images.isEmpty() && audios.isEmpty()

    fun toJson(): JSONObject = JSONObject().put("id", id).put("folderId", folderId).put("title", title).put("body", body)
        .put("images", JSONArray().apply { images.forEach { put(it) } })
        .put("sizes", JSONObject().apply { sizes.forEach { (k, v) -> put(k, v) } })
        .put("positions", JSONObject().apply { positions.forEach { (k, v) -> put(k, v) } }).put("updatedAt", updatedAt)
        .put("audios", JSONArray().apply { audios.forEach { put(it) } })

    companion object {
        fun fromJson(o: JSONObject): Note {
            val imgs = o.optJSONArray("images") ?: JSONArray()
            return Note(o.getString("id"), o.optString("folderId"), o.optString("title"), o.optString("body"),
                MutableList(imgs.length()) { imgs.getString(it) },
                mutableMapOf<String, Int>().also { m -> o.optJSONObject("sizes")?.let { s -> s.keys().forEach { k -> m[k] = s.getInt(k) } } },
                mutableMapOf<String, Int>().also { m -> o.optJSONObject("positions")?.let { s -> s.keys().forEach { k -> m[k] = s.getInt(k) } } },
                o.optLong("updatedAt"),
                (o.optJSONArray("audios") ?: JSONArray()).let { a -> MutableList(a.length()) { a.getString(it) } })
        }
    }
}

object Notes {
    val folderIcons = arrayOf("📒", "📘", "📗", "📕", "🧪", "➗", "🌍", "🗣", "💡", "📌", "✏️", "🎧")

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("tasks", Context.MODE_PRIVATE)

    fun dir(ctx: Context) = File(ctx.filesDir, "notes").apply { mkdirs() }
    fun image(ctx: Context, name: String) = File(dir(ctx), name)

    fun folders(ctx: Context): MutableList<NoteFolder> {
        val arr = runCatching { JSONArray(prefs(ctx).getString("nfolders", "[]")) }.getOrDefault(JSONArray())
        return (0 until arr.length()).map { NoteFolder.fromJson(arr.getJSONObject(it)) }.sortedBy { it.order }.toMutableList()
    }

    fun saveFolders(ctx: Context, list: List<NoteFolder>) {
        val arr = JSONArray(); list.forEach { arr.put(it.toJson()) }
        prefs(ctx).edit().putString("nfolders", arr.toString()).apply()
    }

    fun notes(ctx: Context): MutableList<Note> {
        val arr = runCatching { JSONArray(prefs(ctx).getString("notes", "[]")) }.getOrDefault(JSONArray())
        return (0 until arr.length()).map { Note.fromJson(arr.getJSONObject(it)) }.toMutableList()
    }

    fun saveNotes(ctx: Context, list: List<Note>) {
        val arr = JSONArray(); list.forEach { arr.put(it.toJson()) }
        prefs(ctx).edit().putString("notes", arr.toString()).apply()
    }

    /** Copies a picked picture into the app, made smaller so notes stay light. */
    fun addImage(ctx: Context, uri: Uri): String? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1600) sample *= 2
        val bmp = ctx.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val name = UUID.randomUUID().toString() + ".jpg"
        image(ctx, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        bmp.recycle()
        return name
    }

    fun thumb(ctx: Context, name: String, maxSide: Int): Bitmap? {
        val f = image(ctx, name)
        if (!f.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    /** Writes a whole folder (its notes and pictures) as an A4 PDF. */
    fun writePdf(ctx: Context, folder: NoteFolder, notes: List<Note>, out: OutputStream) {
        val pageW = 595; val pageH = 842; val margin = 40f
        val width = (pageW - 2 * margin).toInt()
        val doc = PdfDocument()
        var pageNo = 0
        var page: PdfDocument.Page? = null
        var canvas: Canvas? = null
        var y = margin

        fun newPage() {
            page?.let { doc.finishPage(it) }
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNo).create())
            canvas = page!!.canvas
            canvas!!.drawColor(Color.WHITE)
            y = margin
            val foot = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f; color = Color.GRAY; textAlign = Paint.Align.CENTER }
            canvas!!.drawText("$pageNo", pageW / 2f, pageH - 18f, foot)
        }

        fun layout(text: String, paint: TextPaint, w: Int = width): StaticLayout =
            StaticLayout.Builder.obtain(text, 0, text.length, paint, w)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(2f, 1.1f).build()

        fun drawText(text: String, paint: TextPaint, gapAfter: Float, w: Int = width, x: Float = margin) {
            if (text.isEmpty()) return
            val l = layout(text, paint, w)
            var line = 0
            while (line < l.lineCount) {
                val bottom = pageH - margin
                var end = line
                while (end < l.lineCount && l.getLineBottom(end) - l.getLineTop(line) <= bottom - y) end++
                if (end == line) { newPage(); continue }
                val c = canvas!!
                c.save()
                c.translate(x, y - l.getLineTop(line))
                c.clipRect(0f, l.getLineTop(line).toFloat(), w.toFloat(), l.getLineBottom(end - 1).toFloat())
                l.draw(c)
                c.restore()
                y += l.getLineBottom(end - 1) - l.getLineTop(line)
                line = end
                if (line < l.lineCount) newPage()
            }
            y += gapAfter
        }

        newPage()
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 22f; color = Color.BLACK; isFakeBoldText = true }
        val notePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 15f; color = Color.BLACK; isFakeBoldText = true }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12f; color = Color.rgb(40, 40, 40) }
        val datePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f; color = Color.GRAY }
        val linePaint = Paint().apply { color = Color.rgb(220, 220, 220); strokeWidth = 1f }
        val fmt = SimpleDateFormat("d MMM yyyy", if (Lang.isArabic) Locale("ar", "EG") else Locale.ENGLISH)

        drawText(folder.icon + " " + folder.name, titlePaint, 6f)
        drawText(Lang.t("${notes.size} ملاحظة", "${notes.size} notes"), datePaint, 14f)

        notes.forEachIndexed { i, n ->
            if (i > 0) {
                if (y + 20 > pageH - margin) newPage()
                canvas!!.drawLine(margin, y, pageW - margin, y, linePaint)
                y += 14f
            }
            if (n.title.isNotBlank()) drawText(n.title, notePaint, 2f)
            drawText(fmt.format(Date(n.updatedAt)), datePaint, 6f)
            // Pictures set "beside the text" go in a column on the left or right and the text runs next to them.
            fun sideItems(pos: Int) = n.images.filter { (n.positions[it] ?: 0) == pos }.mapNotNull { img ->
                val bmp = thumb(ctx, img, 900) ?: return@mapNotNull null
                val w = width * minOf(55, n.sizes[img] ?: 40) / 100f
                Triple(bmp, w, w * bmp.height / bmp.width)
            }
            val left = sideItems(1); val right = sideItems(2)
            if (left.isEmpty() && right.isEmpty()) {
                drawText(n.body, bodyPaint, 8f)
            } else {
                val gap = 12f
                fun colH(l: List<Triple<Bitmap, Float, Float>>) = l.sumOf { it.third.toDouble() }.toFloat() + 8f * maxOf(0, l.size - 1)
                val sideH = minOf(maxOf(colH(left), colH(right)), pageH - 2 * margin - 40f)
                if (y + sideH > pageH - margin) newPage()
                val top = y
                val lw = left.maxOfOrNull { it.second } ?: 0f
                val rw = right.maxOfOrNull { it.second } ?: 0f
                val pic = Paint(Paint.FILTER_BITMAP_FLAG)
                var yy = top
                left.forEach { (b, w, h) -> if (yy + h <= top + sideH + 1) canvas!!.drawBitmap(b, null, RectF(margin, yy, margin + w, yy + h), pic); yy += h + 8f; b.recycle() }
                yy = top
                right.forEach { (b, w, h) -> if (yy + h <= top + sideH + 1) canvas!!.drawBitmap(b, null, RectF(margin + width - w, yy, margin + width, yy + h), pic); yy += h + 8f; b.recycle() }
                val tw = (width - lw - rw - gap * ((if (lw > 0) 1 else 0) + (if (rw > 0) 1 else 0))).toInt()
                val tx = margin + lw + (if (lw > 0) gap else 0f)
                val body = n.body
                if (body.isNotEmpty()) {
                    val nl = layout(body, bodyPaint, tw)
                    var idx = 0
                    while (idx < nl.lineCount && nl.getLineTop(idx) < sideH) idx++
                    val cut = if (idx >= nl.lineCount) body.length else nl.getLineStart(idx)
                    drawText(body.substring(0, cut).trimEnd(), bodyPaint, 0f, tw, tx)
                    if (y < top + sideH) y = top + sideH
                    drawText(body.substring(cut).trimStart('\n', ' '), bodyPaint, 8f)
                } else y = top + sideH
                y += 8f
            }
            for (img in n.images.filter { (n.positions[it] ?: 0) == 0 }) {
                val bmp = thumb(ctx, img, 1200) ?: continue
                var w = width.toFloat() * (n.sizes[img] ?: 100) / 100f
                var h = w * bmp.height / bmp.width
                val maxH = 360f
                if (h > maxH) { h = maxH; w = h * bmp.width / bmp.height }
                if (y + h > pageH - margin) newPage()
                val left = margin + (width - w) / 2
                canvas!!.drawBitmap(bmp, null, RectF(left, y, left + w, y + h), Paint(Paint.FILTER_BITMAP_FLAG))
                bmp.recycle()
                y += h + 10f
            }
            y += 8f
        }
        page?.let { doc.finishPage(it) }
        doc.writeTo(out)
        doc.close()
    }
}
