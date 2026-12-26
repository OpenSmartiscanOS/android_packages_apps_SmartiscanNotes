/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * List panel (A11 fragment_list.xml): refresh header + NotesListView + the empty
 * state (paper-and-pencil illustration with main/hint copy) inside a container
 * that translates on pull-down at scroll top. Owns the data reloading for the
 * current folder, star toggling and trash/restore/delete actions.
 */
package org.smartiscan.notes.ui.list

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.Executors
import org.smartiscan.notes.NotesContract
import org.smartiscan.notes.data.NotesRepository
import org.smartiscan.notes.ui.Dimen
import org.smartiscan.notes.ui.Theme
import org.smartiscan.ui.Design

class ListPanel(context: Context) : FrameLayout(context) {

    interface Listener {
        fun onOpenNote(noteId: Long)
        fun onListChanged()
    }

    var listener: Listener? = null

    private val listView = NotesListView(context)
    private val adapter = NotesListAdapter(context) { folderId == NotesContract.FOLDER_RECYCLE_BIN }
    private val refreshHeader = PullRefreshHeader(context)
    private val contentColumn = LinearLayout(context)
    private val emptyView = LinearLayout(context)
    private val emptyImage = ImageView(context)
    private val emptyMain = TextView(context)
    private val emptyHint = TextView(context)

    var folderId = NotesContract.FOLDER_ALL
        private set
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private var pullStartY = 0f
    private var pulling = false
    private var pullDistance = 0f

    private var searchHeader: FrameLayout? = null
    var onSearchActivated: (() -> Unit)? = null
    var searchMode = false
        private set

    init {
        // fake search bar as the list header (A11: always-on-top entry; tap activates)
        val header = FrameLayout(context)
        val hp = Design.px(context, Dimen.SEARCH_PADDING_TOP)
        header.setPadding(Design.px(context, Dimen.SEARCH_PADDING_LEFT), hp,
            Design.px(context, Dimen.SEARCH_PADDING_RIGHT), 0)
        val fake = TextView(context).apply {
            text = context.getString(org.smartiscan.notes.R.string.search)
            textSize = 14f
            setTextColor(Color.rgb(0xb9, 0xa6, 0x91))
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Design.px(context, 40f), 0, 0, 0)
            background = Theme.drawable(context, "app.notes.search.field")
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, Design.px(context, 90f))
        }
        header.addView(fake)
        header.setOnClickListener { onSearchActivated?.invoke() }
        searchHeader = header
        listView.addHeaderView(header)
        // bottom spacer so the last card clears the screen edge (A11 note_list_footview)
        val footerSpace = View(context)
        footerSpace.minimumHeight = Design.px(context, 250f)
        listView.addFooterView(footerSpace, null, false)

        // empty state
        emptyView.orientation = LinearLayout.VERTICAL
        emptyView.gravity = Gravity.CENTER_HORIZONTAL
        emptyMain.apply {
            textSize = 17f
            setTextColor(Color.rgb(0x6e, 0x48, 0x2f))
        }
        emptyHint.apply {
            textSize = 14f
            setTextColor(Color.rgb(0xb9, 0xa6, 0x91))
        }
        emptyView.addView(emptyImage, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Design.px(context, 900f) })
        emptyView.addView(emptyMain, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Design.px(context, 60f) })
        emptyView.addView(emptyHint, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Design.px(context, 15f) })
        emptyView.visibility = GONE

        contentColumn.orientation = LinearLayout.VERTICAL
        contentColumn.addView(listView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        addView(refreshHeader, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, refreshHeader.height()
        ))
        addView(contentColumn)
        addView(emptyView)

        refreshHeader.translationY = -refreshHeader.height().toFloat()
        refreshHeader.onRefresh = { reload() }

        listView.adapter = adapter
        adapter.onCardClick = { id ->
            if (adapterCountOpen()) listView.closeOpen() else listener?.onOpenNote(id)
        }
        adapter.onStarToggle = { id, star ->
            worker.execute {
                NotesRepository.starNote(context, id, star)
                main.post { reload() }
            }
        }
        adapter.onDeleteClick = { id ->
            worker.execute {
                if (folderId == NotesContract.FOLDER_RECYCLE_BIN) {
                    NotesRepository.deleteNoteForever(context, id)
                } else {
                    NotesRepository.moveNoteToTrash(context, id)
                }
                main.post {
                    reload()
                    listener?.onListChanged()
                }
            }
        }
        adapter.onRestoreClick = { id ->
            worker.execute {
                NotesRepository.restoreNoteFromTrash(context, id)
                main.post {
                    reload()
                    listener?.onListChanged()
                }
            }
        }
        wireDrag()
        applyTheme()
    }

    // ------------------------------------------------------------ drag reorder
    // A11 NotesListView: long-press drags a card, live reorder, positions persist
    // to notes_pos on drop. Float snapshot follows the finger; the top/bottom
    // quarter zones auto-scroll (drag_scroll_start=0.25).
    private var dragFloat: android.widget.ImageView? = null
    private var dragIndex = -1
    private var dragGrabOffset = 0f
    private val dragScroller = object : Runnable {
        var delta = 0
        override fun run() {
            if (delta == 0 || dragFloat == null) return
            listView.smoothScrollBy(delta, 40)
            listView.postDelayed(this, 40)
        }
    }

    private fun wireDrag() {
        listView.onDragStart = start@ { rawPos, rawX, rawY ->
            val pos = rawPos - listView.headerViewsCount
            if (pos !in 0 until adapter.count) return@start false
            val idx = rawPos - listView.firstVisiblePosition
            if (idx < 0 || idx >= listView.childCount) return@start false
            val card = listView.getChildAt(idx) as? NoteCardView ?: return@start false
            if (folderId == NotesContract.FOLDER_RECYCLE_BIN) return@start false // no reorder in trash
            val bmp = android.graphics.Bitmap.createBitmap(card.width, card.height, android.graphics.Bitmap.Config.ARGB_8888)
            card.draw(android.graphics.Canvas(bmp))
            val cardLoc = IntArray(2).also { card.getLocationOnScreen(it) }
            val panelLoc = IntArray(2).also { getLocationOnScreen(it) }
            dragGrabOffset = rawY - cardLoc[1]
            dragIndex = pos
            val iv = android.widget.ImageView(context)
            iv.setImageBitmap(bmp)
            iv.alpha = 0.94f
            iv.elevation = 8f * resources.displayMetrics.density
            addView(iv, FrameLayout.LayoutParams(card.width, card.height))
            iv.translationX = (cardLoc[0] - panelLoc[0]).toFloat()
            iv.translationY = (cardLoc[1] - panelLoc[1]).toFloat()
            dragFloat = iv
            card.alpha = 0.3f
            listDragging = true
            true
        }
        listView.onDragMove = move@ { rawX, rawY ->
            val iv = dragFloat ?: return@move
            val panelLoc = IntArray(2).also { getLocationOnScreen(it) }
            iv.translationY = rawY - panelLoc[1] - dragGrabOffset
            val lvLoc = IntArray(2).also { listView.getLocationOnScreen(it) }
            val inListY = (rawY - lvLoc[1]).toInt()
            val hit = listView.pointToPosition(listView.width / 2, inListY) - listView.headerViewsCount
            if (hit in 0 until adapter.count && hit != dragIndex) {
                adapter.moveItem(dragIndex, hit)
                dragIndex = hit
            }
            val zone = (listView.height * 0.25f).toInt()
            dragScroller.delta = when {
                inListY < zone -> -listView.height / 10
                inListY > listView.height - zone -> listView.height / 10
                else -> 0
            }
            listView.removeCallbacks(dragScroller)
            if (dragScroller.delta != 0) listView.post(dragScroller)
        }
        listView.onDragEnd = {
            listDragging = false
            dragScroller.delta = 0
            listView.removeCallbacks(dragScroller)
            val floatView = dragFloat
            dragFloat = null
            // defer: removal inside the touch dispatch reenters layout (see DetailPanel)
            post { if (floatView != null) removeView(floatView) }
            val entries = adapter.entries()
            if (dragIndex in entries.indices) {
                val draggedId = entries[dragIndex].id
                val below = entries.getOrNull(dragIndex + 1)?.id
                worker.execute {
                    NotesRepository.repositionNote(context, draggedId, below)
                    main.post { reload() }
                }
            }
            dragIndex = -1
        }
    }

    private fun adapterCountOpen(): Boolean = false

    fun applyTheme() {
        background = Theme.tiled(context, "app.notes.bg.page")
        emptyImage.setImageDrawable(Theme.drawable(context, "app.notes.list.empty"))
        refreshHeader.applyTheme()
        for (i in 0 until listView.childCount) {
            (listView.getChildAt(i) as? NoteCardView)?.applyTheme()
        }
    }

    fun setFolder(id: Int) {
        folderId = id
        reload()
    }

    private var searchKey: String? = null

    fun reload() {
        worker.execute {
            val key = searchKey
            val cursor = if (key != null) {
                NotesRepository.searchNotes(context, key, folderId)
            } else {
                NotesRepository.queryNotes(context, folderId, nonEmptyOnly = false)
            }
            main.post {
                adapter.swapCursor(cursor)
                updateEmpty()
            }
        }
    }

    fun enterSearchMode() {
        searchMode = true
        searchKey = ""
        searchHeader?.visibility = GONE
        applySearchDim()
        reload()
    }

    fun updateSearchKey(key: String) {
        searchKey = key
        applySearchDim()
        reload()
    }

    private fun applySearchDim() {
        // dimmed mask over the list while nothing has been typed yet
        foreground = if (searchMode && searchKey.isNullOrEmpty())
            android.graphics.drawable.ColorDrawable(0xA0000000.toInt()) else null
    }

    fun exitSearchMode() {
        searchMode = false
        searchKey = null
        foreground = null
        searchHeader?.visibility = VISIBLE
        reload()
    }

    private fun updateEmpty() {
        val empty = adapter.count == 0
        emptyView.visibility = if (empty) VISIBLE else GONE
        if (empty) {
            val (main, hint) = when (folderId) {
                NotesContract.FOLDER_STARRED -> "没有任何加星便签" to "长按便签或点击星标即可加星"
                NotesContract.FOLDER_RECYCLE_BIN -> "回收站是空的" to ""
                NotesContract.FOLDER_IN_CALL -> "没有通话中的便签" to ""
                else -> "没有任何便签" to "点击右上角按钮新建便签"
            }
            emptyMain.text = main
            emptyHint.text = hint
        }
    }

    // ---------------------------------------------------------- pull to refresh

    private var listDragging = false

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (listDragging) return false // note-drag owns the stream; no pull-refresh
        if (folderId == NotesContract.FOLDER_RECYCLE_BIN) return super.onInterceptTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pullStartY = ev.y
                pulling = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = ev.y - pullStartY
                if (!pulling && dy > touchSlop * 2 && !canScrollUp() && !refreshHeader.isRefreshing()) {
                    pulling = true
                    pullDistance = 0f
                    return true
                }
            }
        }
        return super.onInterceptTouchEvent(ev)
    }

    private fun canScrollUp(): Boolean =
        listView.canScrollVertically(-1) && adapter.count > 0

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (!pulling) return super.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                pullDistance = ((ev.y - pullStartY) * 0.5f).coerceAtLeast(0f)
                val max = refreshHeader.height() * 1.6f
                val d = pullDistance.coerceAtMost(max)
                contentColumn.translationY = d
                refreshHeader.translationY = d - refreshHeader.height()
                refreshHeader.onPull(d / max)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val trigger = refreshHeader.height().toFloat()
                if (pullDistance >= trigger) {
                    // snap to the trigger height and run the refresh cycle
                    contentColumn.animate().translationY(trigger).setDuration(150).start()
                    refreshHeader.animate().translationY(0f).setDuration(150).start()
                    refreshHeader.startRefreshing()
                    main.postDelayed({ collapseHeader() }, 1600)
                } else {
                    collapseHeader()
                }
                pulling = false
                return true
            }
        }
        return super.onTouchEvent(ev)
    }

    private fun collapseHeader() {
        contentColumn.animate().translationY(0f).setDuration(200).start()
        refreshHeader.animate().translationY(-refreshHeader.height().toFloat()).setDuration(200)
            .withEndAction { refreshHeader.reset() }.start()
    }
}
