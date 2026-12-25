/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Image preview (A11 DetailImagePreviewActivity): full-screen black pager over
 * the note's images with a page indicator. A11 uses androidx ViewPager which is
 * unavailable here — SnapPager is a minimal horizontal pager (fling + snap)
 * sufficient for the note-image use.
 */
package org.smartiscan.notes.ui.detail

import android.app.Activity
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import org.smartiscan.notes.image.NoteImageStore
import org.smartiscan.notes.ui.Theme

class ImagePreviewActivity : Activity() {

    companion object {
        const val EXTRA_NAMES = "image_names"
        const val EXTRA_DESCRIBES = "image_describes"
        const val EXTRA_INDEX = "current_index"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val names = intent.getStringArrayListExtra(EXTRA_NAMES) ?: run { finish(); return }
        val describes = intent.getStringArrayListExtra(EXTRA_DESCRIBES) ?: arrayListOf()
        val startIndex = intent.getIntExtra(EXTRA_INDEX, 0)
        if (names.isEmpty()) { finish(); return }

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val pager = SnapPager(this)
        for (i in names.indices) {
            val page = FrameLayout(this)
            val iv = ImageView(this).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                val f = File(NoteImageStore.attachDir(this@ImagePreviewActivity), names[i])
                if (f.exists()) {
                    val opts = BitmapFactory.Options().apply {
                        inJustDecodeBounds = true
                        BitmapFactory.decodeFile(f.absolutePath, this)
                        inSampleSize = 1
                        val maxDim = 1600
                        while (outWidth / inSampleSize > maxDim || outHeight / inSampleSize > maxDim) {
                            inSampleSize *= 2
                        }
                        inJustDecodeBounds = false
                    }
                    setImageBitmap(BitmapFactory.decodeFile(f.absolutePath, opts))
                }
            }
            page.addView(iv, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            val des = describes.getOrNull(i)
            if (!des.isNullOrEmpty()) {
                val tv = TextView(this).apply {
                    text = des
                    setTextColor(Color.WHITE)
                    textSize = 14f
                    gravity = Gravity.CENTER
                    setPadding(60, 20, 60, 60)
                }
                page.addView(tv, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM))
            }
            page.setOnClickListener { finish() }
            pager.addView(page)
        }
        root.addView(pager)

        val indicator = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 15f
            gravity = Gravity.CENTER
        }
        root.addView(indicator, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = 30 })

        fun updateIndicator() {
            indicator.text = "${pager.currentPage + 1}/${names.size}"
            indicator.visibility = if (names.size > 1) View.VISIBLE else View.GONE
        }
        pager.onPageChanged = { updateIndicator() }
        pager.currentPage = startIndex.coerceIn(0, names.size - 1)
        updateIndicator()

        setContentView(root)
    }
}

/** minimal horizontal pager: child pages fill the view, swipe flings with snap. */
class SnapPager(context: android.content.Context) : ViewGroup(context) {

    var currentPage = 0
        set(v) {
            field = v.coerceIn(0, (childCount - 1).coerceAtLeast(0))
            scrollTo(field * width, 0)
        }
    var onPageChanged: (() -> Unit)? = null

    private var downX = 0f
    private var startScrollX = 0
    private var dragging = false

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        for (i in 0 until childCount) {
            getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        }
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            getChildAt(i).layout(i * width, 0, (i + 1) * width, height)
        }
    }

    override fun onInterceptTouchEvent(ev: android.view.MotionEvent): Boolean {
        return ev.actionMasked == android.view.MotionEvent.ACTION_MOVE
    }

    override fun onTouchEvent(ev: android.view.MotionEvent): Boolean {
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                startScrollX = scrollX
                dragging = true
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                if (dragging) {
                    val target = (startScrollX - (ev.x - downX)).toInt()
                    scrollTo(target.coerceIn(0, (childCount - 1).coerceAtLeast(0) * width), 0)
                }
            }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    dragging = false
                    val page = ((scrollX + width / 2) / width).coerceIn(0, childCount - 1)
                    snapTo(page)
                }
            }
        }
        return true
    }

    private fun snapTo(page: Int) {
        val target = page * width
        if (scrollX == target) {
            if (page != currentPage) {
                currentPage = page
                onPageChanged?.invoke()
            }
            return
        }
        val start = scrollX
        val delta = target - start
        val anim = android.animation.ValueAnimator.ofInt(0, delta).apply {
            duration = 180
            addUpdateListener { scrollTo(start + it.animatedValue as Int, 0) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (page != currentPage) {
                        currentPage = page
                        onPageChanged?.invoke()
                    }
                }
            })
        }
        anim.start()
    }
}
