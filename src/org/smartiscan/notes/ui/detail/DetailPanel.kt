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
import java.util.concurrent.Executors
import org.smartiscan.notes.NotesContract
import org.smartiscan.notes.data.NotesRepository
import org.smartiscan.notes.model.NoteParagraph
import org.smartiscan.notes.model.NoteTime
import org.smartiscan.notes.model.RtfStyle
import org.smartiscan.notes.ui.Dimen
import org.smartiscan.notes.ui.Theme
import org.smartiscan.sdk.theme.ThemeManager
import org.smartiscan.ui.Design

class DetailPanel(context: Context) : FrameLayout(context) {

    interface Listener {
        fun onContentChanged()
        fun onRequestMoveFolder()
        fun onRequestFormatMode()
        fun onStarChanged(starred: Boolean)
        fun onExitEmpty()
        fun onEditModeChanged(editing: Boolean)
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

    val paragraphs = mutableListOf<NoteParagraph>()
    private var adapter: PAdapter
    var noteId: Long = -1L
        private set
    var editMode = false
        private set
    private var dirty = false
    private var formattingMode = 1
    private var folderTitle = ""
    private var modifyTime = 0L
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()

    init {
        quickBar = QuickInputBar(context)
        adapter = PAdapter()
        listView = ListView(context).apply {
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
        headerView = RelativeLayout(context).apply {
            minimumHeight = Design.px(context, Dimen.DETAIL_HEADER_HEIGHT)
            background = Theme.tiled(context, "app.notes.detail.header_bg")
        }
        folderMove = TextView(context).apply {
            id = generateViewId()
            textSize = 10f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(0xb9, 0xa6, 0x91))
            gravity = android.view.Gravity.CENTER
            maxWidth = Design.px(context, 225f)
            setSingleLine()
        }
        timeView = TextView(context).apply {
            id = generateViewId()
            textSize = 10f
            setTextColor(Color.rgb(0xb9, 0xa6, 0x91))
        }
        countView = TextView(context).apply {
            id = generateViewId()
            textSize = 10f
            setTextColor(Color.rgb(0xb9, 0xa6, 0x91))
        }
        starBox = CheckBox(context).apply {
            id = generateViewId()
            buttonDrawable = null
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
            marginStart = Design.px(context, 12.5f)
        })
        headerView.addView(formatIcon, RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.WRAP_CONTENT, RelativeLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            addRule(RelativeLayout.ALIGN_PARENT_RIGHT)
            addRule(RelativeLayout.CENTER_VERTICAL)
            marginEnd = Design.px(context, 40f)
        })
        headerView.addView(starBox, RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.WRAP_CONTENT, RelativeLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            addRule(RelativeLayout.LEFT_OF, formatIcon.id)
            addRule(RelativeLayout.CENTER_VERTICAL)
        })
        listView.addHeaderView(headerView)
        val footer = View(context).apply {
            minimumHeight = Design.px(context, 2200f)
            background = Theme.drawable(context, "app.notes.detail.footer_bg")
        }
        listView.addFooterView(footer)

        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(listView, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        addView(column)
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
        formattingMode = entry.formatMode
        quickBar.setFormatMode(entry.formatMode)
        modifyTime = entry.modifyTime
        paragraphs.clear()
        if (entry.formatMode == org.smartiscan.notes.NotesContract.FORMAT_MARKDOWN) {
            paragraphs.addAll(NoteParagraph.parseMarkdownEdit(entry.detail))
        } else {
            paragraphs.addAll(NoteParagraph.parse(entry.detail, entry.rtfStyle))
        }
        folderMove.text = folderName
        timeView.text = NoteTime.buildListTime(context, entry.modifyTime)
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

    private fun updateStarIcon() {
        val d = ThemeManager.from(context).getDrawable("app.notes.detail.star", if (starBox.isChecked) 1 else 0)
            ?: Theme.drawable(context, "app.notes.detail.star")
        starBox.setCompoundDrawablesWithIntrinsicBounds(d, null, null, null)
    }

    private fun updateFormatIcon() {
        val key = when (formattingMode) {
            2 -> "app.notes.detail.format_md"
            1 -> "app.notes.detail.format_rtf"
            else -> "app.notes.detail.format_none"
        }
        formatIcon.setImageDrawable(Theme.drawable(context, key))
    }

    fun setFormattingMode(mode: Int) {
        if (mode == formattingMode) return
        syncFromViews()
        convertContent(formattingMode, mode)
        formattingMode = mode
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
                    paragraphs.add(NoteParagraph(RtfStyle.TYPE_NORMAL, raw))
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
        countView.text = "$count 字"
    }

    fun applyTheme() {
        background = Theme.tiled(context, "app.notes.bg.page")
        headerView.background = Theme.drawable(context, "app.notes.detail.header_bg")
        quickBar.applyTheme()
    }

    // ------------------------------------------------------------ editing

    fun enterEdit(paragraphIndex: Int, cursor: Int = -1) {
        editMode = true
        listener?.onEditModeChanged(true)
        adapter.notifyDataSetChanged()
        updateQuickBarVisibility()
        refocus(paragraphIndex, cursor)
    }

    /** restore focus+cursor after a rebind — row recycling may otherwise drop them */
    private fun refocus(paragraphIndex: Int, cursor: Int) {
        listView.post {
            val v = findTextView(paragraphIndex) ?: return@post
            v.requestFocus()
            if (cursor >= 0) v.setSelection(cursor.coerceAtMost(v.text.length))
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    fun exitEdit() {
        syncFromViews() // flush typed text before the rebind wipes it from the views
        editMode = false
        listener?.onEditModeChanged(false)
        adapter.notifyDataSetChanged()
        updateQuickBarVisibility()
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(windowToken, 0)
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
        if (index <= 0) return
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
            // otherwise consume the event — in edit mode the image operators are
            // already visible; A11 additionally scrolls and focuses the image
            // operation state (polish: focus-shift animation not yet replicated)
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
        dirty = true
        val v = findTextView(idx)
        val cursor = v?.selectionEnd ?: -1
        v?.retype(p)
        adapter.notifyDataSetChanged()
        updateCount()
        if (action != QuickInputBar.ACTION_BOLD) refocus(idx, cursor)
    }

    /** selection fully covered by bold ranges? (A11 NStringUtils.isSelectionBold) */
    private fun isSelectionBold(p: NoteParagraph, s: Int, e: Int): Boolean {
        if (p.bold.isEmpty()) return false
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
        val lineStart = text.lastIndexOf('\n', (sel - 1).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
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
        if (s < 0 || e <= s) {
            // no selection: bold the whole paragraph (A11 bold is selection-based,
            // but the quick-bar bold with no selection toggles future input — simplified)
            return
        }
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
        v.retype(p)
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
    fun insertImage(tag: org.smartiscan.notes.model.ImageTag.Parsed) {
        syncFromViews()
        var idx = focusedParagraphIndex()
        if (idx !in paragraphs.indices) idx = paragraphs.size - 1
        if (idx < 0) idx = 0
        if (paragraphs.isEmpty()) paragraphs.add(NoteParagraph(RtfStyle.TYPE_NORMAL, ""))
        val p = paragraphs[idx]
        val imgPara = NoteParagraph(RtfStyle.TYPE_IMAGE, "", tag)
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
                    val trailing = NoteParagraph(p.type, after, null, mutableListOf(), p.centered)
                    paragraphs.add(idx + 1, trailing)
                    insertAt = idx + 1
                }
                else -> insertAt = idx + 1
            }
        }
        paragraphs.add(insertAt, imgPara)
        // ensure an empty text paragraph after the image when the neighbor is also an image or absent
        if (insertAt + 1 >= paragraphs.size || paragraphs[insertAt + 1].isImage) {
            paragraphs.add(insertAt + 1, NoteParagraph(RtfStyle.TYPE_NORMAL, ""))
        }
        // and before, when the preceding neighbor is an image
        if (insertAt - 1 >= 0 && paragraphs[insertAt - 1].isImage) {
            paragraphs.add(insertAt, NoteParagraph(RtfStyle.TYPE_NORMAL, ""))
        }
        dirty = true
        adapter.notifyDataSetChanged()
        updateCount()
        listener?.onContentChanged()
    }

    // ------------------------------------------------------------ save chain

    fun syncFromViews() {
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
            NoteParagraph.serialize(paragraphs)
        }
    }

    fun saveNow() {
        syncFromViews()
        if (!dirty || noteId <= 0) return
        val (detail, rtf) = serializeContent()
        worker.execute {
            NotesRepository.updateNoteContent(context, noteId, detail, rtf, formattingMode)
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
        override fun getCount() = paragraphs.size
        override fun getItem(position: Int) = paragraphs[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(position: Int) = if (paragraphs[position].isImage) 1 else 0

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val p = paragraphs[position]
            val row = (convertView as? ParagraphRow) ?: ParagraphRow(context)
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
        row.onTodoToggle = { checked ->
            paragraphs[position].checked = checked
            dirty = true
            adapter.notifyDataSetChanged()
        }
        row.onDeleteImage = {
            paragraphs.removeAt(position)
            dirty = true
            adapter.notifyDataSetChanged()
            updateCount()
        }
        row.onOpenImage = {
            val names = paragraphs.mapNotNull { if (it.isImage) it.image?.name else null }
            val describes = paragraphs.mapNotNull { if (it.isImage) it.image?.describe else null }
            val tapped = paragraphs[position].image?.name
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
