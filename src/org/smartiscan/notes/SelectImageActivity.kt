/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Image picker (A11 SelectImageActivity): dark status bar + dark top bar
 * "所有相册 | 选择图片 | 取消", media grid below. All dimensions use 1080
 * design pixels via Design.px / Design.textPx.
 */
package org.smartiscan.notes

import android.app.Activity
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.RelativeLayout
import android.widget.TextView
import java.util.concurrent.Executors
import org.smartiscan.ui.Design
import org.smartiscan.notes.ui.Theme

class SelectImageActivity : Activity() {

    private val worker = Executors.newSingleThreadExecutor()
    private data class Album(val label: String, val items: MutableList<Uri> = mutableListOf())
    private val albums = mutableListOf<Album>()
    private val selected = linkedSetOf<Uri>()
    private var album: Album? = null
    private lateinit var counter: TextView
    private lateinit var title: TextView
    private lateinit var back: Button
    private lateinit var grid: GridView
    private lateinit var adapter: ImgAdapter

    companion object {
        const val EXTRA_RESULT_URI = "org.smartiscan.notes.extra.SELECTED_IMAGE_URI"
        private const val REQ_PERMISSION = 41
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(
            android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT
        ) { if (album == null) finish() else showAlbum(null) }

        val root = RelativeLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            fitsSystemWindows = false
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                v.setPadding(0, bars.top, 0, bars.bottom)
                insets
            }
        }

        val topBar = RelativeLayout(this).apply {
            id = View.generateViewId()
            background = Theme.drawable(context, "app.notes.select.titlebar_bg")
                ?: android.graphics.drawable.ColorDrawable(0xff222222.toInt())
            setPadding(0, 0, 0, 0)
        }
        back = Button(this).apply {
            text = "‹ 所有相册"
            visibility = View.GONE
            setOnClickListener { showAlbum(null) }
            setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(this@SelectImageActivity, 36f))
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
        }
        title = TextView(this).apply {
            id = View.generateViewId()
            text = "相册列表"
            setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(this@SelectImageActivity, 55f))
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        val cancel = Button(this).apply {
            text = "取消"
            minWidth = 0
            setPadding(0, 0, 0, 0)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(this@SelectImageActivity, 36f))
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { finish() }
        }
        topBar.addView(back, RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.WRAP_CONTENT, RelativeLayout.LayoutParams.WRAP_CONTENT
        ).apply { addRule(RelativeLayout.ALIGN_PARENT_LEFT); addRule(RelativeLayout.CENTER_VERTICAL) })
        topBar.addView(title, RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.WRAP_CONTENT, RelativeLayout.LayoutParams.WRAP_CONTENT
        ).apply { addRule(RelativeLayout.CENTER_IN_PARENT) })
        topBar.addView(cancel, RelativeLayout.LayoutParams(
            px(165), px(123)
        ).apply { addRule(RelativeLayout.ALIGN_PARENT_RIGHT); addRule(RelativeLayout.CENTER_VERTICAL) })
        root.addView(topBar, RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.MATCH_PARENT, px(126)
        ).apply { addRule(RelativeLayout.ALIGN_PARENT_TOP) })

        val footer = RelativeLayout(this).apply {
            id = View.generateViewId()
            background = Theme.drawable(context, "app.notes.select.tab_bg")
                ?: android.graphics.drawable.ColorDrawable(0xff1c1c1c.toInt())
            setPadding(0, 0, 0, 0)
        }
        counter = label(36f)
        updateCount()
        footer.addView(counter, RelativeLayout.LayoutParams(-2, -2).apply {
            addRule(RelativeLayout.CENTER_VERTICAL)
            marginStart = Design.px(this@SelectImageActivity, 15f)
        })
        val done = label(36f).apply {
            text = "确定"
            gravity = Gravity.CENTER
            setBackgroundColor(Color.rgb(66, 95, 149))
            setOnClickListener {
                if (selected.isEmpty()) return@setOnClickListener
                setResult(RESULT_OK, Intent().putStringArrayListExtra(EXTRA_RESULT_URI,
                    ArrayList(selected.map { it.toString() })))
                finish()
            }
        }
        footer.addView(done, RelativeLayout.LayoutParams(px(165), px(123)).apply {
            addRule(RelativeLayout.ALIGN_PARENT_RIGHT)
            addRule(RelativeLayout.CENTER_VERTICAL)
        })
        root.addView(footer, RelativeLayout.LayoutParams(-1, px(126)).apply {
            addRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
        })
        adapter = ImgAdapter()
        grid = GridView(this).apply {
            numColumns = 1
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            adapter = this@SelectImageActivity.adapter
            setOnItemClickListener { _, _, position, _ ->
                val current = album
                if (current == null) showAlbum(albums[position])
                else {
                    val uri = current.items[position]
                    if (!selected.remove(uri)) {
                        if (selected.size == 9) {
                            android.widget.Toast.makeText(context, "最多选择 9 张图片", android.widget.Toast.LENGTH_SHORT).show()
                            return@setOnItemClickListener
                        }
                        selected.add(uri)
                    }
                    updateCount()
                    this@SelectImageActivity.adapter.notifyDataSetChanged()
                }
            }
        }
        root.addView(grid, RelativeLayout.LayoutParams(-1, -1).apply {
            addRule(RelativeLayout.BELOW, topBar.id)
            addRule(RelativeLayout.ABOVE, footer.id)
        })
        setContentView(root)
        window.insetsController?.setSystemBarsAppearance(
            0, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
        )


        if (checkSelfPermission(android.Manifest.permission.READ_MEDIA_IMAGES) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.READ_MEDIA_IMAGES), REQ_PERMISSION)
        } else {
            loadImages()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PERMISSION && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            loadImages()
        } else if (requestCode == REQ_PERMISSION) {
            finish()
        }
    }

    private fun px(value: Int) = Design.px(this, value.toFloat())

    private fun label(size: Float) = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(this@SelectImageActivity, size))
        setTextColor(Color.WHITE)
        setSingleLine()
    }

    private fun updateCount() { counter.text = "已选 ${selected.size}/9 张" }

    private fun showAlbum(target: Album?) {
        album = target
        title.text = target?.label ?: "相册列表"
        back.visibility = if (target == null) View.GONE else View.VISIBLE
        grid.numColumns = if (target == null) 1 else 4
        grid.adapter = adapter
        grid.translationX = grid.width.toFloat() * if (target == null) -1 else 1
        grid.animate().translationX(0f).setDuration(300)
            .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
    }

    private fun loadImages() {
        worker.execute {
            val groups = linkedMapOf<Long, Album>()
            val uri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            try {
                contentResolver.query(uri, arrayOf("_id", "bucket_id", "bucket_display_name"),
                    null, null, "date_added DESC, _id DESC")?.use { c ->
                    while (c.moveToNext()) {
                        groups.getOrPut(c.getLong(1)) { Album(c.getString(2) ?: "") }
                            .items.add(ContentUris.withAppendedId(uri, c.getLong(0)))
                    }
                }
            } catch (_: SecurityException) {
                runOnUiThread { finish() }
                return@execute
            }
            runOnUiThread {
                albums.addAll(groups.values)
                adapter.notifyDataSetChanged()
            }
        }
    }

    private inner class ImgAdapter : BaseAdapter() {
        override fun getCount() = album?.items?.size ?: albums.size
        override fun getItem(position: Int) = album?.items?.get(position) ?: albums[position].items.first()
        override fun getItemId(position: Int) = ContentUris.parseId(getItem(position))

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val uri = getItem(position)
            val cell = (convertView as? FrameLayout) ?: FrameLayout(this@SelectImageActivity)
            cell.contentDescription = if (album == null) albums[position].label else null
            cell.removeAllViews()
            val thumbnail = ImageView(this@SelectImageActivity).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            if (album == null) {
                cell.layoutParams = android.widget.AbsListView.LayoutParams(-1, px(199))
                cell.addView(thumbnail, FrameLayout.LayoutParams(px(150), px(150), Gravity.CENTER_VERTICAL).apply {
                    marginStart = px(25)
                })
                val row = android.widget.LinearLayout(this@SelectImageActivity).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    val folder = albums[position]
                    addView(label(45f).apply { text = folder.label; maxWidth = px(630) })
                    addView(label(36f).apply {
                        setTextColor(Color.GRAY)
                        text = folder.items.size.toString()
                        setPadding(px(45), 0, 0, 0)
                    })
                }
                cell.addView(row, FrameLayout.LayoutParams(-1, -1).apply { marginStart = px(200) })
                cell.addView(View(this@SelectImageActivity).apply { setBackgroundColor(0xff292929.toInt()) },
                    FrameLayout.LayoutParams(-1, px(2), Gravity.BOTTOM))
            } else {
                val size = grid.columnWidth.coerceAtLeast(1)
                cell.layoutParams = android.widget.AbsListView.LayoutParams(-1, size)
                thumbnail.setPadding(px(3), px(3), px(3), px(3))
                cell.addView(thumbnail)
                val tick = label(50f).apply {
                    gravity = Gravity.CENTER
                    text = if (uri in selected) "✓" else ""
                    background = android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.OVAL
                        setColor(if (uri in selected) 0xcc497bd8.toInt() else 0x44000000)
                        setStroke(px(3), 0x99ffffff.toInt())
                    }
                }
                Theme.drawable(this@SelectImageActivity, "app.notes.select.check")?.let {
                    if (uri !in selected) tick.background = it
                }
                cell.addView(tick, FrameLayout.LayoutParams(px(90), px(90), Gravity.CENTER))
                val enlarge = label(34f).apply {
                    gravity = Gravity.CENTER
                    text = "⤢"
                    contentDescription = "放大"
                    setBackgroundColor(0x66000000)
                    isFocusable = false
                    setOnClickListener { preview(uri) }
                }
                cell.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                cell.addView(enlarge, FrameLayout.LayoutParams(px(53), px(53), Gravity.END or Gravity.TOP).apply {
                    marginEnd = px(3)
                    topMargin = px(3)
                })
            }
            worker.execute {
                val bmp = runCatching { contentResolver.loadThumbnail(uri, android.util.Size(270, 270), null) }.getOrNull()
                runOnUiThread { if (thumbnail.parent === cell) thumbnail.setImageBitmap(bmp) }
            }
            return cell
        }
    }

    private fun preview(uri: Uri) {
        val dialog = android.app.Dialog(this, android.R.style.Theme_Material_NoActionBar_Fullscreen)
        val view = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.BLACK)
            setOnClickListener { dialog.dismiss() }
        }
        dialog.setContentView(view)
        dialog.show()
        worker.execute {
            val bitmap = runCatching {
                contentResolver.loadThumbnail(uri, android.util.Size(px(1080), px(1920)), null)
            }.getOrNull()
            runOnUiThread {
                if (dialog.isShowing && !isDestroyed) {
                    if (bitmap != null) view.setImageBitmap(bitmap) else dialog.dismiss()
                }
            }
        }
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }
}
