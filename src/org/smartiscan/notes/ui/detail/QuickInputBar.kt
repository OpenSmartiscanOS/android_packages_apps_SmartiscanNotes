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

    private data class Btn(val action: Int, val glyph: String, val rtfLabel: Int, val bgKey: String, val iconKey: String, val view: TextView)

    private val buttons = ArrayList<Btn>()

    private val rtfColors =
        colorList(0xb3cc8739.toInt(), 0xffcc8739.toInt(), 0x33cc8739.toInt())
    private val mdColors =
        colorList(0xff95ac3e.toInt(), 0xff7d9812.toInt(), 0xffd1dca7.toInt())

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = GONE
        addButton(ACTION_TITLE, "# 标题", org.smartiscan.notes.R.string.rtf_button_title, "app.notes.quickbar.md_left", "app.notes.quickbar.header")
        addButton(ACTION_CENTER, "[ 居中 ]", org.smartiscan.notes.R.string.rtf_button_center, "app.notes.quickbar.md_center", "app.notes.quickbar.center")
        addButton(ACTION_LIST, "- 列表", org.smartiscan.notes.R.string.rtf_button_list, "app.notes.quickbar.md_center", "app.notes.quickbar.list")
        addButton(ACTION_BOLD, "**粗体**", org.smartiscan.notes.R.string.rtf_button_bold, "app.notes.quickbar.md_center", "app.notes.quickbar.bold")
        addButton(ACTION_QUOTE, "> 引用", org.smartiscan.notes.R.string.rtf_button_quite, "app.notes.quickbar.md_right", "app.notes.quickbar.quote")
        addButton(ACTION_TODO, "", org.smartiscan.notes.R.string.rtf_button_todo_list, "app.notes.quickbar.md_right", "app.notes.quickbar.gtasks")
        applyTheme()
    }

    private var consumedByPress = false

    private fun addButton(action: Int, glyph: String, rtfLabel: Int, bgKey: String, iconKey: String) {
        val tv = TextView(context).apply {
            isClickable = true
            text = glyph
            textSize = 13.5f
            setOnClickListener { if (!consumedByPress) listener?.onAction(action) }
        }
        buttons.add(Btn(action, glyph, rtfLabel, bgKey, iconKey, tv))
        addView(tv, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
    }

    // A11 color selectors: rtf #b3cc8739/#cc8739/#33cc8739, markdown #95ac3e/#7d9812/#d1dca7
    private fun colorList(normal: Int, pressed: Int, disabled: Int): android.content.res.ColorStateList {
        return android.content.res.ColorStateList(
            arrayOf(
                intArrayOf(android.R.attr.state_pressed),
                intArrayOf(android.R.attr.state_selected),
                intArrayOf(-android.R.attr.state_enabled),
                intArrayOf()
            ),
            intArrayOf(pressed, pressed, disabled, normal)
        )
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
                    setCheckedVisual(b.view, centered && (normal || title))
                }
                ACTION_LIST -> setCheckedVisual(b.view, list)
                ACTION_BOLD -> {
                    b.view.isEnabled = !title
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
        // A11 setRichTextBackground: the bar itself is transparent — the continuous
        // amber/green strip comes from the per-button ninepatch selectors.
        background = null
        for (b in buttons) {
            if (markdownSkin) {
                // MD: gravity 17 (CENTER), no extra bottom padding (setMarkDownBackground)
                b.view.text = b.glyph
                b.view.textSize = 13.5f  // button_text_size
                b.view.setTextColor(mdColors)
                b.view.gravity = Gravity.CENTER
                b.view.setPadding(0, 0, 0, 0)
            } else {
                // RTF: label at the bottom (gravity 81), 9sp, 4dp bottom padding;
                // the icon lives inside the background selector, NOT a compound drawable
                b.view.text = context.getString(b.rtfLabel)
                b.view.textSize = 9f  // rtf_button_text_size
                b.view.setTextColor(rtfColors)
                b.view.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                b.view.setPadding(0, 0, 0, Design.px(context, 10f))
            }
            b.view.typeface = Typeface.DEFAULT
            b.view.setCompoundDrawablesWithIntrinsicBounds(null, null, null, null)
            // RTF buttons take the richtext_btn_selector_* equivalents (icon inside
            // the stateful ninepatch); markdown buttons take the markdown_btn_selector_* strip.
            b.view.background = Theme.drawable(context, if (markdownSkin) b.bgKey else b.iconKey)
        }
    }
}
