/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Image crop — Smartiscan self-implemented replacement for the system Gallery
 * EDIT intent A11 shells out to (spec §8.2). Free-form crop rect: drag inside
 * to move, drag the corner handles to resize. Output recompresses over the
 * ORIGINAL file keeping its extension (PNG/JPEG) and returns the new size so
 * the note's <image w h> tag can be updated.
 */
package org.smartiscan.notes.ui.detail

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import org.smartiscan.notes.image.NoteImageStore
import java.io.File
import java.io.FileOutputStream

class CropImageActivity : Activity() {

    companion object {
        const val EXTRA_NAME = "name"
        const val RESULT_W = "out_w"
        const val RESULT_H = "out_h"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val name = intent.getStringExtra(EXTRA_NAME)
        val file = name?.let { NoteImageStore.fileFor(this, it) }
        if (file == null || !file.exists()) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }
        io.execute {
            val bmp = BitmapFactory.decodeFile(file.absolutePath)
            runOnUiThread { if (!isFinishing && !isDestroyed) showImage(file, bmp) }
        }
    }

    private val io = java.util.concurrent.Executors.newSingleThreadExecutor()

    override fun onDestroy() {
        io.shutdown()
        super.onDestroy()
    }

    private fun showImage(file: File, bmp: Bitmap?) {
        if (bmp == null) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }
        val root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        val cropView = CropView(this, bmp)
        root.addView(cropView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        val bar = FrameLayout(this)
        val cancel = TextView(this).apply {
            text = "取消"
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, org.smartiscan.ui.Design.textPx(this@CropImageActivity, 40f))
            setTextColor(Color.WHITE)
            gravity = android.view.Gravity.CENTER
            setOnClickListener {
                setResult(RESULT_CANCELED)
                finish()
            }
        }
        val confirm = TextView(this).apply {
            text = "确定"
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, org.smartiscan.ui.Design.textPx(this@CropImageActivity, 40f))
            setTextColor(Color.rgb(0xd8, 0x8e, 0x4f))
            gravity = android.view.Gravity.CENTER
            setOnClickListener {
                val out = cropView.crop() ?: return@setOnClickListener
                isEnabled = false
                cancel.isEnabled = false
                io.execute {
                    val ok = writeBack(file, out)
                    runOnUiThread {
                        if (ok) setResult(RESULT_OK, android.content.Intent()
                            .putExtra(RESULT_W, out.width)
                            .putExtra(RESULT_H, out.height))
                        else setResult(RESULT_CANCELED)
                        finish()
                    }
                }
            }
        }
        val barH = org.smartiscan.ui.Design.px(this, 140f)
        val bw = org.smartiscan.ui.Design.px(this, 240f)
        bar.addView(cancel, FrameLayout.LayoutParams(bw, barH, android.view.Gravity.START or android.view.Gravity.TOP))
        bar.addView(confirm, FrameLayout.LayoutParams(bw, barH, android.view.Gravity.END or android.view.Gravity.TOP))
        root.addView(bar, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, barH, android.view.Gravity.BOTTOM))
        root.setOnApplyWindowInsetsListener { _, insets ->
            val lp = bar.layoutParams as FrameLayout.LayoutParams
            lp.bottomMargin = insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom
            bar.layoutParams = lp
            insets
        }
        setContentView(root)
    }

    private fun writeBack(file: File, bmp: Bitmap): Boolean {
        return try {
            val fmt = if (file.extension.equals("png", true)) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
            val tmp = File.createTempFile("crop", ".tmp", file.parentFile)
            try {
                FileOutputStream(tmp).use { out -> bmp.compress(fmt, 92, out) } &&
                    tmp.length() in 1L until 5L * 1024 * 1024 && tmp.renameTo(file)
            } finally {
                tmp.delete()
            }
        } catch (e: Exception) {
            false
        }
    }

    private class CropView(context: Context, private val bmp: Bitmap) : View(context) {
        private val imgRect = RectF()
        private val crop = RectF()
        private val dimPaint = Paint().apply { color = 0x99000000.toInt() }
        private val linePaint = Paint().apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        private val handlePaint = Paint().apply { color = Color.WHITE }
        private var mode = 0 // 0 none, 1 move, 2..5 corners tl,tr,bl,br
        private var lastX = 0f
        private var lastY = 0f
        private val handleR = 48f

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            // fit image centered
            val scale = minOf(w / bmp.width.toFloat(), (h * 0.8f) / bmp.height.toFloat())
            val iw = bmp.width * scale
            val ih = bmp.height * scale
            imgRect.set((w - iw) / 2f, (h - ih) / 2f, (w + iw) / 2f, (h + ih) / 2f)
            // inset the initial crop so corner handles clear the screen-edge back
            // gesture zones; users can still drag them back out to the image edge
            val ix = iw * 0.08f
            val iy = ih * 0.08f
            crop.set(imgRect.left + ix, imgRect.top + iy, imgRect.right - ix, imgRect.bottom - iy)
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawBitmap(bmp, null, imgRect, null)
            // dim outside the crop rect
            canvas.drawRect(0f, 0f, width.toFloat(), crop.top, dimPaint)
            canvas.drawRect(0f, crop.bottom, width.toFloat(), height.toFloat(), dimPaint)
            canvas.drawRect(0f, crop.top, crop.left, crop.bottom, dimPaint)
            canvas.drawRect(crop.right, crop.top, width.toFloat(), crop.bottom, dimPaint)
            canvas.drawRect(crop, linePaint)
            for ((cx, cy) in corners()) {
                canvas.drawCircle(cx, cy, 10f, handlePaint)
            }
        }

        private fun corners(): List<Pair<Float, Float>> = listOf(
            crop.left to crop.top, crop.right to crop.top,
            crop.left to crop.bottom, crop.right to crop.bottom)

        private fun hitCorner(x: Float, y: Float): Int {
            corners().forEachIndexed { i, (cx, cy) ->
                if (Math.abs(x - cx) < handleR && Math.abs(y - cy) < handleR) return i + 2
            }
            return 0
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = ev.x
                    lastY = ev.y
                    mode = hitCorner(ev.x, ev.y)
                    if (mode == 0 && crop.contains(ev.x, ev.y)) mode = 1
                    return mode != 0
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.x - lastX
                    val dy = ev.y - lastY
                    lastX = ev.x
                    lastY = ev.y
                    val minW = minOf(org.smartiscan.ui.Design.pxF(context, 40f), imgRect.width() * .5f)
                    val minH = minOf(org.smartiscan.ui.Design.pxF(context, 40f), imgRect.height() * .5f)
                    when (mode) {
                        1 -> {
                            val nx = dx.coerceIn(imgRect.left - crop.left, imgRect.right - crop.right)
                            val ny = dy.coerceIn(imgRect.top - crop.top, imgRect.bottom - crop.bottom)
                            crop.offset(nx, ny)
                        }
                        2 -> { crop.left = (crop.left + dx).coerceIn(imgRect.left, crop.right - minW); crop.top = (crop.top + dy).coerceIn(imgRect.top, crop.bottom - minH) }
                        3 -> { crop.right = (crop.right + dx).coerceIn(crop.left + minW, imgRect.right); crop.top = (crop.top + dy).coerceIn(imgRect.top, crop.bottom - minH) }
                        4 -> { crop.left = (crop.left + dx).coerceIn(imgRect.left, crop.right - minW); crop.bottom = (crop.bottom + dy).coerceIn(crop.top + minH, imgRect.bottom) }
                        5 -> { crop.right = (crop.right + dx).coerceIn(crop.left + minW, imgRect.right); crop.bottom = (crop.bottom + dy).coerceIn(crop.top + minH, imgRect.bottom) }
                    }
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    mode = 0
                    return true
                }
            }
            return super.onTouchEvent(ev)
        }

        fun crop(): Bitmap? {
            // map crop rect back to bitmap coordinates
            val sx = bmp.width / imgRect.width()
            val l = ((crop.left - imgRect.left) * sx).toInt().coerceIn(0, bmp.width - 1)
            val t = ((crop.top - imgRect.top) * sx).toInt().coerceIn(0, bmp.height - 1)
            val r = ((crop.right - imgRect.left) * sx).toInt().coerceIn(l + 1, bmp.width)
            val b = ((crop.bottom - imgRect.top) * sx).toInt().coerceIn(t + 1, bmp.height)
            if (r - l < 2 || b - t < 2) return null
            return Bitmap.createBitmap(bmp, l, t, r - l, b - t)
        }
    }
}
