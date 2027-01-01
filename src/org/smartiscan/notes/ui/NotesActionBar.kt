/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Title bar (A11 SmartisanosNotesActionBar, phone_main_actionbar_layout.xml):
 * state machine enterState(1 list / 2 detail-browse / 3 edit, isRecycleBin):
 *  - list:   settings | folder-title+arrow | new-note
 *  - browse: back     | (no center title)  | send / delete / boom
 *  - edit:   back     | (no center title)  | done / insert-image / boom
 * recycle bin swaps delete for restore + shows the "clear bin" text button.
 * Buttons are ImageViews with theme selector drawables (and clean vector fallback
 * for the placeholder default theme). All sizes in 1080 design pixels.
 */
package org.smartiscan.notes.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RelativeLayout
import android.widget.TextView
import org.smartiscan.ui.Design
import org.smartiscan.ui.Fonts

class NotesActionBar(context: Context) : RelativeLayout(context) {

    interface Listener {
        fun onSettingsClick()
        fun onBackClick()
        fun onTitleClick()
        fun onNewNoteClick()
        fun onDeleteClick()
        fun onRestoreClick()
        fun onShareClick()
        fun onBoomClick(anchor: View)
        fun onDoneClick()
        fun onInsertImageClick()
        fun onClearBinClick()
    }

    var listener: Listener? = null

    private val btnSettings = themedButton("app.notes.titlebar.btn_setting", "⚙")
    private val btnBack = themedButton("app.notes.titlebar.btn_back", "←")
    private val btnNew = themedButton("app.notes.titlebar.btn_new", "✎")
    private val btnShare = themedButton("app.notes.titlebar.btn_send", "➤")
    private val btnDelete = themedButton("app.notes.titlebar.btn_trash", "🗑")
    private val btnRestore = themedButton("app.notes.titlebar.btn_restore", "↺")
    // P5.3 supplies the provider later. A11 keeps the absent-provider button
    // clickable at 30% opacity, so the agreed local explanation remains available.
    private val btnBoom = themedButton("app.notes.titlebar.btn_boom", "✸").apply { alpha = 0.3f }
    private val btnDone = themedButton("app.notes.titlebar.btn_done", "✓")
    private val btnInsertImage = themedButton("app.notes.titlebar.btn_images", "▣")
    private val btnClearBin = TextView(context).apply {
        text = "清空回收站"
        setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, 35f))
        typeface = Fonts.typeface(context, Fonts.WEIGHT_BOLD)
        setTextColor(Color.rgb(0xcc, 0x87, 0x39))
        gravity = Gravity.CENTER
        setPadding(Design.px(context, 20f), 0, Design.px(context, 20f), 0)
        background = Theme.drawable(context, "app.notes.titlebar.btn_delete_all")
    }

    val titleView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, Dimen.ACTIONBAR_TITLE_SIZE))
        typeface = Fonts.typeface(context, Fonts.WEIGHT_BOLD)
        setTextColor(Color.WHITE)
        setShadowLayer(Design.pxF(context, 0.1f), 0f, Design.pxF(context, 2f), 0xff453d3b.toInt())
        setPadding(Design.px(context, Dimen.TITLE_PADDING_LEFT), 0, Design.px(context, Dimen.TITLE_PADDING_RIGHT), 0)
        maxWidth = Design.px(context, Dimen.TITLE_MAX_WIDTH_LIST)
        ellipsize = TextUtils.TruncateAt.END
        setSingleLine()
        gravity = Gravity.CENTER
    }

    private val shadow = View(context)
    private var state = 1
    private var recycleBin = false

    init {
        val side = Design.px(context, Dimen.ACTIONBAR_SIDE_PADDING)
        btnNew.setPadding(0, 0, side, 0)
        addView(btnSettings, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            addRule(ALIGN_PARENT_LEFT); addRule(CENTER_VERTICAL); marginStart = side
        })
        addView(btnBack, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            addRule(ALIGN_PARENT_LEFT); addRule(CENTER_VERTICAL); marginStart = side
        })
        addView(btnNew, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            addRule(ALIGN_PARENT_RIGHT); addRule(CENTER_VERTICAL)
        })
        addView(btnClearBin, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            addRule(ALIGN_PARENT_RIGHT); addRule(CENTER_VERTICAL); marginEnd = side
        })
        val rightFrame = FrameLayout(context).apply { id = generateViewId() }
        addView(rightFrame, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            addRule(ALIGN_PARENT_RIGHT); addRule(CENTER_VERTICAL); marginEnd = side
        })
        rightFrame.addView(btnShare, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        rightFrame.addView(btnDone, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        addView(btnBoom, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            addRule(LEFT_OF, rightFrame.id); addRule(CENTER_VERTICAL); marginEnd = Design.px(context, 30f)
        })
        addView(btnInsertImage, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            addRule(LEFT_OF, btnBoom.id); addRule(CENTER_VERTICAL); marginEnd = side
        })
        addView(btnDelete, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            addRule(LEFT_OF, btnBoom.id); addRule(CENTER_VERTICAL); marginEnd = side
        })
        addView(btnRestore, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            addRule(LEFT_OF, btnBoom.id); addRule(CENTER_VERTICAL); marginEnd = side
        })
        addView(titleView, LayoutParams(LayoutParams.WRAP_CONTENT, Design.px(context, Dimen.TITLE_HEIGHT)).apply {
            addRule(CENTER_HORIZONTAL); addRule(CENTER_VERTICAL)
        })
        addView(shadow, LayoutParams(LayoutParams.MATCH_PARENT, Design.px(context, Dimen.ACTIONBAR_SHADOW_HEIGHT)).apply {
            addRule(ALIGN_PARENT_BOTTOM)
        })

        btnSettings.setOnClickListener { listener?.onSettingsClick() }
        btnBack.setOnClickListener { listener?.onBackClick() }
        titleView.setOnClickListener { listener?.onTitleClick() }
        btnNew.setOnClickListener { listener?.onNewNoteClick() }
        btnDelete.setOnClickListener { listener?.onDeleteClick() }
        btnRestore.setOnClickListener { listener?.onRestoreClick() }
        btnShare.setOnClickListener { listener?.onShareClick() }
        btnBoom.setOnClickListener { v -> listener?.onBoomClick(v) }
        btnDone.setOnClickListener { listener?.onDoneClick() }
        btnInsertImage.setOnClickListener { listener?.onInsertImageClick() }
        btnClearBin.setOnClickListener { listener?.onClearBinClick() }
        applyTheme()
    }

    private fun themedButton(key: String, glyph: String): ImageView {
        val iv = ImageView(context)
        iv.id = generateViewId()
        iv.setImageDrawable(iconOrFallback(context, key, glyph))
        return iv
    }

    fun applyTheme() {
        val bold = Fonts.typeface(context, Fonts.WEIGHT_BOLD)
        titleView.typeface = bold
        btnClearBin.typeface = bold
        background = Theme.titleBar(context)
            ?: ColorDrawable(StatusBarStrip.FALLBACK_BROWN)
        btnSettings.setImageDrawable(iconOrFallback(context, "app.notes.titlebar.btn_setting", "⚙"))
        btnBack.setImageDrawable(iconOrFallback(context, "app.notes.titlebar.btn_back", "←"))
        btnNew.setImageDrawable(iconOrFallback(context, "app.notes.titlebar.btn_new", "✎"))
        btnShare.setImageDrawable(iconOrFallback(context, "app.notes.titlebar.btn_send", "➤"))
        btnDelete.setImageDrawable(iconOrFallback(context, "app.notes.titlebar.btn_trash", "🗑"))
        btnRestore.setImageDrawable(iconOrFallback(context, "app.notes.titlebar.btn_restore", "↺"))
        btnBoom.setImageDrawable(iconOrFallback(context, "app.notes.titlebar.btn_boom", "✸"))
        btnDone.setImageDrawable(iconOrFallback(context, "app.notes.titlebar.btn_done", "✓"))
        btnInsertImage.setImageDrawable(iconOrFallback(context, "app.notes.titlebar.btn_images", "▣"))
        btnClearBin.setPadding(0, 0, 0, 0)
        btnClearBin.background = Theme.drawable(context, "app.notes.titlebar.btn_delete_all")
        if (btnClearBin.background == null) {
            val hp = Design.px(context, 20f)
            btnClearBin.setPadding(hp, 0, hp, 0)
        }
        shadow.setPadding(0, 0, 0, 0)
        shadow.background = Theme.drawable(context, "app.notes.titlebar.shadow")
            ?: ColorDrawable(0x22000000)
        val arrow = Theme.drawable(context, "app.notes.titlebar.folder_arrow") ?: fallbackArrow(context)
        arrow.setBounds(0, 0, arrow.intrinsicWidth, arrow.intrinsicHeight)
        titleView.setCompoundDrawables(null, null, arrow, null)
    }

    fun setTitle(title: String) {
        titleView.text = title
    }

    /** A11 enterState: 1 list, 2 browse, 3 edit. */
    fun enterState(newState: Int, isRecycleBin: Boolean) {
        state = newState
        recycleBin = isRecycleBin
        val list = newState == 1
        val browse = newState == 2
        val edit = newState == 3
        btnSettings.visibility = if (list) VISIBLE else GONE
        btnBack.visibility = if (list) GONE else VISIBLE
        btnClearBin.visibility = if (list && isRecycleBin) VISIBLE else GONE
        btnNew.visibility = if (list && !isRecycleBin) VISIBLE else GONE
        btnShare.visibility = if (browse) VISIBLE else GONE
        btnDone.visibility = if (edit) VISIBLE else GONE
        btnBoom.visibility = if (list) GONE else VISIBLE
        btnInsertImage.visibility = if (edit && !isRecycleBin) VISIBLE else GONE
        btnDelete.visibility = if (browse && !isRecycleBin) VISIBLE else GONE
        btnRestore.visibility = if (browse && isRecycleBin) VISIBLE else GONE
        titleView.visibility = if (list) VISIBLE else GONE
    }

    companion object {
        fun iconOrFallback(context: Context, key: String, glyph: String): Drawable {
            Theme.drawable(context, key)?.let { return it }
            val size = Design.px(context, 90f)
            val textPx = Design.textPx(context, 42f)
            return object : Drawable() {
                private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    textSize = textPx
                    textAlign = Paint.Align.CENTER
                }
                override fun getIntrinsicWidth() = size
                override fun getIntrinsicHeight() = size
                override fun draw(canvas: Canvas) {
                    val b = bounds
                    val cy = b.exactCenterY() - (paint.descent() + paint.ascent()) / 2f
                    canvas.drawText(glyph, b.exactCenterX(), cy, paint)
                }
                override fun setAlpha(alpha: Int) { paint.alpha = alpha }
                override fun setColorFilter(cf: ColorFilter?) { paint.colorFilter = cf }
                @Deprecated("Deprecated in Java")
                override fun getOpacity() = PixelFormat.TRANSLUCENT
            }
        }

        private fun fallbackArrow(context: Context): Drawable {
            val w = Design.px(context, 24f)
            val h = Design.px(context, 16f)
            return object : Drawable() {
                private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xAAFFFFFF.toInt()
                    style = Paint.Style.FILL
                }
                override fun getIntrinsicWidth() = w
                override fun getIntrinsicHeight() = h
                override fun draw(canvas: Canvas) {
                    val b = bounds
                    val p = Path().apply {
                        moveTo(b.left + w * 0.15f, b.top + h * 0.25f)
                        lineTo(b.left + w * 0.85f, b.top + h * 0.25f)
                        lineTo(b.left + w * 0.5f, b.top + h * 0.8f)
                        close()
                    }
                    canvas.drawPath(p, paint)
                }
                override fun setAlpha(alpha: Int) { paint.alpha = alpha }
                override fun setColorFilter(cf: ColorFilter?) { paint.colorFilter = cf }
                @Deprecated("Deprecated in Java")
                override fun getOpacity() = PixelFormat.TRANSLUCENT
            }
        }
    }
}
