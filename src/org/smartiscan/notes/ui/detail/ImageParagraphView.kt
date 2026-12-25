/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Image paragraph (A11 detail_note_item_image.xml): white-framed picture inside
 * detail_note_image_bg, a describe row below the picture (max 2 lines, 15sp),
 * and — in edit mode only — the umbrella operator strip: delete / edit-describe /
 * edit-image at the left, drag handle at the right. Browse mode hides the strip
 * and tapping opens the fullscreen image viewer (stage 3c scope).
 */
package org.smartiscan.notes.ui.detail

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RelativeLayout
import java.io.File
import org.smartiscan.notes.image.NoteImageStore
import org.smartiscan.notes.model.ImageTag
import org.smartiscan.notes.ui.Dimen
import org.smartiscan.notes.ui.Theme
import org.smartiscan.ui.Design

class ImageParagraphView(context: Context) : RelativeLayout(context) {

    private val frame: RelativeLayout
    private val image: ImageView
    private val describe: EditText
    private val operators: RelativeLayout
    private val deleteBtn: ImageView
    private val editDesBtn: ImageView
    private val editImgBtn: ImageView
    private val dragBtn: ImageView

    var onDeleteImage: (() -> Unit)? = null
    var onEditImage: (() -> Unit)? = null
    var onOpenImage: (() -> Unit)? = null
    var onDragHandleTouch: ((android.view.MotionEvent) -> Boolean)? = null
    var onDescribeChanged: ((String) -> Unit)? = null

    init {
        frame = RelativeLayout(context).apply {
            background = Theme.drawable(context, "app.notes.detail.image_bg")
        }
        image = ImageView(context).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_XY
            setBackgroundColor(Color.WHITE)
        }
        describe = EditText(context).apply {
            textSize = 15f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            maxLines = 2
            background = null
            hint = "图片描述"
            setHintTextColor(0x26000000)
            setTextColor(Color.rgb(0x6e, 0x48, 0x2f))
            visibility = GONE
        }
        val wrapper = FrameLayout(context)
        wrapper.addView(image, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        wrapper.id = generateViewId()
        frame.addView(wrapper, RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.MATCH_PARENT, RelativeLayout.LayoutParams.WRAP_CONTENT))
        frame.addView(describe, RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.MATCH_PARENT, RelativeLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            addRule(BELOW, wrapper.id)
            marginStart = Design.px(context, 12.5f)
            marginEnd = Design.px(context, 12.5f)
            topMargin = Design.px(context, 15f) // detail_notes_des_top 6dp
        })
        frame.id = generateViewId()
        addView(frame, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        operators = RelativeLayout(context).apply {
            setPadding(Design.px(context, 100f), Design.px(context, 15f), Design.px(context, 15f), 0)
            visibility = GONE
        }
        deleteBtn = ImageView(context).apply { id = generateViewId() }
        editDesBtn = ImageView(context).apply { id = generateViewId() }
        editImgBtn = ImageView(context).apply { id = generateViewId() }
        dragBtn = ImageView(context).apply { id = generateViewId() }
        operators.addView(deleteBtn, RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.WRAP_CONTENT, RelativeLayout.LayoutParams.WRAP_CONTENT
        ).apply { addRule(ALIGN_PARENT_LEFT); addRule(ALIGN_PARENT_TOP) })
        operators.addView(editDesBtn, RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.WRAP_CONTENT, RelativeLayout.LayoutParams.WRAP_CONTENT
        ).apply { addRule(RIGHT_OF, deleteBtn.id); marginStart = Design.px(context, -28.75f) })
        operators.addView(editImgBtn, RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.WRAP_CONTENT, RelativeLayout.LayoutParams.WRAP_CONTENT
        ).apply { addRule(RIGHT_OF, editDesBtn.id); marginStart = Design.px(context, -28.75f) })
        operators.addView(dragBtn, RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.WRAP_CONTENT, RelativeLayout.LayoutParams.WRAP_CONTENT
        ).apply { addRule(ALIGN_PARENT_RIGHT); addRule(ALIGN_PARENT_TOP) })
        addView(operators, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        applyTheme()

        dragBtn.setOnTouchListener { _, ev -> onDragHandleTouch?.invoke(ev) == true }
        deleteBtn.setOnClickListener { onDeleteImage?.invoke() }
        editImgBtn.setOnClickListener { onEditImage?.invoke() }
        editDesBtn.setOnClickListener {
            describe.visibility = VISIBLE
            describe.requestFocus()
        }
        image.setOnClickListener { if (!inEditMode) onOpenImage?.invoke() }
        describe.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) onDescribeChanged?.invoke(describe.text.toString())
        }
    }

    fun applyTheme() {
        deleteBtn.setImageDrawable(Theme.drawable(context, "app.notes.detail.image_btn_delete"))
        editDesBtn.setImageDrawable(Theme.drawable(context, "app.notes.detail.image_btn_edit_des"))
        editImgBtn.setImageDrawable(Theme.drawable(context, "app.notes.detail.image_btn_edit_img"))
        dragBtn.setImageDrawable(Theme.drawable(context, "app.notes.detail.image_move"))
    }

    private var inEditMode = false

    fun bind(tag: ImageTag.Parsed, editMode: Boolean) {
        inEditMode = editMode
        operators.visibility = if (editMode) VISIBLE else GONE
        val file = File(NoteImageStore.attachDir(context), tag.name)
        if (file.exists()) {
            val opts = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
                BitmapFactory.decodeFile(file.absolutePath, this)
                inSampleSize = 1
                while (outWidth / inSampleSize > 2048) inSampleSize *= 2
                inJustDecodeBounds = false
            }
            image.setImageBitmap(BitmapFactory.decodeFile(file.absolutePath, opts))
        } else {
            image.setImageDrawable(Theme.drawable(context, "app.notes.detail.image_indicator"))
        }
        if (tag.describe.isNotEmpty()) {
            describe.setText(tag.describe)
            describe.visibility = VISIBLE
        } else {
            describe.visibility = if (editMode && describe.hasFocus()) VISIBLE else GONE
        }
    }

    fun describeText(): String = describe.text.toString()
}
