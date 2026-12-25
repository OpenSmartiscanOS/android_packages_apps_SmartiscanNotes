/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Minimal file-serving provider for note attachments (the A11 FileProvider use):
 * content://org.smartiscan.notes.fileprovider/attach/<name> serves files from the
 * image_attch directory read-only. Names are validated against path traversal; nothing
 * outside the attachment directory is ever exposed. Exported so share targets can read;
 * no write/delete/open-file-for-write is supported.
 */
package org.smartiscan.notes.provider

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileNotFoundException
import org.smartiscan.notes.NotesContract
import org.smartiscan.notes.image.NoteImageStore

class NotesFileProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    private fun resolveFile(uri: Uri): File? {
        val segments = uri.pathSegments
        if (segments.size != 2) return null
        val name = segments[1]
        return when (segments[0]) {
            "attach" -> {
                if (!NoteImageStore.isValidName(name)) return null
                val f = NoteImageStore.fileFor(context!!, name) ?: return null
                if (f.exists() && f.isFile) f else null
            }
            // rendered long images shared out of the cache directory
            "shared" -> {
                if (!VALID_SHARE_NAME.matches(name)) return null
                val f = File(context!!.cacheDir, "shared_image/$name")
                if (f.exists() && f.isFile &&
                    f.canonicalPath.startsWith(File(context!!.cacheDir, "shared_image").canonicalPath)
                ) f else null
            }
            else -> null
        }
    }



    companion object {
        private val VALID_SHARE_NAME = Regex("[A-Za-z0-9_.-]+")

        fun uriFor(name: String): Uri {
            return Uri.Builder()
                .scheme("content")
                .authority(NotesContract.FILE_AUTHORITY)
                .appendPath("attach")
                .appendPath(name)
                .build()
        }

        fun uriForSharedFile(file: File): Uri {
            return Uri.Builder()
                .scheme("content")
                .authority(NotesContract.FILE_AUTHORITY)
                .appendPath("shared")
                .appendPath(file.name)
                .build()
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        if (mode != "r" && mode != "rt") throw FileNotFoundException("read-only provider")
        val f = resolveFile(uri) ?: throw FileNotFoundException("not found")
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String? {
        val f = resolveFile(uri) ?: return null
        val ext = MimeTypeMap.getFileExtensionFromUrl(f.name)?.lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        val f = resolveFile(uri) ?: return null
        val cols = projection?.toList() ?: listOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cursor = MatrixCursor(cols.toTypedArray())
        val row = cols.map { col ->
            when (col) {
                OpenableColumns.DISPLAY_NAME -> f.name
                OpenableColumns.SIZE -> f.length()
                else -> null
            }
        }.toTypedArray()
        cursor.addRow(row)
        return cursor
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
