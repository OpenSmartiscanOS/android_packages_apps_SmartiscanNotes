/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Settings (A11 NotesSettingActivity + notes_settings_activity.xml):
 * white status bar (dark icons) + white TitleBar (centered "设置", right-side
 * dark checkmark standard_icon_complete, no left arrow) over the light-grey
 * tiled background (note_setting_bg). Sections:
 *   默认排版模式 — 无 / 富文本模式 / Markdown 模式 single-choice
 *   法律信息 — 便签用户协议 / 便签隐私政策 (cloud sync button intentionally omitted)
 */
package org.smartiscan.notes

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.smartiscan.notes.data.NotesPrefs
import org.smartiscan.notes.ui.Theme
import org.smartiscan.sdk.theme.ThemeInfo
import org.smartiscan.sdk.theme.ThemeManager
import org.smartiscan.ui.Design
import org.smartiscan.ui.Fonts
import org.smartiscan.ui.PageBackground
import org.smartiscan.ui.widget.ListItem
import org.smartiscan.ui.widget.ListItemCheck
import org.smartiscan.ui.widget.ListItemText
import org.smartiscan.ui.widget.TitleBar

class SettingsActivity : Activity() {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var scroll: ScrollView
    private lateinit var column: LinearLayout
    private lateinit var itemPlain: ListItemCheck
    private lateinit var itemRtf: ListItemCheck
    private lateinit var itemMarkdown: ListItemCheck
    private val sectionLabels = ArrayList<TextView>(2)

    private val themeListener = ThemeManager.ThemeListener { _: ThemeInfo ->
        main.post { if (!isDestroyed) applyTheme() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(
            android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT
        ) { finish() }

        // A11 NotesSettingActivity.changeTitleBar(true): white status bar + dark status icons.

        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = false
        }
        val statusBarSpacer = View(this).apply {
            setBackgroundColor(Color.WHITE)
        }
        outer.addView(statusBarSpacer, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0
        ))

        val contentFrame = FrameLayout(this)
        scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_ALWAYS
        }
        column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, Design.px(this@SettingsActivity, CONTENT_TOP), 0, Design.px(this@SettingsActivity, 40f))
        }

        // ---- format mode section
        column.addView(sectionLabel(getString(R.string.setting_format_mode)))
        itemPlain = checkItem(getString(R.string.no_text_format_txt))
        itemRtf = checkItem(getString(R.string.rich_text_format_txt))
        itemMarkdown = checkItem(getString(R.string.markdown_format_txt))
        itemPlain.groupPosition = ListItem.GroupPosition.TOP
        itemRtf.groupPosition = ListItem.GroupPosition.MIDDLE
        itemMarkdown.groupPosition = ListItem.GroupPosition.BOTTOM
        addGroupItem(itemPlain)
        addGroupItem(itemRtf)
        addGroupItem(itemMarkdown)

        // ---- legal section
        column.addView(View(this), LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, Design.px(this, 35f)
        ))
        column.addView(sectionLabel(getString(R.string.low_info)))
        val agreement = ListItemText(this).apply {
            title = getString(R.string.user_agreement)
            setOnClickListener { showLegal(getString(R.string.user_agreement), LICENSE_TEXT) }
        }
        val privacy = ListItemText(this).apply {
            title = getString(R.string.privacy_policy)
            setOnClickListener { showLegal(getString(R.string.privacy_policy), PRIVACY_TEXT) }
        }
        agreement.groupPosition = ListItem.GroupPosition.TOP
        privacy.groupPosition = ListItem.GroupPosition.BOTTOM
        addGroupItem(agreement)
        addGroupItem(privacy)

        scroll.addView(column)
        contentFrame.addView(scroll, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))

        // A11 NotesSettingActivity: centered "设置" + right checkmark only (no left back icon)
        val titleBar = TitleBar(this).apply {
            setTitle(R.string.settings_title)
            setBackgroundColor(Color.WHITE)
            addRightIcon("widget.titlebar.complete").setOnClickListener { finish() }
        }
        contentFrame.addView(titleBar, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ))

        outer.addView(contentFrame, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        outer.setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            val lp = statusBarSpacer.layoutParams
            if (lp.height != bars.top) {
                lp.height = bars.top
                statusBarSpacer.layoutParams = lp
            }
            column.setPadding(
                0,
                Design.px(this, CONTENT_TOP),
                0,
                bars.bottom + Design.px(this@SettingsActivity, 40f)
            )
            insets
        }
        setContentView(outer)
        window.insetsController?.setSystemBarsAppearance(
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
        )

        applyTheme()
        ThemeManager.from(this).addListener(mainExecutor, themeListener)

        val current = NotesPrefs.defaultTextFormat(this)
        applySelection(current)
        val listener = { mode: Int ->
            NotesPrefs.setDefaultTextFormat(this, mode)
            applySelection(mode)
        }
        itemPlain.setOnClickListener { listener(0) }
        itemRtf.setOnClickListener { listener(1) }
        itemMarkdown.setOnClickListener { listener(2) }
    }

    override fun onDestroy() {
        ThemeManager.from(this).removeListener(themeListener)
        super.onDestroy()
    }

    private fun applyTheme() {
        scroll.setPadding(0, 0, 0, 0)
        scroll.background = Theme.tiled(this, "app.notes.settings.bg")
            ?: PageBackground.create(this)
        val bold = Fonts.typeface(this, Fonts.WEIGHT_BOLD)
        sectionLabels.forEach { it.typeface = bold }
    }

    private fun applySelection(mode: Int) {
        itemPlain.isChecked = mode == 0
        itemRtf.isChecked = mode == 1
        itemMarkdown.isChecked = mode == 2
    }

    private fun sectionLabel(text: String): TextView {
        val label = TextView(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(this@SettingsActivity, 33.75f))
            setTextColor(0x80000000.toInt())
            val side = Design.px(this@SettingsActivity, 75f)
            setPadding(side, 0, side, 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = Design.px(this@SettingsActivity, 15f) }
        }
        sectionLabels.add(label)
        return label
    }

    private fun addGroupItem(item: ListItem) {
        val side = Design.px(this, 30f)
        column.addView(item, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(side, 0, side, 0) })
    }

    private fun checkItem(label: String): ListItemCheck {
        return ListItemCheck(this).apply {
            title = label
        }
    }

    private fun showLegal(title: String, body: String) {
        org.smartiscan.ui.app.AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(body)
            .setPositiveButton(getString(R.string.dialog_ok), null)
            .show()
    }

    companion object {
        // Preserve the first format row position without adding a cloud group.
        private const val CONTENT_TOP = 167f
        private const val PRIVACY_TEXT =
            "便签内容仅存储在本机应用私有目录，不上传任何服务器。" +
                "系统分享、全局搜索与一步功能按你显式授权的范围读取内容；" +
                "图片附件只有在你主动分享时才通过临时授权提供给目标应用。"
        private const val LICENSE_TEXT =
            "Smartiscan Notes 基于 Apache License 2.0 发布，为 Smartiscan 项目的原创实现。"
    }
}
