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
                        finish()
                    }
                }
            } else {
                runOnUiThread { finish() }
            }
        }
    }

    private fun cacheFile(): File? {
        val bmp = bitmap ?: return null
        return LongImageRenderer.saveToCache(this, bmp, "share_preview_${System.currentTimeMillis()}.png")
    }

    private fun shareImage() {
        val f = cacheFile() ?: return
        val uri = org.smartiscan.notes.provider.NotesFileProvider.uriForSharedFile(f)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ChooserDialog(this, send).show()
    }

    /** A11 saves into Pictures/Notes via the media store. */
    private fun saveToPictures() {
        val bmp = bitmap ?: return
        worker.execute {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "Notes_${System.currentTimeMillis()}.png")
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Notes")
            }
            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            var ok = false
            if (uri != null) {
                ok = contentResolver.openOutputStream(uri)?.use { out ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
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

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }
}
