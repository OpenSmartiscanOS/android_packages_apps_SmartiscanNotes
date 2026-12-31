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
import android.widget.TextView
import org.smartiscan.notes.image.NoteImageStore
import org.smartiscan.ui.Design
import android.view.MotionEvent
import android.view.GestureDetector
import android.view.ScaleGestureDetector

class ImagePreviewActivity : Activity() {

    companion object {
        const val EXTRA_NAMES = "image_names"
        const val EXTRA_DESCRIBES = "image_describes"
        const val EXTRA_INDEX = "current_index"
    }

    private lateinit var pager: SnapPager

    override fun onSaveInstanceState(outState: Bundle) {
        if (::pager.isInitialized) outState.putInt(EXTRA_INDEX, pager.currentPage)
        super.onSaveInstanceState(outState)
    }

    private val decoder = java.util.concurrent.Executors.newSingleThreadExecutor()
    override fun onDestroy() {
        decoder.shutdownNow()
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val names = intent.getStringArrayListExtra(EXTRA_NAMES) ?: run { finish(); return }
        val describes = intent.getStringArrayListExtra(EXTRA_DESCRIBES) ?: arrayListOf()
        val startIndex = savedInstanceState?.getInt(EXTRA_INDEX) ?: intent.getIntExtra(EXTRA_INDEX, 0)
        if (names.isEmpty()) { finish(); return }

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        pager = SnapPager(this)
        val photos = ArrayList<NotePhoto>()
        for (i in names.indices) {
            val page = FrameLayout(this)
            val iv = NotePhoto(this) { finish() }
            photos.add(iv)
            page.addView(iv, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            val des = describes.getOrNull(i)
            if (!des.isNullOrEmpty()) {
                val tv = TextView(this).apply {
                    text = des
                    setTextColor(Color.WHITE)
                    setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, 35f))
                    gravity = Gravity.CENTER
                    val side = Design.px(context, 60f)
                    setPadding(side, Design.px(context, 20f), side, Design.px(context, 150f))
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
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, 37.5f))
            gravity = Gravity.CENTER
        }
        root.addView(indicator, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = Design.px(this@ImagePreviewActivity, 90f) })

        fun updateIndicator() {
            // Keep at most the visible page and its two neighbours decoded.
            for ((index, photo) in photos.withIndex()) {
                if (index != pager.currentPage) photo.resetZoom()
                if (kotlin.math.abs(index - pager.currentPage) > 1) {
                    photo.tag = null
                    photo.setImageDrawable(null)
                    continue
                }
                if (photo.tag != null) continue
                val token = Any()
                photo.tag = token
                decoder.execute {
                    val file = NoteImageStore.fileFor(this, names[index]) ?: return@execute
                    val opts = BitmapFactory.Options().apply {
                        inJustDecodeBounds = true
                        BitmapFactory.decodeFile(file.absolutePath, this)
                        inSampleSize = NoteImageStore.computeSampleSize(outWidth, outHeight, 1600)
                        inJustDecodeBounds = false
                    }
                    val image = BitmapFactory.decodeFile(file.absolutePath, opts)
                    runOnUiThread { if (!isDestroyed && photo.tag === token) photo.setImageBitmap(image) }
                }
            }
            indicator.text = "${pager.currentPage + 1}/${names.size}"
            indicator.visibility = if (names.size > 1) View.VISIBLE else View.GONE
        }
        pager.onPageChanged = { updateIndicator() }
        pager.currentPage = startIndex.coerceIn(0, names.size - 1)
        updateIndicator()

        setContentView(root)
    }
}

private class NotePhoto(context: android.content.Context, close: () -> Unit) : ImageView(context) {
    init {
        scaleType = ScaleType.FIT_CENTER
        setOnClickListener { close() }
    }

    fun resetZoom() {
        scaleX = 1f
        scaleY = 1f
        translationX = 0f
        translationY = 0f
    }

    private fun pan(dx: Float, dy: Float) {
        val maxX = (scaleX - 1f) * width / 2f
        val maxY = (scaleY - 1f) * height / 2f
        translationX = (translationX + dx).coerceIn(-maxX, maxX)
        translationY = (translationY + dy).coerceIn(-maxY, maxY)
    }

    private fun zoom(factor: Float, x: Float, y: Float) {
        val old = scaleX
        scaleX = (old * factor).coerceIn(1f, 5f)
        scaleY = scaleX
        pan((1f - scaleX / old) * (x - pivotX) * old, (1f - scaleY / old) * (y - pivotY) * old)
    }

    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            zoom(detector.scaleFactor, detector.focusX, detector.focusY)
            return true
        }
    })
    private val taps = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapConfirmed(e: MotionEvent) = performClick()
        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (scaleX > 1f) resetZoom() else zoom(2f, e.x, e.y)
            return true
        }
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
            if (scaleX > 1f && !pinch.isInProgress) pan(-distanceX * scaleX, -distanceY * scaleY)
            return true
        }
    })

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.pointerCount > 1 || scaleX > 1f) parent.requestDisallowInterceptTouchEvent(true)
        pinch.onTouchEvent(event)
        taps.onTouchEvent(event)
        return true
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
        if (changed) scrollTo(currentPage * width, 0)
        for (i in 0 until childCount) {
            getChildAt(i).layout(i * width, 0, (i + 1) * width, height)
        }
    }

    override fun onInterceptTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            downX = ev.x
            startScrollX = scrollX
            dragging = false
        }
        if (ev.actionMasked == MotionEvent.ACTION_MOVE && ev.pointerCount == 1 &&
            kotlin.math.abs(ev.x - downX) > android.view.ViewConfiguration.get(context).scaledTouchSlop) {
            dragging = true
            return true
        }
        return false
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
