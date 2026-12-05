package com.todoapp.app

import android.content.Context
import android.net.Uri
import org.json.JSONObject

/** Saves all tasks, sections, appointments and settings to one file, and reads them back. */
object Backup {
    private val files = listOf("tasks", "settings")

    fun export(ctx: Context, uri: Uri) {
        val root = JSONObject().put("app", "todoapp").put("version", 1)
        for (name in files) {
            val o = JSONObject()
            for ((k, v) in ctx.getSharedPreferences(name, Context.MODE_PRIVATE).all) {
                val typed = JSONObject()
                when (v) {
                    is Boolean -> typed.put("t", "b").put("v", v)
                    is Int -> typed.put("t", "i").put("v", v)
                    is Long -> typed.put("t", "l").put("v", v)
                    is Float -> typed.put("t", "f").put("v", v.toDouble())
                    is String -> typed.put("t", "s").put("v", v)
                    else -> continue
                }
                o.put(k, typed)
            }
            root.put(name, o)
        }
        ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(root.toString().toByteArray()) }
    }

    /** Returns false if the file isn't one of our backups. */
    fun import(ctx: Context, uri: Uri): Boolean {
        val text = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return false
        val root = JSONObject(text)
        if (root.optString("app") != "todoapp") return false
        for (name in files) {
            val o = root.optJSONObject(name) ?: continue
            val ed = ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear()
            for (k in o.keys()) {
                val typed = o.getJSONObject(k)
                when (typed.optString("t")) {
                    "b" -> ed.putBoolean(k, typed.getBoolean("v"))
                    "i" -> ed.putInt(k, typed.getInt("v"))
                    "l" -> ed.putLong(k, typed.getLong("v"))
                    "f" -> ed.putFloat(k, typed.getDouble("v").toFloat())
                    "s" -> ed.putString(k, typed.getString("v"))
                }
            }
            ed.commit()
        }
        return true
    }
}
