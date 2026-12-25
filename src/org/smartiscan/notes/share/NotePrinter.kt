/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Print support (A11 "打印" menu item, user decision: keep): renders the note
 * with the same long-image pipeline and hands the bitmap pages to the framework
 * PrintManager through a PrintDocumentAdapter — pure framework API, no AndroidX.
 */
package org.smartiscan.notes.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.print.pdf.PrintedPdfDocument
import java.io.FileOutputStream
import org.smartiscan.notes.data.NotesRepository
import org.smartiscan.notes.model.NoteParagraph

object NotePrinter {

    fun print(context: Context, noteId: Long) {
        val entry = NotesRepository.queryNoteById(context, noteId) ?: return
        val pm = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
        pm.print("notes_$noteId", Adapter(context, entry.detail, entry.rtfStyle, entry.formatMode), null)
    }

    private class Adapter(
        private val context: Context,
        private val detail: String?,
        private val rtfStyle: String?,
        private val formatMode: Int
    ) : PrintDocumentAdapter() {

        private var bitmap: Bitmap? = null
        private var pdf: PrintedPdfDocument? = null

        override fun onLayout(
            oldAttributes: PrintAttributes?, newAttributes: PrintAttributes?,
            cancellationSignal: CancellationSignal?,
            callback: LayoutResultCallback?, extras: Bundle?
        ) {
            if (cancellationSignal?.isCanceled == true) {
                callback?.onLayoutCancelled()
                return
            }
            if (bitmap == null) {
                val paragraphs = if (formatMode == org.smartiscan.notes.NotesContract.FORMAT_MARKDOWN) {
                    NoteParagraph.parseMarkdown(detail)
                } else {
                    NoteParagraph.parse(detail, rtfStyle)
                }
                bitmap = LongImageRenderer.render(context, paragraphs)?.bitmap
            }
            if (bitmap == null) {
                callback?.onLayoutFailed("nothing to print")
                return
            }
            callback?.onLayoutFinished(
                PrintDocumentInfo.Builder("note.pdf")
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .setPageCount(1)
                    .build(), true)
        }

        override fun onWrite(
            pages: Array<out PageRange>?, destination: ParcelFileDescriptor?,
            cancellationSignal: CancellationSignal?, callback: WriteResultCallback?
        ) {
            val bmp = bitmap
            if (bmp == null || destination == null) {
                callback?.onWriteFailed("nothing to print")
                return
            }
            try {
                val attrs = PrintAttributes.Builder()
                    .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                    .setResolution(PrintAttributes.Resolution("notes", "notes", 300, 300))
                    .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                    .build()
                val doc = PrintedPdfDocument(context, attrs)
                pdf = doc
                val page = doc.startPage(0)
                val canvas: Canvas = page.canvas
                canvas.drawColor(Color.WHITE)
                val pageW = canvas.width.toFloat()
                val pageH = canvas.height.toFloat()
                val scale = minOf(pageW / bmp.width, pageH / bmp.height)
                val w = bmp.width * scale
                val h = bmp.height * scale
                val left = (pageW - w) / 2f
                val top = (pageH - h) / 2f
                canvas.drawBitmap(bmp, null, RectF(left, top, left + w, top + h), Paint(Paint.FILTER_BITMAP_FLAG))
                doc.finishPage(page)
                FileOutputStream(destination.fileDescriptor).use { out ->
                    doc.writeTo(out)
                }
                doc.close()
                callback?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (e: Exception) {
                callback?.onWriteFailed(e.message)
            }
        }
    }
}
