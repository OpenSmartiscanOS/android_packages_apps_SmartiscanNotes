/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * App-side data API. Combines the semantics of A11 NotesDao + NotesDatabaseUtil +
 * FolderPresenterImpl. Everything goes through the ContentResolver into our own provider,
 * so in-app and cross-component access share one implementation.
 *
 * Folder model (A11): the four preset folders are virtual views over notes_file:
 *   1 全部便签  all non-trashed notes        (notefolderid is the physical folder)
 *   2 加星      favorite = 1
 *   3 回收站    folder_type = 3
 *   4 通话中的  call_timestamp > 0
 * Notes physically belong to notefolderid (1 = unfiled); user folders start at 100.
 * Ordering: folders 1/2/4 sort by global pos DESC, user folders and the recycle bin
 * by position_in_folder DESC; ties break on modify_time DESC.
 */
package org.smartiscan.notes.data

import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import org.smartiscan.notes.NotesContract
import org.smartiscan.notes.NotesFileColumns as NF
import org.smartiscan.notes.NotesFolderColumns as NFD
import org.smartiscan.notes.NotesPosColumns as NP
import org.smartiscan.notes.model.DetailText

object NotesRepository {
    // UI snapshots, changes of folder and subsequent list reads must keep submission order.
    internal val worker = java.util.concurrent.Executors.newSingleThreadExecutor()


    // ------------------------------------------------------------------ row model

    data class NoteEntry(
        val id: Long,
        val modifyTime: Long,
        val favorite: Boolean,
        val callTimestamp: Long,
        val callNumber: String?,
        val callName: String?,
        val title: String?,
        val detail: String?,
        val thumbPic: String?,
        val markdown: Boolean,
        val presetTip: Boolean,
        val folderId: Int,
        val positionInFolder: Int,
        val deletedTime: Long,
        val folderType: Int,
        val rtfStyle: String?,
        val formatMode: Int,
        val editTime: Long,
        val pos: Long
    ) {
        val inTrash get() = folderType == NotesContract.FOLDER_TYPE_TRASHED
    }

    fun noteFromCursor(c: Cursor): NoteEntry {
        fun col(name: String) = c.getColumnIndex(name)
        fun str(name: String): String? = col(name).takeIf { it >= 0 }?.let { if (c.isNull(it)) null else c.getString(it) }
        fun long(name: String, def: Long = 0) = col(name).takeIf { it >= 0 }?.let { if (c.isNull(it)) def else c.getLong(it) } ?: def
        fun int(name: String, def: Int = 0) = col(name).takeIf { it >= 0 }?.let { if (c.isNull(it)) def else c.getInt(it) } ?: def
        return NoteEntry(
            id = long(NF.ID),
            modifyTime = long(NF.MODIFY_TIME),
            favorite = int(NF.FAVORITE) == 1,
            callTimestamp = long(NF.CALL_TIMESTAMP),
            callNumber = str(NF.CALL_NUMBER),
            callName = str(NF.CALL_NAME),
            title = str(NF.TITLE),
            detail = str(NF.DETAIL),
            thumbPic = str(NF.THUMB_PIC),
            markdown = int(NF.MARKDOWN) == 1,
            presetTip = int(NF.PRESET_TIP) == 1,
            folderId = int(NF.NOTEFOLDERID, 1),
            positionInFolder = int(NF.POSITION_IN_FOLDER),
            deletedTime = long(NF.DELETED_TIME),
            folderType = int(NF.FOLDER_TYPE),
            rtfStyle = str(NF.RTF_STYLE),
            formatMode = int(NF.FORMAT_MODE),
            editTime = long(NF.EDIT_TIME),
            pos = long(NP.POS, -1)
        )
    }

    data class FolderEntry(
        val id: Int,
        val title: String?,
        val count: Int,
        val preset: Boolean,
        val position: Int,
        val createTime: Long,
        val modifyTime: Long
    )

    fun folderFromCursor(c: Cursor): FolderEntry {
        fun col(name: String) = c.getColumnIndex(name)
        fun str(name: String): String? = col(name).takeIf { it >= 0 }?.let { if (c.isNull(it)) null else c.getString(it) }
        fun long(name: String, def: Long = 0) = col(name).takeIf { it >= 0 }?.let { if (c.isNull(it)) def else c.getLong(it) } ?: def
        fun int(name: String, def: Int = 0) = col(name).takeIf { it >= 0 }?.let { if (c.isNull(it)) def else c.getInt(it) } ?: def
        return FolderEntry(
            id = int(NFD.ID), title = str(NFD.TITLE), count = int(NFD.COUNT),
            preset = int(NFD.PRESET) == 1, position = int(NFD.POSITION),
            createTime = long(NFD.CREATE_TIME), modifyTime = long(NFD.MODIFY_TIME)
        )
    }

    fun isOriginalPosFolder(id: Int) =
        id == NotesContract.FOLDER_ALL || id == NotesContract.FOLDER_STARRED || id == NotesContract.FOLDER_IN_CALL

    // ------------------------------------------------------------------ queries

    /** A11 buildQueryNotesByFolderId. */
    fun folderSelection(folderId: Int): Pair<String, Array<String>?> {
        val sb = StringBuilder("deleted != 1")
        if (folderId == NotesContract.FOLDER_STARRED) sb.append(" AND favorite = 1")
        if (folderId == NotesContract.FOLDER_IN_CALL) sb.append(" AND call_timestamp > 0")
        if (folderId == NotesContract.FOLDER_RECYCLE_BIN) sb.append(" AND folder_type = 3")
        else sb.append(" AND folder_type != 3")
        if (folderId >= NotesContract.FOLDER_USER_BASE) sb.append(" AND notefolderid = $folderId")
        return sb.toString() to null
    }

    /** A11 getQueryOrderForNote. */
    fun folderSortOrder(folderId: Int): String =
        if (!isOriginalPosFolder(folderId)) "position_in_folder DESC, modify_time DESC"
        else "pos DESC, modify_time DESC"

    fun queryNotes(context: Context, folderId: Int, nonEmptyOnly: Boolean = false, excludeSecure: Boolean = false): Cursor? {
        val (sel, args) = folderSelection(folderId)
        val contents = if (nonEmptyOnly) "$sel AND detail != \"\"" else sel
        val s = if (excludeSecure) "$contents AND secure = 0" else contents
        return context.contentResolver.query(
            Uri.parse(NotesContract.URI_NOTES), NF.FULL_PROJECTION, s, args, folderSortOrder(folderId)
        )
    }

    fun queryNoteById(context: Context, id: Long): NoteEntry? {
        val c = context.contentResolver.query(
            ContentUris.withAppendedId(Uri.parse(NotesContract.URI_NOTES), id),
            NF.FULL_PROJECTION, null, null, null
        ) ?: return null
        c.use {
            return if (it.moveToFirst()) noteFromCursor(it) else null
        }
    }

    fun searchNotes(context: Context, key: String, folderId: Int): Cursor? {
        val (base, _) = folderSelection(folderId)
        val sel = "$base AND " + DetailText.createSearchSelection()
        return context.contentResolver.query(
            Uri.parse(NotesContract.URI_USER_SEARCH), NF.FULL_PROJECTION,
            sel, DetailText.searchArgs(key), folderSortOrder(folderId)
        )
    }

    /** recent note for the shortcut: newest non-trashed, non-deleted note. */
    fun queryMostRecentNoteId(context: Context): Long {
        val c = context.contentResolver.query(
            Uri.parse(NotesContract.URI_NOTES), arrayOf(NF.ID),
            "deleted != 1 AND folder_type != 3 AND secure = 0", null, "modify_time DESC"
        ) ?: return -1
        c.use { return if (it.moveToFirst()) it.getLong(0) else -1 }
    }

    fun queryFolders(context: Context): Cursor? {
        return context.contentResolver.query(
            Uri.parse(NotesContract.URI_FOLDERS), null,
            "deleted != 1", null, "position DESC, modify_time DESC"
        )
    }

    fun queryFolderNotesCount(context: Context, folderId: Int): Int {
        val (sel, args) = folderSelection(folderId)
        val c = context.contentResolver.query(
            Uri.parse(NotesContract.URI_NOTES), arrayOf("count(*)"), sel, args, null
        ) ?: return 0
        c.use { return if (it.moveToFirst()) it.getInt(0) else 0 }
    }

    fun maxPos(context: Context): Int {
        val c = context.contentResolver.query(
            Uri.parse(NotesContract.URI_NOTES), arrayOf("max(pos)"),
            "deleted != 1 AND folder_type != 3", null, null
        ) ?: return -1
        c.use { return if (it.moveToFirst() && !it.isNull(0)) it.getInt(0) else -1 }
    }

    fun maxPosInFolder(context: Context, folderId: Int): Int {
        if (isOriginalPosFolder(folderId)) return -1
        val (base, args) = run {
            val sb = StringBuilder("deleted != 1")
            if (folderId == NotesContract.FOLDER_RECYCLE_BIN) sb.append(" AND folder_type = 3")
            else sb.append(" AND folder_type != 3")
            if (folderId >= NotesContract.FOLDER_USER_BASE) sb.append(" AND notefolderid = $folderId")
            sb.toString() to null
        }
        val c = context.contentResolver.query(
            Uri.parse(NotesContract.URI_NOTES), arrayOf("max(position_in_folder)"), base, args, null
        ) ?: return -1
        c.use { return if (it.moveToFirst() && !it.isNull(0)) it.getInt(0) else -1 }
    }

    // ------------------------------------------------------------------ note operations

    fun insertNote(context: Context, values: ContentValues, keepPosition: Boolean = false): Uri? {
        var uri = Uri.parse(NotesContract.URI_NOTES)
        if (keepPosition) {
            uri = uri.buildUpon().appendQueryParameter(NotesContract.PARAM_KEEP_POSITION, "true").build()
        }
        return context.contentResolver.insert(uri, values)
    }

    fun updateNote(context: Context, id: Long, values: ContentValues): Int {
        return context.contentResolver.update(
            Uri.parse(NotesContract.URI_NOTES), values, "_id = $id", null
        )
    }


    /** A11 save chain for editor content writes: detail + rtf_style + regenerated title +
     *  thumb_pic + modify/edit timestamps, then updatePositionToMax (note floats to top). */
    fun updateNoteContent(context: Context, id: Long, detail: String, rtfStyle: String, formatMode: Int) {
        var title = DetailText.generateTitle(detail)
        if (title.isEmpty() && DetailText.hasImage(detail)) {
            title = context.getString(org.smartiscan.notes.R.string.image_note)
        }
        val now = System.currentTimeMillis()
        val v = ContentValues().apply {
            put(NF.DETAIL, detail)
            put(NF.RTF_STYLE, rtfStyle)
            put(NF.TITLE, title)
            put(NF.THUMB_PIC, if (detail.isEmpty()) "" else org.smartiscan.notes.model.ImageTag.firstImageName(detail) ?: "")
            put(NF.FORMAT_MODE, formatMode)
            put(NF.MARKDOWN, if (formatMode == NotesContract.FORMAT_MARKDOWN) 1 else 0)
            put(NF.MODIFY_TIME, now)
            put(NF.EDIT_TIME, now)
        }
        updateNote(context, id, v)
        val folderId = queryNoteById(context, id)?.folderId ?: NotesContract.FOLDER_ALL
        updatePositionToMax(context, id, folderId)
    }

    /** delete the note row entirely (empty-note exit behavior). */
    fun deleteNoteRow(context: Context, id: Long) {
        context.contentResolver.delete(
            Uri.parse(NotesContract.URI_NOTES), "_id = $id", null)
    }

    /** A11 starNote: favorite flag + edit_time. */
    fun starNote(context: Context, id: Long, star: Boolean) {
        val v = ContentValues().apply {
            put(NF.FAVORITE, if (star) 1 else 0)
            put(NF.EDIT_TIME, System.currentTimeMillis())
        }
        updateNote(context, id, v)
    }

    /** A11 moveNote2Folder (folder 3 means trash; original-pos folders physically live in folder 1). */
    fun moveNoteToFolder(context: Context, noteId: Long, folderId: Int) {
        if (folderId < 0) return
        if (folderId == NotesContract.FOLDER_RECYCLE_BIN) {
            moveNoteToTrash(context, noteId)
            return
        }
        val v = ContentValues().apply {
            put(NF.FOLDER_TYPE, NotesContract.FOLDER_TYPE_NORMAL)
            put(NF.NOTEFOLDERID, if (isOriginalPosFolder(folderId)) NotesContract.FOLDER_ALL else folderId)
            if (folderId == NotesContract.FOLDER_STARRED) put(NF.FAVORITE, 1)
            if (!isOriginalPosFolder(folderId)) {
                put(NF.POSITION_IN_FOLDER, maxPosInFolder(context, folderId) + 1)
            }
        }
        updateNote(context, noteId, v)
    }

    /** A11 moveNoteToTrash: folder_type=3, favorite cleared, edit_time, positioned at trash top. */
    fun moveNoteToTrash(context: Context, noteId: Long) {
        val v = ContentValues().apply {
            put(NF.FOLDER_TYPE, NotesContract.FOLDER_TYPE_TRASHED)
            put(NF.FAVORITE, 0)
            put(NF.EDIT_TIME, System.currentTimeMillis())
            put(NF.DELETED_TIME, System.currentTimeMillis())
            put(NF.POSITION_IN_FOLDER, maxPosInFolder(context, NotesContract.FOLDER_RECYCLE_BIN) + 1)
        }
        updateNote(context, noteId, v)
    }

    /** A11 restoreNoteFromTrash: back to the stored folder; if that folder row is gone, folder 1. */
    fun restoreNoteFromTrash(context: Context, noteId: Long) {
        val v = ContentValues().apply {
            put(NF.FOLDER_TYPE, NotesContract.FOLDER_TYPE_NORMAL)
            put(NF.EDIT_TIME, System.currentTimeMillis())
        }
        val c = context.contentResolver.query(
            Uri.parse(NotesContract.URI_NOTES), arrayOf(NF.NOTEFOLDERID), "_id = $noteId", null, null
        )
        var folderId = NotesContract.FOLDER_ALL
        c?.use {
            if (it.moveToFirst()) folderId = it.getInt(0)
        }
        val fc = context.contentResolver.query(
            Uri.parse(NotesContract.URI_FOLDERS), arrayOf("_id"), "_id = $folderId AND deleted != 1", null, null
        )
        val exists = fc?.use { it.moveToFirst() } == true
        if (!exists) {
            folderId = NotesContract.FOLDER_ALL
            v.put(NF.NOTEFOLDERID, NotesContract.FOLDER_ALL)
        }
        if (!isOriginalPosFolder(folderId)) {
            v.put(NF.POSITION_IN_FOLDER, maxPosInFolder(context, folderId) + 1)
        }
        updateNote(context, noteId, v)
    }

    /** permanent delete: hard-delete the row (no sync tombstones); attachments are removed by the provider. */
    fun deleteNoteForever(context: Context, noteId: Long) {
        context.contentResolver.delete(Uri.parse(NotesContract.URI_NOTES), "_id = $noteId", null)
    }

    /** empty the whole recycle bin (hard delete of every trashed note). */
    fun clearTrash(context: Context) {
        context.contentResolver.delete(
            Uri.parse(NotesContract.URI_NOTES), "folder_type = ${NotesContract.FOLDER_TYPE_TRASHED}", null
        )
    }

    /** A11 updatePositionToMax: after a content save the note floats to the top of both orderings. */
    fun updatePositionToMax(context: Context, noteId: Long, folderId: Int) {
        val maxPos = maxPos(context)
        val note = queryNoteById(context, noteId) ?: return
        if (maxPos > 0 && note.pos != maxPos.toLong() && note.pos != -1L) {
            val v = ContentValues().apply { put(NP.POS, maxPos + 1) }
            context.contentResolver.update(
                Uri.parse(NotesContract.URI_NOTES_POS), v, "notesId = $noteId", null
            )
        }
        val maxInFolder = maxPosInFolder(context, folderId)
        if (maxInFolder > 0 && note.positionInFolder != maxInFolder && note.positionInFolder != -1) {
            val v = ContentValues().apply { put(NF.POSITION_IN_FOLDER, maxInFolder + 1) }
            updateNote(context, noteId, v)
        }
    }

    /** drag-reorder write-back: moves noteId directly BEFORE beforeId in the global
     *  pos ordering (null = end). The global sequence is rewritten densely so the
     *  relative order of everything else — including other folders' interleaving —
     *  is preserved exactly. */
    fun repositionNote(context: Context, noteId: Long, beforeId: Long?) {
        val rows = mutableListOf<Pair<Long, Long>>() // noteId to pos
        context.contentResolver.query(
            Uri.parse(NotesContract.URI_NOTES_POS), arrayOf("notesId", "pos"),
            null, null, "pos DESC"
        )?.use { c ->
            while (c.moveToNext()) rows.add(c.getLong(0) to c.getLong(1))
        }
        val order = rows.map { it.first }.toMutableList()
        if (noteId !in order) return
        order.remove(noteId)
        val insertAt = if (beforeId != null && beforeId in order) order.indexOf(beforeId) else order.size
        order.add(insertAt, noteId)
        val ops = ArrayList<android.content.ContentProviderOperation>()
        val total = order.size
        order.forEachIndexed { index, id ->
            val pos = total - index // first item gets the highest pos (ordering is pos DESC)
            ops.add(android.content.ContentProviderOperation.newUpdate(Uri.parse(NotesContract.URI_NOTES_POS))
                .withSelection("notesId = $id", null)
                .withValue("pos", pos)
                .build())
        }
        try {
            context.contentResolver.applyBatch(NotesContract.AUTHORITY, ops)
        } catch (e: Exception) {
            // best-effort reorder; a failed batch leaves positions unchanged
        }
    }

    // ------------------------------------------------------------------ folder operations

    const val FOLDER_ERROR_NONE = 0
    const val FOLDER_ERROR_EMPTY_NAME = 1
    const val FOLDER_ERROR_DUPLICATE = 2
    const val FOLDER_ERROR_TOO_MANY = 3

    /** A11 createFolder: trim + strip ￿, empty/dup/too-many checks, insert with timestamps. */
    fun createFolder(context: Context, rawName: String?): Pair<Int, Long> {
        val name = rawName?.trim()?.replace("￿", "") ?: ""
        if (name.isEmpty()) return FOLDER_ERROR_EMPTY_NAME to -1L
        val folders = mutableListOf<String>()
        var count = 0
        queryFolders(context)?.use { c ->
            count = c.count
            val idx = c.getColumnIndex(NFD.TITLE)
            while (c.moveToNext()) {
                if (idx >= 0) c.getString(idx)?.let { folders.add(it) }
            }
        }
        if (folders.any { it == name }) return FOLDER_ERROR_DUPLICATE to -1L
        if (count >= NotesContract.MAX_FOLDER_COUNT_WITH_PRESET) return FOLDER_ERROR_TOO_MANY to -1L
        val now = System.currentTimeMillis()
        val v = ContentValues().apply {
            put(NFD.TITLE, name)
            put(NFD.COUNT, 0)
            put(NFD.PRESET, 0)
            put(NFD.CREATE_TIME, now)
            put(NFD.MODIFY_TIME, now)
        }
        val uri = context.contentResolver.insert(Uri.parse(NotesContract.URI_FOLDERS), v)
        return if (uri == null) FOLDER_ERROR_EMPTY_NAME to -1L
        else FOLDER_ERROR_NONE to (ContentUris.parseId(uri))
    }

    /** A11 renameFolder with duplicate check. */
    fun renameFolder(context: Context, folderId: Int, rawName: String?): Int {
        val name = rawName?.trim()?.replace("￿", "") ?: ""
        if (name.isEmpty()) return FOLDER_ERROR_EMPTY_NAME
        // A11 checkFolderNameValid: any row carrying the target title fails the check,
        // including the folder being renamed itself (renaming to the same name is rejected).
        var dup = false
        queryFolders(context)?.use { c ->
            val ti = c.getColumnIndex(NFD.TITLE)
            while (c.moveToNext()) {
                if (ti >= 0 && c.getString(ti) == name) dup = true
            }
        }
        if (dup) return FOLDER_ERROR_DUPLICATE
        val v = ContentValues().apply {
            put(NFD.TITLE, name)
            put(NFD.MODIFY_TIME, System.currentTimeMillis())
        }
        context.contentResolver.update(Uri.parse(NotesContract.URI_FOLDERS), v, "_id = $folderId", null)
        return FOLDER_ERROR_NONE
    }

    /**
     * A11 deleteFolders: soft-delete the folder row; its notes either move to the trash
     * (moveNotesToTrash=true) or back to folder 1. Preset folders must never be passed here.
     */
    fun deleteFolder(context: Context, folderId: Int, moveNotesToTrash: Boolean) {
        if (folderId < NotesContract.FOLDER_USER_BASE) return
        val noteIds = mutableListOf<Long>()
        val (sel, args) = folderSelection(folderId)
        context.contentResolver.query(
            Uri.parse(NotesContract.URI_NOTES), arrayOf(NF.ID), sel, args, null
        )?.use { c ->
            while (c.moveToNext()) noteIds.add(c.getLong(0))
        }
        for (id in noteIds) {
            if (moveNotesToTrash) moveNoteToTrash(context, id)
            else moveNoteToFolder(context, id, NotesContract.FOLDER_ALL)
        }
        val v = ContentValues().apply { put(NFD.DELETED, 1) }
        context.contentResolver.update(Uri.parse(NotesContract.URI_FOLDERS), v, "_id = $folderId", null)
    }

    /** batch move used by multi-select (A11 moveNotes2Folder), positions assigned in trash/folder order. */
    fun moveNotesToTrash(context: Context, noteIds: LongArray) {
        var pos = maxPosInFolder(context, NotesContract.FOLDER_RECYCLE_BIN) + 1
        val now = System.currentTimeMillis()
        val ops = ArrayList<ContentProviderOperation>()
        for (id in noteIds) {
            val v = ContentValues().apply {
                put(NF.FOLDER_TYPE, NotesContract.FOLDER_TYPE_TRASHED)
                put(NF.FAVORITE, 0)
                put(NF.EDIT_TIME, now)
                put(NF.DELETED_TIME, now)
                put(NF.POSITION_IN_FOLDER, pos)
            }
            pos++
            ops.add(
                ContentProviderOperation.newUpdate(Uri.parse(NotesContract.URI_NOTES))
                    .withSelection("_id = ?", arrayOf(id.toString()))
                    .withValues(v)
                    .build()
            )
        }
        try {
            context.contentResolver.applyBatch(NotesContract.AUTHORITY, ops)
        } catch (e: Exception) {
            // partial failure acceptable: individual rows that applied stay applied
        }
    }
}
