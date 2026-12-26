/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Image picker (A11 SelectImageActivity, modern behavior goes straight to the
 * gallery grid): black background, top bar "所有相册 | title | 取消", media
 * grid below. Stage 3 iteration: single-select "所有相册" grid over MediaStore;
 * album switching and multi-select counter follow. Requires READ_MEDIA_IMAGES —
 * requested here exactly where A11 requests it.
 */
package org.smartiscan.notes

import android.app.Activity
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import java.util.concurrent.Executors

class SelectImageActivity : Activity() {

    private val worker = Executors.newSingleThreadExecutor()
    private val images = ArrayList<Pair<Long, Uri>>()
    private lateinit var grid: GridView
    private lateinit var adapter: ImgAdapter

    companion object {
        const val EXTRA_RESULT_URI = "org.smartiscan.notes.extra.SELECTED_IMAGE_URI"
        private const val REQ_PERMISSION = 41
        private const val CELL_IMAGE_ID = 0x7f0a0001
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = RelativeLayout(this).apply { setBackgroundColor(Color.BLACK) }

        // top bar
        val topBar = RelativeLayout(this).apply {
            id = View.generateViewId()
            setBackgroundColor(Color.rgb(0x22, 0x22, 0x22))
        }
        val back = Button(this).apply {
            text = "所有相册"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
        }
        val title = TextView(this).apply {
            id = View.generateViewId()
            text = "选择图片"
            textSize = 17f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        val cancel = Button(this).apply {
            text = "取消"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { finish() }
        }
        topBar.addView(back, RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.WRAP_CONTENT, RelativeLayout.LayoutParams.WRAP_CONTENT
        ).apply { addRule(RelativeLayout.ALIGN_PARENT_LEFT) })
        topBar.addView(title, RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.WRAP_CONTENT, RelativeLayout.LayoutParams.WRAP_CONTENT
        ).apply { addRule(RelativeLayout.CENTER_IN_PARENT) })
        topBar.addView(cancel, RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.WRAP_CONTENT, RelativeLayout.LayoutParams.WRAP_CONTENT
        ).apply { addRule(RelativeLayout.ALIGN_PARENT_RIGHT) })
        root.addView(topBar, RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.MATCH_PARENT, dp2px(56)
        ).apply { addRule(RelativeLayout.ALIGN_PARENT_TOP) })

        adapter = ImgAdapter()
        grid = GridView(this).apply {
            numColumns = 3
            horizontalSpacing = dp2px(2)
            verticalSpacing = dp2px(2)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            adapter = this@SelectImageActivity.adapter
            setOnItemClickListener { _, _, position, _ ->
                val (_, uri) = images[position]
                setResult(RESULT_OK, Intent().putExtra(EXTRA_RESULT_URI, uri.toString()))
                finish()
            }
        }
        root.addView(grid, RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.MATCH_PARENT, RelativeLayout.LayoutParams.MATCH_PARENT
        ).apply { addRule(RelativeLayout.BELOW, topBar.id) })
        setContentView(root)

        org.smartiscan.notes.ui.StatusBarStrip.install(this)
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

    private fun loadImages() {
        worker.execute {
            val uri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val c = contentResolver.query(
                uri, arrayOf(MediaStore.Images.Media._ID),
                null, null, MediaStore.Images.Media.DATE_ADDED + " DESC"
            )
            c?.use {
                while (it.moveToNext()) {
                    val id = it.getLong(0)
                    images.add(id to ContentUris.withAppendedId(uri, id))
                }
            }
            runOnUiThread { adapter.notifyDataSetChanged() }
        }
    }

    private fun dp2px(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()


    private inner class ImgAdapter : BaseAdapter() {
        override fun getCount() = images.size
        override fun getItem(position: Int) = images[position]
        override fun getItemId(position: Int) = images[position].first

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val cell = (convertView as? FrameLayout) ?: FrameLayout(this@SelectImageActivity).apply {
                val iv = ImageView(this@SelectImageActivity).apply {
                    id = CELL_IMAGE_ID
                    scaleType = ImageView.ScaleType.CENTER_CROP
                }
                addView(iv, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, grid.columnWidth))
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, grid.columnWidth)
            }
            val iv = cell.findViewById<ImageView>(CELL_IMAGE_ID)
            iv.setImageBitmap(null)
            val uri = images[position].second
            iv.tag = uri.toString()
            worker.execute {
                val bmp = decodeThumb(uri)
                runOnUiThread {
                    if (iv.tag == uri.toString()) iv.setImageBitmap(bmp)
                }
            }
            return cell
        }
    }

    private fun decodeThumb(uri: Uri): Bitmap? {
        return try {
            contentResolver.openInputStream(uri)?.use { ins ->
                val opts = BitmapFactory.Options().apply {
                    inJustDecodeBounds = true
                    BitmapFactory.decodeStream(ins, null, this)
                }
                contentResolver.openInputStream(uri)?.use { ins2 ->
                    val o = BitmapFactory.Options().apply {
                        inSampleSize = maxOf(1, minOf(opts.outWidth, opts.outHeight) / 256)
                    }
                    BitmapFactory.decodeStream(ins2, null, o)
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }
}
