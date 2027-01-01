/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Folder dropdown popup (A11 NotesPopupWindow and folder_list_item.xml).
 * The title anchors the popup. The current A11 popup hides the arrow.
 * Rows are filtered by folder type and count:
 * a preset folder (2 starred / 3 bin / 4 in-call) only appears when its count
 * is non-zero; all-notes and user folders always appear.
 * Bottom bar is two ImageViews, not text: normal mode edit|add, edit mode
 * back|delete — delete is alpha-76 disabled until at least one user folder is
 * checked; edit itself is alpha-76 disabled when no user folder exists.
 * Edit mode rows: user folders hide their icon and show checkbox + rename
 * pencil; preset rows keep the icon (alpha 0.3) and never show select/rename.
 */
package org.smartiscan.notes.ui.folder

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupWindow
import android.widget.RelativeLayout
import android.widget.TextView
import org.smartiscan.notes.NotesContract
import org.smartiscan.notes.data.NotesRepository
import org.smartiscan.notes.ui.Dimen
import org.smartiscan.notes.ui.Theme
import org.smartiscan.ui.Design
import org.smartiscan.ui.Fonts

class FolderPopup(
    private val context: Context,
    private val moveMode: Boolean = false
) {
    interface Listener {
        fun onFolderPicked(folderId: Int, title: String)
        fun onCreateFolder()
        fun onRenameFolder(folderId: Int, currentTitle: String)
        fun onDeleteFolders(folderIds: List<Int>)
    }

    var listener: Listener? = null
    private var popup: PopupWindow? = null
    private var folders = listOf<NotesRepository.FolderEntry>()
    private var currentFolderId = NotesContract.FOLDER_ALL
    private var counts = HashMap<Int, Int>()
    private var editMode = false
    private val checked = HashSet<Int>()

    private lateinit var listView: ListView
    private lateinit var leftAction: ImageView
    private lateinit var rightAction: ImageView
    private lateinit var adapter: FolderAdapter
    private var hasUserFolder = false

    fun show(anchor: View, folders: List<NotesRepository.FolderEntry>, counts: Map<Int, Int>, currentId: Int) {
        this.counts.putAll(counts)
        this.currentFolderId = currentId
        editMode = false
        checked.clear()

        // A11 updateByCursor row filter: preset starred/bin/in-call rows appear
        // only when their count is non-zero; id 1 and user folders always appear.
        this.folders = folders.filter { f ->
            f.id >= 0 && ((counts[f.id] ?: 0) > 0 ||
                (f.id != NotesContract.FOLDER_STARRED &&
                 f.id != NotesContract.FOLDER_RECYCLE_BIN &&
                 f.id != NotesContract.FOLDER_IN_CALL))
        }
        hasUserFolder = this.folders.any { it.id >= NotesContract.FOLDER_USER_BASE }

        // Keep the popup's transparent margins independent of the nine-patch's
        // density-specific padding. The shared drawing surface has its own shadow.
        val root = FrameLayout(context)
        val yInset = Design.px(context, if (moveMode) 114f else 95f)
        val rowGap = Design.px(context, 2f)
        val lineColor = 0xffebebeb.toInt()
        fun dividerView() = View(context).apply { setBackgroundColor(lineColor) }
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = Design.pxF(context, 25f)
            }
            clipToOutline = true
        }
        val surface = FrameLayout(context).apply {
            background = Theme.drawable(context, "app.notes.folder.popup_bg")
            setPadding(Design.px(context, 60f), Design.px(context, 34f), Design.px(context, 60f), Design.px(context, 64f))
        }
        if (moveMode) {
            val caption = TextView(context).apply {
                text = "转移至其他文件夹"
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, 30f))
                typeface = Fonts.typeface(context, Fonts.WEIGHT_BOLD)
                setTextColor(0x4c000000)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, 0, 0)
            }
            body.addView(caption, LinearLayout.LayoutParams(-1, Design.px(context, 75f)).apply { marginStart = Design.px(context, 30f) })
            body.addView(dividerView(), LinearLayout.LayoutParams(-1, rowGap))
        }
        adapter = FolderAdapter()
        listView = ListView(context).apply {
            this.adapter = this@FolderPopup.adapter
            divider = ColorDrawable(lineColor)
            dividerHeight = rowGap
            selector = ColorDrawable(Color.TRANSPARENT)
            isVerticalScrollBarEnabled = false
        }
        // The A11 viewport is capped at seven row heights. Dividers are inside it.
        val visibleRows = minOf(7, this.folders.size)
        body.addView(listView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            visibleRows * Design.px(context, Dimen.FOLDER_ITEM_MINI_HEIGHT)
        ))
        body.addView(dividerView(), LinearLayout.LayoutParams(-1, rowGap))

        // bottom action bar: two ImageViews (A11 menu_button_*), minHeight 46dp
        val bottom = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            minimumHeight = Design.px(context, Dimen.FOLDER_ITEM_MINI_HEIGHT)
            setBackgroundColor(0xfffafafa.toInt())
            gravity = Gravity.CENTER_VERTICAL
        }
        leftAction = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER
            setOnClickListener { toggleEdit() }
        }
        rightAction = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER
            setOnClickListener { onRightAction() }
        }
        val size = Design.px(context, 90f)
        val iconHeight = Design.px(context, 70f)
        bottom.setPadding(Design.px(context, 20f), 0, Design.px(context, 20f), 0)
        if (!moveMode) bottom.addView(leftAction, LinearLayout.LayoutParams(size, iconHeight))
        bottom.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        bottom.addView(rightAction, LinearLayout.LayoutParams(size, iconHeight))
        body.addView(bottom)
        surface.addView(body, FrameLayout.LayoutParams(-1, -2))
        root.addView(surface, FrameLayout.LayoutParams(-1, -2).apply {
            marginStart = Design.px(context, 18f)
            marginEnd = marginStart
            topMargin = yInset - Design.px(context, 34f)
        })
        val width = Design.px(context, 936f)
        popup = PopupWindow(root, width, ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            isOutsideTouchable = true
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
        val point = IntArray(2).also { anchor.getLocationOnScreen(it) }
        val x = if (moveMode) -point[0] else (anchor.width - width) / 2 - Design.px(context, 1f)
        popup?.showAsDropDown(anchor, x, Design.px(context, if (moveMode) -114f else -120f))
        updateBottomState()
    }

    private fun onRightAction() {
        if (editMode) {
            if (checked.isNotEmpty()) {
                listener?.onDeleteFolders(checked.toList())
                dismiss()
            }
        } else {
            listener?.onCreateFolder()
            dismiss()
        }
    }

    private fun toggleEdit() {
        if (!editMode && !hasUserFolder) return
        editMode = !editMode
        checked.clear()
        adapter.notifyDataSetChanged()
        updateBottomState()
    }

    private fun actionIcon(glyph: String): android.graphics.drawable.Drawable {
        val size = Design.px(context, 70f)
        val bitmap = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.DKGRAY
            textSize = Design.textPx(context, 48f)
            textAlign = android.graphics.Paint.Align.CENTER
        }
        val canvas = android.graphics.Canvas(bitmap)
        paint.style = android.graphics.Paint.Style.STROKE
        paint.strokeWidth = Design.pxF(context, 2f)
        paint.color = 0xffd4d4d4.toInt()
        canvas.drawRoundRect(1f, 1f, size - 1f, size - 1f, size * .15f, size * .15f, paint)
        paint.style = android.graphics.Paint.Style.FILL
        paint.color = Color.DKGRAY
        canvas.drawText(glyph, size / 2f, (size - paint.ascent() - paint.descent()) / 2f, paint)
        return android.graphics.drawable.BitmapDrawable(context.resources, bitmap)
    }

    private fun updateBottomState() {
        if (!::leftAction.isInitialized || !::rightAction.isInitialized) return
        // A11 updateViewByEditState: left = edit/back, right = add/delete
        leftAction.setImageDrawable(Theme.drawable(context,
            if (editMode) "app.notes.folder.action_back" else "app.notes.folder.action_edit"))
        rightAction.setImageDrawable(Theme.drawable(context,
            if (editMode) "app.notes.folder.action_delete" else "app.notes.folder.action_add"))
        if (rightAction.drawable == null) rightAction.setImageDrawable(actionIcon(if (editMode) "−" else "+"))
        if (leftAction.drawable == null) leftAction.setImageDrawable(actionIcon(if (editMode) "←" else "☷"))
        // left enabled only when a user folder exists to edit (alpha 255/76)
        val leftOn = editMode || hasUserFolder
        leftAction.imageAlpha = if (leftOn) 255 else 76
        leftAction.isEnabled = leftOn
        // right enabled in normal mode, or in edit mode once anything is checked
        val rightOn = !editMode || checked.isNotEmpty()
        rightAction.imageAlpha = if (rightOn) 255 else 76
        rightAction.isEnabled = rightOn
    }

    fun dismiss() {
        popup?.dismiss()
        popup = null
    }

    private inner class FolderAdapter : BaseAdapter() {
        override fun getCount() = folders.size
        override fun getItem(position: Int) = folders[position]
        override fun getItemId(position: Int) = folders[position].id.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val row = (convertView as? FolderRowView) ?: FolderRowView(context)
            val f = folders[position]
            row.bind(
                folder = f,
                count = counts[f.id] ?: 0,
                selected = f.id == currentFolderId,
                editMode = editMode,
                checked = checked.contains(f.id),
                editable = f.id >= NotesContract.FOLDER_USER_BASE,
                onCheck = { isChecked ->
                    if (isChecked) checked.add(f.id) else checked.remove(f.id)
                    updateBottomState()
                    adapter.notifyDataSetChanged()
                },
                onPick = {
                    listener?.onFolderPicked(f.id, f.title ?: "")
                    dismiss()
                },
                onRename = { listener?.onRenameFolder(f.id, f.title ?: "") }
            )
            return row
        }
    }
}

/** one folder row: [edit-checkbox] icon name count ... rename-pencil / tick */
class FolderRowView(context: Context) : RelativeLayout(context) {
    private val icon = ImageView(context)
    private val nameView = TextView(context)
    private val countView = TextView(context)
    private val tick = ImageView(context)
    private val pencil = ImageView(context)
    private val checkbox = ImageView(context)

    init {
        minimumHeight = Design.px(context, Dimen.FOLDER_ITEM_MINI_HEIGHT)
        val iconInset = Design.px(context, Dimen.FOLDER_ICON_MARGIN_LEFT)
        icon.setPadding(Design.px(context, Dimen.FOLDER_ICON_PADDING_LEFT), 0, 0, 0)

        checkbox.id = generateViewId()
        icon.id = generateViewId()
        nameView.apply {
            id = generateViewId()
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, Dimen.FOLDER_NAME_TEXT_SIZE))
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = Design.px(context, Dimen.FOLDER_NAME_MAX_WIDTH)
        }
        countView.apply {
            id = generateViewId()
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, Dimen.FOLDER_COUNT_TEXT_SIZE))
            setSingleLine()
        }
        tick.id = generateViewId()
        pencil.id = generateViewId()

        val trailing = FrameLayout(context).apply { id = generateViewId() }
        val slotSize = Design.px(context, Dimen.FOLDER_ITEM_MINI_HEIGHT)
        addView(trailing, LayoutParams(slotSize, slotSize).apply {
            addRule(ALIGN_PARENT_RIGHT); addRule(CENTER_VERTICAL)
        })
        addView(icon, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            addRule(ALIGN_PARENT_LEFT); addRule(CENTER_VERTICAL)
            leftMargin = iconInset
        })
        checkbox.scaleType = ImageView.ScaleType.CENTER
        addView(checkbox, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            addRule(ALIGN_LEFT, icon.id); addRule(ALIGN_RIGHT, icon.id); addRule(CENTER_VERTICAL)
        })
        addView(nameView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            addRule(RIGHT_OF, icon.id); addRule(CENTER_VERTICAL)
            marginStart = Design.px(context, Dimen.FOLDER_NAME_MARGIN_LEFT)
        })
        addView(countView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            addRule(RIGHT_OF, nameView.id); addRule(CENTER_VERTICAL)
            addRule(LEFT_OF, trailing.id)
            leftMargin = Design.px(context, Dimen.FOLDER_COUNT_MARGIN_LEFT)
        })
        trailing.addView(tick, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        pencil.scaleType = ImageView.ScaleType.CENTER
        trailing.addView(pencil, FrameLayout.LayoutParams(-1, -1))
    }

    private fun iconKeyFor(id: Int): String = when (id) {
        NotesContract.FOLDER_ALL -> "app.notes.folder.ic_all"
        NotesContract.FOLDER_STARRED -> "app.notes.folder.ic_star"
        NotesContract.FOLDER_RECYCLE_BIN -> "app.notes.folder.ic_trash"
        NotesContract.FOLDER_IN_CALL -> "app.notes.folder.ic_call"
        else -> "app.notes.folder.ic_doc"
    }

    fun bind(
        folder: NotesRepository.FolderEntry,
        count: Int,
        selected: Boolean,
        editMode: Boolean,
        checked: Boolean,
        editable: Boolean,
        onCheck: (Boolean) -> Unit,
        onPick: () -> Unit,
        onRename: () -> Unit
    ) {
        val regular = Fonts.typeface(context, Fonts.WEIGHT_REGULAR)
        nameView.typeface = regular
        countView.typeface = regular
        icon.setImageDrawable(Theme.drawable(context, iconKeyFor(folder.id)))
        val disabledPreset = editMode && !editable
        val disabledColor = 0xffd4d4d5.toInt()
        nameView.setTextColor(if (disabledPreset) disabledColor else 0x9a000000.toInt())
        countView.setTextColor(if (disabledPreset) disabledColor else 0x66000000)
        nameView.text = folder.title ?: ""
        countView.text = count.toString()
        countView.visibility = if (folder.id == NotesContract.FOLDER_STARRED ||
            folder.id == NotesContract.FOLDER_ALL ||
            folder.id == NotesContract.FOLDER_IN_CALL ||
            folder.id == NotesContract.FOLDER_RECYCLE_BIN || editable
        ) VISIBLE else GONE

        tick.setImageDrawable(Theme.drawable(context, "app.notes.folder.ic_selected"))
        tick.visibility = if (!editMode && selected) VISIBLE else GONE

        if (editable) {
            // user folder row, A11 bindViewHolder else-branch: edit mode hides the
            // folder icon and shows the checkbox + rename pencil instead
            pencil.setImageDrawable(Theme.drawable(context, "app.notes.folder.ic_rename"))
            pencil.visibility = if (editMode) VISIBLE else INVISIBLE
            checkbox.visibility = if (editMode) VISIBLE else GONE
            icon.visibility = if (editMode) INVISIBLE else VISIBLE
            icon.alpha = 1.0f
            checkbox.setImageDrawable(Theme.drawable(context, "app.notes.folder.tick"))
            // the tick key is a stateful pair (empty circle / checked tick); ImageView
            // is not checkable, so inject the checked state into its drawable state
            checkbox.setImageState(if (checked) intArrayOf(android.R.attr.state_checked) else intArrayOf(), true)
            checkbox.alpha = 1.0f
        } else {
            // preset row, A11 setupDefaultFolder: never rename/select, icon always
            // visible — dimmed to 0.3 in edit mode — and the row loses its pressed
            // background while editing
            pencil.visibility = INVISIBLE
            checkbox.visibility = GONE
            icon.visibility = VISIBLE
            icon.alpha = if (editMode) 0.3f else 1.0f
        }
        pencil.setOnClickListener { onRename() }

        if (editMode) {
            // edit-mode row tap toggles the checkbox without dismissing (the A11
            // dismiss path is driven by the outer item listener picking a folder;
            // toggling must not close the popup or the selection is reset)
            setOnClickListener { if (editable) onCheck(!checked) }
        } else {
            setOnClickListener { onPick() }
        }
        background = android.graphics.drawable.StateListDrawable().apply {
            if (!disabledPreset) {
                Theme.drawable(context, "app.notes.folder.item_bg_pressed")?.let {
                    addState(intArrayOf(android.R.attr.state_pressed), it)
                }
            }
            addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
        }
    }
}
