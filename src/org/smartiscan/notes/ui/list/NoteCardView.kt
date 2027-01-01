/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Paper card list item — 1:1 structure of A11 list_notes_item.xml /
 * PhoneNoteListItemView:
 *  - root RelativeLayout; z-order: underlay operations first, card layer,
 *    paperclip LAST so it overlaps the card's left edge at vertical center.
 *  - card layer (linearlayout_detail): time row (ago + time, 12sp) at top,
 *    single-line title (16.5sp) at marginTop 38.5dp, star top-right,
 *    image indicator bottom-right. NO separate summary line — the title IS
 *    the only content row (verified against ItemDetailInfoViewHolder.bind).
 *  - horizontal slide is implemented with the card layer's scrollX exactly
 *    like A11 (not translationX); the clip swaps note_item_clip_normal ->
 *    note_item_clip_up while the underlay is open.
 */
package org.smartiscan.notes.ui.list

import android.content.Context
import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import org.smartiscan.notes.data.NotesRepository
import org.smartiscan.notes.model.NoteTime
import org.smartiscan.notes.ui.Dimen
import org.smartiscan.notes.ui.Theme
import org.smartiscan.ui.Design
import org.smartiscan.ui.Fonts

class NoteCardView(context: Context) : RelativeLayout(context) {

    val underlay: RelativeLayout
    val scrollHandle: android.widget.FrameLayout
    val card: RelativeLayout
    private val clip: ImageView
    private val agoView: TextView
    private val timeView: TextView
    private val titleView: TextView
    private val starView: ImageCheckbox
    private val imageIndicator: ImageView
    private val deleteButton: TextView
    private val binOpsLayout: LinearLayout

    var onDeleteClick: ((Long) -> Unit)? = null
    var onRestoreClick: ((Long) -> Unit)? = null
    var onStarToggle: ((Long, Boolean) -> Unit)? = null
    private var noteId: Long = -1
    private var starred = false

    init {
        // ---- layer 1: underlay operations (revealed by sliding the card left)
        underlay = RelativeLayout(context).apply {
            visibility = GONE
        }
        deleteButton = TextView(context).apply {
            // A11 button_text_size 13.5sp
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, 33.75f))
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER_VERTICAL
            text = "删除"
            setShadowLayer(0.1f, 0f, -2f, Color.parseColor("#aa5a51"))
        }
        binOpsLayout = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = GONE
            background = Theme.drawable(context, "app.notes.list.slider_restore")
        }
        underlay.addView(deleteButton, RelativeLayout.LayoutParams(
            Design.px(context, Dimen.SLIDER_DELETE_WIDTH),
            LayoutParams.WRAP_CONTENT
        ).apply {
            addRule(CENTER_VERTICAL)
            marginStart = Design.px(context, Dimen.SLIDER_DELETE_MARGIN_LEFT)
        })
        underlay.addView(binOpsLayout, RelativeLayout.LayoutParams(
            LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT
        ).apply {
            addRule(CENTER_VERTICAL)
            marginStart = Design.px(context, Dimen.SLIDER_DELETE_MARGIN_LEFT)
        })
        addView(underlay, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))

        // ---- layer 2: the paper card
        card = RelativeLayout(context)
        // time row
        val timeRow = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            orientation = LinearLayout.HORIZONTAL
            id = generateViewId()
        }
        agoView = TextView(context).apply {
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, Dimen.ITEM_TIME_TEXT_SIZE))
            setTextColor(Color.rgb(0xb9, 0xa6, 0x91))
            setSingleLine()
        }
        timeView = TextView(context).apply {
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, Dimen.ITEM_TIME_TEXT_SIZE))
            setTextColor(Color.rgb(0xb9, 0xa6, 0x91))
            setSingleLine()
        }
        timeRow.addView(agoView)
        timeRow.addView(timeView)
        card.addView(timeRow, RelativeLayout.LayoutParams(
            LayoutParams.WRAP_CONTENT, Design.px(context, Dimen.ITEM_TIME_HEIGHT)
        ).apply {
            topMargin = Design.px(context, Dimen.ITEM_CONTENT_PADDING_TOP)
            marginStart = Design.px(context, Dimen.ITEM_CONTENT_PADDING_LEFT)
        })

        titleView = TextView(context).apply {
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, Dimen.ITEM_SUMMARY_TEXT_SIZE))
            setTextColor(Color.rgb(0x6e, 0x48, 0x2f))
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(Design.px(context, Dimen.ITEM_SUMMARY_LINESPACE).toFloat(), 1f)
            gravity = Gravity.CENTER_VERTICAL
        }
        card.addView(titleView, RelativeLayout.LayoutParams(
            LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = Design.px(context, Dimen.ITEM_SUMMARY_MARGIN_TOP)
            marginEnd = Design.px(context, 99f)
        })

        starView = ImageCheckbox(context)
        card.addView(starView, RelativeLayout.LayoutParams(
            LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT
        ).apply {
            addRule(ALIGN_PARENT_TOP)
            addRule(ALIGN_PARENT_RIGHT)
        })

        imageIndicator = ImageView(context)
        card.addView(imageIndicator, RelativeLayout.LayoutParams(
            LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT
        ).apply {
            addRule(ALIGN_PARENT_RIGHT)
            addRule(ALIGN_PARENT_BOTTOM)
        })

        scrollHandle = android.widget.FrameLayout(context)
        scrollHandle.addView(card, android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT
        ))
        addView(scrollHandle, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // ---- layer 3: paperclip, left edge, vertically centered over the card
        clip = ImageView(context)
        addView(clip, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            addRule(CENTER_VERTICAL)
        })

        applyTheme()
    }

    fun applyTheme() {
        val face = Fonts.typeface(context, Fonts.WEIGHT_REGULAR)
        listOf(agoView, timeView, titleView, deleteButton).forEach { it.typeface = face }
        for (view in listOf(card, clip, deleteButton, binOpsLayout)) view.setPadding(0, 0, 0, 0)
        starView.setImageDrawable(Theme.drawable(context, "app.notes.list.star"))
        binOpsLayout.background = Theme.drawable(context, "app.notes.list.slider_restore")
        if (inBin) buildBinOps()
        card.background = Theme.drawable(context, "app.notes.list.item_bg")
        card.setPadding(0, 0, 0, 0)
        card.minimumHeight = Design.px(context, 188f)
        clip.background = Theme.drawable(context, "app.notes.list.clip")
        imageIndicator.setImageDrawable(Theme.drawable(context, "app.notes.list.image_icon"))
        deleteButton.background = Theme.drawable(context, "app.notes.list.slider_delete")
    }

    private var inBin = false

    fun bind(note: NotesRepository.NoteEntry, inRecycleBin: Boolean) {
        if (note.id != noteId) {
            scrollHandle.scrollX = 0
            setUnderlayVisible(false)
        }
        inBin = inRecycleBin
        noteId = note.id
        starred = note.favorite
        // time row: "ago " + time (A11: two adjacent TextViews)
        agoView.text = NoteTime.buildAgoText(context, note.modifyTime) + " "
        timeView.text = NoteTime.buildListTime(context, note.modifyTime)
        titleView.text = note.title ?: ""
        val padL = Design.px(context, Dimen.ITEM_CONTENT_PADDING_LEFT)
        val hasPic = !note.thumbPic.isNullOrEmpty()
        val padR = Design.px(context,
            if (hasPic) Dimen.ITEM_SUMMARY_PADDING_RIGHT_PIC else Dimen.ITEM_SUMMARY_PADDING_RIGHT_NOPIC)
        titleView.setPadding(padL, 0, padR, 0)
        imageIndicator.visibility = if (hasPic) VISIBLE else INVISIBLE
        starView.visibility = if (inRecycleBin) GONE else VISIBLE
        updateStarIcon()
        starView.setOnClickListener {
            val next = !starred
            starred = next
            updateStarIcon()
            onStarToggle?.invoke(noteId, next)
        }
        deleteButton.visibility = if (inRecycleBin) GONE else VISIBLE
        binOpsLayout.visibility = if (inRecycleBin) VISIBLE else GONE
        if (inRecycleBin && binOpsLayout.childCount == 0) buildBinOps()
        deleteButton.setOnClickListener { onDeleteClick?.invoke(noteId) }
    }

    private fun buildBinOps() {
        val restore = ImageView(context).apply {
            setImageDrawable(org.smartiscan.notes.ui.NotesActionBar.iconOrFallback(context, "app.notes.list.slider_ic_restore", "↺"))
            val p = Design.px(context, Dimen.SLIDER_RESTORE_PADDING)
            setPadding(0, 0, p, 0)
            setOnClickListener { onRestoreClick?.invoke(noteId) }
        }
        val sep = ImageView(context).apply {
            setImageDrawable(Theme.drawable(context, "app.notes.list.slider_sep"))
        }
        val del = ImageView(context).apply {
            setImageDrawable(org.smartiscan.notes.ui.NotesActionBar.iconOrFallback(context, "app.notes.list.slider_ic_complete", "×"))
            val p = Design.px(context, Dimen.SLIDER_RESTORE_PADDING)
            setPadding(p, 0, 0, 0)
            setOnClickListener { onDeleteClick?.invoke(noteId) }
        }
        binOpsLayout.removeAllViews()
        binOpsLayout.addView(restore)
        binOpsLayout.addView(sep)
        binOpsLayout.addView(del)
    }

    private fun updateStarIcon() {
        // A11 imageview_fav is an ImageCheckbox: the theme carries both states inside one
        // StateListDrawable (star / star@checked) and the VIEW's checked state selects.
        if (starView.drawable == null) {
            starView.setImageDrawable(Theme.drawable(context, "app.notes.list.star"))
        }
        starView.checked = starred
    }

    /** A11 ImageCheckbox: an ImageView whose drawable state carries state_checked. */
    class ImageCheckbox(context: Context) : ImageView(context) {
        var checked = false
            set(v) {
                if (field != v) {
                    field = v
                    refreshDrawableState()
                }
            }

        override fun onCreateDrawableState(extraSpace: Int): IntArray {
            val s = super.onCreateDrawableState(extraSpace + 1)
            return if (checked) mergeDrawableStates(s, CHECKED) else s
        }

        companion object {
            private val CHECKED = intArrayOf(android.R.attr.state_checked)
        }
    }

    /**
     * A11 AbsListFragment reveal width:
     *  - normal folder: density*68f + Layout.getDesiredWidth("删除") at button_text_size 13.5sp
     *    (the XML width 158dp is NOT the reveal width — the resting slide exposes only
     *    density*68+textWidth px of the strip; verified on emulator-5582: ~235px at 400dpi)
     *  - recycle bin: intrinsicWidth(note_item_delete_restore_slider) * 0.7
     */
    fun revealWidth(): Int {
        if (inBin) {
            val d = Theme.drawable(context, "app.notes.list.slider_restore")
            return if (d != null && d.intrinsicWidth > 0) (d.intrinsicWidth * 0.7f).toInt() else Design.px(context, 200f)
        }
        return Design.px(context, 236f) // A11 resting distance measured at w1080
    }

    /** A11 changePaperclipState: clip_up while the underlay is open. */
    fun setUnderlayVisible(visible: Boolean) {
        underlay.visibility = if (visible) VISIBLE else GONE
        clip.background = Theme.drawable(context,
            if (visible) "app.notes.list.clip_up" else "app.notes.list.clip")
    }
}
