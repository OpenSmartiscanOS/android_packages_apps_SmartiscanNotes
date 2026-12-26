/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Long-image preview (A11 ConvertToPicturePreview): scrollable preview of the
 * rendered stationery image with bottom actions — save to Pictures/Notes and
 * share. The bitmap renders off the note's current paragraphs at 1080px width.
 */
package org.smartiscan.notes.share

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import java.io.File
import java.util.concurrent.Executors
import org.smartiscan.notes.NotesContract
import org.smartiscan.notes.model.NoteParagraph

class LongImagePreviewActivity : Activity() {
    private val SIZE_CAP = 5 * 1024 * 1024

    private val worker = Executors.newSingleThreadExecutor()
    private var bitmap: Bitmap? = null
    private lateinit var imageView: ImageView
    private lateinit var shareButton: Button
    private lateinit var saveButton: Button

    companion object {
        const val EXTRA_NOTES_ID = "notes_id"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(0x40, 0x40, 0x40))
        }
        imageView = ImageView(this).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        val scroll = ScrollView(this).apply {
            addView(imageView)
        }
        root.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        saveButton = Button(this).apply {
            text = "保存图片"
            isEnabled = false
            setOnClickListener { saveToPictures() }
        }
        shareButton = Button(this).apply {
            text = "分享"
            isEnabled = false
            setOnClickListener { shareImage() }
        }
        bar.addView(saveButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(shareButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(bar)
        setContentView(root)

        org.smartiscan.notes.ui.StatusBarStrip.install(this)
        val noteId = intent.getLongExtra(EXTRA_NOTES_ID, -1L)
        worker.execute {
            val entry = org.smartiscan.notes.data.NotesRepository.queryNoteById(this, noteId)
            if (entry != null) {
                val paragraphs = if (entry.formatMode == org.smartiscan.notes.NotesContract.FORMAT_MARKDOWN) {
                    NoteParagraph.parseMarkdown(entry.detail)
                } else {
                    NoteParagraph.parse(entry.detail, entry.rtfStyle)
                }
                val result = LongImageRenderer.render(this, paragraphs)
                runOnUiThread {
                    if (result != null) {
                        bitmap = result.bitmap
                        imageView.setImageBitmap(result.bitmap)
                        saveButton.isEnabled = true
                        shareButton.isEnabled = true
                    } else {
                        if (org.smartiscan.notes.share.LongImageRenderer.lastOverflow) {
                            // A11 ShareCenterFragment.showWeiboExceedDialog: alert, not a toast
                            org.smartiscan.ui.app.AlertDialog.Builder(this)
                                .setTitle("便签内容过长")
                                .setMessage("便签正文内容过长，无法继续。最大限制为 500 行")
                                .setNegativeButton("确定") { _, _ -> finish() }
                                .setOnCancelListener { finish() }
                                .show()
                        } else {
                            finish()
                        }
                    }
                }
            } else {
                runOnUiThread { finish() }
            }
        }
    }

    private fun cacheFile(): Pair<File, Boolean>? {
        val bmp = bitmap ?: return null
        val (data, jpeg) = encodeForOutput(bmp)
        val ext = if (jpeg) "jpg" else "png"
        val f = java.io.File(cacheDir, "share_preview_${System.currentTimeMillis()}.$ext")
        return try {
            f.writeBytes(data)
            Pair(f, jpeg)
        } catch (e: Exception) {
            null
        }
    }

    private fun shareImage() {
        val (f, jpeg) = cacheFile() ?: return
        val uri = org.smartiscan.notes.provider.NotesFileProvider.uriForSharedFile(f)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = if (jpeg) "image/jpeg" else "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ChooserDialog(this, send).show()
    }

    /** A11 saves into Pictures/Notes via the media store; bitmaps taller than
     *  config_longweibo_bitmap_png_maxheight (20000) go out as JPEG, and the quality
     *  steps down until the file fits under 5MB (PNG over the limit converts to JPEG). */
    private fun saveToPictures() {
        val bmp = bitmap ?: return
        worker.execute {
            val (data, jpeg) = encodeForOutput(bmp)
            val ext = if (jpeg) "jpg" else "png"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "Notes_${System.currentTimeMillis()}.$ext")
                put(MediaStore.Images.Media.MIME_TYPE, if (jpeg) "image/jpeg" else "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Notes")
            }
            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            var ok = false
            if (uri != null) {
                ok = contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(data)
                    true
                } == true
            }
            runOnUiThread {
                org.smartiscan.ui.widget.TipToast.makeText(
                    this, if (ok) "已保存到 Pictures/Notes" else "保存失败",
                    org.smartiscan.ui.widget.TipToast.DURATION_SHORT,
                    org.smartiscan.ui.widget.TipToast.STYLE_STANDARD
                ).show(this)
            }
        }
    }

    /** A11 encode pipeline shared by save and share: over MAX_HEIGHT forces JPEG;
     *  PNG over 5MB converts to JPEG; quality steps down until under 5MB. */
    private fun encodeForOutput(bmp: android.graphics.Bitmap): Pair<ByteArray, Boolean> {
        var jpeg = bmp.height > LongImageRenderer.MAX_HEIGHT
        var data = encode(bmp, jpeg, 100)
        if (!jpeg && data.size > SIZE_CAP) {
            jpeg = true
            data = encode(bmp, true, 100)
        }
        var quality = 90
        while (data.size > SIZE_CAP && quality >= 10) {
            data = encode(bmp, true, quality)
            quality -= 20
        }
        return Pair(data, jpeg)
    }

    private fun encode(bmp: android.graphics.Bitmap, jpeg: Boolean, quality: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        bmp.compress(if (jpeg) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG, quality, out)
        return out.toByteArray()
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }
}
