/*
 * A11 ActionBarBindStatusBar semantics (StatusBarActivity): the brown title
 * material visually continues through the status bar area. Windows already
 * lay out in screen on A16 edge-to-edge, so the only missing piece is a
 * strip view on top of the decor view, sized to the status bar height and
 * painted with the titlebar material; icons switch to light glyphs.
 * Controlled by Settings.Secure smartiscan_notes_immersive_statusbar
 * (default 1); setting 0 restores the A16-native look.
 */
package org.smartiscan.notes.ui

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout

object StatusBarStrip {

    private const val TAG_STRIP = "smartiscan_status_bar_strip"

    fun install(activity: Activity) {
        if (android.provider.Settings.Secure.getInt(
                activity.contentResolver, "smartiscan_notes_immersive_statusbar", 1) != 1) return
        activity.window.insetsController?.setSystemBarsAppearance(
            0, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS)
        val decor = activity.window.decorView as? ViewGroup ?: return
        if (decor.findViewWithTag<View>(TAG_STRIP) != null) return
        val strip = View(activity).apply {
            tag = TAG_STRIP
            // the reference device shows one seamless brown from y0 through the
            // action bar bottom — the strip must use the same titlebar material
            // (the decompiled status_bar_bg bitmap is measurably darker and does
            // not match what the A11 screen actually shows)
            background = Theme.tiled(activity, "app.notes.titlebar.bg")
        }
        decor.addView(strip, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, 0, android.view.Gravity.TOP))
        decor.post {
            val h = decor.rootWindowInsets?.getInsets(WindowInsets.Type.systemBars())?.top ?: run {
                val id = activity.resources.getIdentifier("status_bar_height", "dimen", "android")
                if (id > 0) activity.resources.getDimensionPixelSize(id) else 0
            }
            if (h > 0) {
                val lp = strip.layoutParams as FrameLayout.LayoutParams
                lp.height = h
                strip.layoutParams = lp
            }
        }
    }
}
