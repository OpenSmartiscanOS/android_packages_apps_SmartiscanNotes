/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Notes data provider. Paths and behavior mirror A11 NotesProvider:
 *   notes_file[/#]         notes JOIN notes_pos (pos column available)
 *   notes_file_no_pos[/#]  raw notes table
 *   notes_pos[/#]          positions table (joined projection on query)
 *   notes_folders[/#]      folders
 *   notes_fileuser_search  LIKE prefilter + in-process refinement (image tags don't false-match)
 * insert() replicates the A11 pipeline: thumb extraction from the first image tag,
 * position assignment (max+1) unless keep_position, notes_pos row in the same transaction.
 * delete() of note rows is a hard delete (no sync tombstones without a backend) and also
 * removes pos rows and attachment files. Manifest enforces READ/WRITE_NOTES on external callers.
 */
package org.smartiscan.notes.provider

import android.content.ContentProvider
import android.content.ContentProviderOperation
import android.content.ContentProviderResult
import android.content.ContentUris
import android.content.ContentValues
import android.content.OperationApplicationException
import android.content.UriMatcher
import android.database.Cursor
import android.database.MatrixCursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Bundle
import org.smartiscan.notes.NotesContract
import org.smartiscan.notes.NotesFileColumns as NF
import org.smartiscan.notes.NotesPosColumns as NP
import org.smartiscan.notes.NotesFolderColumns as NFD
import org.smartiscan.notes.data.NotesDbHelper
import org.smartiscan.notes.image.NoteImageStore
import org.smartiscan.notes.model.DetailText
import org.smartiscan.notes.model.ImageTag

class NotesProvider : ContentProvider() {

    private lateinit var helper: NotesDbHelper
    private val backup by lazy { org.smartiscan.notes.backup.NotesBackupEndpoint(requireNotNull(context)) }
    private fun backupPath(uri: Uri): Boolean = uri.pathSegments.firstOrNull() == "backup"
    override fun openFile(uri: Uri, mode: String): android.os.ParcelFileDescriptor {
        if (backupPath(uri)) return backup.openFile(uri, mode)
        throw java.io.FileNotFoundException("NOTES_FILE_ROUTE")
    }

    override fun onCreate(): Boolean {
        helper = NotesDbHelper.getInstance(context!!)
        return true
    }

    companion object {
        private const val NOTES = 1
        private const val NOTES_ID = 2
        private const val NOTES_NO_POS = 3
        private const val NOTES_NO_POS_ID = 4
        private const val POS = 5
        private const val POS_ID = 6
        private const val USER_SEARCH = 7
        private const val FOLDERS = 8
        private const val FOLDERS_ID = 9

        private val matcher = UriMatcher(UriMatcher.NO_MATCH).apply {
            addURI(NotesContract.AUTHORITY, "notes_file", NOTES)
            addURI(NotesContract.AUTHORITY, "notes_file/#", NOTES_ID)
            addURI(NotesContract.AUTHORITY, "notes_file_no_pos", NOTES_NO_POS)
            addURI(NotesContract.AUTHORITY, "notes_file_no_pos/#", NOTES_NO_POS_ID)
            addURI(NotesContract.AUTHORITY, "notes_pos", POS)
            addURI(NotesContract.AUTHORITY, "notes_pos/#", POS_ID)
            addURI(NotesContract.AUTHORITY, "notes_fileuser_search", USER_SEARCH)
            addURI(NotesContract.AUTHORITY, "notes_folders", FOLDERS)
            addURI(NotesContract.AUTHORITY, "notes_folders/#", FOLDERS_ID)
        }

        private const val JOIN =
            "notes_file INNER JOIN notes_pos ON notes_file._id = notes_pos.notesId"

        /**
         * A16 SQLiteQueryBuilder rejects every column missing from the projection map
         * (no more pass-through like in A11), so join queries need a complete map:
         * `_id` qualified to the notes_file side, everything else identity, plus the
         * aggregation inner columns the repository uses (max(pos), count(*)).
         */
        fun joinProjectionMap(): Map<String, String> {
            val m = HashMap<String, String>()
            m["_id"] = "notes_file._id"
            for (c in arrayOf(
                "modify_time", "favorite", "call_timestamp", "call_search_number", "call_search_name",
                "deleted", "title", "detail", "thumb_pic", "markdown", "preset_tip", "notefolderid",
                "position_in_folder", "deleted_time", "folder_type", "rtf_style", "formatting_mode",
                "edit_time", "notesId", "pos", "*"
            )) {
                m[c] = c
            }
            return m
        }
    }

    override fun getType(uri: Uri): String? {
        if (backupPath(uri)) { backup.enforce(); return "application/x-ndjson" }
        return when (matcher.match(uri)) {
        NOTES, NOTES_NO_POS, POS, USER_SEARCH, FOLDERS -> "vnd.android.cursor.dir/vnd.org.smartiscan.notes"
        NOTES_ID, NOTES_NO_POS_ID, POS_ID, FOLDERS_ID -> "vnd.android.cursor.item/vnd.org.smartiscan.notes"
        else -> throw IllegalArgumentException("Unknown URL: $uri")
    }

    }

    // ------------------------------------------------------------------ query

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        if (backupPath(uri)) { backup.enforce(); throw UnsupportedOperationException("BACKUP_STREAM_ONLY") }
        val db = helper.writableDatabase
        val match = matcher.match(uri)
        // Secure notes remain in the owner's unlocked list. No external index or
        // in-app search may enumerate them, including the raw no-pos route used by Search.
        val external = android.os.Binder.getCallingUid() != android.os.Process.myUid()
        val cursor = when (match) {
            NOTES, NOTES_ID -> {
                // qualify _id with the table so the join doesn't make it ambiguous, exactly like A11
                var sel = selection
                if (sel != null) {
                    sel = sel.replace(Regex("\\b_id\\b"), "notes_file._id")
                }
                val qb = android.database.sqlite.SQLiteQueryBuilder().apply {
                    setTables(JOIN)
                    setProjectionMap(joinProjectionMap())
                }
                if (external) qb.appendWhere("notes_file.secure = 0")
                if (match == NOTES_ID) qb.appendWhereStandalone("notes_file._id = " + uri.lastPathSegment)
                qb.query(db, projection?.copyOf() ?: NF.FULL_PROJECTION, sel, selectionArgs, null, null, sortOrder)
            }
            NOTES_NO_POS, NOTES_NO_POS_ID -> {
                val qb = android.database.sqlite.SQLiteQueryBuilder().apply { setTables("notes_file") }
                if (external) qb.appendWhere("secure = 0")
                if (match == NOTES_NO_POS_ID) qb.appendWhereStandalone("_id = " + uri.lastPathSegment)
                qb.query(db, projection?.copyOf(), selection, selectionArgs, null, null, sortOrder)
            }
            POS, POS_ID -> {
                if (match == POS_ID) {
                    // notes_pos/# addresses a NOTE id: raw-table lookup by notesId, no join —
                    // the joined variant hides orphaned pos rows and notes_pos._id drifts out of
                    // lockstep with notes_file._id once rows are deleted/reinserted.
                    val qbr = android.database.sqlite.SQLiteQueryBuilder().apply { setTables("notes_pos") }
                    if (external) qbr.appendWhere("notesId IN (SELECT _id FROM notes_file WHERE secure = 0)")
                    qbr.appendWhereStandalone("notesId = " + uri.lastPathSegment)
                    qbr.query(db, projection?.copyOf(), selection, selectionArgs, null, null, sortOrder)
                } else {
                    val qb = android.database.sqlite.SQLiteQueryBuilder().apply {
                        setTables(JOIN)
                        setProjectionMap(joinProjectionMap())
                    }
                    if (external) qb.appendWhere("notes_file.secure = 0")
                    qb.query(
                        db,
                        projection?.copyOf()
                            ?: arrayOf("_id", NP.NOTES_ID, NP.POS, NF.DELETED, NF.DELETED_TIME),
                        selection, selectionArgs, null, null, sortOrder
                    )
                }
            }
            USER_SEARCH -> queryUserSearch(db, projection, selection, selectionArgs, sortOrder)
            FOLDERS, FOLDERS_ID -> {
                val qb = android.database.sqlite.SQLiteQueryBuilder().apply { setTables("notes_folders") }
                if (match == FOLDERS_ID) qb.appendWhere("_id = " + uri.lastPathSegment)
                qb.query(db, projection?.copyOf(), selection, selectionArgs, null, null, sortOrder)
            }
            else -> null
        }
        cursor?.setNotificationUri(context!!.contentResolver, uri)
        return cursor
    }

    /** LIKE prefilter in SQL, then per-row refinement so image-tag markup never false-matches
     *  while image descriptions still do (A11 queryForUserSearch). */
    private fun queryUserSearch(
        db: SQLiteDatabase,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val proj = projection?.map { it.toString() }?.toTypedArray()
            ?: NF.FULL_PROJECTION
        val result = MatrixCursor(proj)
        val qb = android.database.sqlite.SQLiteQueryBuilder().apply {
            setTables(JOIN)
            setProjectionMap(joinProjectionMap())
        }
        val key = selectionArgs?.firstOrNull()?.let {
            if (it.length >= 2 && it.startsWith("%") && it.endsWith("%")) it.substring(1, it.length - 1) else it
        } ?: return result
        qb.appendWhere("notes_file.secure = 0")
        val inner = qb.query(db, proj, selection, selectionArgs, null, null, sortOrder)
        inner.use { c ->
            val detailIdx = c.getColumnIndex(NF.DETAIL)
            val numberIdx = c.getColumnIndex(NF.CALL_NUMBER)
            val nameIdx = c.getColumnIndex(NF.CALL_NAME)
            while (c.moveToNext()) {
                val detail = if (detailIdx >= 0) c.getString(detailIdx) else null
                val number = if (numberIdx >= 0) c.getString(numberIdx) else null
                val name = if (nameIdx >= 0) c.getString(nameIdx) else null
                val hit = (number != null && DetailText.containsIgnoreCase(number, key)) ||
                    (name != null && DetailText.containsIgnoreCase(name, key)) ||
                    DetailText.isContainsSearchText(detail, key)
                if (!hit) continue
                val row = arrayOfNulls<Any?>(c.columnCount)
                for (i in 0 until c.columnCount) {
                    row[i] = when (c.getType(i)) {
                        Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                        Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                        Cursor.FIELD_TYPE_STRING -> c.getString(i)
                        Cursor.FIELD_TYPE_BLOB -> c.getBlob(i)
                        else -> null
                    }
                }
                result.addRow(row)
            }
        }
        return result
    }

    // ------------------------------------------------------------------ insert

    override fun insert(uri: Uri, values: ContentValues?): Uri? {
        if (backupPath(uri)) { backup.enforce(); throw UnsupportedOperationException("BACKUP_STREAM_ONLY") }
        if (values == null) return null
        val db = helper.writableDatabase
        return when (matcher.match(uri)) {
            NOTES -> insertNote(db, uri, values, withPos = true)
            NOTES_NO_POS -> insertNote(db, uri, values, withPos = false)
            POS -> {
                val id = db.insert("notes_pos", null, values)
                if (id < 0) null else ContentUris.withAppendedId(Uri.parse(NotesContract.URI_NOTES_POS), id)
            }
            FOLDERS -> {
                val id = db.insert("notes_folders", null, values)
                if (id < 0) null else {
                    notifyChange(Uri.parse(NotesContract.URI_FOLDERS))
                    ContentUris.withAppendedId(Uri.parse(NotesContract.URI_FOLDERS), id)
                }
            }
            else -> null
        }
    }

    private fun insertNote(db: SQLiteDatabase, uri: Uri, values: ContentValues, withPos: Boolean): Uri? {
        // thumb_pic from the first image tag of detail (A11 insertThumbIfNeed)
        if (values.containsKey(NF.DETAIL)) {
            val detail = values.getAsString(NF.DETAIL)
            values.put(NF.THUMB_PIC, if (detail.isNullOrEmpty()) "" else ImageTag.firstImageName(detail) ?: "")
        }

        val keepPosition = uri.getQueryParameter(NotesContract.PARAM_KEEP_POSITION) == "true"
        var pos = 0L
        if (withPos) {
            pos = if (values.containsKey(NP.POS) && keepPosition) {
                values.getAsLong(NP.POS) ?: 0L
            } else {
                maxPos(db, "notes_pos", NP.POS, null) + 1
            }
        }
        values.remove(NP.POS)
        movePositionInFolderToMaxIfNeed(db, values, keepPosition)
        if (!values.containsKey(NF.MODIFY_TIME)) {
            values.put(NF.MODIFY_TIME, System.currentTimeMillis())
        }

        var insertedId = -1L
        var result: Uri? = null
        db.beginTransaction()
        try {
            insertedId = db.insert("notes_file", null, values)
            if (insertedId == -1L) throw android.database.SQLException()
            result = ContentUris.withAppendedId(
                Uri.parse(if (withPos) NotesContract.URI_NOTES else NotesContract.URI_NOTES_NO_POS),
                insertedId
            )
            if (withPos) {
                val posValues = ContentValues().apply {
                    put(NP.NOTES_ID, insertedId)
                    put(NP.POS, pos)
                }
                db.insert("notes_pos", null, posValues)
            }
            db.setTransactionSuccessful()
        } catch (e: Exception) {
            result = null
        } finally {
            db.endTransaction()
        }
        if (insertedId != -1L && result != null) {
            notifyChange(Uri.parse(NotesContract.URI_NOTES))
        }
        return result
    }

    /** A11 movePositionInFolderToMaxIfNeed: caller-supplied position_in_folder only survives
     *  when unused inside that folder (or keep_position in an original-pos folder); otherwise max+1. */
    private fun movePositionInFolderToMaxIfNeed(db: SQLiteDatabase, values: ContentValues, keepPosition: Boolean) {
        val folderId = values.getAsInteger(NF.NOTEFOLDERID)?.toInt() ?: return
        if (folderId <= 0) return
        val where = "notefolderid = $folderId"
        val supplied = values.getAsInteger(NF.POSITION_IN_FOLDER)
        val pos: Int
        if (supplied == null) {
            pos = maxPos(db, "notes_file", NF.POSITION_IN_FOLDER, where).toInt() + 1
        } else {
            val originalPosFolder = folderId == NotesContract.FOLDER_ALL ||
                folderId == NotesContract.FOLDER_STARRED || folderId == NotesContract.FOLDER_IN_CALL
            val collision = queryCount(db, "notes_file", "$where AND position_in_folder = $supplied") > 0
            pos = if (collision && !(keepPosition && originalPosFolder)) {
                maxPos(db, "notes_file", NF.POSITION_IN_FOLDER, where).toInt() + 1
            } else {
                supplied
            }
        }
        values.put(NF.POSITION_IN_FOLDER, pos)
    }

    // ------------------------------------------------------------------ update

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int {
        if (backupPath(uri)) { backup.enforce(); throw UnsupportedOperationException("BACKUP_STREAM_ONLY") }
        if (values == null) return 0
        val db = helper.writableDatabase
        val match = matcher.match(uri)
        var sel = selection
        // A11 keys this off dirty=1+deleted=1 tombstone writes; the Smartiscan schema omits the
        // sync-only dirty column (spec §4 deviation), so deleted=1 alone is the trigger here.
        if ((match == NOTES || match == NOTES_ID || match == NOTES_NO_POS || match == NOTES_NO_POS_ID) &&
            values.getAsInteger("deleted") == 1
        ) {
            deletePicsForUpdate(db, match, uri, selection, selectionArgs)
        }
        val n = when (match) {
            NOTES, NOTES_NO_POS -> {
                if (match == NOTES && sel != null) sel = sel.replace(Regex("\\b_id\\b"), "notes_file._id")
                if (match == NOTES) {
                    updateNotesWithJoin(db, values, sel, selectionArgs)
                } else {
                    db.update("notes_file", values, sel, selectionArgs)
                }
            }
            NOTES_ID, NOTES_NO_POS_ID -> {
                val base = if (selection.isNullOrEmpty()) "" else "($selection) AND "
                db.update("notes_file", values, base + "_id = " + uri.lastPathSegment, selectionArgs)
            }
            POS -> db.update("notes_pos", values, sel, selectionArgs)
            POS_ID -> db.update("notes_pos", values, "_id = " + uri.lastPathSegment, null)
            FOLDERS -> db.update("notes_folders", values, sel, selectionArgs)
            FOLDERS_ID -> db.update("notes_folders", values, "_id = " + uri.lastPathSegment, null)
            else -> -1
        }
        if (n > 0) notifyChange(uri)
        return n
    }

    /** A11 deletePicOnSDCardIfNeed: resolve the rows this update targets and delete every
     *  image attachment referenced by their detail text. */
    private fun deletePicsForUpdate(
        db: SQLiteDatabase,
        match: Int,
        uri: Uri,
        selection: String?,
        selectionArgs: Array<out String>?
    ) {
        var sel = selection
        if (match == NOTES_ID || match == NOTES_NO_POS_ID) {
            val base = if (selection.isNullOrEmpty()) "" else "($selection) AND "
            sel = base + "_id = " + uri.lastPathSegment
        }
        val ctx = context ?: return
        db.query("notes_file", arrayOf(NF.DETAIL), sel, selectionArgs, null, null, null).use { c ->
            while (c.moveToNext()) {
                for (name in ImageTag.imageNames(c.getString(0))) {
                    if (NoteImageStore.isValidName(name)) NoteImageStore.delete(ctx, name)
                }
            }
        }
    }

    /** update through the join: collect matching ids first, then update the raw table
     *  (SQLite can't update a join directly). */
    private fun updateNotesWithJoin(
        db: SQLiteDatabase,
        values: ContentValues,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int {
        val qb = android.database.sqlite.SQLiteQueryBuilder().apply {
            setTables(JOIN)
            setProjectionMap(joinProjectionMap())
        }
        val ids = mutableListOf<Long>()
        qb.query(db, arrayOf("_id"), selection, selectionArgs, null, null, null).use { c ->
            while (c.moveToNext()) ids.add(c.getLong(0))
        }
        if (ids.isEmpty()) return 0
        val where = "_id IN (${ids.joinToString(",")})"
        return db.update("notes_file", values, where, null)
    }

    // ------------------------------------------------------------------ delete

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
        if (backupPath(uri)) { backup.enforce(); throw UnsupportedOperationException("BACKUP_STREAM_ONLY") }
        val db = helper.writableDatabase
        val match = matcher.match(uri)
        when (match) {
            NOTES, NOTES_ID, NOTES_NO_POS, NOTES_NO_POS_ID -> {
                var sel = selection
                if (match == NOTES_ID || match == NOTES_NO_POS_ID) {
                    val base = if (selection.isNullOrEmpty()) "" else "($selection) AND "
                    sel = base + "_id = " + uri.lastPathSegment
                }
                // collect rows first: hard delete + pos rows + attachment files
                val doomed = mutableListOf<Pair<Long, String?>>()
                db.query("notes_file", arrayOf("_id", NF.DETAIL), sel, selectionArgs, null, null, null).use { c ->
                    while (c.moveToNext()) doomed.add(c.getLong(0) to c.getString(1))
                }
                if (doomed.isEmpty()) return 0
                val ids = doomed.map { it.first }
                val where = "_id IN (${ids.joinToString(",")})"
                var n = 0
                db.beginTransaction()
                try {
                    n = db.delete("notes_file", where, null)
                    db.delete("notes_pos", "notesId IN (${ids.joinToString(",")})", null)
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
                if (n > 0) {
                    val ctx = context!!
                    for ((_, detail) in doomed) {
                        for (name in ImageTag.imageNames(detail)) {
                            if (NoteImageStore.isValidName(name)) NoteImageStore.delete(ctx, name)
                        }
                    }
                    notifyChange(Uri.parse(NotesContract.URI_NOTES))
                }
                return n
            }
            POS, POS_ID -> {
                val sel = if (match == POS_ID) "_id = " + uri.lastPathSegment else selection
                val n = db.delete("notes_pos", sel, selectionArgs)
                if (n > 0) notifyChange(uri)
                return n
            }
            FOLDERS, FOLDERS_ID -> {
                val sel = if (match == FOLDERS_ID) "_id = " + uri.lastPathSegment else selection
                val n = db.delete("notes_folders", sel, selectionArgs)
                if (n > 0) notifyChange(uri)
                return n
            }
        }
        return 0
    }

    // ------------------------------------------------------------------ batch & call

    override fun applyBatch(operations: ArrayList<ContentProviderOperation>): Array<ContentProviderResult> {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val results = super.applyBatch(operations)
            db.setTransactionSuccessful()
            return results
        } finally {
            db.endTransaction()
        }
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        if (method in setOf("estimate_v1", "contains_v1", "import_v1", "end_session_v1")) return backup.call(method, arg, extras)
        val permission = if (method == NotesContract.CALL_COPY_AND_CHANGE_IMAGE_NAME)
            "org.smartiscan.permission.WRITE_NOTES" else "org.smartiscan.permission.READ_NOTES"
        requireNotNull(context).enforceCallingOrSelfPermission(permission, "Notes provider")
        val out = Bundle()
        when (method) {
            NotesContract.CALL_IS_EDIT_STATUS ->
                out.putBoolean("is_in_edit", NotesEditState.isInEdit)
            NotesContract.CALL_COPY_AND_CHANGE_IMAGE_NAME -> {
                if (!arg.isNullOrEmpty()) {
                    out.putString("changed_image_name", NoteImageStore.copyAndRename(context!!, arg))
                }
            }
            NotesContract.CALL_SEARCH_APP_CONTENT -> {
                if (!arg.isNullOrEmpty()) {
                    val sel = "deleted != 1 AND folder_type != 3 AND " + DetailText.createSearchSelection()
                    // full projection required: the per-row refinement reads detail/call columns
                    val c = query(
                        Uri.parse(NotesContract.URI_USER_SEARCH),
                        NF.FULL_PROJECTION, sel, DetailText.searchArgs(arg), null
                    )
                    val has = c != null && c.count > 0
                    c?.close()
                    out.putBoolean("has_data", has)
                }
            }
        }
        return out
    }

    // ------------------------------------------------------------------ helpers

    private fun notifyChange(uri: Uri) {
        context?.contentResolver?.notifyChange(uri, null)
    }

    private fun maxPos(db: SQLiteDatabase, table: String, column: String, where: String?): Long {
        var sql = "SELECT max($column) FROM $table"
        if (!where.isNullOrEmpty()) sql += " WHERE $where"
        db.rawQuery(sql, null).use { c ->
            return if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else 0L
        }
    }

    private fun queryCount(db: SQLiteDatabase, table: String, where: String): Int {
        db.rawQuery("SELECT count(*) FROM $table WHERE $where", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }
}

/** process-local edit flag backing the isEditStatus provider call (set by the editor). */
object NotesEditState {
    @Volatile
    var isInEdit: Boolean = false
}
