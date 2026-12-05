package com.todoapp.app

import android.text.Editable
import android.text.TextWatcher
import android.widget.EditText

/**
 * Numbered lists while typing: after a line like "1. bread" or "١- عيش", pressing Enter
 * starts the next line with "2." (or "٢-"). Enter on an empty numbered line ends the list.
 * Bullet lines ("• ", "- ") continue the same way.
 */
class ListContinuer(private val field: EditText) : TextWatcher {
    private var newlineAt = -1
    private var busy = false

    private val numbered = Regex("""^(\s*)([0-9]+|[٠-٩]+)([.\-)])\s+(.*)$""")
    private val bullet = Regex("""^(\s*)([•\-*])\s+(.*)$""")

    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
        newlineAt = if (!busy && count == 1 && before == 0 && s != null && start < s.length && s[start] == '\n') start else -1
    }

    override fun afterTextChanged(e: Editable?) {
        val text = e ?: return
        val at = newlineAt
        newlineAt = -1
        if (at < 0 || busy) return
        val lineStart = text.lastIndexOf('\n', at - 1).let { if (it < 0) 0 else it + 1 }
        val line = text.substring(lineStart, at)

        busy = true
        try {
            val n = numbered.matchEntire(line)
            val b = if (n == null) bullet.matchEntire(line) else null
            when {
                n != null -> {
                    val (indent, num, sep, rest) = n.destructured
                    if (rest.isBlank()) {
                        text.delete(lineStart, at + 1) // empty item: end the list
                    } else {
                        val arabic = num[0] in '٠'..'٩'
                        val next = (toInt(num) + 1).toString().let { if (arabic) toArabic(it) else it }
                        val prefix = "$indent$next$sep "
                        text.insert(at + 1, prefix)
                        field.setSelection(at + 1 + prefix.length)
                    }
                }
                b != null -> {
                    val (indent, mark, rest) = b.destructured
                    if (rest.isBlank()) text.delete(lineStart, at + 1)
                    else {
                        val prefix = "$indent$mark "
                        text.insert(at + 1, prefix)
                        field.setSelection(at + 1 + prefix.length)
                    }
                }
            }
        } finally {
            busy = false
        }
    }

    private fun toInt(s: String): Int =
        s.map { c -> if (c in '٠'..'٩') '0' + (c - '٠') else c }.joinToString("").toIntOrNull() ?: 0

    private fun toArabic(s: String) = s.map { c -> if (c in '0'..'9') '٠' + (c - '0') else c }.joinToString("")

    companion object {
        fun attach(field: EditText) = field.addTextChangedListener(ListContinuer(field))
    }
}
