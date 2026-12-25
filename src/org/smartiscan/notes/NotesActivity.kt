/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * P4.2 stage-1 skeleton: verifies the build pipeline, the product switch and the
 * app.notes.* theme contract end to end. The real 1:1 list/editor UI lands in stages 2-3.
 */
package org.smartiscan.notes

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.smartiscan.sdk.theme.ThemeInfo
import org.smartiscan.sdk.theme.ThemeManager
import org.smartiscan.ui.Design
import org.smartiscan.ui.PageBackground

class NotesActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var host: LinearLayout
    private lateinit var emptyImage: ImageView
    private lateinit var clipImage: ImageView
    private lateinit var titleText: TextView

    private val themeListener = ThemeManager.ThemeListener { _: ThemeInfo ->
        main.post { applyTheme() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        host = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        titleText = TextView(this).apply {
            textSize = 20f
            setTextColor(Color.rgb(0x6e, 0x48, 0x2f))
            text = "\u5168\u90e8\u4fbf\u7b7e"
            setPadding(0, Design.px(this@NotesActivity, 40f), 0, 0)
        }
        emptyImage = ImageView(this)
        clipImage = ImageView(this)
        host.addView(titleText)
        host.addView(emptyImage, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Design.px(this@NotesActivity, 200f) })
        host.addView(clipImage, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Design.px(this@NotesActivity, 40f) })
        setContentView(host)
        applyTheme()
    }

    override fun onStart() {
        super.onStart()
        ThemeManager.from(this).addListener(mainExecutor, themeListener)
    }

    override fun onStop() {
        ThemeManager.from(this).removeListener(themeListener)
        super.onStop()
    }

    private fun applyTheme() {
        host.background = PageBackground.create(this)
        val tm = ThemeManager.from(this)
        val empty = tm.getDrawable("app.notes.list.empty")
        emptyImage.setImageDrawable(empty)
        if (empty != null) {
            val w = Design.px(this@NotesActivity, 456f * 1080f / 1296f)
            val h = Design.px(this@NotesActivity, 480f * 1080f / 1296f)
            emptyImage.layoutParams.width = w
            emptyImage.layoutParams.height = h
            emptyImage.requestLayout()
        }
        clipImage.setImageDrawable(tm.getDrawable("app.notes.list.clip"))
    }
}
