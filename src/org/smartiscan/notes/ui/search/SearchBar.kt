/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Search mode bar (A11 list_fragment_search_view_new.xml): a real input row
 * replacing the action bar — search icon + edit field + cancel — over the list
 * with a dimmed mask behind the results. Typing filters the list live through
 * the notes_fileuser_search provider URI.
 */
package org.smartiscan.notes.ui.search

import android.content.Context
import android.graphics.Color
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.smartiscan.notes.ui.Dimen
import org.smartiscan.notes.ui.Theme
import org.smartiscan.ui.Design

class SearchBar(context: Context) : LinearLayout(context) {

    var onKeyChanged: ((String) -> Unit)? = null
    var onCancel: (() -> Unit)? = null

    private val input: EditText

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = Theme.tiled(context, "app.notes.bg.page")
        setPadding(Design.px(context, 30f), 0, Design.px(context, 30f), 0)

        val icon = ImageView(context).apply {
            setImageDrawable(Theme.drawable(context, "app.notes.search.ic_left"))
        }
        addView(icon, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        input = EditText(context).apply {
            textSize = 14f
            setTextColor(Color.rgb(0x6e, 0x48, 0x2f))
            setHintTextColor(Color.rgb(0xb9, 0xa6, 0x91))
            hint = context.getString(org.smartiscan.notes.R.string.search)
            background = null
            setSingleLine()
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    onKeyChanged?.invoke(s?.toString() ?: "")
                }
            })
        }
        addView(input, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = Design.px(context, 20f)
        })

        val cancel = TextView(context).apply {
            text = "取消"
            textSize = 14f
            setTextColor(Color.rgb(0xcc, 0x87, 0x39))
            setOnClickListener { onCancel?.invoke() }
        }
        addView(cancel, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    fun activate() {
        input.requestFocus()
        post {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    fun deactivate() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(windowToken, 0)
    }
}
