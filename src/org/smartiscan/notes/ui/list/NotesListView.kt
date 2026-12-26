/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * NotesListView (A11 v2 list): ListView with horizontal slide-to-delete.
 * A horizontal drag on a card moves the card layer left, revealing the underlay
 * operation strip; past half the strip width it snaps open, otherwise back.
 * Vertical scrolling wins the gesture once it dominates. Only one card stays
 * open at a time. Overscroll bounce, drag reorder and the refresh-header pull
 * are layered in later iterations (stage 3a scope: slide + tap-to-close).
 */
package org.smartiscan.notes.ui.list

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.ListView
import org.smartiscan.notes.ui.Dimen
import org.smartiscan.ui.Design
import kotlin.math.abs

class NotesListView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : ListView(context, attrs) {

    var onDragStart: ((Int, Float, Float) -> Boolean)? = null // position, rawX, rawY -> consumed
    var onDragMove: ((Float, Float) -> Unit)? = null
    var onDragEnd: (() -> Unit)? = null

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var dragMode = false
    private var downPosition = -1
    private val longPressCheck = Runnable {
        if (!dragMode && downPosition >= 0) {
            val cb = onDragStart
            if (cb != null && cb.invoke(downPosition, lastRawX, lastRawY)) {
                dragMode = true
                // cancel the child touch so cards don't keep the pressed state
                val cancel = MotionEvent.obtain(0, 0, MotionEvent.ACTION_CANCEL, lastRawX, lastRawY, 0)
                super.onTouchEvent(cancel)
                cancel.recycle()
            }
        }
    }
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var swipeView: NoteCardView? = null
    private var openView: NoteCardView? = null
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var swiping = false
    private var horizontal = false

    private fun snapWidth(v: NoteCardView?): Int = v?.revealWidth() ?: Design.px(context, 235f)

    // A11 list_item_delete_edge_extra=30 is a raw-px integer (not dp)
    private fun maxWidth(v: NoteCardView?): Int = snapWidth(v) + 30

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                lastX = ev.x
                lastRawX = ev.rawX
                lastRawY = ev.rawY
                swiping = false
                horizontal = false
                swipeView = itemAt(ev.x, ev.y)
                downPosition = pointToPosition(ev.x.toInt(), ev.y.toInt())
                removeCallbacks(longPressCheck)
                if (downPosition != INVALID_POSITION && onDragStart != null) {
                    postDelayed(longPressCheck, 500)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                lastRawX = ev.rawX
                lastRawY = ev.rawY
                                if (dragMode) return true // redirect the stream into onTouchEvent's drag branch
                lastX = ev.x
                val dx = ev.x - downX
                val dy = ev.y - downY
                if (!dragMode && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                    removeCallbacks(longPressCheck) // real movement — no long-press drag
                    downPosition = -1
                }
                if (!swiping && dx > touchSlop && abs(dx) > abs(dy) * 1.5f) {
                    swiping = true
                    horizontal = true
                }
                if (horizontal) return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPressCheck)
                downPosition = -1
            }
        }
        return super.onInterceptTouchEvent(ev)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val a = ev.actionMasked
        if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE || a == MotionEvent.ACTION_UP) {
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun itemAt(x: Float, y: Float): NoteCardView? {
        val pos = pointToPosition(x.toInt(), y.toInt())
        if (pos == INVALID_POSITION) return null
        val idx = pos - firstVisiblePosition
        if (idx < 0 || idx >= childCount) return null
        return getChildAt(idx) as? NoteCardView
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
                if (dragMode) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    onDragMove?.invoke(ev.rawX, ev.rawY)
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragMode = false
                    onDragEnd?.invoke()
                    return true
                }
            }
            return true
        }
        if (horizontal && swipeView != null) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    // A11: card slides RIGHT to reveal the left-side operations
                    // (left_btns_id). scrollX goes negative as the card shifts right.
                    // movement is incremental: full speed below the snap threshold,
                    // overflow velocity factor 0.2 beyond it; drag clamped at
                    // snapWidth + list_item_delete_edge_extra(30px raw).
                    val v = swipeView!!
                    val step = ev.x - lastX
                    lastX = ev.x
                    val cur = -v.scrollHandle.scrollX
                    val snap = snapWidth(v)
                    val factor = if (cur < snap) 1.0f else 0.2f
                    val next = (cur + step * factor).coerceIn(0f, maxWidth(v).toFloat())
                    applyShift(v, next)
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val v = swipeView!!
                    val shift = v.scrollHandle.scrollX
                    // A11 ensureScrollState: below threshold*scrollFactor(0.5) restore to 0,
                    // otherwise complete to the threshold itself (never the max value)
                    val snap = snapWidth(v)
                    val target = if (-shift > snap * 0.5f) -snap else 0
                    animateScrollX(v, target) {
                        v.setUnderlayVisible(target != 0)
                        if (target != 0) {
                            closeOthers(v)
                            openView = v
                        } else if (openView === v) {
                            openView = null
                        }
                    }
                    horizontal = false
                    swiping = false
                    swipeView = null
                    return true
                }
            }
        }
        // tapping another card closes the open one
        if (ev.actionMasked == MotionEvent.ACTION_DOWN && openView != null) {
            val hit = itemAt(ev.x, ev.y)
            if (hit !== openView) closeOpen()
        }
        return super.onTouchEvent(ev)
    }

    private fun applyShift(v: NoteCardView, dx: Float) {
        if (dx > 0f) v.setUnderlayVisible(true)
        v.scrollHandle.scrollX = (-dx).toInt()
    }

    private fun animateScrollX(v: NoteCardView, target: Int, end: () -> Unit) {
        val start = v.scrollHandle.scrollX
        if (start == target) { end(); return }
        val anim = android.animation.ValueAnimator.ofInt(start, target).apply {
            // A11 COMPLETE_SCROLL_DURATION 200 / RESTORE_SCROLL_DURATION 150
            duration = if (target != 0) 200 else 150
            interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener { v.scrollHandle.scrollX = it.animatedValue as Int }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { end() }
            })
        }
        anim.start()
    }

    private fun closeOthers(except: NoteCardView) {
        for (i in 0 until childCount) {
            val c = getChildAt(i) as? NoteCardView ?: continue
            if (c !== except && c.scrollHandle.scrollX != 0) {
                animateScrollX(c, 0) { c.setUnderlayVisible(false) }
            }
        }
    }

    fun closeOpen() {
        openView?.let { v ->
            animateScrollX(v, 0) { v.setUnderlayVisible(false) }
        }
        openView = null
    }

    init {
        divider = null
        selector = android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
        overScrollMode = OVER_SCROLL_ALWAYS
        isVerticalScrollBarEnabled = true
    }
}
