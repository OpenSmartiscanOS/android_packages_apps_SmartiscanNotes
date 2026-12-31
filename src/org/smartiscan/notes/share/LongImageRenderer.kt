/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Long-image (长图) renderer — A11 ShareImageGeneratorImpl/ImageGenerator:
 *  - layout happens inside a 480dpi configuration context so dp==px*3
 *  - output width is 990px — the A11 weibo_body_view is wrap_content and collapses
 *    onto the weibo_background ninepatch minimum width (A11 empirical: constant 990
 *    for both short and full-width content)
 *  - contiguous text paragraphs flow inside ONE Preview-like view: manual baseline
 *    flow starting at two_side_align_view_start_y(14dp), lineHeight per paragraph
 *    = fontHeight(descent-top) + lineSpacingExtra(5.5dp)*1.2, paragraph gap
 *    0.6*lineHeight after a RETURN-ending non-empty paragraph followed by a
 *    non-empty paragraph
 *  - first-line icons (list bullet, todo checkbox, quote sign) draw at absolute x
 *    in the flow coordinate space like A11 PreviewParagraph.drawFirstLineIcon;
 *    the quote ninepatch spans baseline-fontHeight .. +lines*lineHeight and is
 *    drawn per paragraph (A11 empirically: independently styled contiguous quotes
 *    each draw their own sign — the same-style-object merge never occurs through
 *    the serialization round-trip)
 *  - wide CJK lines justify to both edges like NotesLineParser/TwoSideAlign
 *  - measure at 990px, cap at config_longweibo_maxline(501) x line height, draw
 *    into a Bitmap.Config.RGB_565 bitmap
 */
package org.smartiscan.notes.share

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import java.io.File
import java.io.FileOutputStream
import org.smartiscan.notes.image.NoteImageStore
import org.smartiscan.notes.model.ImageTag
import org.smartiscan.notes.model.NoteParagraph
import org.smartiscan.notes.model.RtfStyle
import org.smartiscan.notes.ui.Theme
import org.smartiscan.ui.Fonts

object LongImageRenderer {
    const val WIDTH = 990
    const val MAX_HEIGHT = 20000
    private const val MAX_LINES = 501

    data class Result(val bitmap: Bitmap, val lineOverflow: Boolean)

    /** set by render() when generation failed because the content exceeds the A11 line cap;
     *  the preview activity reads it to show the exceed dialog instead of silently closing. */
    @Volatile var lastOverflow: Boolean = false
        private set

    private fun lineHeight(c: Context): Int {
        val d = Theme.drawable(c, "app.notes.detail.item_bg")
        return if (d != null && d.intrinsicHeight > 0) d.intrinsicHeight else 105
    }

    fun render(context: Context, paragraphs: List<NoteParagraph>): Result? {
        lastOverflow = false
        val cfg = Configuration(context.resources.configuration)
        cfg.densityDpi = 480
        val printContext = context.createConfigurationContext(cfg)

        val body = LinearLayout(printContext).apply {
            orientation = LinearLayout.VERTICAL
            // prefs_key_footer_normal=false swaps the signature-free stationery (A11)
            background = Theme.drawable(printContext,
                if (org.smartiscan.notes.data.NotesPrefs.footerNormal(context)) "app.notes.longimage.bg"
                else "app.notes.longimage.bg_nosig")
                ?: android.graphics.drawable.ColorDrawable(Color.WHITE)
        }

        // A11 removeLastNormalEnter: trailing blank text paragraphs are trimmed off the image
        val effective = paragraphs.dropLastWhile { !it.isImage && it.text.isBlank() }
        var anyContent = false
        fun addRow(v: View) {
            body.addView(v, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        var i = 0
        while (i < effective.size) {
            val p = effective[i]
            if (p.isImage) {
                val row = p.image?.let { buildImageRow(printContext, it) }
                if (row != null) {
                    addRow(row)
                    anyContent = true
                }
                i++
                continue
            }
            // A11 ImageGenerator: contiguous text paragraphs share one Preview flow view
            val run = ArrayList<NoteParagraph>()
            var j = i
            while (j < effective.size && !effective[j].isImage) {
                run.add(effective[j])
                j++
            }
            addRow(TextFlowView(printContext, run))
            if (run.any { it.text.isNotEmpty() }) anyContent = true
            i = j
        }
        if (!anyContent) return null

        // A11 measures weibo_body_view with an AT_MOST spec derived from 1080 and the
        // wrap_content collapses onto the ninepatch minimum width — constant 990.
        val wSpec = View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY)
        val hSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        body.measure(wSpec, hSpec)
        val height = body.measuredHeight
        // A11 ShareImageGeneratorImpl: generation fails when measured height exceeds
        // config_longweibo_maxline(501) x line height (mixed_view_item_bg intrinsic
        // height in the print context, fallback 105) — a pure height check
        val lineH = lineHeight(printContext)
        lastOverflow = height > MAX_LINES * lineH
        if (lastOverflow) return null
        body.layout(0, 0, WIDTH, height)
        for (i2 in 0 until body.childCount) {
            val row = body.getChildAt(i2)
            if (row is RelativeLayout) {
                for (k in 0 until row.childCount) {
                    val v = row.getChildAt(k)
                    if (v is TextView && v.maxEms == 15) {
                        v.gravity = if (v.lineCount > 1) Gravity.LEFT else Gravity.CENTER
                    }
                }
            }
        }
        val bmp = Bitmap.createBitmap(WIDTH, height, Bitmap.Config.RGB_565)
        val canvas = Canvas(bmp)
        body.draw(canvas)
        return Result(bmp, lineOverflow = false)
    }

    private fun dp(c: Context, v: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.resources.displayMetrics)

    /** A11 Preview: contiguous text paragraphs drawn in a manual vertical baseline flow. */
    private class TextFlowView(c: Context, val paragraphs: List<NoteParagraph>) : View(c) {
        private val startY = dp(c, 14f)          // two_side_align_view_start_y — first baseline
        private val padL = dp(c, 7f)             // preview_detail_text_padding
        private val padR = dp(c, 7f)
        private val spacingExtra = (dp(c, 5.5f) + .5f).toInt().toFloat() // A11 getDimensionPixelSize
        private val mult = 1.2f                  // Preview.MULT
        private val regularFace = Fonts.typeface(c, Fonts.WEIGHT_REGULAR)
        private val boldFace = Fonts.typeface(c, Fonts.WEIGHT_BOLD)

        private class PP {
            lateinit var paint: TextPaintCompat
            lateinit var boldPaint: TextPaintCompat
            var lines = listOf<Line>()
            var lineHeight = 0f
            var fontHeight = 0f
            var drawX = 0f
            var type = 0
            var centered = false
            var checked = false
        }
        class TextPaintCompat(val p: Paint)
        private class Line(val text: String, val start: Int, val endsWithNewline: Boolean, val width: Float)

        private val pps = ArrayList<PP>()
        private var contentHeight = 0f

        init {
            for (para in paragraphs) {
                val pp = PP()
                pp.type = para.type
                pp.centered = para.centered
                pp.checked = para.checked
                val sizeDp = when (para.type) {
                    RtfStyle.TYPE_TITLE -> when (para.level) {
                        2 -> 15f
                        3 -> 13.33f
                        else -> 16.66f
                    }
                    else -> 12f
                }
                val px = dp(c, sizeDp)
                val color = when {
                    para.type == RtfStyle.TYPE_QUOTE -> Color.argb(0xcd, 0x9e, 0x86, 0x6c)
                    para.type == RtfStyle.TYPE_TODO && para.checked -> Color.argb(76, 0x66, 0x52, 0x3d)
                    else -> Color.rgb(0x66, 0x52, 0x3d)
                }
                val bold = para.type == RtfStyle.TYPE_TITLE
                pp.paint = TextPaintCompat(Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = px
                    this.color = color
                    typeface = if (bold) boldFace else regularFace
                })
                pp.boldPaint = TextPaintCompat(Paint(pp.paint.p)).apply {
                    p.typeface = boldFace
                }
                // A11 RTFPreviewParagraph.calFontHeight quirk: paragraphs WITHOUT bold
                // spans measure fontHeight from the BOLD paint, paragraphs with bolds
                // from the normal paint (inverted-looking but verbatim A11)
                val fmSrc = if (para.bold.isEmpty()) pp.boldPaint.p else pp.paint.p
                val fm = fmSrc.fontMetrics
                pp.fontHeight = fm.descent - fm.top
                pp.lineHeight = pp.fontHeight + spacingExtra * mult
                pp.drawX = when (para.type) {
                    RtfStyle.TYPE_LIST, RtfStyle.TYPE_TODO -> dp(c, 23.71f)
                    RtfStyle.TYPE_QUOTE -> dp(c, 23.7f)
                    else -> padL
                }
                pps.add(pp)
            }
        }

        /** greedy line breaking with the core A11 NotesLineParser rules:
         *  never break inside a latin word/number run, never start a line with
         *  closing punctuation, explicit \n always breaks. */
        private fun breakLines(paint: Paint, text: String, avail: Float): List<Line> {
            val out = ArrayList<Line>()
            var pos = 0
            while (pos < text.length) {
                val nl = text.indexOf('\n', pos).let { if (it < 0) text.length else it }
                var segmentEnd = nl
                var sub = pos
                while (sub < segmentEnd) {
                    val remaining = text.substring(sub, segmentEnd)
                    var n = paint.breakText(remaining, true, avail, null)
                    if (n <= 0) n = 1
                    if (sub + n < segmentEnd) {
                        // backtrack out of a latin word run
                        val atBreak = remaining[n - 1]
                        val after = remaining[n]
                        if (isLatin(atBreak) && isLatin(after)) {
                            var b = n - 1
                            while (b > 0 && isLatin(remaining[b - 1])) b--
                            if (b > 0) n = b else n = paint.breakText(remaining, true, avail, null).coerceAtLeast(1)
                        }
                        // don't start the next line with closing punctuation — pull it back hmm—
                        // (A11 isNotLineStart set; approximate with common CJK/ASCII closers)
                        while (n > 1 && sub + n < segmentEnd && isNotLineStart(remaining[n])) n--
                    }
                    val lineText = remaining.substring(0, n)
                    out.add(Line(lineText, sub, false, paint.measureText(lineText)))
                    sub += n
                }
                if (nl < text.length) {
                    // explicit newline closes the visual line (possibly empty)
                    if (segmentEnd == pos) {
                        out.add(Line("", pos, true, 0f))
                    } else {
                        val last = out.lastOrNull()
                        if (last != null && last.start + last.text.length == segmentEnd) {
                            out[out.size - 1] = Line(last.text, last.start, true, last.width)
                        }
                    }
                    pos = nl + 1
                    if (pos >= text.length) break
                } else break
            }
            if (out.isEmpty()) out.add(Line("", 0, false, 0f))
            return out
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = View.MeasureSpec.getSize(widthMeasureSpec)
            // A11 measureMaxWidth: AT_MOST clamps to the full offered width
            val lineWidth = w - padL - padR
            var y = startY
            for (idx in pps.indices) {
                val pp = pps[idx]
                val para = paragraphs[idx]
                pp.lines = breakLines(pp.paint.p, para.text, lineWidth - pp.drawX)
                val ph = if (pp.lines.isEmpty()) pp.lineHeight else pp.lineHeight * pp.lines.size
                y += ph
                if (idx < pps.size - 1 && para.text.isNotBlank() && paragraphs[idx + 1].text.isNotBlank()) {
                    y += pp.lineHeight * 0.6f
                }
            }
            // A11 measureHeight sums lineHeights + paragraph spaces only — the first
            // baseline offset startY is absorbed by the first line's ascent and there
            // is no descent tail: bottom slack is lineHeight - descent - startY
            contentHeight = y - startY
            setMeasuredDimension(w, contentHeight.toInt())
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            var baseline = startY
            for (idx in pps.indices) {
                val pp = pps[idx]
                val para = paragraphs[idx]
                // first-line icons at absolute x in the flow coordinate space
                when (pp.type) {
                    RtfStyle.TYPE_LIST -> {
                        val paint = bulletPaint ?: Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.rgb(0xe5, 0xdd, 0xca)
                        }.also { bulletPaint = it }
                        canvas.drawCircle(dp(context, 13.14f), baseline - dp(context, 3.9f), dp(context, 2.5f), paint)
                    }
                    RtfStyle.TYPE_TODO -> {
                        val key = if (pp.checked) "app.notes.longimage.ic_gtasks_light" else "app.notes.longimage.ic_gtasks"
                        val d = (if (pp.checked) todoLight else todoNormal) ?: Theme.drawable(context, key)?.also {
                            if (pp.checked) todoLight = it else todoNormal = it
                        }
                        d?.let {
                            val top = (baseline - dp(context, 18.72f)).toInt()
                            val x = dp(context, -1f).toInt()
                            it.setBounds(x, top, x + it.intrinsicWidth, top + it.intrinsicHeight)
                            it.draw(canvas)
                        }
                    }
                    RtfStyle.TYPE_QUOTE -> {
                        val d = quoteSign ?: Theme.drawable(context, "app.notes.longimage.quote_sign")?.also { quoteSign = it }
                        d?.let {
                            // A11: top = baseline - fontHeight, height = lines*lineHeight
                            val top = (baseline - pp.fontHeight).toInt()
                            val x = dp(context, 7f).toInt()
                            val bottom = (baseline - pp.fontHeight + pp.lineHeight * pp.lines.size).toInt()
                            it.setBounds(x, top, x + it.intrinsicWidth, bottom)
                            it.draw(canvas)
                        }
                    }
                }
                // text lines
                var lineStart = 0
                for (line in pp.lines) {
                    drawLine(canvas, pp, para, line, lineStart, baseline)
                    lineStart += line.text.length
                    baseline += pp.lineHeight
                }
                if (idx < pps.size - 1 && para.text.isNotBlank() && paragraphs[idx + 1].text.isNotBlank()) {
                    baseline += pp.lineHeight * 0.6f
                }
            }
        }

        private fun drawLine(canvas: Canvas, pp: PP, para: NoteParagraph, line: Line, lineStartInPara: Int, baseline: Float) {
            val avail = width - padL - padR - pp.drawX
            var x = pp.drawX
            if (pp.centered) {
                x = (width - line.width) / 2f
            }
            // bold ranges within this line, relative to paragraph text offsets
            val lineEnd = lineStartInPara + line.text.length
            val justify = !pp.centered && line.width / avail > 0.9f && line.text.length > 1 &&
                !containsOtherLanguage(line.text)
            if (justify) {
                val step = (avail - line.width) / (line.text.length - 1)
                var cx = x
                for (ci in line.text.indices) {
                    val ch = line.text[ci].toString()
                    val absPos = lineStartInPara + ci
                    val paint = if (inBold(para, absPos)) pp.boldPaint.p else pp.paint.p
                    canvas.drawText(ch, cx, baseline, paint)
                    cx += paint.measureText(ch) + step
                }
                return
            }
            // segmented bold drawing like A11 drawTextForSimple
            var cx = x
            var segPos = 0
            val ranges = para.bold.sortedBy { it.start }
            while (segPos < line.text.length) {
                val absPos = lineStartInPara + segPos
                val boldHere = inBold(para, absPos)
                val paint = if (boldHere) pp.boldPaint.p else pp.paint.p
                // find end of this style run within the line
                var runEnd = line.text.length
                for (r in ranges) {
                    val rs = r.start - lineStartInPara
                    val re = r.start + r.length - lineStartInPara
                    if (boldHere) {
                        if (re in (segPos + 1) until runEnd) runEnd = re
                        if (rs in (segPos + 1) until runEnd) runEnd = rs
                    } else {
                        if (rs in (segPos + 1) until runEnd) runEnd = rs
                    }
                }
                val seg = line.text.substring(segPos, runEnd)
                canvas.drawText(seg, cx, baseline, paint)
                cx += paint.measureText(seg)
                segPos = runEnd
            }
        }

        private fun inBold(para: NoteParagraph, absPos: Int): Boolean {
            for (r in para.bold) if (absPos >= r.start && absPos < r.start + r.length) return true
            return false
        }

        private var bulletPaint: Paint? = null
        private var todoNormal: android.graphics.drawable.Drawable? = null
        private var todoLight: android.graphics.drawable.Drawable? = null
        private var quoteSign: android.graphics.drawable.Drawable? = null

        companion object {
            private fun isLatin(ch: Char) = ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9'
            private fun isNotLineStart(ch: Char) = ch in "，。、；：？！…）】》」』”’‰％"
            // A11 NStringUtils.isContainsOtherLanguage: true only when a letter is
            // neither an english letter nor a chinese char — english/chinese DO justify
            private fun isEnglishLetter(ch: Char) = ch in 'A'..'Z' || ch in 'a'..'z'
            private fun isChinese(ch: Char): Boolean {
                val b = Character.UnicodeBlock.of(ch)
                return b == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS ||
                    b == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS ||
                    b == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A ||
                    b == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_B ||
                    b == Character.UnicodeBlock.CJK_SYMBOLS_AND_PUNCTUATION ||
                    b == Character.UnicodeBlock.HALFWIDTH_AND_FULLWIDTH_FORMS ||
                    b == Character.UnicodeBlock.GENERAL_PUNCTUATION
            }
            private fun containsOtherLanguage(s: String): Boolean {
                for (ch in s) {
                    if (ch.isLetter() && !isEnglishLetter(ch) && !isChinese(ch)) return true
                }
                return false
            }
        }
    }

    private fun buildImageRow(c: Context, tag: ImageTag.Parsed): View? {
        val row = RelativeLayout(c).apply {
            background = Theme.drawable(c, "app.notes.longimage.image_bg")
        }
        val iv = ImageView(c).apply {
            id = View.generateViewId()
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        val f = NoteImageStore.fileFor(c, tag.name) ?: return null
        if (!f.exists()) return null
        val opts = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
            BitmapFactory.decodeFile(f.absolutePath, this)
            inSampleSize = 1
            while (outWidth / inSampleSize > WIDTH) inSampleSize *= 2
            inJustDecodeBounds = false
        }
        val bmp = BitmapFactory.decodeFile(f.absolutePath, opts) ?: return null
        iv.setImageBitmap(bmp)
        row.addView(iv, RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.MATCH_PARENT, RelativeLayout.LayoutParams.WRAP_CONTENT))
        if (tag.describe.isNotEmpty()) {
            val des = TextView(c).apply {
                text = tag.describe
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11f)
                gravity = Gravity.CENTER
                setTextColor(Color.rgb(0xcf, 0xc7, 0xbd)) // image_des_preview_color
                maxEms = 15
                val m = dp(c, 5f).toInt()
                setPadding(m, 0, m, 0)
                gravity = Gravity.CENTER
            }
            row.addView(des, RelativeLayout.LayoutParams(
                RelativeLayout.LayoutParams.MATCH_PARENT, dp(c, 38f).toInt()
            ).apply { addRule(RelativeLayout.BELOW, iv.id) })
        }
        return row
    }

    /** save the rendered bitmap into the app-private share cache; returns the file. */
    fun saveToCache(context: Context, bmp: Bitmap, name: String): File? {
        val dir = File(context.cacheDir, "shared_image")
        if (!dir.exists()) dir.mkdirs()
        val f = File(dir, name)
        return try {
            FileOutputStream(f).use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            f
        } catch (e: Exception) {
            null
        }
    }
}
