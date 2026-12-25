/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Pull-down sync refresh header (A11 SyncRefreshView, pull_refresh_anim 70 frames).
 * User decision 2026-12-24: full animation and copy interaction implemented, but
 * the refresh trigger is a no-op hook that merely re-queries the local list —
 * no cloud service. A future self-hosted sync plugs into the same hook.
 *
 * Behavior: pulling down at list top reveals the header; past the trigger
 * threshold releasing starts the frame animation + "正在同步…" for a fixed
 * short cycle, then "同步完成" and the header collapses.
 */
package org.smartiscan.notes.ui.list

import android.content.Context
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.smartiscan.sdk.theme.ThemeManager
import org.smartiscan.ui.Design

class PullRefreshHeader(context: Context) : FrameLayout(context) {

    private val image = ImageView(context)
    private val label = TextView(context)
    private var pullText = "下拉即可同步"
    private var frames: List<Drawable> = emptyList()
    private var frameIndex = 0
    private var animating = false
    private val handler = Handler(Looper.getMainLooper())

    var onRefresh: (() -> Unit)? = null

    private val tick = object : Runnable {
        override fun run() {
            if (!animating || frames.isEmpty()) return
            frameIndex = (frameIndex + 1) % frames.size
            image.setImageDrawable(frames[frameIndex])
            handler.postDelayed(this, 33) // ~30fps like the A11 frame cadence
        }
    }

    init {
        label.apply {
            textSize = 15f
            setTextColor(0xff9a7f6b.toInt())
            gravity = Gravity.CENTER_VERTICAL
            alpha = 0f
        }
        // A11 pull_to_refresh_head: horizontal row, icon + text 10dp apart,
        // both start at alpha 0 and fade in with the pull
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(image, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(label, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = Design.px(context, 25f) })
        }
        addView(row, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER))
        applyTheme()
    }

    fun applyTheme() {
        frames = ThemeManager.from(context).getFrames("app.notes.refresh.frames")
        if (frames.isNotEmpty()) image.setImageDrawable(frames[0])
    }

    fun height(): Int = Design.px(context, 200f) // pull_sync_header_height 80dp

    /** idle drag position: show frame proportional to pull distance. */
    fun onPull(fraction: Float) {
        if (animating) return
        val f = fraction.coerceIn(0f, 1f)
        image.alpha = f
        label.alpha = f
        if (f < 1f) label.text = pullText
        if (frames.isNotEmpty()) {
            val idx = (f * (frames.size - 1)).toInt()
            image.setImageDrawable(frames[idx])
        }
    }

    fun startRefreshing() {
        animating = true
        label.alpha = 1f
        image.alpha = 1f
        label.text = "正在同步…"
        handler.removeCallbacks(tick)
        handler.post(tick)
        onRefresh?.invoke()
        // no-op hook: finish after a fixed short cycle regardless of cloud state
        handler.postDelayed({ finishRefreshing() }, 1200)
    }

    private fun finishRefreshing() {
        animating = false
        handler.removeCallbacks(tick)
        label.text = "同步完成"
    }

    fun reset() {
        animating = false
        handler.removeCallbacks(tick)
        label.text = pullText
        label.alpha = 0f
        image.alpha = 0f
        if (frames.isNotEmpty()) image.setImageDrawable(frames[0])
    }

    fun isRefreshing() = animating
}
