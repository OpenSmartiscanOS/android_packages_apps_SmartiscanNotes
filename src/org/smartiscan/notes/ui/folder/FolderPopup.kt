/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Folder dropdown popup (A11 layout_notes_popup.xml + folder_list_item.xml):
 * drops from the title bar with an arrow pointing at the title — NOT a side
 * drawer. Shows preset folders first (1 all / 2 starred / 3 bin / 4 in-call)
 * then user folders, each with note count; the current folder carries a tick.
 * Bottom bar: 编辑 (edit mode toggle) | 新建文件夹. Edit mode shows multi-select
 * checkboxes + rename pencils and the delete affordance. Move-to-folder mode
 * shows the "移动到" caption instead of the edit controls.
 */
package org.smartiscan.notes.ui.folder

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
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
    private lateinit var editButton: TextView
    private lateinit var deleteButton: TextView
    private lateinit var adapter: FolderAdapter

    data class Row(val entry: NotesRepository.FolderEntry, val count: Int)

    fun show(anchor: View, folders: List<NotesRepository.FolderEntry>, counts: Map<Int, Int>, currentId: Int) {
        this.folders = folders
        this.counts.putAll(counts)
        this.currentFolderId = currentId
        editMode = false
        checked.clear()

        val root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        // arrow pointing up at the title
        val arrow = ImageView(context).apply {
            setImageDrawable(Theme.drawable(context, "app.notes.folder.arrow"))
        }
        val arrowLp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        )
        arrowLp.gravity = Gravity.CENTER_HORIZONTAL
        root.addView(arrow, arrowLp)

        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = Theme.drawable(context, "app.notes.folder.popup_bg")
        }
        if (moveMode) {
            val caption = TextView(context).apply {
                text = "移动到"
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.rgb(0xb9, 0xa6, 0x91))
                gravity = Gravity.CENTER
                setPadding(0, Design.px(context, 20f), 0, Design.px(context, 10f))
            }
            body.addView(caption)
        }
        adapter = FolderAdapter()
        listView = ListView(context).apply {
            this.adapter = this@FolderPopup.adapter
            divider = null
            selector = ColorDrawable(Color.TRANSPARENT)
            isVerticalScrollBarEnabled = false
        }
        body.addView(listView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0, 1f
        ))
        // bottom bar
        val bottom = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            minimumHeight = Design.px(context, Dimen.FOLDER_BOTTOM_MIN_HEIGHT)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Design.px(context, 40f), 0, Design.px(context, 40f), 0)
        }
        editButton = TextView(context).apply {
            text = "编辑"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(0xcc, 0x87, 0x39))
            setOnClickListener { toggleEdit() }
        }
        deleteButton = TextView(context).apply {
            text = "删除"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(0xcc, 0x87, 0x39))
            visibility = View.GONE
            setOnClickListener {
                if (checked.isNotEmpty()) {
                    listener?.onDeleteFolders(checked.toList())
                    dismiss()
                }
            }
        }
        val create = TextView(context).apply {
            text = "新建文件夹"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(0xcc, 0x87, 0x39))
            gravity = Gravity.RIGHT
            setOnClickListener {
                listener?.onCreateFolder()
                dismiss()
            }
        }
        if (!moveMode) {
            bottom.addView(editButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            bottom.addView(deleteButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                gravity = Gravity.CENTER
            })
        }
        bottom.addView(create, LinearLayout.LayoutParams(
            if (moveMode) 0 else 0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
        ).apply { gravity = Gravity.RIGHT })
        if (!moveMode) {
            // divider above the bottom bar
            val div = View(context).apply { setBackgroundColor(Color.parseColor("#e9e9e9")) }
            body.addView(div, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Design.px(context, 1.75f)))
        }
        body.addView(bottom)
        if (moveMode) {
            editButton.visibility = View.GONE
        }
        root.addView(body)

        val width = Design.px(context, 760f)
        val height = (Design.shortSide(context) * 1.3f).toInt()
        popup = PopupWindow(root, width, height, true).apply {
            isOutsideTouchable = true
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            elevation = Design.px(context, 20f).toFloat()
        }
        root.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        popup?.showAsDropDown(anchor, (anchor.width - width) / 2, 0)
        updateBottomState()
    }

    private fun toggleEdit() {
        editMode = !editMode
        checked.clear()
        adapter.notifyDataSetChanged()
        updateBottomState()
    }

    private fun updateBottomState() {
        if (::editButton.isInitialized) {
            editButton.text = if (editMode) "完成" else "编辑"
        }
        if (::deleteButton.isInitialized) {
            deleteButton.visibility = if (editMode) View.VISIBLE else View.GONE
        }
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
        val padL = Design.px(context, Dimen.FOLDER_ICON_PADDING_LEFT)
        setPadding(padL, 0, Design.px(context, 40f), 0)

        checkbox.id = generateViewId()
        icon.id = generateViewId()
        nameView.apply {
            id = generateViewId()
            textSize = 16f
            setTextColor(Color.rgb(0x6e, 0x48, 0x2f))
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = Design.px(context, Dimen.FOLDER_NAME_MAX_WIDTH)
        }
        countView.apply {
            id = generateViewId()
            textSize = 12f
            setTextColor(Color.rgb(0xb9, 0xa6, 0x91))
        }
        tick.id = generateViewId()
        pencil.id = generateViewId()

        addView(checkbox, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            addRule(ALIGN_PARENT_LEFT); addRule(CENTER_VERTICAL)
        })
        addView(icon, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            addRule(RIGHT_OF, checkbox.id); addRule(CENTER_VERTICAL)
            marginStart = Design.px(context, Dimen.FOLDER_NAME_MARGIN_LEFT)
        })
        addView(nameView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            addRule(RIGHT_OF, icon.id); addRule(CENTER_VERTICAL)
            marginStart = Design.px(context, Dimen.FOLDER_NAME_MARGIN_LEFT)
        })
        addView(countView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            addRule(RIGHT_OF, nameView.id); addRule(CENTER_VERTICAL)
            marginStart = Design.px(context, Dimen.FOLDER_COUNT_MARGIN_LEFT)
        })
        addView(tick, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            addRule(ALIGN_PARENT_RIGHT); addRule(CENTER_VERTICAL)
        })
        addView(pencil, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            addRule(ALIGN_PARENT_RIGHT); addRule(CENTER_VERTICAL)
        })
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
        icon.setImageDrawable(Theme.drawable(context, iconKeyFor(folder.id)))
        nameView.text = folder.title ?: ""
        countView.text = count.toString()
        countView.visibility = if (folder.id == NotesContract.FOLDER_STARRED ||
            folder.id == NotesContract.FOLDER_ALL ||
            folder.id == NotesContract.FOLDER_IN_CALL ||
            folder.id == NotesContract.FOLDER_RECYCLE_BIN || editable
        ) VISIBLE else GONE

        tick.setImageDrawable(Theme.drawable(context, "app.notes.folder.ic_selected"))
        tick.visibility = if (!editMode && selected) VISIBLE else GONE
        pencil.setImageDrawable(Theme.drawable(context, "app.notes.folder.ic_rename"))
        pencil.visibility = if (editMode && editable) VISIBLE else GONE
        pencil.setOnClickListener { onRename() }

        checkbox.visibility = if (editMode && editable) VISIBLE else GONE
        checkbox.setImageDrawable(Theme.drawable(context, "app.notes.select.check"))
        checkbox.alpha = if (checked) 1.0f else 0.3f
        if (editMode) {
            setOnClickListener { if (editable) onCheck(!checked) }
        } else {
            setOnClickListener { onPick() }
        }
        background = if (selected && !editMode)
            Theme.drawable(context, "app.notes.folder.item_bg_pressed") else null
    }
}
