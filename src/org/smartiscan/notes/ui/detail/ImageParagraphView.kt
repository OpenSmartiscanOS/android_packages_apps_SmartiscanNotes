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
import org.smartiscan.ui.Fonts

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
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, Dimen.IMAGE_DESCRIBE_TEXT_SIZE))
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
            setPadding(Design.px(context, 100f), Design.px(context, 50f), Design.px(context, 15f), 0)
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
            showOperators(false)
            describe.requestFocus()
            describe.post { describe.windowInsetsController?.show(android.view.WindowInsets.Type.ime()) }
        }
        image.setOnClickListener {
            if (inEditMode) showOperators(operators.visibility != VISIBLE) else onOpenImage?.invoke()
        }
        describe.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) { onDescribeChanged?.invoke(s.toString()) }
        })
    }

    fun applyTheme() {
        describe.typeface = Fonts.typeface(context, Fonts.WEIGHT_REGULAR)
        deleteBtn.setImageDrawable(org.smartiscan.notes.ui.NotesActionBar.iconOrFallback(context, "app.notes.detail.image_btn_delete", "−"))
        editDesBtn.setImageDrawable(org.smartiscan.notes.ui.NotesActionBar.iconOrFallback(context, "app.notes.detail.image_btn_edit_des", "✎"))
        editImgBtn.setImageDrawable(org.smartiscan.notes.ui.NotesActionBar.iconOrFallback(context, "app.notes.detail.image_btn_edit_img", "▦"))
        dragBtn.setImageDrawable(org.smartiscan.notes.ui.NotesActionBar.iconOrFallback(context, "app.notes.detail.image_move", "↕"))
    }

    private companion object {
        val decoder = java.util.concurrent.Executors.newSingleThreadExecutor()
    }

    fun showOperators(show: Boolean) {
        operators.visibility = if (show) VISIBLE else GONE
        image.setRenderEffect(if (show) android.graphics.RenderEffect.createBlurEffect(
            Design.pxF(context, 40f), Design.pxF(context, 40f), android.graphics.Shader.TileMode.CLAMP
        ) else null)
        for ((index, v) in listOf(deleteBtn, editDesBtn, editImgBtn).withIndex()) {
            v.clearAnimation()
            if (!show) continue
            fun scale(from: Float, to: Float) = android.view.animation.ScaleAnimation(
                from, to, from, to, 1, 0.5f, 1, 0.5f).apply { duration = 100L }
            val anim = android.view.animation.AnimationSet(false)
            anim.addAnimation(scale(0.3f, 1.3f).apply { interpolator = android.view.animation.AccelerateInterpolator() })
            anim.addAnimation(android.view.animation.AlphaAnimation(0f, 1f).apply { startOffset = 50; duration = 100 })
            anim.addAnimation(scale(1f, 1f / 1.3f).apply {
                startOffset = 100; interpolator = android.view.animation.DecelerateInterpolator()
            })
            anim.startOffset = 30L * index
            v.startAnimation(anim)
        }
    }

    private var inEditMode = false

    fun bind(tag: ImageTag.Parsed, editMode: Boolean) {
        inEditMode = editMode
        showOperators(false)
        applyTheme()
        val file = NoteImageStore.fileFor(context, tag.name)
        frame.background = Theme.drawable(context, "app.notes.detail.image_bg")
        frame.setPadding(Design.px(context, 102f), Design.px(context, 53f),
            Design.px(context, 85f), Design.px(context, 78f))
        val width = Design.px(context, 907f)
        if (tag.width > 0 && tag.height > 0) {
            image.layoutParams = image.layoutParams.apply {
                height = (width.toLong() * tag.height / tag.width).coerceIn(1L, 4096L).toInt()
            }
        }
        val token = Any()
        image.tag = token
        image.setImageDrawable(Theme.drawable(context, "app.notes.detail.image_indicator"))
        if (file != null) decoder.execute {
            val opts = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
                BitmapFactory.decodeFile(file.absolutePath, this)
                inSampleSize = NoteImageStore.computeSampleSize(outWidth, outHeight, 2048)
                inJustDecodeBounds = false
            }
            val bmp = BitmapFactory.decodeFile(file.absolutePath, opts)
            image.post { if (image.tag === token && bmp != null) image.setImageBitmap(bmp) }
        }
        onDescribeChanged = null
        describe.isFocusableInTouchMode = editMode
        describe.isFocusable = editMode
        describe.setText(tag.describe)
        if (tag.describe.isNotEmpty()) {
            describe.visibility = VISIBLE
        } else {
            describe.visibility = if (editMode && describe.hasFocus()) VISIBLE else GONE
        }
    }

    fun describeText(): String = describe.text.toString()
}
