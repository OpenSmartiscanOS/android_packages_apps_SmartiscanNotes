/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Settings (A11 notes_settings_activity.xml): paper-grain scroll page behind a
 * title bar. Sections:
 *   排版模式 — 纯文本 / 富文本 / Markdown single-choice (default format for new notes)
 *   法律信息 — local privacy/licensing entries (cloud sync row intentionally absent:
 *              no sync service, per spec deviation)
 * Uses org.smartiscan.ui ListItemCheck/ListItemText widgets and the shared TitleBar.
 */
package org.smartiscan.notes

import android.app.Activity
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.smartiscan.notes.data.NotesPrefs
import org.smartiscan.notes.ui.Theme
import org.smartiscan.ui.Design
import org.smartiscan.ui.widget.ListItemCheck
import org.smartiscan.ui.widget.ListItemText
import org.smartiscan.ui.widget.TitleBar

class SettingsActivity : Activity() {

    private lateinit var itemPlain: ListItemCheck
    private lateinit var itemRtf: ListItemCheck
    private lateinit var itemMarkdown: ListItemCheck

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = android.widget.FrameLayout(this)
        val scroll = ScrollView(this).apply {
            background = Theme.tiled(this@SettingsActivity, "app.notes.bg.page")
            isFillViewport = true
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        // ---- format mode section
        column.addView(sectionLabel("排版模式"))
        itemPlain = checkItem("纯文本")
        itemRtf = checkItem("富文本")
        itemMarkdown = checkItem("Markdown")
        column.addView(itemPlain)
        column.addView(itemRtf)
        column.addView(itemMarkdown)

        // ---- legal section
        column.addView(sectionLabel("法律信息"))
        val privacy = ListItemText(this).apply {
            title = "隐私说明"
            setOnClickListener { showLegal("隐私说明", PRIVACY_TEXT) }
        }
        val license = ListItemText(this).apply {
            title = "开源许可"
            setOnClickListener { showLegal("开源许可", LICENSE_TEXT) }
        }
        column.addView(privacy)
        column.addView(license)

        scroll.addView(column)
        root.addView(scroll)

        // title bar overlay
        val titleBar = TitleBar(this).apply {
            setTitle("便签设置")
            val back = addLeftIcon("widget.titlebar.back")
            back.setOnClickListener { finish() }
        }
        root.addView(titleBar)
        setContentView(root)

        // restore current selection; tapping one unchecks the others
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

    private fun applySelection(mode: Int) {
        itemPlain.isChecked = mode == 0
        itemRtf.isChecked = mode == 1
        itemMarkdown.isChecked = mode == 2
    }

    private fun sectionLabel(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = 13f
            setTextColor(0xffb9a691.toInt())
            val l = Design.px(this@SettingsActivity, 40f)
            val t = Design.px(this@SettingsActivity, 45f)
            setPadding(l, t, l, Design.px(this@SettingsActivity, 15f))
        }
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
            .setPositiveButton("确定", null)
            .show()
    }

    companion object {
        private const val PRIVACY_TEXT =
            "便签内容仅存储在本机应用私有目录，不上传任何服务器。" +
                "系统分享、全局搜索与一步功能按你显式授权的范围读取内容；" +
                "图片附件只有在你主动分享时才通过临时授权提供给目标应用。"
        private const val LICENSE_TEXT =
            "Smartiscan Notes 基于 Apache License 2.0 发布，为 Smartiscan 项目的原创实现。"
    }
}
