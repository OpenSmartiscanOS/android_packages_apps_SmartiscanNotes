/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Theme resource access helpers (same pattern as SmartiscanClock): generation-aware bitmap
 * cache, tiled page backgrounds, color lookup with the contract's fallback values.
 */
package org.smartiscan.notes.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import org.smartiscan.sdk.theme.ThemeManager
import org.smartiscan.ui.Design

object Theme {
    private val bitmapCache = HashMap<String, Bitmap?>()
    private var cachedGen = -1L
    private var cachedScale = -1

    fun drawable(context: Context, key: String): Drawable? =
        ThemeManager.from(context).getDrawable(key)

    fun bitmap(context: Context, key: String): Bitmap? {
        val tm = ThemeManager.from(context)
        val gen = tm.current?.generation ?: 0L
        val scale = Design.shortSide(context)
        if (gen != cachedGen || scale != cachedScale) {
            bitmapCache.clear()
            cachedGen = gen
            cachedScale = scale
        }
        if (bitmapCache.containsKey(key)) return bitmapCache[key]
        val bmp = drawableToBitmap(drawable(context, key))
        bitmapCache[key] = bmp
        return bmp
    }

    /** A11 ActionBarBindStatusBar stretches one image across the full title bar. */
    fun titleBar(context: Context): Drawable? {
        val immerse = android.provider.Settings.Secure.getInt(
            context.contentResolver, "smartiscan_notes_immersive_statusbar", 1) == 1
        return drawable(context, notesTitleBarResourceKey(immerse))
            ?: if (immerse) drawable(context, notesTitleBarResourceKey(false)) else null
    }

    fun topShadow(context: Context): Drawable? {
        val shadow = drawable(context, "app.notes.titlebar.shadow") ?: return null
        return android.graphics.drawable.LayerDrawable(arrayOf(shadow)).apply {
            setLayerHeight(0, Design.px(context, 100f))
            setLayerGravity(0, android.view.Gravity.TOP or android.view.Gravity.FILL_HORIZONTAL)
        }
    }

    fun tiled(context: Context, key: String): Drawable? {
        val bmp = bitmap(context, key) ?: return null
        return BitmapDrawable(context.resources, bmp).apply {
            setTileModeXY(Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
    }

    fun color(context: Context, key: String, fallback: Int): Int =
        ThemeManager.from(context).getColor(key, fallback)

    private fun drawableToBitmap(d: Drawable?): Bitmap? {
        d ?: return null
        if (d is BitmapDrawable) return d.bitmap
        val w = if (d.intrinsicWidth > 0) d.intrinsicWidth else return null
        val h = if (d.intrinsicHeight > 0) d.intrinsicHeight else return null
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        d.setBounds(0, 0, w, h)
        d.draw(c)
        return bmp
    }
}

/** Kept independent of Android resources so both background branches are host-tested. */
internal fun notesTitleBarResourceKey(immerse: Boolean): String =
    if (immerse) "app.notes.titlebar.bg_immerse" else "app.notes.titlebar.bg"
