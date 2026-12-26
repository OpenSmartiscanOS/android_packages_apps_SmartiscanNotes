/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Long-image (长图) renderer — A11 ShareImageGeneratorImpl/ImageGenerator:
 *  - layout happens inside a 480dpi configuration context so dp==px*3 at 1080 width
 *  - the note detail is split into text/image segments by the <image> tags; text
 *    goes into TwoSideAlign-style text views (12dp, padding 7dp, lineSpacingExtra
 *    5.5dp), images into white-framed rows with an 11dp centered describe line
 *  - everything stacks inside the weibo_background stationery ninepatch whose
 *    bottom edge carries the baked signature — never drawn as a separate view
 *  - measure at exactly 1080px width, cap at config_longweibo_maxline lines,
 *    layout and draw into a Bitmap.Config.RGB_565 bitmap
 * RTF preview: title paragraphs render larger+bold, quote paragraphs in the
 * quote color, centered paragraphs centered, bold ranges as bold spans, list
 * paragraphs prefixed with the bullet, todo with the checkbox glyph.
 */
package org.smartiscan.notes.share

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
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

object LongImageRenderer {
    const val WIDTH = 1080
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
            // rows span the full content width (centered paragraphs, icon x positions
            // and the quote sign all measure against the row's left edge)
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
            if (p.type == RtfStyle.TYPE_QUOTE) {
                // A11 RTFQuoteParagraph: one quote sign covers a whole run of contiguous
                // quote paragraphs — merge the run into a single row so the ninepatch
                // stretches across it exactly like the mixed view's line flow
                val texts = StringBuilder(p.text)
                val bolds = ArrayList(p.bold)
                var centered = p.centered
                var j = i + 1
                while (j < effective.size && !effective[j].isImage && effective[j].type == RtfStyle.TYPE_QUOTE) {
                    val q = effective[j]
                    val offset = texts.length + 1
                    for (r in q.bold) bolds.add(RtfStyle.NoteRange(r.start + offset, r.length))
                    texts.append("\n").append(q.text)
                    centered = centered || q.centered
                    j++
                }
                val merged = NoteParagraph(RtfStyle.TYPE_QUOTE, texts.toString()).apply {
                    bold.addAll(bolds)
                    this.centered = centered
                }
                addRow(buildTextRow(printContext, merged))
                if (merged.text.isNotEmpty()) anyContent = true
                i = j
                continue
            }
            addRow(buildTextRow(printContext, p))
            if (p.text.isNotEmpty()) anyContent = true
            i++
        }
        if (!anyContent) return null

        // measure at exactly 1080px width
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
        for (i in 0 until body.childCount) {
            val row = body.getChildAt(i)
            if (row is RelativeLayout) {
                for (j in 0 until row.childCount) {
                    val v = row.getChildAt(j)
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

    private fun dp(c: Context, v: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.resources.displayMetrics).toInt()

    /** Text row that draws the A11 first-line icon in front of the text:
     *  list bullet circle, todo checkbox bitmap, or the quote ninepatch bar.
     *  Positions follow the A11 Preview paragraph drawables: x is absolute in
     *  the row, y is relative to the first line baseline. */
    private class PreviewRowView(c: Context) : TextView(c) {
        var bulletDot: Paint? = null
        var bulletX = 0f
        var bulletOffsetY = 0f
        var bulletR = 0f
        var checkbox: android.graphics.drawable.Drawable? = null
        var checkboxX = 0
        var checkboxOffsetY = 0
        var quoteBar: android.graphics.drawable.Drawable? = null
        var quoteX = 0

        override fun onDraw(canvas: Canvas) {
            val l = layout
            if (l != null && l.lineCount > 0) {
                val baseline = l.getLineBaseline(0).toFloat()
                checkbox?.let { d ->
                    val top = (baseline - checkboxOffsetY).toInt()
                    d.setBounds(checkboxX, top, checkboxX + d.intrinsicWidth, top + d.intrinsicHeight)
                    d.draw(canvas)
                }
                bulletDot?.let { paint ->
                    canvas.drawCircle(bulletX, baseline - bulletOffsetY, bulletR, paint)
                }
                quoteBar?.let { d ->
                    // A11 RTFQuoteParagraph: the bar spans the paragraph's full line height;
                    // contiguous quote rows tile seamlessly since rows have no vertical gaps
                    val top = l.getLineTop(0) + paddingTop
                    val bottom = l.getLineBottom(l.lineCount - 1) + paddingTop
                    d.setBounds(quoteX, top, quoteX + d.intrinsicWidth, bottom)
                    d.draw(canvas)
                }
            }
            super.onDraw(canvas)
        }
    }

    private fun buildTextRow(c: Context, p: NoteParagraph): View {
        val tv = PreviewRowView(c)
        val spanned = SpannableString(p.text)
        for (r in p.bold) {
            val s = r.start.coerceIn(0, spanned.length)
            val e = (r.start + r.length).coerceIn(0, spanned.length)
            if (s < e) spanned.setSpan(StyleSpan(Typeface.BOLD), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        tv.text = spanned
        // A11 rtftext_view_item: titles size by level (titleBig/Middle/Small), everything
        // else shares preview_detail_text_size 12dp — quotes differ by color+indent only
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, when (p.type) {
            RtfStyle.TYPE_TITLE -> when (p.level) {
                2 -> 15f
                3 -> 13.33f
                else -> 16.66f
            }
            else -> 12f
        })
        tv.setTextColor(if (p.type == RtfStyle.TYPE_QUOTE) Color.argb(0xcd, 0x9e, 0x86, 0x6c) else Color.rgb(0x66, 0x52, 0x3d))
        if (p.type == RtfStyle.TYPE_TITLE) tv.typeface = Typeface.DEFAULT_BOLD
        tv.gravity = if (p.centered) Gravity.CENTER_HORIZONTAL else Gravity.TOP
        // A11 convert_to_picture_preview_weibo_text_item: paddingLeft/Right are exactly
        // preview_detail_text_padding (7dp); TwoSideAlignView draws at getPaddingLeft().
        val pad = dp(c, 7f)
        val indent = dp(c, when (p.type) {
            RtfStyle.TYPE_LIST, RtfStyle.TYPE_TODO -> 23.71f - 7f
            RtfStyle.TYPE_QUOTE -> 23.7f - 7f
            else -> 0f
        })
        tv.setPadding(pad + indent, 0, pad, 0)
        tv.setLineSpacing(TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, 5.5f, c.resources.displayMetrics), 1.0f)
        when (p.type) {
            RtfStyle.TYPE_LIST -> {
                // A11 RTFListParagraph: spot circle #e5ddca r=2.5dp at (13.14dp, baseline-3.9dp)
                tv.bulletDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(0xe5, 0xdd, 0xca) }
                tv.bulletX = dp(c, 13.14f).toFloat()
                tv.bulletOffsetY = dp(c, 3.9f).toFloat()
                tv.bulletR = dp(c, 2.5f).toFloat()
            }
            RtfStyle.TYPE_TODO -> {
                // A11 RTFTodoParagraph: checkbox bitmap at (x=-1dp, baseline-18.72dp), intrinsic
                // size; checked paragraphs render the light icon with the text dimmed to alpha 76
                val key = if (p.checked) "app.notes.longimage.ic_gtasks_light" else "app.notes.longimage.ic_gtasks"
                tv.checkbox = Theme.drawable(c, key)
                tv.checkboxX = dp(c, -1f)
                tv.checkboxOffsetY = dp(c, 18.72f)
                if (p.checked) tv.setTextColor(Color.argb(76, 0x66, 0x52, 0x3d))
            }
            RtfStyle.TYPE_QUOTE -> {
                // A11 RTFQuoteParagraph: note_quote_preview_sign ninepatch bar at x=7dp
                tv.quoteBar = Theme.drawable(c, "app.notes.longimage.quote_sign")
                tv.quoteX = dp(c, 7f)
            }
        }
        return tv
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
        val f = File(NoteImageStore.attachDir(c), tag.name)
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
                val m = dp(c, 5f)
                setPadding(m, 0, m, 0)
                // A11 ImageGenerator: single-line centered, multi-line left-aligned — the
                // render tree never attaches, so post{} would never fire; adjusted after layout
                gravity = Gravity.CENTER
            }
            row.addView(des, RelativeLayout.LayoutParams(
                RelativeLayout.LayoutParams.MATCH_PARENT, dp(c, 38f)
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
