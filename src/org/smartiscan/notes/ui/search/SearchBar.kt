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
    private val clear: ImageView

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        // A11 list_fragment_search_view_new uses one full-width action_bar_default
        // background while the search bar occupies the title area.
        background = Theme.drawable(context, "app.notes.titlebar.bg")
        val sidePad = Design.px(context, 15f)
        setPadding(sidePad, 0, 0, 0)

        // white capsule field: search.field ninepatch + ic_left magnifier inside
        val field = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Theme.drawable(context, "app.notes.search.field")
            val pl = Design.px(context, 15f)
            setPadding(pl, 0, pl, 0)
        }
        val icon = ImageView(context).apply {
            setImageDrawable(Theme.drawable(context, "app.notes.search.ic_left"))
        }
        val iconSz = Design.px(context, 60f)
        field.addView(icon, LayoutParams(iconSz, iconSz))

        input = EditText(context).apply {
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, 37.5f))
            setTextColor(Color.rgb(0x40, 0x33, 0x28))
            setHintTextColor(Color.rgb(0xb9, 0xa6, 0x91))
            setPadding(0, 0, 0, 0)
            setBackgroundColor(Color.TRANSPARENT)
            inputType = android.view.inputmethod.EditorInfo.TYPE_CLASS_TEXT or android.view.inputmethod.EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine()
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            minHeight = 0
            minimumHeight = 0
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    val t = s?.toString() ?: ""
                    clear.visibility = if (t.isEmpty()) GONE else VISIBLE
                    onKeyChanged?.invoke(t)
                }
            })
        }
        field.addView(input, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = Design.px(context, 15f)
        })

        // in-field clear button (A11 search.ic_clear: grey x in a circle), text-gated
        clear = ImageView(context).apply {
            setImageDrawable(Theme.drawable(context, "app.notes.search.ic_clear"))
            visibility = GONE
            setOnClickListener { input.setText("") }
        }
        val clearSz = Design.px(context, 55f)
        field.addView(clear, LayoutParams(clearSz, clearSz).apply {
            marginStart = Design.px(context, 8f)
        })

        addView(field, LayoutParams(0, Design.px(context, 78f), 1f))

        // cancel X outside the field (A11 smartisanos SearchBar cancel button):
        // bold white x on the brown bar, drawn — the A11 theme ships no bitmap for it
        val cancel = object : android.view.View(context) {
            override fun onDraw(canvas: android.graphics.Canvas) {
                super.onDraw(canvas)
                val w = width; val h = height
                val cx = w / 2f; val cy = h / 2f
                val r = Design.px(context, 15f)
                val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    strokeWidth = Design.px(context, 6.5f).toFloat()
                    strokeCap = android.graphics.Paint.Cap.ROUND
                }
                canvas.drawLine(cx - r, cy - r, cx + r, cy + r, paint)
                canvas.drawLine(cx - r, cy + r, cx + r, cy - r, paint)
            }
        }.apply {
            contentDescription = context.getString(android.R.string.cancel)
            setOnClickListener { onCancel?.invoke() }
        }
        addView(cancel, LayoutParams(Design.px(context, 90f), Design.px(context, 90f)).apply {
            marginStart = sidePad
            marginEnd = sidePad
        })
    }

    fun setQuery(key: String) {
        input.setText(key)
        input.setSelection(input.length())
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
