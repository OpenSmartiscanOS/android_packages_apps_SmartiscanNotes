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

    private data class Btn(val action: Int, val glyph: String, val bgKey: String, val iconKey: String, val view: TextView)

    private val buttons = ArrayList<Btn>()

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = GONE
        addButton(ACTION_TITLE, "# 标题", "app.notes.quickbar.md_left", "app.notes.quickbar.header")
        addButton(ACTION_CENTER, "[ 居中 ]", "app.notes.quickbar.md_center", "app.notes.quickbar.center")
        addButton(ACTION_LIST, "- 列表", "app.notes.quickbar.md_center", "app.notes.quickbar.list")
        addButton(ACTION_BOLD, "**粗体**", "app.notes.quickbar.md_center", "app.notes.quickbar.bold")
        addButton(ACTION_QUOTE, "> 引用", "app.notes.quickbar.md_right", "app.notes.quickbar.quote")
        addButton(ACTION_TODO, "", "app.notes.quickbar.md_right", "app.notes.quickbar.gtasks")
        applyTheme()
    }

    private var consumedByPress = false

    private fun addButton(action: Int, glyph: String, bgKey: String, iconKey: String) {
        val tv = TextView(context).apply {
            isClickable = true
            text = glyph
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(0x6e, 0x48, 0x2f))
            gravity = Gravity.CENTER
            setOnClickListener { if (!consumedByPress) listener?.onAction(action) }
        }
        buttons.add(Btn(action, glyph, bgKey, iconKey, tv))
        addView(tv, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
    }

    private var markdownSkin = false

    fun setFormatMode(mode: Int) {
        markdownSkin = mode == 2
        for (b in buttons) {
            // markdown subset has no todo syntax (spec 7.5) — the button is RTF-only
            if (b.action == ACTION_TODO) {
                b.view.visibility = if (markdownSkin) GONE else VISIBLE
            }
        }
        applyTheme()
    }

    /** A11 RtfQuickBarChannel.setupQuickBar constraint matrix:
     *  title: bold disabled+unchecked; list/quote/todo: center disabled;
     *  the type button itself checked; bold checked reflects selection state. */
    fun updateStates(type: Int, centered: Boolean, selectionBold: Boolean) {
        if (markdownSkin) return // markdown buttons are stateless inserters
        val normal = type == org.smartiscan.notes.model.RtfStyle.TYPE_NORMAL
        val title = type == org.smartiscan.notes.model.RtfStyle.TYPE_TITLE
        val list = type == org.smartiscan.notes.model.RtfStyle.TYPE_LIST
        val quote = type == org.smartiscan.notes.model.RtfStyle.TYPE_QUOTE
        val todo = type == org.smartiscan.notes.model.RtfStyle.TYPE_TODO
        for (b in buttons) {
            when (b.action) {
                ACTION_TITLE -> setCheckedVisual(b.view, title)
                ACTION_CENTER -> {
                    b.view.isEnabled = normal || title
                    b.view.alpha = if (b.view.isEnabled) 1f else 0.35f
                    setCheckedVisual(b.view, centered && (normal || title))
                }
                ACTION_LIST -> setCheckedVisual(b.view, list)
                ACTION_BOLD -> {
                    b.view.isEnabled = !title
                    b.view.alpha = if (b.view.isEnabled) 1f else 0.35f
                    setCheckedVisual(b.view, if (title) false else selectionBold)
                }
                ACTION_QUOTE -> setCheckedVisual(b.view, quote)
                ACTION_TODO -> setCheckedVisual(b.view, todo)
            }
        }
    }

    private fun setCheckedVisual(v: TextView, checked: Boolean) {
        v.isSelected = checked
    }

    fun applyTheme() {
        // A11: the bar itself has no heavy background — buttons sit on the stationery
        background = android.graphics.drawable.ColorDrawable(Color.rgb(0xf5, 0xef, 0xe6))
        for (b in buttons) {
            if (markdownSkin) {
                b.view.text = b.glyph
                b.view.background = Theme.drawable(context, b.bgKey)
                b.view.setCompoundDrawablesWithIntrinsicBounds(null, null, null, null)
            } else {
                b.view.text = ""
                b.view.background = Theme.drawable(context, b.bgKey)
                val icon = Theme.drawable(context, b.iconKey)
                if (icon != null) {
                    val sz = Design.px(context, 60f)
                    icon.setBounds(0, 0, sz, sz)
                    b.view.setCompoundDrawables(null, null, null, icon)
                }
            }
        }
    }
}
