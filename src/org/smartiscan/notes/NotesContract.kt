/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Schema, URIs and protocol constants for org.smartiscan.notes (P4.2).
 * Semantics mirror A11 NotesSmartisan (com.smartisanos.notes) 7.3.1; sync-residue
 * columns of the cloud era (dirty/source_id/conflict_id/from_device/weibo_text,
 * weather/location, notes_content_md5, pos_dirty, folder sync id) are intentionally
 * absent: there is no sync backend. See docs/rebuild/notes-p42-spec.md 4.
 */
package org.smartiscan.notes

object NotesContract {
    const val AUTHORITY = "org.smartiscan.notes.provider"
    const val FILE_AUTHORITY = "org.smartiscan.notes.fileprovider"

    const val PATH_NOTES = "notes_file"
    const val PATH_NOTES_NO_POS = "notes_file_no_pos"
    const val PATH_NOTES_POS = "notes_pos"
    const val PATH_FOLDERS = "notes_folders"
    const val PATH_USER_SEARCH = "notes_fileuser_search"

    const val URI_NOTES = "content://$AUTHORITY/notes_file"
    const val URI_NOTES_NO_POS = "content://$AUTHORITY/notes_file_no_pos"
    const val URI_NOTES_POS = "content://$AUTHORITY/notes_pos"
    const val URI_FOLDERS = "content://$AUTHORITY/notes_folders"
    const val URI_USER_SEARCH = "content://$AUTHORITY/notes_fileuser_search"

    /** insert query parameter: keep the caller-supplied pos / position_in_folder (drag import). */
    const val PARAM_KEEP_POSITION = "keep_position"

    /** provider call() methods (A11 semantic subset). */
    const val CALL_IS_EDIT_STATUS = "isEditStatus"
    const val CALL_COPY_AND_CHANGE_IMAGE_NAME = "copyAndChangeImageName"
    const val CALL_SEARCH_APP_CONTENT = "searchAppContent"

    /** preset folder ids (rows are created with the database). */
    const val FOLDER_ALL = 1
    const val FOLDER_STARRED = 2
    const val FOLDER_RECYCLE_BIN = 3
    const val FOLDER_IN_CALL = 4
    const val FOLDER_USER_BASE = 100

    /** folder_type values of notes_file: 0 normal, 3 in recycle bin. notefolderid keeps the
     *  owning folder while trashed, so restore can put the note back (A11 moveNote2RecycleBin). */
    const val FOLDER_TYPE_NORMAL = 0
    const val FOLDER_TYPE_TRASHED = 3

    /** formatting_mode values. */
    const val FORMAT_PLAIN = 0
    const val FORMAT_RICH = 1
    const val FORMAT_MARKDOWN = 2

    /** A11 Constants.java limits. */
    const val MAX_IMAGE_COUNT = 100
    const val MAX_LEN = 30000
    const val MAX_LINE = 3000
    const val MAX_FOLDER_COUNT_WITH_PRESET = 104
    const val FOLDER_NAME_MAX_LEN = 85
    const val IMAGE_JPEG_MAX_BYTES = 5 * 1024 * 1024

    /** intent extras/protocol (A11 names kept where a system component depends on them). */
    const val ACTION_SEARCH = "org.smartiscan.action.SEARCH"
    const val EXTRA_NOTES_ID = "notes_id"
    const val EXTRA_SEARCH_KEY = "search_key"
    const val EXTRA_ACTION_NAME = "action_name"
    const val EXTRA_CALL_INFO = "call_info"
    const val EXTRA_CONNECTIONS_ADDRESS = "connectionsAdress"
    const val EXTRA_SHOW_EDIT_MODE = "show_edit_mode"
    const val EXTRA_CALLER = "caller"
    const val EXTRA_PARAM_NEW_NOTE = "NewNotes"
    const val CALLER_KEYGUARD = "keyguard"
    const val CALLER_PANEL_LOCK = "panel_lock"
    const val ACTION_CREATE_NOTE_SHORTCUT = "create_note"
    const val ACTION_SHOW_RECENT_NOTE = "show_recent_note"
    const val ACTION_SEARCH_NOTE = "search_note"

    /** attachment directory (inside filesDir) and attachment file name prefix. */
    const val ATTACH_DIR = "image_attch"
    const val ATTACH_PREFIX = "Notes_"

    val IMAGE_TAG_REGEX = Regex("<image w=\\d+ h=\\d+ describe=.*? name=(/Phone Storage|/SD Card)?[^\\s]+>")
}

object NotesFileColumns {
    const val ID = "_id"
    const val MODIFY_TIME = "modify_time"
    const val FAVORITE = "favorite"
    const val CALL_TIMESTAMP = "call_timestamp"
    const val CALL_NUMBER = "call_search_number"
    const val CALL_NAME = "call_search_name"
    const val DELETED = "deleted"
    const val TITLE = "title"
    const val DETAIL = "detail"
    const val THUMB_PIC = "thumb_pic"
    const val MARKDOWN = "markdown"
    const val PRESET_TIP = "preset_tip"
    const val NOTEFOLDERID = "notefolderid"
    const val POSITION_IN_FOLDER = "position_in_folder"
    const val DELETED_TIME = "deleted_time"
    const val FOLDER_TYPE = "folder_type"
    const val RTF_STYLE = "rtf_style"
    const val FORMAT_MODE = "formatting_mode"
    const val EDIT_TIME = "edit_time"

    /** projection including pos joined from notes_pos (mirrors A11 getFullProjection order minus sync columns). */
    val FULL_PROJECTION = arrayOf(
        ID, MODIFY_TIME, FAVORITE, CALL_TIMESTAMP, CALL_NUMBER, CALL_NAME, DELETED, TITLE,
        DETAIL, THUMB_PIC, MARKDOWN, PRESET_TIP, NOTEFOLDERID, POSITION_IN_FOLDER,
        DELETED_TIME, FOLDER_TYPE, RTF_STYLE, FORMAT_MODE, EDIT_TIME, NotesPosColumns.POS
    )
}

object NotesPosColumns {
    const val ID = "_id"
    const val NOTES_ID = "notesId"
    const val POS = "pos"
}

object NotesFolderColumns {
    const val ID = "_id"
    const val TITLE = "title"
    const val COUNT = "count"
    const val PRESET = "preset"
    const val POSITION = "position"
    const val CREATE_TIME = "create_time"
    const val MODIFY_TIME = "modify_time"
    const val DELETED = "deleted"
}
