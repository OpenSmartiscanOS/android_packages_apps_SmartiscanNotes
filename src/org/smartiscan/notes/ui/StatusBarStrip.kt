/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * A11 ActionBarBindStatusBar semantics (StatusBarActivity): the brown title
 * material is paired with the separate status_bar_bg strip. Windows already
 * lay out in screen on A16 edge-to-edge, so the only missing piece is a
 * strip view on top of the decor view, sized to the status bar height and
 * painted with that status-bar resource; icons switch to light glyphs.
 * Controlled by Settings.Secure smartiscan_notes_immersive_statusbar
 * (default 1); setting 0 restores the A16-native look.
 */
package org.smartiscan.notes.ui

import android.app.Activity
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout

object StatusBarStrip {

    private const val TAG_STRIP = "smartiscan_status_bar_strip"
    const val FALLBACK_BROWN = 0xFF796354.toInt()

    fun install(activity: Activity) {
        if (android.provider.Settings.Secure.getInt(
                activity.contentResolver, "smartiscan_notes_immersive_statusbar", 1) != 1) return
        activity.window.insetsController?.setSystemBarsAppearance(
            0, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS)
        val decor = activity.window.decorView as? ViewGroup ?: return
        var strip = decor.findViewWithTag<View>(TAG_STRIP)
        if (strip == null) {
            strip = View(activity).apply { tag = TAG_STRIP }
            decor.addView(strip, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, 0, Gravity.TOP))
        }
        strip.background = Theme.drawable(activity, "app.notes.bg.statusbar")
            ?: ColorDrawable(FALLBACK_BROWN)
        decor.post {
            val h = decor.rootWindowInsets?.getInsets(WindowInsets.Type.systemBars())?.top ?: run {
                val id = activity.resources.getIdentifier("status_bar_height", "dimen", "android")
                if (id > 0) activity.resources.getDimensionPixelSize(id) else 0
            }
            if (h > 0) {
                val lp = strip.layoutParams as FrameLayout.LayoutParams
                if (lp.height != h) {
                    lp.height = h
                    strip.layoutParams = lp
                }
            }
        }
    }

    fun refresh(activity: Activity) {
        val decor = activity.window.decorView as? ViewGroup ?: return
        val strip = decor.findViewWithTag<View>(TAG_STRIP) ?: return
        strip.background = Theme.drawable(activity, "app.notes.bg.statusbar")
            ?: ColorDrawable(FALLBACK_BROWN)
    }
}
