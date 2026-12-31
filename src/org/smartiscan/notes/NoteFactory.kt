/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Note creation pipeline (A11 NotesDataHelper.createNoteData + CreateNotesActivity.makeContent):
 * builds the detail text from shared/incoming parts, derives title/format/favorite defaults
 * and the ContentValues for insertion. Image parts are imported into the attachment store
 * synchronously (call buildShareDetail off the main thread).
 */
package org.smartiscan.notes

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import java.io.BufferedReader
import java.io.InputStreamReader
import org.smartiscan.notes.data.NotesPrefs
import org.smartiscan.notes.NotesFileColumns as NF
import org.smartiscan.notes.image.NoteImageStore
import org.smartiscan.notes.model.DetailText
import org.smartiscan.notes.model.ImageTag

object NoteFactory {

    /** A11: text segments join with \n only between adjacent text paragraphs (plain mode serialization);
     *  share-created content uses the plain join, images carry their bare tag. */
    fun buildShareDetail(context: Context, text: String?, imageUris: List<Uri>?, mimeType: String?): String? {
        val parts = ArrayList<String>()
        if (!text.isNullOrEmpty()) {
            parts.add(limitText(text))
        }
        if (imageUris != null) {
            var imageCount = 0
            for (uri in imageUris) {
                if (imageCount >= NotesContract.MAX_IMAGE_COUNT) break
                val mime = mimeTypeOf(context, uri) ?: mimeType ?: continue
                when {
                    mime.startsWith("video/") || mime.startsWith("audio/") -> continue
                    mime == "text/plain" || mime.startsWith("text/") -> {
                        val content = readTextFromUri(context, uri)
                        if (!content.isNullOrEmpty()) parts.add(limitText(content))
                    }
                    mime.startsWith("image/") -> {
                        val imported = NoteImageStore.importFromUri(context, uri) ?: continue
                        imageCount++
                        parts.add(ImageTag.build(imported.width, imported.height, "", imported.name))
                    }
                }
            }
        }
        if (parts.isEmpty()) return null
        return parts.joinToString("\n")
    }

    /** hard limits from A11 Constants: 30000 chars / 3000 lines; overflow is cut. */
    fun limitText(text: String): String {
        var t = text
        if (t.length > NotesContract.MAX_LEN) {
            val limit = NotesContract.MAX_LEN
            t = t.take(if (t[limit - 1].isHighSurrogate()) limit - 1 else limit)
        }
        var lines = 1
        var idx = 0
        while (true) {
            idx = t.indexOf('\n', idx)
            if (idx < 0) break
            lines++
            if (lines > NotesContract.MAX_LINE) {
                return t.substring(0, idx)
            }
            idx++
        }
        return t
    }

    fun mimeTypeOf(context: Context, uri: Uri): String? {
        val scheme = uri.scheme ?: return null
        return when (scheme) {
            "content" -> runCatching { context.contentResolver.getType(uri) }.getOrNull()
            "file" -> {
                val ext = MimeTypeMap.getFileExtensionFromUrl(uri.encodedPath)?.lowercase()
                if (ext.isNullOrEmpty()) null else MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            }
            else -> null
        }
    }

    fun readTextFromUri(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val cap = 1024 * 1024
                val sb = StringBuilder()
                val reader = BufferedReader(InputStreamReader(input))
                val buf = CharArray(4096)
                var total = 0
                while (true) {
                    val r = reader.read(buf)
                    if (r < 0) break
                    total += r
                    if (total > cap) break
                    sb.append(buf, 0, r)
                }
                sb.toString()
            }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * A11 createNoteData + buildContentsValuesByNotesData for a fresh note.
     * folderId is the *logical* folder the user is in; physical storage uses 1 for original-pos folders.
     */
    fun buildInsertValues(
        context: Context,
        detail: String,
        logicalFolderId: Int,
        callInfo: String? = null,
        callNumbers: Array<String>? = null
    ): ContentValues {
        val physicalFolder =
            if (isOriginalPosFolder(logicalFolderId)) NotesContract.FOLDER_ALL else logicalFolderId
        val formatMode = NotesPrefs.defaultTextFormat(context)
        var title = DetailText.generateTitle(detail)
        if (title.isEmpty() && DetailText.hasImage(detail)) {
            title = context.getString(R.string.image_note)
        }
        val v = ContentValues()
        v.put(NF.DETAIL, detail)
        v.put(NF.TITLE, title)
        v.put(NF.MODIFY_TIME, System.currentTimeMillis())
        v.put(NF.NOTEFOLDERID, physicalFolder)
        v.put(NF.FOLDER_TYPE, NotesContract.FOLDER_TYPE_NORMAL)
        v.put(NF.FORMAT_MODE, formatMode)
        v.put(NF.MARKDOWN, if (formatMode == NotesContract.FORMAT_MARKDOWN) 1 else 0)
        v.put(NF.FAVORITE, if (logicalFolderId == NotesContract.FOLDER_STARRED) 1 else 0)
        if (callInfo != null || callNumbers != null) {
            v.put(NF.CALL_TIMESTAMP, System.currentTimeMillis())
            if (callInfo != null) v.put(NF.CALL_NAME, callInfo)
            if (!callNumbers.isNullOrEmpty()) {
                v.put(NF.CALL_NUMBER, callNumbers.joinToString("%"))
            }
        }
        return v
    }

    private fun isOriginalPosFolder(id: Int) =
        id == NotesContract.FOLDER_ALL || id == NotesContract.FOLDER_STARRED || id == NotesContract.FOLDER_IN_CALL

}
