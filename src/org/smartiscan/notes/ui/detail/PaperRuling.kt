/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.smartiscan.notes.ui.detail

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable

internal fun paperTileTop(previousRowHeight: Int, pitch: Int): Int {
    require(previousRowHeight >= 0 && pitch > 0)
    return -(previousRowHeight % pitch)
}

/** Draws the theme's paper strip at its native vertical pitch across a whole row. */
internal class PaperRuling(private val strip: Drawable) : Drawable() {
    private val pitch = strip.intrinsicHeight
    private val clip = Rect()
    private var tileTop = 0

    fun continueAfter(rowHeight: Int) {
        val next = paperTileTop(rowHeight, pitch)
        if (next != tileTop) {
            tileTop = next
            invalidateSelf()
        }
    }

    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        val save = canvas.save()
        // In a ListView a tall footer may be mostly offscreen. Draw only its visible strips.
        if (!canvas.clipRect(bounds) || !canvas.getClipBounds(clip)) {
            canvas.restoreToCount(save)
            return
        }
        val origin = bounds.top + tileTop
        var y = origin + ((clip.top - origin) / pitch) * pitch
        while (y < clip.bottom) {
            strip.setBounds(bounds.left, y, bounds.right, y + pitch)
            strip.draw(canvas)
            y += pitch
        }
        canvas.restoreToCount(save)
    }

    override fun setAlpha(alpha: Int) {
        strip.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        strip.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

internal fun Drawable.withPaperRuling(): Drawable =
    if (intrinsicHeight > 0) PaperRuling(this) else this
