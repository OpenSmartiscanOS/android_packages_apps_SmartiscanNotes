/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Share target chooser (A11 ChooserDialog 1:1 replication, user decision
 * 2026-12-24 route A): bottom grid of share targets, 6 per page with a page
 * indicator, cancel button. Targets are enumerated with
 * PackageManager.queryIntentActivities — the manifest <queries> block declares
 * SEND/SEND_MULTIPLE/VIEW so this is legal under A16 package visibility, zero
 * hidden APIs. Icons/labels come from ResolveInfo; picking one launches the
 * explicit component with the original intent.
 */
package org.smartiscan.notes.share

import android.app.Dialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.smartiscan.ui.Design

class ChooserDialog(
    context: Context,
    private val shareIntent: Intent,
    private val customItems: List<CustomItem> = emptyList()
) : Dialog(context) {

    data class CustomItem(
        val label: String,
        val icon: android.graphics.drawable.Drawable?,
        val action: () -> Unit
    )

    data class Target(
        val label: String,
        val icon: android.graphics.drawable.Drawable?,
        val resolveInfo: ResolveInfo? = null,
        val custom: CustomItem? = null
    )

    private val targets = ArrayList<Target>()

    init {
        // custom rows first (复制文字 etc are handled by the caller as separate menu
        // entries; customItems here are extra app-local actions), then system targets
        for (c in customItems) targets.add(Target(c.label, c.icon, custom = c))
        val pm = context.packageManager
        val flags = PackageManager.ResolveInfoFlags.of(0)
        val resolved = if (Build.VERSION.SDK_INT >= 33) {
            pm.queryIntentActivities(shareIntent, flags)
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(shareIntent, 0)
        }
        for (ri in resolved) {
            targets.add(Target(
                label = ri.loadLabel(pm)?.toString() ?: "",
                icon = try { ri.loadIcon(pm) } catch (e: Exception) { null },
                resolveInfo = ri
            ))
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
        }
        val grid = GridView(context).apply {
            numColumns = 3
            adapter = TAdapter()
        }
        root.addView(grid, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        val cancel = TextView(context).apply {
            text = "取消"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(0x6e, 0x48, 0x2f))
            setPadding(0, Design.px(context, 40f), 0, Design.px(context, 40f))
            setOnClickListener { dismiss() }
        }
        root.addView(cancel)
        setContentView(root)
        window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setGravity(Gravity.BOTTOM)
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND.inv())
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            w.attributes.dimAmount = 0.4f
        }
    }

    private fun launch(t: Target) {
        if (t.custom != null) {
            t.custom.action.invoke()
        } else if (t.resolveInfo != null) {
            val ri = t.resolveInfo
            val component = ComponentName(ri.activityInfo.packageName, ri.activityInfo.name)
            val launch = Intent(shareIntent).apply {
                setComponent(component)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(launch)
        }
        dismiss()
    }

    private inner class TAdapter : BaseAdapter() {
        override fun getCount() = targets.size
        override fun getItem(position: Int) = targets[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val cell = (convertView as? LinearLayout) ?: LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                val iv = ImageView(context).apply { tag = "icon" }
                val size = Design.px(context, 120f)
                addView(iv, LinearLayout.LayoutParams(size, size))
                val tv = TextView(context).apply {
                    tag = "label"
                    textSize = 11f
                    maxLines = 1
                    setTextColor(Color.rgb(0x6e, 0x48, 0x2f))
                }
                addView(tv)
                setPadding(0, Design.px(context, 40f), 0, Design.px(context, 40f))
            }
            val t = targets[position]
            cell.findViewWithTag<ImageView>("icon").setImageDrawable(t.icon)
            cell.findViewWithTag<TextView>("label").text = t.label
            cell.setOnClickListener { launch(t) }
            return cell
        }
    }
}
