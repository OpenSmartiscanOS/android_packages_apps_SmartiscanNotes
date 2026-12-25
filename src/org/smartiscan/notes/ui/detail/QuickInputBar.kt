/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Quick input bar (A11 quick_input_button_layout.xml): six InputButtons in a row
 * — title / center / list / bold / quote / todo — bottom-aligned text glyphs over
 * the button backgrounds. RTF mode shows icon-style buttons, markdown mode shows
 * the markdown text glyphs; both toggle paragraph type or selection bold. Bar
 * height 42.66dp, visible only while editing in RTF/MD formatting mode.
 */
package org.smartiscan.notes.ui.detail

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import org.smartiscan.notes.ui.Theme
import org.smartiscan.ui.Design

class QuickInputBar(context: Context) : LinearLayout(context) {

    interface Listener {
        fun onAction(action: Int)
    }

    var listener: Listener? = null

    companion object {
        const val ACTION_TITLE = 1
        const val ACTION_CENTER = 2
        const val ACTION_LIST = 3
        const val ACTION_BOLD = 4
        const val ACTION_QUOTE = 5
        const val ACTION_TODO = 6
    }

    private data class Btn(val action: Int, val glyph: String, val bgKey: String, val view: TextView)

    private val buttons = ArrayList<Btn>()

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = GONE
        // A11 markdown-variant labels used for both modes' first skin; the RTF skin
        // swaps glyph+background — stage 3b keeps the unified look, exact dual-skin
        // swap arrives with the format-mode dialog work.
        addButton(ACTION_TITLE, "H", "app.notes.quickbar.md_left")
        addButton(ACTION_CENTER, "≡", "app.notes.quickbar.md_center")
        addButton(ACTION_LIST, "☰", "app.notes.quickbar.md_center")
        addButton(ACTION_BOLD, "B", "app.notes.quickbar.md_center")
        addButton(ACTION_QUOTE, "❝", "app.notes.quickbar.md_right")
        addButton(ACTION_TODO, "☑", "app.notes.quickbar.md_right")
        applyTheme()
    }

    private var consumedByPress = false

    private fun addButton(action: Int, glyph: String, bgKey: String) {
        val tv = TextView(context).apply {
            isClickable = true
            text = glyph
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(0x6e, 0x48, 0x2f))
            gravity = Gravity.CENTER
            setOnClickListener { if (!consumedByPress) listener?.onAction(action) }
        }
        buttons.add(Btn(action, glyph, bgKey, tv))
        addView(tv, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
    }

    fun applyTheme() {
        background = Theme.tiled(context, "app.notes.detail.header_bg")
        for (b in buttons) {
            b.view.background = Theme.drawable(context, b.bgKey)
        }
    }
}
