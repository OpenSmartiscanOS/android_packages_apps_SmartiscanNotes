/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Text paragraph editor — one per text paragraph, mirroring A11 RichEditTextView
 * inside DetailNoteTextLayout. Type-driven rendering:
 *   NORMAL 16sp #6e482f | TITLE 18sp bold | QUOTE 14sp #9e836c with the quote
 *   sign drawn at the left | LIST bullet circle (rtf_quote_line_color, radius
 *   2.33dp) at left | TODO checkbox drawn by the wrapper layout | CENTER gravity.
 * Bold is a span-level style applied over NoteRange ranges. Padding left/right
 * 39dp/18dp exactly as A11.
 */
package org.smartiscan.notes.ui.detail

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import org.smartiscan.notes.model.NoteParagraph
import org.smartiscan.notes.model.RtfStyle
import org.smartiscan.notes.ui.Dimen
import org.smartiscan.notes.ui.Theme
import org.smartiscan.ui.Design

class TextParagraphView(context: Context) : EditText(
    android.view.ContextThemeWrapper(context, org.smartiscan.notes.R.style.NotesEditor)
) {

    var onSelectionChanged: ((Int, Int) -> Unit)? = null

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        onSelectionChanged?.invoke(selStart, selEnd)
    }

    var paragraphType: Int = RtfStyle.TYPE_NORMAL
        private set
    private var centered = false
    private val bulletPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var quoteSign: android.graphics.drawable.Drawable? = null

    init {
        setBackgroundColor(Color.TRANSPARENT)
        inputType = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE or EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        setTextColor(Color.rgb(0x6e, 0x48, 0x2f))
        bulletPaint.color = Theme.color(context, "app.notes.color.quote_line", 0xffede3d5.toInt())
        bulletPaint.style = Paint.Style.FILL
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_AUTO
    }

    fun bind(p: NoteParagraph) {
        paragraphType = p.type
        centered = p.centered
        val d = Design.px(context, Dimen.TEXT_PADDING_LEFT)
        val extraLeft = when (p.type) {
            RtfStyle.TYPE_LIST -> Design.px(context, 85f) // rtf_list_left_padding 34dp
            RtfStyle.TYPE_QUOTE -> Design.px(context, 97.5f) // rtf_quote_left_padding 39dp
            else -> 0
        }
        setPadding(d + extraLeft, paddingTop, Design.px(context, Dimen.TEXT_PADDING_RIGHT), paddingBottom)
        textSize = when (p.type) {
            RtfStyle.TYPE_TITLE -> 18f
            RtfStyle.TYPE_QUOTE -> 14f
            else -> 16f
        }
        typeface = if (p.type == RtfStyle.TYPE_TITLE) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        setTextColor(
            if (p.type == RtfStyle.TYPE_QUOTE) Color.rgb(0x9e, 0x83, 0x6c)
            else Color.rgb(0x6e, 0x48, 0x2f)
        )
        gravity = if (p.centered) Gravity.CENTER_HORIZONTAL else (Gravity.TOP or Gravity.START)
        quoteSign = if (p.type == RtfStyle.TYPE_QUOTE)
            Theme.drawable(context, "app.notes.detail.quote_edit") else null

        // rebuild the spanned text with bold ranges
        val spanned = SpannableString(p.text)
        for (r in p.bold) {
            val start = r.start.coerceIn(0, spanned.length)
            val end = (r.start + r.length).coerceIn(0, spanned.length)
            if (start < end) {
                spanned.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        // A11: a checked to-do row renders struck-through and dimmed
        if (p.type == RtfStyle.TYPE_TODO && p.checked && spanned.isNotEmpty()) {
            spanned.setSpan(android.text.style.StrikethroughSpan(), 0, spanned.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setTextColor(Color.rgb(0xb9, 0xa6, 0x91))
        }
        setText(spanned)
    }

    /** type change re-applies paragraph-level presentation without touching text. */
    fun retype(p: NoteParagraph) {
        val selStart = selectionStart.coerceAtLeast(0)
        val selEnd = selectionEnd.coerceAtLeast(0)
        p.text = text.toString()
        bind(p)
        if (selStart <= text.length) setSelection(selStart.coerceAtMost(text.length), selEnd.coerceAtMost(text.length))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        when (paragraphType) {
            RtfStyle.TYPE_LIST -> {
                // bullet circle at the first line's vertical center
                if (lineCount > 0) {
                    val y = (paddingTop + lineHeight * 0.5f)
                    val x = Design.px(context, Dimen.TEXT_PADDING_LEFT) +
                            Design.px(context, 57.5f) / 2f
                    canvas.drawCircle(x, y, Design.pxF(context, 5.825f), bulletPaint)
                }
            }
            RtfStyle.TYPE_QUOTE -> {
                quoteSign?.let { sign ->
                    val w = Design.px(context, Dimen.QUOTE_ICON_WIDTH)
                    val h = sign.intrinsicHeight * w / maxOf(sign.intrinsicWidth, 1)
                    val x = Design.px(context, Dimen.TEXT_PADDING_LEFT)
                    val y = paddingTop + Design.px(context, 10f)
                    sign.setBounds(x, y, x + w, y + h)
                    sign.draw(canvas)
                }
            }
        }
    }
}
