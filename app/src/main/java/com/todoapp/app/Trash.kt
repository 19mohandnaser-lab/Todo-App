package com.todoapp.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Something deleted: kept for 7 days so it can be brought back. */
class TrashItem(
    val id: String = UUID.randomUUID().toString(),
    val kind: String,        // "task", "section", "appt", "note", "folder"
    val label: String,
    val data: JSONObject,
    val deletedAt: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("kind", kind).put("label", label)
        .put("data", data).put("deletedAt", deletedAt)

    fun daysLeft(): Int {
        val gone = deletedAt + Trash.KEEP_DAYS * 86_400_000L - System.currentTimeMillis()
        return maxOf(0, ((gone + 86_399_999L) / 86_400_000L).toInt())
    }

    companion object {
        fun fromJson(o: JSONObject) = TrashItem(
            o.getString("id"), o.getString("kind"), o.optString("label"),
            o.optJSONObject("data") ?: JSONObject(), o.optLong("deletedAt")
        )
    }
}

object Trash {
    const val KEEP_DAYS = 7
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("tasks", Context.MODE_PRIVATE)

    /** Items still in the bin; anything older than 7 days is removed for good. */
    fun load(ctx: Context): MutableList<TrashItem> {
        val arr = runCatching { JSONArray(prefs(ctx).getString("trash", "[]")) }.getOrDefault(JSONArray())
        val all = (0 until arr.length()).mapNotNull { runCatching { TrashItem.fromJson(arr.getJSONObject(it)) }.getOrNull() }
        val cutoff = System.currentTimeMillis() - KEEP_DAYS * 86_400_000L
        val kept = all.filter { it.deletedAt >= cutoff }
        val expired = all.filter { it.deletedAt < cutoff }
        if (expired.isNotEmpty()) {
            expired.forEach { cleanupFiles(ctx, it) }
            save(ctx, kept)
        }
        return kept.sortedByDescending { it.deletedAt }.toMutableList()
    }

    fun save(ctx: Context, list: List<TrashItem>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs(ctx).edit().putString("trash", arr.toString()).apply()
    }

    fun add(ctx: Context, item: TrashItem) {
        val list = load(ctx)
        list.add(0, item)
        save(ctx, list)
    }

    fun remove(ctx: Context, id: String, deleteFiles: Boolean) {
        val list = load(ctx)
        list.firstOrNull { it.id == id }?.let { if (deleteFiles) cleanupFiles(ctx, it) }
        save(ctx, list.filter { it.id != id })
    }

    fun empty(ctx: Context) {
        load(ctx).forEach { cleanupFiles(ctx, it) }
        save(ctx, emptyList())
    }

    /** Pictures of deleted notes are only removed when the note leaves the bin. */
    private fun cleanupFiles(ctx: Context, item: TrashItem) {
        val notes = when (item.kind) {
            "note" -> listOf(item.data)
            "folder" -> item.data.optJSONArray("notes")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } } ?: emptyList()
            else -> emptyList()
        }
        notes.forEach { n ->
            val imgs = n.optJSONArray("images") ?: return@forEach
            for (i in 0 until imgs.length()) java.io.File(ctx.filesDir, "notes/" + imgs.getString(i)).delete()
        }
    }
}
