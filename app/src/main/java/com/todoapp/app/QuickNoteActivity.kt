package com.todoapp.app

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * A two-second note: a small sheet over whatever screen you were on (from the home-screen widget or the
 * app icon's long-press menu). It saves into a "quick notes" folder, no need to open the app.
 */
class QuickNoteActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Lang.load(this)
        Ui.loadTheme(this)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        fun dp(v: Int) = Ui.dp(this, v)
        val rtl = if (Lang.isArabic) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(150, 0, 0, 0))
            setOnClickListener { finish() }
        }
        val r = dp(28).toFloat()
        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = rtl
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                setColor(Color.parseColor("#F00A0A0A"))
                setStroke(dp(1), Color.argb(70, 163, 230, 53))
            }
            setPadding(dp(20), dp(16), dp(20), dp(18))
            isClickable = true
        }
        sheet.addView(TextView(this).apply {
            text = "✏️ " + Lang.t("ملاحظة سريعة", "Quick note")
            setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        val input = EditText(this).apply {
            hint = Lang.t("اكتب اللي في بالك...", "Write what's on your mind...")
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(Color.WHITE); setHintTextColor(Color.argb(150, 154, 160, 166))
            minLines = 4
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            background = Ui.shape(Ui.GLASS_FILL, Color.argb(60, 255, 255, 255), dp(22).toFloat(), 1f)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        sheet.addView(input, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val cancel = Ui.secondaryButton(this, Lang.t("إلغاء", "Cancel")).apply { setOnClickListener { finish() } }
        val save = Ui.primaryButton(this, Lang.t("حفظ", "Save")).apply {
            setOnClickListener {
                val text = input.text.toString().trim()
                if (text.isEmpty()) { finish(); return@setOnClickListener }
                saveQuick(text)
                Toast.makeText(this@QuickNoteActivity, Lang.t("اتحفظت ✔", "Saved ✔"), Toast.LENGTH_SHORT).show()
                finish()
            }
        }
        buttons.addView(cancel, LinearLayout.LayoutParams(0, -2, 1f))
        buttons.addView(save, LinearLayout.LayoutParams(0, -2, 1.5f).apply { marginStart = dp(10) })
        sheet.addView(buttons, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })

        root.addView(sheet, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        setContentView(root)
    }

    /** Puts the text in a note inside the "quick notes" folder (made on first use). */
    private fun saveQuick(text: String) {
        val folders = Notes.folders(this)
        var f = folders.firstOrNull { it.id == QUICK_FOLDER }
        if (f == null) {
            f = NoteFolder(id = QUICK_FOLDER, name = Lang.t("ملاحظات سريعة", "Quick notes"), icon = "⚡", order = folders.size)
            folders.add(f)
            Notes.saveFolders(this, folders)
        }
        val all = Notes.notes(this)
        all.add(Note(folderId = f.id, title = text.lineSequence().first().take(40), body = text))
        Notes.saveNotes(this, all)
    }

    companion object { const val QUICK_FOLDER = "quick_notes" }
}
