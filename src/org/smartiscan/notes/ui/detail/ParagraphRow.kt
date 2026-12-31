/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * One row of the paragraph list: hosts a TextParagraphView (with the todo
 * checkbox at the left for todo paragraphs) or an ImageParagraphView. Paper
 * row background mixed_view_item_bg. Enter/DEL key interception follows
 * RichEditTextView: DEL at position 0 merges with the previous paragraph,
 * enter splits at the cursor.
 */
package org.smartiscan.notes.ui.detail

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.widget.CheckBox
import android.widget.RelativeLayout
import org.smartiscan.notes.model.NoteParagraph
import org.smartiscan.notes.model.RtfStyle
import org.smartiscan.notes.ui.Dimen
import org.smartiscan.notes.ui.Theme
import org.smartiscan.ui.Design

class ParagraphRow(context: Context) : RelativeLayout(context) {

    var textView: TextParagraphView? = null
        private set
    private var imageView: ImageParagraphView? = null
    private var currentIsImage = false

    var onTextChanged: (() -> Unit)? = null
    var onEnterKey: (() -> Unit)? = null
    var onDelAtStart: (() -> Unit)? = null
    var onRequestEdit: (() -> Unit)? = null
    var onTodoToggle: ((Boolean) -> Unit)? = null
    var onDeleteImage: (() -> Unit)? = null
    var onEditImage: (() -> Unit)? = null
    var onOpenImage: (() -> Unit)? = null
    var onImageDragTouch: ((android.view.MotionEvent) -> Boolean)? = null
    var onConvertToList: (() -> Unit)? = null
    var onSelChanged: ((Int, Int) -> Unit)? = null
    var markdownMode = false
    var plainMode = false
    var allowToggle = true

    init {
        background = Theme.drawable(context, "app.notes.detail.item_bg")
    }

    private var bound: NoteParagraph? = null
    private val watcher = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) {
            if (!binding) {
                bound?.let { syncTo(it) }
                onTextChanged?.invoke()
            }
        }
    }
    private var binding = false

    fun bind(p: NoteParagraph, editMode: Boolean) {
        alpha = 1f
        binding = true
        bound = p
        setPadding(0, 0, 0, 0)
        background = Theme.drawable(context, "app.notes.detail.item_bg")
        setPadding(0, 0, 0, 0)
        minimumHeight = Design.px(context, 107f)
        removeAllViews()
        if (p.isImage) {
            currentIsImage = true
            textView = null
            val iv = imageView ?: ImageParagraphView(context).also { imageView = it }
            val img = p.image
            if (img == null) {
                // defense in depth: a null image must never crash the row (parse already
                // degrades malformed tags to text, this only guards future regressions)
                binding = false
                return
            }
            iv.bind(img, editMode)
            iv.onDeleteImage = { onDeleteImage?.invoke() }
            iv.onEditImage = { onEditImage?.invoke() }
            iv.onOpenImage = { onOpenImage?.invoke() }
            iv.onDragHandleTouch = { ev -> onImageDragTouch?.invoke(ev) == true }
            iv.onDescribeChanged = { desc ->
                p.image = p.image?.copy(describe = desc)
                onTextChanged?.invoke()
            }
            addView(iv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        } else {
            currentIsImage = false
            imageView = null
            val tv = textView ?: TextParagraphView(context).also {
                textView = it
                it.onSelectionChanged = { a, b -> onSelChanged?.invoke(a, b) }
                it.addTextChangedListener(watcher)
                it.setOnKeyListener { _, keyCode, event ->
                    if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                    when (keyCode) {
                        KeyEvent.KEYCODE_ENTER -> {
                            if (plainMode) return@setOnKeyListener false
                            if (markdownMode) {
                                // markdown: newline stays inside the editor; smart
                                // continuation may consume it (A11 EditKeyProcessor)
                                if (it.selectionStart == it.selectionEnd && it.selectionStart >= 0) {
                                    org.smartiscan.notes.model.MarkdownKeys.processEnter(it, it.selectionStart)
                                } else false
                            } else {
                                onEnterKey?.invoke()
                                true
                            }
                        }
                        KeyEvent.KEYCODE_SPACE -> {
                            // RTF mode: "-" + space at line start converts the
                            // paragraph to a list (A11 processSpaceKey)
                            if (!plainMode && !markdownMode && it.selectionStart == it.selectionEnd) {
                                val txt = it.text?.toString() ?: ""
                                val beforeCursor = txt.substring(0, it.selectionStart.coerceIn(0, txt.length))
                                if (beforeCursor == "-") {
                                    it.post {
                                        val sel = it.selectionStart
                                        if (sel > 0) it.text?.delete(sel - 1, sel)
                                        onConvertToList?.invoke()
                                    }
                                    true
                                } else false
                            } else false
                        }
                        KeyEvent.KEYCODE_DEL -> {
                            val start = it.selectionStart
                            if (start == 0 && it.selectionEnd == 0) {
                                onDelAtStart?.invoke()
                                true
                            } else false
                        }
                        else -> false
                    }
                }
            }
            // A11 focus model: in browse mode the text is NOT focusable — the tap
            // belongs to the row and routes into enterEdit; in edit mode it becomes
            // a real editable field. (An always-focusable EditText swallows the tap
            // for cursor placement and the click listener never fires.)
            tv.isFocusable = editMode
            tv.isFocusableInTouchMode = editMode
            tv.isCursorVisible = editMode
            tv.bind(p)
            if (p.type == RtfStyle.TYPE_TODO) {
                val cb = CheckBox(context)
                cb.setOnCheckedChangeListener(null)
                cb.isChecked = p.checked
                cb.isEnabled = editMode || allowToggle
                cb.setOnCheckedChangeListener { _, checked -> onTodoToggle?.invoke(checked) }
                cb.id = generateViewId()
                val cbSize = Design.px(context, 71.675f) // rtf_checkbox_size 28.67dp
                addView(cb, LayoutParams(cbSize, cbSize).apply {
                    marginStart = Design.px(context, 82f) // -7px parent inset, A11 list_rtf_view checkbox left
                    topMargin = Design.px(context, 17f)
                })
                tv.id = generateViewId()
                addView(tv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    addRule(RIGHT_OF, cb.id)
                })
                // checkbox draws via theme if available
                val icon = Theme.drawable(context, if (p.checked) "app.notes.quickbar.ic_gtasks_light"
                    else "app.notes.quickbar.ic_gtasks")
                if (icon != null) {
                    cb.buttonDrawable = null
                    cb.background = icon
                }
            } else {
                addView(tv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            }
            // tap in browse mode enters editing (A11: click content -> edit mode)
            if (!editMode) {
                tv.setOnClickListener { onRequestEdit?.invoke() }
            } else {
                tv.setOnClickListener(null)
            }
        }
        binding = false
    }

    fun showImageControls() { imageView?.showOperators(true) }

    fun syncTo(p: NoteParagraph) {
        if (bound !== p || binding) return // a pending layout may have shifted this row
        if (!p.isImage) {
            textView?.let { tv ->
                p.text = tv.text.toString()
                // bold ranges derive from the live spans — they shift automatically
                // as the user types, so the spans are the source of truth (A11 uses
                // real StyleSpans in the editable for the same reason)
                val spans = tv.text?.getSpans(0, tv.text.length, android.text.style.StyleSpan::class.java)
                if (spans != null) {
                    p.bold.clear()
                    for (span in spans) {
                        if (span.style != android.graphics.Typeface.BOLD) continue
                        val st = tv.text.getSpanStart(span)
                        val en = tv.text.getSpanEnd(span)
                        if (st in 0 until en) p.bold.add(org.smartiscan.notes.model.RtfStyle.NoteRange(st, en - st))
                    }
                    p.bold.sortBy { it.start }
                }
            }
        } else {
            imageView?.let { iv ->
                p.image = p.image?.copy(describe = iv.describeText())
            }
        }
    }
}
