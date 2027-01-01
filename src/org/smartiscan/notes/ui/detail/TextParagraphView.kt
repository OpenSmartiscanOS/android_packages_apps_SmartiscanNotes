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
import org.smartiscan.ui.Fonts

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
    private var firstLineHeadCenter = 0

    init {
        setBackgroundColor(Color.TRANSPARENT)
        // A11 mixed_view_rich_edit_view_item uses textMultiLine. RichEditTextView
        // sets NO_FULLSCREEN (33554432) without disabling the IME suggestions.
        inputType = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE
        imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN
        setTextColor(Color.rgb(0x6e, 0x48, 0x2f))
        includeFontPadding = false
        // Preserve the reference font line instead of reserving A16 locale fallback
        // minimum metrics for text already covered by the active theme font.
        isLocalePreferredLineHeightForMinimumUsed = false
        bulletPaint.color = Theme.color(context, "app.notes.color.quote_line", 0xffede3d5.toInt())
        bulletPaint.style = Paint.Style.FILL
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_AUTO
    }

    fun bind(p: NoteParagraph) {
        paragraphType = p.type
        centered = p.centered
        val d = when (p.type) {
            RtfStyle.TYPE_TODO -> 0
            // A11 quoteStyle truncates its content margin, unlike XML padding.
            RtfStyle.TYPE_QUOTE -> Design.pxF(context, Dimen.QUOTE_LEFT_PADDING).toInt()
            else -> Design.px(context, Dimen.TEXT_PADDING_LEFT)
        }
        val extraLeft = when (p.type) {
            RtfStyle.TYPE_LIST -> Design.px(context, 57f) // R2 text begins at x147
            RtfStyle.TYPE_QUOTE -> Design.px(context, 57f) // width of the quote sign
            else -> 0
        }
        val size = when (p.type) {
            RtfStyle.TYPE_TITLE -> Dimen.TITLE_SIZE
            RtfStyle.TYPE_QUOTE -> Dimen.QUOTE_TEXT_SIZE
            else -> Dimen.TEXT_SIZE
        }
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, size))
        typeface = Fonts.typeface(context, paragraphFontWeight(p.type))
        val fm = paint.fontMetricsInt
        val pitch = Theme.drawable(context, "app.notes.detail.item_bg")?.intrinsicHeight
            ?.takeIf { it > 0 } ?: Design.px(context, 105f)
        val lines = paragraphLineMetrics(
            pitch, Design.px(context, 30f), fm.top, fm.bottom, fm.ascent, fm.descent,
        )
        val headHeight = when (p.type) {
            RtfStyle.TYPE_LIST -> Design.pxF(context, Dimen.LIST_ICON_WIDTH).toInt()
            RtfStyle.TYPE_QUOTE -> Design.pxF(context, Dimen.QUOTE_ICON_WIDTH).toInt()
            else -> 0
        }
        setLineSpacing(lines.extraLineSpacing.toFloat(), 1f)
        setPadding(d + extraLeft, lines.verticalPadding,
            Design.px(context, Dimen.TEXT_PADDING_RIGHT), lines.verticalPadding)
        minimumHeight = lines.minimumHeight(headHeight)
        firstLineHeadCenter = lines.headCenterY()
        setTextColor(
            if (p.type == RtfStyle.TYPE_QUOTE) Color.rgb(0x9e, 0x83, 0x6c)
            else Color.rgb(0x6e, 0x48, 0x2f)
        )
        gravity = if (p.centered) Gravity.CENTER else (Gravity.TOP or Gravity.START)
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
        // TodoTextStyle.decorate uses opacity only, including for an empty row.
        alpha = if (p.type == RtfStyle.TYPE_TODO && p.checked) 0.3f else 1f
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
                    val y = scrollY + firstLineHeadCenter.toFloat()
                    // A11 listStyle uses its own 34dp padding and 28dp head width.
                    // Keep the text padding independent from the bullet head geometry.
                    val x = Design.px(context, Dimen.LIST_PADDING_LEFT) +
                            Design.px(context, Dimen.LIST_ICON_WIDTH) / 2f
                    canvas.drawCircle(x, y, Design.pxF(context, Dimen.LIST_BULLET_RADIUS), bulletPaint)
                }
            }
            RtfStyle.TYPE_QUOTE -> {
                quoteSign?.let { sign ->
                    val w = Design.pxF(context, Dimen.QUOTE_ICON_WIDTH).toInt()
                    val h = sign.intrinsicHeight * w / maxOf(sign.intrinsicWidth, 1)
                    val x = Design.pxF(context, Dimen.QUOTE_LEFT_PADDING).toInt()
                    // The reference compound head cancels the paragraph-height
                    // centering adjustment and remains at its first line's padding.
                    val y = scrollY + paddingTop
                    sign.setBounds(x, y, x + w, y + h)
                    sign.draw(canvas)
                }
            }
        }
    }
}

/** A11 titleStyle is bold. All other paragraph styles use the regular family. */
internal fun paragraphFontWeight(type: Int): Int =
    if (type == RtfStyle.TYPE_TITLE) Fonts.WEIGHT_BOLD else Fonts.WEIGHT_REGULAR
