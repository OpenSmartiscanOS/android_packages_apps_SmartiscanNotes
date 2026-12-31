/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Long-image preview (A11 Convert2PicturePreviewActivity,
 * convert_to_picture_preview_activity_layout.xml):
 * brown immersive status bar + brown action bar (left back, right save + share
 * with 12dp gap and 2000ms debounce) over the paper-grain background and
 * preview_bg nine-patch card framing the rendered 990px stationery bitmap.
 */
package org.smartiscan.notes.share

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.ScrollView
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.Executors
import org.smartiscan.notes.NotesContract
import org.smartiscan.notes.R
import org.smartiscan.notes.data.NotesRepository
import org.smartiscan.notes.model.NoteParagraph
import org.smartiscan.notes.provider.NotesFileProvider
import org.smartiscan.notes.ui.Dimen
import org.smartiscan.notes.ui.NotesActionBar
import org.smartiscan.notes.ui.StatusBarStrip
import org.smartiscan.notes.ui.Theme
import org.smartiscan.sdk.theme.ThemeInfo
import org.smartiscan.sdk.theme.ThemeManager
import org.smartiscan.ui.Design
import org.smartiscan.ui.PageBackground
import org.smartiscan.ui.app.AlertDialog
import org.smartiscan.ui.widget.TipToast

class LongImagePreviewActivity : Activity() {
    private val SIZE_CAP = 5 * 1024 * 1024
    private val DEBOUNCE_MS = 2000L

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var bitmap: Bitmap? = null
    private var lastActionTime = 0L

    private lateinit var root: LinearLayout
    private lateinit var headerBar: RelativeLayout
    private lateinit var shadowView: View
    private lateinit var btnBack: ImageView
    private lateinit var btnSave: ImageView
    private lateinit var btnShare: ImageView
    private lateinit var scrollContent: LinearLayout
    private lateinit var cardContainer: FrameLayout
    private lateinit var imageView: ImageView

    private val themeListener = ThemeManager.ThemeListener { _: ThemeInfo ->
        main.post { applyTheme() }
    }

    companion object {
        const val EXTRA_NOTES_ID = "notes_id"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(
            android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT
        ) { finish() }

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = false
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                v.setPadding(0, bars.top, 0, 0)
                scrollContent.setPadding(
                    0,
                    Design.px(this@LongImagePreviewActivity, 5f),
                    0,
                    bars.bottom + Design.px(this@LongImagePreviewActivity, 40f)
                )
                insets
            }
        }

        // Top brown action bar (A11 convert_to_picture_preview_activity_layout: back | save + share)
        headerBar = RelativeLayout(this)
        val edge = Design.px(this, 15f)
        val gap = Design.px(this, 30f) // A11 layout_marginRight="12dp" = 30 design px

        btnBack = ImageView(this).apply {
            id = View.generateViewId()
            contentDescription = getString(R.string.long_image_back)
            setOnClickListener { finish() }
        }
        btnShare = ImageView(this).apply {
            id = View.generateViewId()
            contentDescription = getString(R.string.long_image_next)
            isEnabled = false
            alpha = 0.4f
            setOnClickListener {
                val now = SystemClock.elapsedRealtime()
                if (now - lastActionTime >= DEBOUNCE_MS) {
                    lastActionTime = now
                    shareImage()
                }
            }
        }
        btnSave = ImageView(this).apply {
            id = View.generateViewId()
            contentDescription = getString(R.string.long_image_save)
            isEnabled = false
            alpha = 0.4f
            setOnClickListener {
                val now = SystemClock.elapsedRealtime()
                if (now - lastActionTime >= DEBOUNCE_MS) {
                    lastActionTime = now
                    saveToPictures()
                }
            }
        }

        headerBar.addView(btnBack, RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.WRAP_CONTENT,
            RelativeLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            addRule(RelativeLayout.ALIGN_PARENT_LEFT)
            addRule(RelativeLayout.CENTER_VERTICAL)
            marginStart = edge
        })
        headerBar.addView(btnShare, RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.WRAP_CONTENT,
            RelativeLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            addRule(RelativeLayout.ALIGN_PARENT_RIGHT)
            addRule(RelativeLayout.CENTER_VERTICAL)
            marginEnd = edge
        })
        headerBar.addView(btnSave, RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.WRAP_CONTENT,
            RelativeLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            addRule(RelativeLayout.LEFT_OF, btnShare.id)
            addRule(RelativeLayout.CENTER_VERTICAL)
            marginEnd = gap
        })

        shadowView = View(this)
        headerBar.addView(shadowView, RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.MATCH_PARENT,
            Design.px(this, Dimen.ACTIONBAR_SHADOW_HEIGHT)
        ).apply {
            addRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
        })

        root.addView(headerBar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            Design.px(this, Dimen.ACTIONBAR_HEIGHT + Dimen.ACTIONBAR_SHADOW_HEIGHT)
        ))

        val scroll = ScrollView(this).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_ALWAYS
        }
        scrollContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, Design.px(this@LongImagePreviewActivity, 40f), 0, Design.px(this@LongImagePreviewActivity, 40f))
        }
        cardContainer = FrameLayout(this)
        imageView = ImageView(this).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        cardContainer.addView(imageView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER_HORIZONTAL
        ))
        scrollContent.addView(cardContainer, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        scroll.addView(scrollContent, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ))
        root.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        setContentView(root)
        StatusBarStrip.install(this)
        applyTheme()
        ThemeManager.from(this).addListener(mainExecutor, themeListener)

        val noteId = intent.getLongExtra(EXTRA_NOTES_ID, -1L)
        worker.execute {
            val entry = NotesRepository.queryNoteById(this, noteId)
            if (entry != null) {
                val paragraphs = if (entry.formatMode == NotesContract.FORMAT_MARKDOWN) {
                    NoteParagraph.parseMarkdown(entry.detail)
                } else {
                    NoteParagraph.parse(entry.detail, entry.rtfStyle)
                }
                val result = LongImageRenderer.render(this, paragraphs)
                runOnUiThread {
                    if (result != null) {
                        bitmap = result.bitmap
                        imageView.setImageBitmap(result.bitmap)
                        btnSave.isEnabled = true
                        btnShare.isEnabled = true
                        btnSave.alpha = 1f
                        btnShare.alpha = 1f
                    } else {
                        if (LongImageRenderer.lastOverflow) {
                            AlertDialog.Builder(this)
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

    private fun applyTheme() {
        StatusBarStrip.refresh(this)
        root.background = Theme.drawable(this, "app.notes.bg.page") ?: PageBackground.create(this)
        (scrollContent.parent as View).foreground = Theme.topShadow(this)
        headerBar.background = Theme.tiled(this, "app.notes.titlebar.bg")
            ?: ColorDrawable(StatusBarStrip.FALLBACK_BROWN)
        shadowView.setPadding(0, 0, 0, 0)
        shadowView.background = Theme.drawable(this, "app.notes.titlebar.shadow")
            ?: ColorDrawable(0x22000000)
        btnBack.setImageDrawable(NotesActionBar.iconOrFallback(this, "app.notes.titlebar.btn_back", "←"))
        btnSave.setImageDrawable(NotesActionBar.iconOrFallback(this, "app.notes.titlebar.btn_save", "↓"))
        btnShare.setImageDrawable(NotesActionBar.iconOrFallback(this, "app.notes.titlebar.btn_share", "↗"))
        cardContainer.setPadding(0, 0, 0, 0)
        val previewFrame = Theme.drawable(this, "app.notes.longimage.preview_bg")
        if (previewFrame != null) {
            cardContainer.background = android.graphics.drawable.InsetDrawable(previewFrame, Design.px(this, 5f), Design.px(this, 6f), Design.px(this, 5f), Design.px(this, 6f))
            val inset = Design.px(this, 45f)
            cardContainer.setPadding(inset, inset, inset, inset)
        } else {
            val pad = Design.px(this, 16f)
            cardContainer.background = GradientDrawable().apply {
                setColor(Color.WHITE)
                setStroke(Design.pxSize(this@LongImagePreviewActivity, 2f), 0x22000000)
            }
            cardContainer.setPadding(pad, pad, pad, pad)
        }
    }

    private fun cacheFile(): Pair<File, Boolean>? {
        val bmp = bitmap ?: return null
        val (data, jpeg) = encodeForOutput(bmp)
        val ext = if (jpeg) "jpg" else "png"
        val dir = File(cacheDir, "shared_image").apply { mkdirs() }
        val f = File(dir, "share_preview_${System.currentTimeMillis()}.$ext")
        return try {
            f.writeBytes(data)
            Pair(f, jpeg)
        } catch (e: Exception) {
            null
        }
    }

    private fun shareImage() {
        worker.execute {
            val cached = cacheFile() ?: return@execute
            main.post {
                if (isDestroyed || isFinishing) return@post
                val uri = NotesFileProvider.uriForSharedFile(cached.first)
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = if (cached.second) "image/jpeg" else "image/png"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = android.content.ClipData.newRawUri("", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                ChooserDialog(this, send).show()
            }
        }
    }

    private fun saveToPictures() {
        val bmp = bitmap ?: return
        val freeBytes = Environment.getExternalStorageDirectory().usableSpace
        if (freeBytes < 50L * 1024L * 1024L) {
            TipToast.makeText(
                this, "存储空间不足", TipToast.DURATION_SHORT, TipToast.STYLE_STANDARD
            ).show(this)
            return
        }
        worker.execute {
            val (data, jpeg) = encodeForOutput(bmp)
            val ext = if (jpeg) "jpg" else "png"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "Notes_${System.currentTimeMillis()}.$ext")
                put(MediaStore.Images.Media.MIME_TYPE, if (jpeg) "image/jpeg" else "image/png")
                put(MediaStore.Images.Media.IS_PENDING, 1)
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Notes")
            }
            var uri: android.net.Uri? = null
            var ok = false
            try {
                if (data.size <= SIZE_CAP) {
                    val target = requireNotNull(contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
                    uri = target
                    requireNotNull(contentResolver.openOutputStream(target)).use { it.write(data) }
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    ok = contentResolver.update(target, values, null, null) == 1
                }
            } catch (_: Exception) {
                // A failed export must not publish a truncated photo.
            } finally {
                if (!ok && uri != null) runCatching { contentResolver.delete(uri, null, null) }
            }
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                TipToast.makeText(
                    this, if (ok) "已保存到 Pictures/Notes" else "保存失败",
                    TipToast.DURATION_SHORT,
                    TipToast.STYLE_STANDARD
                ).show(this)
            }
        }
    }

    private fun encodeForOutput(bmp: Bitmap): Pair<ByteArray, Boolean> {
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

    private fun encode(bmp: Bitmap, jpeg: Boolean, quality: Int): ByteArray {
        val out = ByteArrayOutputStream()
        bmp.compress(if (jpeg) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG, quality, out)
        return out.toByteArray()
    }

    override fun onDestroy() {
        ThemeManager.from(this).removeListener(themeListener)
        worker.shutdown()
        super.onDestroy()
    }
}
