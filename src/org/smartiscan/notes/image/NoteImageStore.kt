/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Attachment storage (A11 image_attch/ semantics):
 *  - imported images are sampled below the decode cap and re-encoded as JPEG,
 *    quality 100 dropping by 5 until under 5MB (already-compact JPEG sources are copied)
 *  - file names are generated locally (Notes_<time>.jpg); external paths are never trusted
 *  - delete/rename validate the bare name to block path traversal
 */
package org.smartiscan.notes.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import org.smartiscan.notes.NotesContract

object NoteImageStore {
    /** decode cap: A11 uses max(GL_MAX_TEXTURE_SIZE, 4096); 4096 is the floor and what we
     *  use at import time (the GL value only matters for display-time sampling). */
    const val DECODE_CAP = 4096

    fun attachDir(context: Context): File {
        val dir = File(context.filesDir, NotesContract.ATTACH_DIR)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun isValidName(name: String): Boolean {
        if (name.isEmpty() || name.length > 128) return false
        if (name.contains("/") || name.contains("\\") || name.contains("..") || name.contains("%")) return false
        return true
    }

    fun fileFor(context: Context, name: String): File? {
        if (!isValidName(name)) return null
        return File(attachDir(context), name)
    }

    fun isSavedName(name: String): Boolean = name.startsWith(NotesContract.ATTACH_PREFIX)

    fun generateName(): String =
        NotesContract.ATTACH_PREFIX + System.currentTimeMillis() + ".jpg"

    fun generateCropName(): String {
        val now = java.text.SimpleDateFormat("MMdd_HHmmss", Locale.US).format(java.util.Date())
        return "_Notes_$now.jpg"
    }

    data class ImportResult(val name: String, val width: Int, val height: Int)

    /**
     * Import an image from a content/file Uri into the attachment directory.
     * Returns null on failure (unreadable, not an image, too large to decode safely).
     * Runs synchronously — call off the main thread.
     */
    fun importFromUri(context: Context, uri: Uri): ImportResult? {
        val resolver = context.contentResolver
        val bytes = try {
            resolver.openInputStream(uri)?.use { input ->
                val cap = 64L * 1024 * 1024
                val buf = java.io.ByteArrayOutputStream()
                val tmp = ByteArray(8192)
                var total = 0L
                while (true) {
                    val r = input.read(tmp)
                    if (r < 0) break
                    total += r
                    if (total > cap) return null
                    buf.write(tmp, 0, r)
                }
                buf.toByteArray()
            }
        } catch (e: Exception) {
            android.util.Log.w(TAG, "import open failed uri=$uri", e)
            null
        } ?: return null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            android.util.Log.w(TAG, "import decode-bounds failed uri=$uri w=${bounds.outWidth}")
            return null
        }
        if (bounds.outWidth > 20000 || bounds.outHeight > 20000) return null

        val sample = computeSampleSize(bounds.outWidth, bounds.outHeight, DECODE_CAP)
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = try {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        } catch (e: OutOfMemoryError) {
            null
        } ?: return null

        val name = generateName()
        val outFile = File(attachDir(context), name)
        var quality = 100
        var ok = false
        while (quality >= 40) {
            try {
                FileOutputStream(outFile).use { fos ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, quality, fos)
                }
            } catch (e: Exception) {
                break
            }
            if (outFile.length() < NotesContract.IMAGE_JPEG_MAX_BYTES) {
                ok = true
                break
            }
            quality -= 5
        }
        bitmap.recycle()
        if (!ok) {
            outFile.delete()
            return null
        }
        return ImportResult(name, bounds.outWidth, bounds.outHeight)
    }

    /** copy a file already inside the attachment dir to a new generated name (A11 copyImageFile). */
    fun copyAndRename(context: Context, name: String): String? {
        val src = fileFor(context, name) ?: return null
        if (!src.exists()) return null
        val newName = generateName()
        val dst = File(attachDir(context), newName)
        return try {
            src.inputStream().use { input -> FileOutputStream(dst).use { input.copyTo(it) } }
            newName
        } catch (e: Exception) {
            dst.delete()
            null
        }
    }

    fun delete(context: Context, name: String): Boolean {
        val f = fileFor(context, name) ?: return false
        return !f.exists() || f.delete()
    }

    private const val TAG = "NoteImageStore"

    fun computeSampleSize(width: Int, height: Int, cap: Int): Int {
        var sample = 1
        while (width / sample > cap || height / sample > cap) {
            sample *= 2
        }
        return sample
    }
}
