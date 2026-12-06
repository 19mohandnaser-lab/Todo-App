package com.todoapp.app

import android.widget.EditText

/** Runs an action after the text in an EditText changes. */
object ListContinuerHook {
    fun after(field: EditText, action: () -> Unit) {
        field.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(editable: android.text.Editable?) {
                action()
            }
        })
    }
}
