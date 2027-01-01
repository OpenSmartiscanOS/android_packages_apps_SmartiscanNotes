/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Detail/edit panel (A11 fragment_detail.xml + DetailFragment):
 *  - header row (folder_move | time | count | star | format icon) as the list header
 *  - NotesMixedView-like ListView of paragraphs (text/image), footer spacer
 *  - quick input bar at the bottom, visible while the keyboard is up in RTF/MD mode
 *  - tap a text paragraph to enter edit mode; enter/backspace paragraph logic
 *  - save chain: dirty tracking, serialize (detail, rtf_style), provider update on
 *    pause/exit; empty notes are deleted on exit — all per A11 semantics.
 */
package org.smartiscan.notes.ui.detail

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.RelativeLayout
import android.widget.TextView
import org.smartiscan.notes.NotesContract
import org.smartiscan.notes.data.NotesRepository
import org.smartiscan.notes.model.NoteParagraph
import org.smartiscan.notes.model.NoteTime
import org.smartiscan.notes.model.RtfStyle
import org.smartiscan.notes.ui.Dimen
import org.smartiscan.notes.ui.Theme
import org.smartiscan.ui.Design
import org.smartiscan.ui.Fonts

class DetailPanel(context: Context) : FrameLayout(context) {

    interface Listener {
        fun onContentChanged()
        fun onRequestMoveFolder()
        fun onRequestFormatMode()
        fun onStarChanged(starred: Boolean)
        fun onExitEmpty()
        fun onEditModeChanged(editing: Boolean)
        fun onRequestCropImage(position: Int, name: String)
    }

    var listener: Listener? = null

    private val listView: ListView
    private val headerView: RelativeLayout
    private val folderMove: TextView
    private val timeView: TextView
    private val countView: TextView
    private val starBox: CheckBox
    private val formatIcon: ImageView
    private val quickBar: QuickInputBar
    private var platformScrollThumb: android.graphics.drawable.Drawable? = null
    private var platformScrollBarSize = 0
    private var platformScrollFadeDuration = 0
    private var platformScrollFadeDelay = 0

    val paragraphs = mutableListOf<NoteParagraph>()

    // ------------------------------------------------------------ image drag reorder
    // A11 NotesPicDragController: only IMAGE paragraphs drag (operation-state handle,
    // ON_SHOW_PRESS), remove disabled. Float bitmap follows the finger, rows reorder
    // live, list auto-scrolls in the top/bottom 10% zones (drag_scroll_start=0.1).
    private var dragFloatView: android.widget.ImageView? = null
    private var dragIndex = -1
    private var dragGrabOffset = 0f
    private var dragging = false
    private val dragScroll = object : Runnable {
        var delta = 0
        override fun run() {
            if (!dragging || delta == 0) return
            listView.smoothScrollBy(delta, 40)
            listView.postDelayed(this, 40)
        }
    }
    private var adapter: PAdapter
    var noteId: Long = -1L
        private set
    var editMode = false
        private set
    private var dirty = false
    private var readOnly = false
    var physicalFolder = NotesContract.FOLDER_ALL
        private set
    val moveAnchor: View get() = folderMove
    fun setFolder(id: Int, title: String) {
        physicalFolder = id
        folderMove.text = title
    }
    private val footer = View(context)
    private var lastPaperRowHeight = 0
    private var markdownPreview: List<NoteParagraph>? = null
    private var removed = mutableSetOf<String>()
    private fun refreshPreview() {
        markdownPreview = if (!editMode && formattingMode == NotesContract.FORMAT_MARKDOWN)
            NoteParagraph.parseMarkdown(NoteParagraph.serializeMarkdownEdit(paragraphs)) else null
    }

    private var formattingMode = 1
    private var folderTitle = ""
    private var modifyTime = 0L
    private val main = Handler(Looper.getMainLooper())
    private val worker = NotesRepository.worker

    init {
        quickBar = QuickInputBar(context)
        adapter = PAdapter()
        listView = object : ListView(context) {
            override fun layoutChildren() {
                super.layoutChildren()
                val footerIndex = count - 1 - firstVisiblePosition
                if (footerIndex !in 0 until childCount || getChildAt(footerIndex) !== footer) return
                if (footerIndex > 0) {
                    lastPaperRowHeight = (getChildAt(footerIndex - 1) as? ParagraphRow)?.height ?: 0
                }
                (footer.background as? PaperRuling)?.continueAfter(lastPaperRowHeight)
            }
        }.apply {
            adapter = this@DetailPanel.adapter
            divider = null
            selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
            overScrollMode = OVER_SCROLL_ALWAYS
            // A11: tapping the empty stationery below the content enters editing
            // with the cursor at the end of the last paragraph
            setOnTouchListener { _, ev ->
                if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN && !editMode) {
                    val y = ev.y.toInt()
                    var covered = false
                    for (i in 0 until childCount) {
                        val ch = getChildAt(i)
                        if (y >= ch.top && y <= ch.bottom) { covered = true; break }
                    }
                    if (!covered) {
                        post {
                            if (paragraphs.isEmpty()) paragraphs.add(NoteParagraph(RtfStyle.TYPE_NORMAL, ""))
                            enterEdit(paragraphs.size - 1, -1)
                        }
                    }
                }
                false
            }
        }
        platformScrollThumb = listView.verticalScrollbarThumbDrawable
        platformScrollBarSize = listView.scrollBarSize
        platformScrollFadeDuration = listView.scrollBarFadeDuration
        platformScrollFadeDelay = listView.scrollBarDefaultDelayBeforeFade
        headerView = RelativeLayout(context).apply {
            minimumHeight = Design.px(context, Dimen.DETAIL_HEADER_HEIGHT)
            background = Theme.drawable(context, "app.notes.detail.header_bg")
        }
        folderMove = TextView(context).apply {
            id = generateViewId()
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, 25f))
            typeface = Fonts.typeface(context, Fonts.WEIGHT_BOLD)
            setTextColor(Color.rgb(0xb9, 0xa6, 0x91))
            gravity = android.view.Gravity.CENTER
            maxWidth = Design.px(context, 225f)
            setSingleLine()
            // A11 folder_move: folder_more.9.png chip background carrying the dropdown glyph
            background = Theme.drawable(context, "app.notes.folder.more_bg")
        }
        timeView = TextView(context).apply {
            id = generateViewId()
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, 25f))
            setTextColor(Color.rgb(0xb9, 0xa6, 0x91))
            // A11: drawableRight separators detail_page_header_line / _with_lock
            val sep = Theme.drawable(context, "app.notes.detail.header_line")
            sep?.setBounds(0, 0, sep.intrinsicWidth, sep.intrinsicHeight)
            setCompoundDrawables(null, null, sep, null)
            compoundDrawablePadding = Design.px(context, 12.5f)
        }
        countView = TextView(context).apply {
            id = generateViewId()
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, 25f))
            setTextColor(Color.rgb(0xb9, 0xa6, 0x91))
            // A11 showLock: the count trailing drawable exists ONLY for secure notes
            // (detail_page_header_line_with_lock); plain notes carry no drawable at all.
        }
        starBox = CheckBox(context).apply {
            id = generateViewId()
            buttonDrawable = null
            minHeight = 0
            minWidth = 0
            gravity = android.view.Gravity.CENTER
            background = null
        }
        formatIcon = ImageView(context).apply { id = generateViewId() }
        headerView.addView(folderMove, RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.WRAP_CONTENT, RelativeLayout.LayoutParams.MATCH_PARENT
        ).apply { addRule(RelativeLayout.CENTER_VERTICAL) })
        headerView.addView(timeView, RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.WRAP_CONTENT, RelativeLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            addRule(RelativeLayout.RIGHT_OF, folderMove.id)
            addRule(RelativeLayout.CENTER_VERTICAL)
            marginStart = Design.px(context, 12.5f)
        })
        headerView.addView(countView, RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.WRAP_CONTENT, RelativeLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            addRule(RelativeLayout.RIGHT_OF, timeView.id)
            addRule(RelativeLayout.CENTER_VERTICAL)
        })
        headerView.addView(formatIcon, RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.WRAP_CONTENT, RelativeLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            addRule(RelativeLayout.ALIGN_PARENT_RIGHT)
            addRule(RelativeLayout.CENTER_VERTICAL)
            marginEnd = Design.px(context, 25f)
        })
        headerView.addView(starBox, RelativeLayout.LayoutParams(
            Design.px(context, 80f), Design.px(context, 54f)
        ).apply {
            addRule(RelativeLayout.LEFT_OF, formatIcon.id)
            marginEnd = Design.px(context, 10f)
            addRule(RelativeLayout.CENTER_VERTICAL)
        })
        listView.addHeaderView(headerView)
        footer.apply {
            setOnClickListener { if (!editMode) enterEdit(paragraphs.lastIndex) }
            minimumHeight = Design.px(context, 2200f)
        }
        applyPaperFooter()
        listView.addFooterView(footer)
        listView.itemsCanFocus = true

        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(listView, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply {
            topMargin = Design.px(context, -2f)
            leftMargin = Design.px(context, -7.5f)
            rightMargin = leftMargin
        })
        addView(quickBar, LayoutParams(
            LayoutParams.MATCH_PARENT, Design.px(context, Dimen.QUICKBAR_HEIGHT),
            android.view.Gravity.BOTTOM
        ))

        quickBar.listener = object : QuickInputBar.Listener {
            override fun onAction(action: Int) = handleQuickAction(action)
        }

        // A16 edge-to-edge: adjustResize no longer shrinks the window, so the IME
        // inset must be consumed manually — the quick bar rides on top of the
        // keyboard exactly like A11's KeyboardRelativeLayout did under resizing.
        setOnApplyWindowInsetsListener { _, insets ->
            val ime = insets.getInsets(android.view.WindowInsets.Type.ime())
            val nav = insets.getInsets(android.view.WindowInsets.Type.navigationBars())
            onImeVisibilityChanged(insets.isVisible(android.view.WindowInsets.Type.ime()))
            val bottom = (ime.bottom - nav.bottom).coerceAtLeast(0)
            val lp = quickBar.layoutParams as LayoutParams
            val target = if (quickBar.visibility == VISIBLE) bottom + nav.bottom else 0
            if (lp.bottomMargin != target) {
                lp.bottomMargin = target
                quickBar.layoutParams = lp
            }
            insets
        }
        folderMove.setOnClickListener { listener?.onRequestMoveFolder() }
        formatIcon.setOnClickListener { listener?.onRequestFormatMode() }
    }

    // ------------------------------------------------------------ data binding

    fun bindNote(entry: NotesRepository.NoteEntry, folderName: String) {
        noteId = entry.id
        folderTitle = folderName
        physicalFolder = entry.folderId
        readOnly = entry.inTrash
        folderMove.isEnabled = !readOnly
        formatIcon.isEnabled = !readOnly
        starBox.isEnabled = !readOnly
        folderMove.alpha = if (readOnly) 0.3f else 1f
        formattingMode = entry.formatMode
        quickBar.setFormatMode(entry.formatMode)
        modifyTime = entry.modifyTime
        lastPaperRowHeight = 0
        paragraphs.clear()
        if (entry.formatMode == org.smartiscan.notes.NotesContract.FORMAT_MARKDOWN) {
            paragraphs.addAll(NoteParagraph.parseMarkdownEdit(entry.detail))
        } else {
            paragraphs.addAll(NoteParagraph.parse(entry.detail, entry.rtfStyle))
        }
        if (paragraphs.firstOrNull()?.isImage == true) paragraphs.add(0, NoteParagraph(RtfStyle.TYPE_NORMAL, ""))
        if (paragraphs.lastOrNull()?.isImage == true) paragraphs.add(NoteParagraph(RtfStyle.TYPE_NORMAL, ""))
        refreshPreview()
        folderMove.text = folderName
        timeView.text = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ENGLISH).format(java.util.Date(entry.modifyTime))
        starBox.setOnCheckedChangeListener(null)
        starBox.isChecked = entry.favorite
        updateStarIcon()
        starBox.setOnCheckedChangeListener { _, checked ->
            updateStarIcon()
            worker.execute { if (noteId > 0) NotesRepository.starNote(context, noteId, checked) }
            listener?.onStarChanged(checked)
        }
        updateCount()
        updateFormatIcon()
        adapter.notifyDataSetChanged()
    }

    fun restrictToNewNote() {
        folderMove.isEnabled = false
        countView.setCompoundDrawablesWithIntrinsicBounds(null, null, Theme.drawable(context, "app.notes.detail.header_line_lock"), null)
    }

    private fun updateStarIcon() {
        val d = Theme.drawable(context, "app.notes.detail.star")
        starBox.setCompoundDrawablesWithIntrinsicBounds(d, null, null, null)
        starBox.text = if (d != null) "" else if (starBox.isChecked) "★" else "☆"
    }

    private fun updateFormatIcon() {
        val key = when (formattingMode) {
            2 -> "app.notes.detail.format_md"
            1 -> "app.notes.detail.format_rtf"
            else -> "app.notes.detail.format_none"
        }
        formatIcon.setImageDrawable(org.smartiscan.notes.ui.NotesActionBar.iconOrFallback(context, key,
            when (formattingMode) { 1 -> "R"; 2 -> "M"; else -> "T" }))
    }

    fun setFormattingMode(mode: Int) {
        if (mode == formattingMode) return
        syncFromViews()
        convertContent(formattingMode, mode)
        formattingMode = mode
        refreshPreview()
        quickBar.setFormatMode(mode)
        updateFormatIcon()
        dirty = true
        updateQuickBarVisibility()
        adapter.notifyDataSetChanged()
    }

    /** Convert the paragraph model when the format mode changes (spec §7.4):
     *  RTF -> markdown writes styled paragraphs as markdown syntax; markdown ->
     *  RTF parses the syntax into typed paragraphs; plain strips everything. */
    private fun convertContent(from: Int, to: Int) {
        val md = org.smartiscan.notes.NotesContract.FORMAT_MARKDOWN
        val rich = org.smartiscan.notes.NotesContract.FORMAT_RICH
        if (from == to) return
        when (to) {
            md -> {
                // serialize current model to markdown syntax, reparse as edit model
                val images = splitImagesOnly()
                if (from == rich) {
                    // build markdown text line by line from typed paragraphs
                    val mdText = NoteParagraph.serializeMarkdown(paragraphs)
                    paragraphs.clear()
                    paragraphs.addAll(NoteParagraph.parseMarkdownEdit(mdText))
                } else {
                    // plain -> markdown is a no-op on content
                    paragraphs.clear()
                    paragraphs.addAll(NoteParagraph.parseMarkdownEdit(NoteParagraph.serializeMarkdownEdit(images)))
                }
            }
            rich -> {
                if (from == md) {
                    // parse raw markdown into typed paragraphs
                    val raw = NoteParagraph.serializeMarkdownEdit(paragraphs)
                    val parsed = NoteParagraph.parseMarkdown(raw)
                    paragraphs.clear()
                    paragraphs.addAll(parsed)
                }
                // plain -> rich: paragraphs already plain-normal, nothing to convert
            }
            else -> {
                // to plain: flatten types, keep raw text (markdown syntax becomes literal)
                if (from == md) {
                    val raw = NoteParagraph.serializeMarkdownEdit(paragraphs)
                    paragraphs.clear()
                    paragraphs.addAll(NoteParagraph.parse(raw, null))
                } else {
                    for (p in paragraphs) {
                        if (!p.isImage) {
                            p.type = RtfStyle.TYPE_NORMAL
                            p.centered = false
                            p.bold.clear()
                            p.checked = false
                        }
                    }
                }
            }
        }
    }

    private fun splitImagesOnly(): MutableList<NoteParagraph> {
        return paragraphs.map {
            if (it.isImage) NoteParagraph(RtfStyle.TYPE_IMAGE, "", it.image)
            else NoteParagraph(RtfStyle.TYPE_NORMAL, it.text)
        }.toMutableList()
    }

    private fun updateCount() {
        var count = 0
        for (p in paragraphs) if (!p.isImage) count += p.text.length
        countView.text = context.getString(org.smartiscan.notes.R.string.phone_detail_text_count, count)
    }

    fun applyTheme() {
        applyScrollTheme()
        folderMove.typeface = Fonts.typeface(context, Fonts.WEIGHT_BOLD)
        val regular = Fonts.typeface(context, Fonts.WEIGHT_REGULAR)
        timeView.typeface = regular
        countView.typeface = regular
        background = null
        headerView.setPadding(0, 0, 0, 0)
        headerView.background = Theme.drawable(context, "app.notes.detail.header_bg")
        folderMove.setPadding(0, 0, 0, 0)
        folderMove.background = Theme.drawable(context, "app.notes.folder.more_bg")
        timeView.setCompoundDrawablesWithIntrinsicBounds(null, null, Theme.drawable(context, "app.notes.detail.header_line"), null)
        applyPaperFooter()
        updateStarIcon()
        updateFormatIcon()
        val focus = focusedParagraphIndex()
        val cursor = findTextView(focus)?.selectionEnd ?: -1
        adapter.notifyDataSetChanged()
        if (editMode && imeVisible) refocus(focus, cursor)
        headerView.setPadding(Design.px(context, 95f), 0, 0, 0)
        quickBar.applyTheme()
    }

    private fun applyScrollTheme() {
        // A11 NotesActivity inherits the DeviceDefault.Light scrollbar. The user
        // theme supplies that drawable, while the platform owns range and fading.
        val themed = Theme.drawable(context, "app.notes.scrollbar.thumb")
        listView.verticalScrollbarThumbDrawable = themed ?: platformScrollThumb
        listView.scrollBarSize = if (themed != null) Design.px(context, 25f) else platformScrollBarSize
        listView.scrollBarFadeDuration = if (themed != null) 250 else platformScrollFadeDuration
        listView.scrollBarDefaultDelayBeforeFade = if (themed != null) 300 else platformScrollFadeDelay
        listView.invalidate()
    }

    // ------------------------------------------------------------ editing

    fun enterEdit(paragraphIndex: Int, cursor: Int = -1) {
        if (readOnly || noteId <= 0) return
        val target = if (markdownPreview != null) {
            val images = markdownPreview!!.take(paragraphIndex.coerceAtLeast(0)).count { it.isImage }
            paragraphs.indices.filter { !paragraphs[it].isImage }.getOrNull(images) ?: 0
        } else paragraphIndex
        if (paragraphs.getOrNull(target)?.isImage == true && target == paragraphs.lastIndex) {
            paragraphs.add(NoteParagraph(RtfStyle.TYPE_NORMAL, ""))
        }
        editMode = true
        refreshPreview()
        listener?.onEditModeChanged(true)
        adapter.notifyDataSetChanged()
        updateQuickBarVisibility()
        refocus(if (paragraphs.getOrNull(target)?.isImage == true) target + 1 else target, cursor)
    }

    /** restore focus+cursor after a rebind — row recycling may otherwise drop them */
    private fun refocus(paragraphIndex: Int, cursor: Int) {
        listView.viewTreeObserver.addOnGlobalLayoutListener(object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
            override fun onGlobalLayout() {
                listView.viewTreeObserver.removeOnGlobalLayoutListener(this)
                if (!editMode || !isAttachedToWindow) return
                val v = findTextView(paragraphIndex) ?: return
                v.requestFocus()
                v.setSelection(if (cursor < 0) v.text.length else cursor.coerceAtMost(v.text.length))
                v.post { if (v.hasFocus() && editMode) v.windowInsetsController?.show(android.view.WindowInsets.Type.ime()) }
            }
        })
        listView.requestLayout()
    }

    fun exitEdit() {
        syncFromViews() // flush typed text before the rebind wipes it from the views
        editMode = false
        refreshPreview()
        saveNow()
        listener?.onEditModeChanged(false)
        adapter.notifyDataSetChanged()
        updateQuickBarVisibility()
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(windowToken, 0)
    }

    private fun applyPaperFooter() {
        val ruled = Theme.drawable(context, "app.notes.detail.item_bg")?.withPaperRuling()
        if (ruled is PaperRuling) ruled.continueAfter(lastPaperRowHeight)
        footer.background = (ruled as? PaperRuling) ?: Theme.drawable(context, "app.notes.detail.footer_bg")
        footer.setPadding(0, 0, 0, 0)
    }

    private var imeVisible = false

    private fun updateQuickBarVisibility() {
        val vis = editMode && formattingMode != 0 && imeVisible
        quickBar.visibility = if (vis) VISIBLE else GONE
    }

    /** called by NotesActivity's inset listener when the IME visibility changes. */
    fun onImeVisibilityChanged(visible: Boolean) {
        if (visible != imeVisible) {
            imeVisible = visible
            updateQuickBarVisibility()
        }
    }

    private fun findTextView(index: Int): TextParagraphView? {
        val flat = index + listView.headerViewsCount
        val i = flat - listView.firstVisiblePosition
        if (i < 0 || i >= listView.childCount) return null
        val item = listView.getChildAt(i) as? ParagraphRow ?: return null
        return item.textView
    }

    /** enter pressed inside a text paragraph: split into a new paragraph below. */
    private fun splitParagraph(index: Int) {
        syncFromViews()
        val v = findTextView(index) ?: return
        val p = paragraphs[index]
        if (p.text.isEmpty() && p.type != RtfStyle.TYPE_NORMAL) {
            p.type = RtfStyle.TYPE_NORMAL
            p.checked = false
            dirty = true
            adapter.notifyDataSetChanged()
            refocus(index, 0)
            return
        }
        val pos = v.selectionStart.coerceAtLeast(0)
        val full = v.text.toString()
        val before = full.substring(0, pos)
        val after = full.substring(pos)
        p.text = before
        // adjust bold ranges for the split
        val beforeBold = mutableListOf<RtfStyle.NoteRange>()
        val afterBold = mutableListOf<RtfStyle.NoteRange>()
        for (r in p.bold) {
            if (r.start + r.length <= pos) beforeBold.add(r)
            else if (r.start >= pos) afterBold.add(RtfStyle.NoteRange(r.start - pos, r.length))
            else {
                beforeBold.add(RtfStyle.NoteRange(r.start, pos - r.start))
                afterBold.add(RtfStyle.NoteRange(0, r.start + r.length - pos))
            }
        }
        p.bold.clear(); p.bold.addAll(beforeBold)
        // the new paragraph inherits list/todo type, but not title/quote (A11 behavior:
        // title/quote continue as normal on enter — verified in RichButtonClickProcessor)
        val newType = when (p.type) {
            RtfStyle.TYPE_LIST -> RtfStyle.TYPE_LIST
            RtfStyle.TYPE_TODO -> RtfStyle.TYPE_TODO
            else -> RtfStyle.TYPE_NORMAL
        }
        val np = NoteParagraph(newType, after, null, afterBold, p.centered)
        paragraphs.add(index + 1, np)
        dirty = true
        adapter.notifyDataSetChanged()
        updateCount()
        enterEdit(index + 1, 0)
        listener?.onContentChanged()
    }

    /** del at position 0 (A11 EditKeyProcessor.proccessDelKey, RTF mode):
     *  list/todo/quote peel back to normal type FIRST instead of merging;
     *  after an image the image enters operation mode (empty text sandwiched
     *  between two images is removed instead); otherwise merge with previous. */
    private fun mergeWithPrevious(index: Int) {
        syncFromViews()
        val p = paragraphs[index]
        if (formattingMode != org.smartiscan.notes.NotesContract.FORMAT_MARKDOWN &&
            (p.type == RtfStyle.TYPE_LIST || p.type == RtfStyle.TYPE_TODO || p.type == RtfStyle.TYPE_QUOTE)) {
            p.type = RtfStyle.TYPE_NORMAL
            dirty = true
            adapter.notifyDataSetChanged()
            updateCount()
            refocus(index, 0)
            return
        }
        if (index <= 0) return
        val prev = paragraphs[index - 1]
        if (prev.isImage) {
            // empty text sandwiched between two images is removed outright
            val next = paragraphs.getOrNull(index + 1)
            if (p.text.isEmpty() && next != null && next.isImage) {
                paragraphs.removeAt(index)
                dirty = true
                adapter.notifyDataSetChanged()
                updateCount()
                return
            }
            val child = index - 1 + listView.headerViewsCount - listView.firstVisiblePosition
            (listView.getChildAt(child) as? ParagraphRow)?.showImageControls()
            return
        }
        val joinPos = prev.text.length
        prev.text = prev.text + p.text
        prev.bold.addAll(p.bold.map { RtfStyle.NoteRange(it.start + joinPos, it.length) })
        paragraphs.removeAt(index)
        dirty = true
        adapter.notifyDataSetChanged()
        updateCount()
        enterEdit(index - 1, joinPos)
    }

    /** touch chain from the image operation-state drag handle (rawY-driven). */
    private fun handleImageDragTouch(position: Int, ev: android.view.MotionEvent): Boolean {
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                startImageDrag(position, ev)
                return true
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                if (dragging) {
                    moveImageDrag(ev)
                    return true
                }
            }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    endImageDrag()
                    return true
                }
            }
        }
        return dragging
    }

    private fun startImageDrag(position: Int, ev: android.view.MotionEvent) {
        if (position !in paragraphs.indices || !paragraphs[position].isImage) return
        // keep the ListView from stealing the stream mid-drag (it would intercept
        // as soon as the finger passes touchSlop and ACTION_CANCEL the handle)
        listView.requestDisallowInterceptTouchEvent(true)
        val rowPos = position + listView.headerViewsCount
        val row = listView.getChildAt(rowPos - listView.firstVisiblePosition) ?: return
        // snapshot the row as the float view (A11 ScaleBitmapDisplayer)
        val bmp = android.graphics.Bitmap.createBitmap(row.width, row.height, android.graphics.Bitmap.Config.ARGB_8888)
        row.draw(android.graphics.Canvas(bmp))
        syncFromViews()
        dragging = true
        dragIndex = position
        val rowLoc = IntArray(2).also { row.getLocationOnScreen(it) }
        dragGrabOffset = ev.rawY - rowLoc[1]
        val panelLoc = IntArray(2).also { getLocationOnScreen(it) }
        val iv = android.widget.ImageView(context)
        iv.setImageBitmap(bmp)
        iv.alpha = 0.92f
        addView(iv, FrameLayout.LayoutParams(row.width, row.height))
        iv.translationX = (rowLoc[0] - panelLoc[0]).toFloat()
        iv.translationY = rowLoc[1] - panelLoc[1] + (ev.rawY - rowLoc[1]) - dragGrabOffset
        dragFloatView = iv
        row.alpha = 0.35f
    }

    private fun moveImageDrag(ev: android.view.MotionEvent) {
        val iv = dragFloatView ?: return
        val panelLoc = IntArray(2).also { getLocationOnScreen(it) }
        iv.translationY = ev.rawY - panelLoc[1] - dragGrabOffset
        // reorder live when the finger crosses into another row
        val lvLoc = IntArray(2).also { listView.getLocationOnScreen(it) }
        val inListY = (ev.rawY - lvLoc[1]).toInt()
        val inListX = listView.width / 2
        val hit = listView.pointToPosition(inListX, inListY) - listView.headerViewsCount
        if (hit in paragraphs.indices && hit != dragIndex && dragging) {
            val item = paragraphs.removeAt(dragIndex)
            paragraphs.add(hit, item)
            dragIndex = hit
            dirty = true
            adapter.notifyDataSetChanged()
        }
        // edge auto-scroll: top/bottom 10% zones (A11 drag_scroll_start=0.1)
        val zone = (listView.height * 0.1f).toInt().coerceAtLeast(1)
        dragScroll.delta = when {
            inListY < zone -> -listView.height / 12
            inListY > listView.height - zone -> listView.height / 12
            else -> 0
        }
        listView.removeCallbacks(dragScroll)
        if (dragScroll.delta != 0) listView.post(dragScroll)
    }

    fun isDraggingImage(): Boolean = dragging

    /** crop result: bitmap replaced the file in place — update the tag size. */
    fun onImageCropped(position: Int, w: Int, h: Int) {
        val p = paragraphs.getOrNull(position) ?: return
        val img = p.image ?: return
        p.image = img.copy(width = w, height = h)
        dirty = true
        adapter.notifyDataSetChanged()
        updateCount()
    }

    private fun endImageDrag() {
        listView.requestDisallowInterceptTouchEvent(false)
        dragging = false
        dragScroll.delta = 0
        listView.removeCallbacks(dragScroll)
        // defer the removal+rebind: running them inside the touch dispatch reenters
        // layout and races FrameLayout's child iteration (NPE crash on drop)
        val iv = dragFloatView
        dragFloatView = null
        dragIndex = -1
        post {
            if (iv != null) removeView(iv)
            adapter.notifyDataSetChanged()
            updateCount()
        }
    }

    // ------------------------------------------------------------ quick actions

    private fun handleQuickAction(action: Int) {
        val idx = focusedParagraphIndex()
        if (idx < 0 || idx >= paragraphs.size) return
        val p = paragraphs[idx]
        if (p.isImage) return
        if (formattingMode == org.smartiscan.notes.NotesContract.FORMAT_MARKDOWN) {
            handleMarkdownAction(action, idx)
            return
        }
        when (action) {
            QuickInputBar.ACTION_TITLE -> p.type = toggle(p.type, RtfStyle.TYPE_TITLE)
            QuickInputBar.ACTION_CENTER -> p.centered = !p.centered
            QuickInputBar.ACTION_LIST -> p.type = toggle(p.type, RtfStyle.TYPE_LIST)
            QuickInputBar.ACTION_BOLD -> applyBold(idx)
            QuickInputBar.ACTION_QUOTE -> p.type = toggle(p.type, RtfStyle.TYPE_QUOTE)
            QuickInputBar.ACTION_TODO -> p.type = toggle(p.type, RtfStyle.TYPE_TODO)
        }
        if (p.type == RtfStyle.TYPE_TITLE) p.bold.clear()
        if (p.type !in listOf(RtfStyle.TYPE_NORMAL, RtfStyle.TYPE_TITLE)) p.centered = false
        dirty = true
        val v = findTextView(idx)
        val cursor = v?.selectionEnd ?: -1
        adapter.notifyDataSetChanged()
        updateCount()
        refocus(idx, cursor)
    }

    /** selection fully covered by bold ranges? (A11 NStringUtils.isSelectionBold) */
    private fun isSelectionBold(p: NoteParagraph, s: Int, e: Int): Boolean {
        if (p.bold.isEmpty() || e < s) return false
        if (s == e) {
            // cursor inside a bold range counts as bold-active
            return p.bold.any { s > it.start && s <= it.start + it.length }
        }
        var covered = BooleanArray(e - s)
        for (r in p.bold) {
            val a = (r.start - s).coerceIn(0, e - s)
            val b = (r.start + r.length - s).coerceIn(0, e - s)
            for (i in a until b) covered[i] = true
        }
        return covered.all { it }
    }

    private fun refreshQuickBarStates() {
        val idx = focusedParagraphIndex()
        if (idx < 0 || idx >= paragraphs.size) return
        val p = paragraphs[idx]
        if (p.isImage) return
        val v = findTextView(idx)
        val selBold = if (v != null) isSelectionBold(p, v.selectionStart.coerceAtLeast(0), v.selectionEnd.coerceAtLeast(0)) else false
        quickBar.updateStates(p.type, p.centered, selBold)
    }

    private fun toggle(cur: Int, target: Int) = if (cur == target) RtfStyle.TYPE_NORMAL else target

    /** Markdown quick-bar actions (A11 MarkDownClickProcessor): buttons insert the
     *  literal markdown syntax into the raw text — title cycles `# `/`## `/`### `,
     *  center wraps the line with [ ], list prepends `- `, quote prepends `> `,
     *  bold wraps the selection with ** per line. */
    private fun handleMarkdownAction(action: Int, idx: Int) {
        val v = findTextView(idx) ?: return
        val ed = v.text ?: return
        val text = ed.toString()
        val sel = v.selectionStart.coerceAtLeast(0)
        val lineStart = text.lastIndexOf('\n', sel - 1).let { if (it < 0) 0 else it + 1 }
        val lineEndNl = text.indexOf('\n', sel)
        val lineEnd = if (lineEndNl < 0) text.length else lineEndNl
        val line = text.substring(lineStart, lineEnd)
        when (action) {
            QuickInputBar.ACTION_TITLE -> {
                when {
                    line.startsWith("### ") -> ed.delete(lineStart, lineStart + 2)  // ### -> # (cycle down)
                    line.startsWith("## ") || line.startsWith("# ") -> ed.insert(lineStart, "#")
                    else -> ed.insert(lineStart, "# ")
                }
            }
            QuickInputBar.ACTION_CENTER -> {
                if (!(line.startsWith("[") && line.endsWith("]"))) {
                    ed.insert(lineEnd, "]")
                    ed.insert(lineStart, "[")
                    if (line.isEmpty()) v.setSelection((v.selectionEnd - 1).coerceAtLeast(0))
                }
            }
            QuickInputBar.ACTION_LIST -> {
                if (!(line.startsWith("- ") || line.startsWith("* ") || line.startsWith("+ "))) {
                    ed.insert(lineStart, "- ")
                }
            }
            QuickInputBar.ACTION_QUOTE -> {
                if (!(line.startsWith("> ") || line.startsWith(">"))) {
                    ed.insert(lineStart, "> ")
                }
            }
            QuickInputBar.ACTION_BOLD -> {
                val s0 = v.selectionStart.coerceAtLeast(0)
                val e0 = v.selectionEnd.coerceAtLeast(0)
                if (s0 == e0) {
                    ed.insert(s0, "**")
                } else {
                    val selText = text.substring(s0, e0)
                    if (!selText.contains('\n')) {
                        ed.insert(e0, "**")
                        ed.insert(s0, "**")
                    } else {
                        // multi-line: bold each line individually (A11 per-line wrap)
                        ed.replace(s0, e0, selText.split('\n').joinToString("\n") { "**$it**" })
                    }
                }
            }
        }
        dirty = true
        updateCount()
    }

    private fun applyBold(index: Int) {
        val v = findTextView(index) ?: return
        val p = paragraphs[index]
        val s = v.selectionStart
        val e = v.selectionEnd
        if (s < 0 || e <= s) return // A11 bold is selection-based.
        // if the entire selection is already bold, unbold; otherwise add bold
        val covered = p.bold.any { it.start <= s && it.start + it.length >= e }
        if (covered) {
            val nb = mutableListOf<RtfStyle.NoteRange>()
            for (r in p.bold) {
                if (r.start + r.length <= s || r.start >= e) { nb.add(r); continue }
                if (r.start < s) nb.add(RtfStyle.NoteRange(r.start, s - r.start))
                if (r.start + r.length > e) nb.add(RtfStyle.NoteRange(e, r.start + r.length - e))
            }
            p.bold.clear(); p.bold.addAll(nb)
        } else {
            p.bold.add(RtfStyle.NoteRange(s, e - s))
        }
    }

    fun saveEditorPosition(out: android.os.Bundle) {
        val index = focusedParagraphIndex()
        val view = findTextView(index) ?: return
        out.putInt("paragraph", index)
        out.putInt("cursor", view.selectionEnd)
        out.putInt("selection", view.selectionStart)
    }

    fun restoreEditorPosition(state: android.os.Bundle) {
        val target = state.getInt("paragraph").coerceIn(0, paragraphs.lastIndex.coerceAtLeast(0))
        enterEdit(target, state.getInt("cursor", -1))
        listView.setSelection(target + listView.headerViewsCount)
        listView.post {
            val v = findTextView(target) ?: return@post
            val start = state.getInt("selection", -1)
            if (editMode && start >= 0) v.setSelection(start.coerceAtMost(v.length()),
                state.getInt("cursor").coerceIn(0, v.length()))
        }
    }

    private fun focusedParagraphIndex(): Int {
        for (i in 0 until listView.childCount) {
            val row = listView.getChildAt(i) as? ParagraphRow ?: continue
            if (row.textView?.hasFocus() == true) {
                val pos = listView.firstVisiblePosition + i - listView.headerViewsCount
                if (pos in paragraphs.indices) return pos
            }
        }
        return maxOf(0, paragraphs.size - 1)
    }


    // ------------------------------------------------------------ image insertion

    /** A11 insert rules: cursor at paragraph start inserts the image before; at end,
     *  after; mid-text splits the text paragraph. Consecutive images always get an
     *  empty text paragraph in between. */
    fun insertImages(tags: List<org.smartiscan.notes.model.ImageTag.Parsed>) {
        if (tags.isEmpty()) return
        syncFromViews()
        var idx = focusedParagraphIndex()
        if (idx !in paragraphs.indices) idx = paragraphs.size - 1
        if (idx < 0) idx = 0
        if (paragraphs.isEmpty()) paragraphs.add(NoteParagraph(RtfStyle.TYPE_NORMAL, ""))
        val p = paragraphs[idx]

        var insertAt = idx + 1
        if (!p.isImage) {
            val v = findTextView(idx)
            val cursor = v?.selectionStart ?: p.text.length
            when {
                cursor <= 0 -> insertAt = idx
                cursor < p.text.length -> {
                    // split text at the cursor; image goes between the halves
                    val after = p.text.substring(cursor)
                    p.text = p.text.substring(0, cursor)
                    val trailing = NoteParagraph(p.type, after, centered = p.centered, checked = p.checked)
                    for (r in p.bold.toList()) {
                        val end = r.start + r.length
                        if (end <= cursor) continue
                        p.bold.remove(r)
                        if (r.start < cursor) p.bold.add(RtfStyle.NoteRange(r.start, cursor - r.start))
                        trailing.bold.add(RtfStyle.NoteRange(maxOf(0, r.start - cursor), end - maxOf(cursor, r.start)))
                    }
                    paragraphs.add(idx + 1, trailing)
                    insertAt = idx + 1
                }
                else -> insertAt = idx + 1
            }
        }
        for ((offset, tag) in tags.withIndex()) {
            removed.remove(tag.name)
            if (offset > 0) {
                paragraphs.add(++insertAt, NoteParagraph(RtfStyle.TYPE_NORMAL, ""))
                insertAt++
            }
            paragraphs.add(insertAt, NoteParagraph(RtfStyle.TYPE_IMAGE, "", tag))
        }
        // ensure an empty text paragraph after the image when the neighbor is also an image or absent
        if (insertAt + 1 >= paragraphs.size || paragraphs[insertAt + 1].isImage) {
            paragraphs.add(insertAt + 1, NoteParagraph(RtfStyle.TYPE_NORMAL, ""))
        }
        val first = insertAt - 2 * (tags.size - 1)
        if (first == 0 || paragraphs[first - 1].isImage) {
            paragraphs.add(first, NoteParagraph(RtfStyle.TYPE_NORMAL, ""))
            insertAt++
        }
        dirty = true
        adapter.notifyDataSetChanged()
        updateCount()
        listener?.onContentChanged()
        if (editMode) refocus(insertAt + 1, 0)
    }

    // ------------------------------------------------------------ save chain

    fun syncFromViews() {
        if (markdownPreview != null) return
        for (i in 0 until listView.childCount) {
            val row = listView.getChildAt(i) as? ParagraphRow ?: continue
            // positionForView accounts for header views and scavenged rows —
            // hand-rolled firstVisiblePosition math misfires whenever the header
            // is attached, silently dropping typed text from the model
            val pos = listView.getPositionForView(row) - listView.headerViewsCount
            if (pos !in paragraphs.indices) continue
            row.syncTo(paragraphs[pos])
        }
    }

    fun isEmptyNote(): Boolean {
        syncFromViews()
        for (p in paragraphs) {
            if (p.isImage) return false
            if (p.text.isNotBlank()) return false
        }
        return true
    }

    /** serialize + persist; returns true when the note had real content. */
    private fun serializeContent(): Pair<String, String> {
        return if (formattingMode == org.smartiscan.notes.NotesContract.FORMAT_MARKDOWN) {
            Pair(NoteParagraph.serializeMarkdownEdit(paragraphs), "")
        } else {
            val rich = NoteParagraph.serialize(paragraphs)
            if (formattingMode == NotesContract.FORMAT_PLAIN) rich.first to "" else rich
        }
    }

    fun saveNow() {
        syncFromViews()
        if (!dirty || noteId <= 0 || readOnly) return
        val (detail, rtf) = serializeContent()
        val id = noteId
        val mode = formattingMode
        val discarded = removed.toSet() - org.smartiscan.notes.model.ImageTag.imageNames(detail).toSet()
        removed.clear()
        val app = context.applicationContext
        worker.execute {
            NotesRepository.updateNoteContent(app, id, detail, rtf, mode)
            for (name in discarded) org.smartiscan.notes.image.NoteImageStore.delete(app, name)
        }
        dirty = false
    }

    fun markDirty() {
        dirty = true
        updateCount()
    }

    fun currentFormatMode(): Int = formattingMode

    fun currentDetail(): String {
        syncFromViews()
        return serializeContent().first
    }

    fun currentRtfStyle(): String {
        syncFromViews()
        return serializeContent().second
    }

    // ------------------------------------------------------------ adapter

    private inner class PAdapter : BaseAdapter() {
        private val display get() = markdownPreview ?: paragraphs
        override fun getCount() = display.size
        override fun getItem(position: Int) = display[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(position: Int) = if (display[position].isImage) 1 else 0

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val p = display[position]
            val row = (convertView as? ParagraphRow) ?: ParagraphRow(context)
            row.allowToggle = !readOnly && markdownPreview == null
            row.bind(p, editMode)
            wireRow(row, position)
            return row
        }
    }

    private fun wireRow(row: ParagraphRow, position: Int) {
        row.onTextChanged = {
            dirty = true
            main.removeCallbacks(countTick)
            main.postDelayed(countTick, 300)
        }
        row.onEnterKey = { splitParagraph(position) }
        row.plainMode = formattingMode == NotesContract.FORMAT_PLAIN
        row.markdownMode = formattingMode == org.smartiscan.notes.NotesContract.FORMAT_MARKDOWN
        row.onSelChanged = { _, _ -> refreshQuickBarStates() }
        row.onConvertToList = {
            val pp = paragraphs.getOrNull(position)
            if (pp != null && !pp.isImage) {
                pp.type = RtfStyle.TYPE_LIST
                dirty = true
                adapter.notifyDataSetChanged()
                updateCount()
            }
        }
        row.onDelAtStart = { mergeWithPrevious(position) }
        row.onRequestEdit = { enterEdit(position) }
        row.onTodoToggle = toggle@ { checked ->
            if (readOnly || markdownPreview != null) return@toggle
            paragraphs[position].checked = checked
            dirty = true
            saveNow()
            adapter.notifyDataSetChanged()
        }
        row.onImageDragTouch = { ev -> handleImageDragTouch(position, ev) }
        row.onEditImage = {
            val img = paragraphs.getOrNull(position)?.image
            if (img != null) listener?.onRequestCropImage(position, img.name)
        }
        row.onDeleteImage = {
            paragraphs.removeAt(position).image?.let { removed.add(it.name) }
            val left = paragraphs.getOrNull(position - 1)
            val right = paragraphs.getOrNull(position)
            if (left?.type == RtfStyle.TYPE_NORMAL && right?.type == RtfStyle.TYPE_NORMAL &&
                !left.centered && !right.centered && left.bold.isEmpty() && right.bold.isEmpty()) {
                left.text += right.text
                paragraphs.removeAt(position)
            }
            if (paragraphs.isEmpty()) paragraphs.add(NoteParagraph(RtfStyle.TYPE_NORMAL, ""))
            dirty = true
            adapter.notifyDataSetChanged()
            updateCount()
        }
        row.onOpenImage = {
            val names = paragraphs.mapNotNull { if (it.isImage) it.image?.name else null }
            val describes = paragraphs.mapNotNull { if (it.isImage) it.image?.describe else null }
            val tapped = (markdownPreview ?: paragraphs)[position].image?.name
            val idx = names.indexOf(tapped).coerceAtLeast(0)
            if (names.isNotEmpty()) {
                val intent = android.content.Intent(context, ImagePreviewActivity::class.java).apply {
                    putStringArrayListExtra(ImagePreviewActivity.EXTRA_NAMES, ArrayList(names))
                    putStringArrayListExtra(ImagePreviewActivity.EXTRA_DESCRIBES, ArrayList(describes))
                    putExtra(ImagePreviewActivity.EXTRA_INDEX, idx)
                }
                context.startActivity(intent)
            }
        }
    }

    private val countTick = Runnable {
        updateCount()
        listener?.onContentChanged()
    }
}
