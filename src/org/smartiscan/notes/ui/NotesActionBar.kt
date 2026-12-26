/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Title bar (A11 SmartisanosNotesActionBar, phone_main_actionbar_layout.xml):
 * state machine enterState(1 list / 2 detail-browse / 3 edit, isRecycleBin):
 *  - list:   settings | folder-title+arrow | new-note
 *  - browse: back     | folder-title+arrow | share / delete / boom
 *  - edit:   back     | folder-title+arrow | done / insert-image / boom
 * recycle bin swaps delete for restore + shows the "clear bin" text button.
 * Buttons are ImageViews with the theme selector drawables; the title is a
 * TextView with the folder arrow as drawableRight. All sizes in design pixels.
 */
package org.smartiscan.notes.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RelativeLayout
import android.widget.TextView
import org.smartiscan.ui.Design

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

    private val btnSettings = themedButton("app.notes.titlebar.btn_setting")
    private val btnBack = themedButton("app.notes.titlebar.btn_back")
    private val btnNew = themedButton("app.notes.titlebar.btn_new")
    private val btnShare = themedButton("app.notes.titlebar.btn_share")
    private val btnDelete = themedButton("app.notes.titlebar.btn_trash")
    private val btnRestore = themedButton("app.notes.titlebar.btn_restore")
    private val btnBoom = themedButton("app.notes.titlebar.btn_boom")
    private val btnDone = themedButton("app.notes.titlebar.btn_done")
    private val btnInsertImage = themedButton("app.notes.titlebar.btn_images")
    private val btnClearBin = TextView(context).apply {
        text = "清空回收站"
        textSize = 14f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.rgb(0xcc, 0x87, 0x39))
        gravity = Gravity.CENTER
        background = Theme.drawable(context, "app.notes.titlebar.btn_delete_all")
    }

    val titleView = TextView(context).apply {
        textSize = 20f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.WHITE)
        ellipsize = TextUtils.TruncateAt.END
        setSingleLine()
        gravity = Gravity.CENTER
    }

    private val shadow = View(context)
    private var state = 1
    private var recycleBin = false

    init {
        val side = Design.px(context, 15f)
        // left buttons
        addView(btnSettings, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            addRule(ALIGN_PARENT_LEFT); addRule(CENTER_VERTICAL); marginStart = side
        })
        addView(btnBack, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            addRule(ALIGN_PARENT_LEFT); addRule(CENTER_VERTICAL); marginStart = side
        })
        // right cluster, ordered right-to-left: new | rightFrame(share) | boom | insert/delete/restore
        addView(btnNew, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            addRule(ALIGN_PARENT_RIGHT); addRule(CENTER_VERTICAL); marginEnd = side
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
            addRule(LEFT_OF, btnBoom.id); addRule(CENTER_VERTICAL)
        })
        addView(btnDelete, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            addRule(LEFT_OF, btnBoom.id); addRule(CENTER_VERTICAL)
        })
        addView(btnRestore, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            addRule(LEFT_OF, btnBoom.id); addRule(CENTER_VERTICAL)
        })
        // center title — fills the space between the clusters
        addView(titleView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            addRule(CENTER_HORIZONTAL); addRule(CENTER_VERTICAL)
        })
        // bottom shadow strip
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
    }

    private fun themedButton(key: String): ImageView {
        val iv = ImageView(context)
        iv.id = generateViewId()
        iv.setImageDrawable(Theme.drawable(context, key))
        return iv
    }

    fun applyTheme() {
        background = Theme.tiled(context, "app.notes.titlebar.bg")
        btnSettings.setImageDrawable(Theme.drawable(context, "app.notes.titlebar.btn_setting"))
        btnBack.setImageDrawable(Theme.drawable(context, "app.notes.titlebar.btn_back"))
        btnNew.setImageDrawable(Theme.drawable(context, "app.notes.titlebar.btn_new"))
        btnShare.setImageDrawable(Theme.drawable(context, "app.notes.titlebar.btn_share"))
        btnDelete.setImageDrawable(Theme.drawable(context, "app.notes.titlebar.btn_trash"))
        btnRestore.setImageDrawable(Theme.drawable(context, "app.notes.titlebar.btn_restore"))
        btnBoom.setImageDrawable(Theme.drawable(context, "app.notes.titlebar.btn_boom"))
        btnDone.setImageDrawable(Theme.drawable(context, "app.notes.titlebar.btn_done"))
        btnInsertImage.setImageDrawable(Theme.drawable(context, "app.notes.titlebar.btn_images"))
        btnClearBin.background = Theme.drawable(context, "app.notes.titlebar.btn_delete_all")
        shadow.background = Theme.drawable(context, "app.notes.titlebar.shadow")
        val arrow = Theme.drawable(context, "app.notes.titlebar.folder_arrow")
        arrow?.setBounds(0, 0, arrow.intrinsicWidth, arrow.intrinsicHeight)
        titleView.setCompoundDrawables(null, null, arrow, null)
        titleView.compoundDrawablePadding = Design.px(context, 10f)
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
        btnNew.visibility = if (list) VISIBLE else GONE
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
}
