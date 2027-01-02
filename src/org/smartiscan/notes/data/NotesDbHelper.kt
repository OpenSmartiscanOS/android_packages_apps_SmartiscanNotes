/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.smartiscan.notes.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.smartiscan.notes.NotesContract

/**
 * notes_info.db. Version 2 of the Smartiscan schema (A11 was v30 with sync residue).
 * Preset folders 1..4 are inserted on creation and the folder sequence is then
 * moved past [NotesContract.FOLDER_USER_BASE] so user folders start at 100, like A11.
 */
class NotesDbHelper private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(false)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE notes_file(" +
                " _id INTEGER PRIMARY KEY AUTOINCREMENT," +
                " modify_time LONG," +
                " secure INTEGER NOT NULL DEFAULT 0," +
                " favorite INTEGER DEFAULT 0," +
                " call_timestamp INTEGER DEFAULT 0," +
                " call_search_number TEXT," +
                " call_search_name TEXT," +
                " deleted INTEGER DEFAULT 0," +
                " title TEXT," +
                " detail TEXT," +
                " thumb_pic TEXT," +
                " markdown INTEGER DEFAULT 0," +
                " preset_tip INTEGER DEFAULT 0," +
                " notefolderid INTEGER DEFAULT 1," +
                " position_in_folder INTEGER DEFAULT 0," +
                " deleted_time LONG DEFAULT 0," +
                " folder_type INTEGER DEFAULT 0," +
                " rtf_style TEXT," +
                " formatting_mode INTEGER DEFAULT 0," +
                " edit_time LONG DEFAULT 0" +
                ");"
        )
        db.execSQL(
            "CREATE TABLE notes_pos(" +
                " _id INTEGER PRIMARY KEY AUTOINCREMENT," +
                " notesId LONG," +
                " pos LONG" +
                ");"
        )
        db.execSQL(
            "CREATE TABLE notes_folders(" +
                " _id INTEGER PRIMARY KEY AUTOINCREMENT," +
                " title TEXT," +
                " count INTEGER DEFAULT 0," +
                " preset INTEGER DEFAULT 0," +
                " position INTEGER DEFAULT 0," +
                " create_time LONG," +
                " modify_time LONG," +
                " deleted INTEGER DEFAULT 0" +
                ");"
        )
        createBackupIds(db)
        val now = System.currentTimeMillis()
        for (id in intArrayOf(
            NotesContract.FOLDER_ALL,
            NotesContract.FOLDER_STARRED,
            NotesContract.FOLDER_RECYCLE_BIN,
            NotesContract.FOLDER_IN_CALL
        )) {
            db.execSQL(
                "INSERT INTO notes_folders(_id, title, count, preset, position, create_time, modify_time, deleted)" +
                    " VALUES(?, ?, 0, 1, ?, ?, ?, 0)",
                arrayOf(id, presetFolderTitle(id), presetFolderPosition(id), now, now)
            )
        }
        db.execSQL("UPDATE sqlite_sequence SET seq = 99 WHERE name = \"notes_folders\"")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("ALTER TABLE notes_file ADD COLUMN secure INTEGER NOT NULL DEFAULT 0")
        if (oldVersion < 3) createBackupIds(db)
    }

    private fun createBackupIds(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS note_backup_ids(note_id INTEGER PRIMARY KEY, uid TEXT NOT NULL UNIQUE)")
        db.execSQL("CREATE TRIGGER IF NOT EXISTS delete_note_backup_id AFTER DELETE ON notes_file BEGIN DELETE FROM note_backup_ids WHERE note_id=old._id; END")
    }

    companion object {
        private const val DB_NAME = "notes_info.db"
        private const val DB_VERSION = 3

        @Volatile
        private var instance: NotesDbHelper? = null

        fun getInstance(context: Context): NotesDbHelper =
            instance ?: synchronized(this) {
                instance ?: NotesDbHelper(context).also { instance = it }
            }

        /** ids for preset rows; localized titles are resolved at display time, these are fallbacks. */
        fun presetFolderTitle(id: Int): String = when (id) {
            NotesContract.FOLDER_ALL -> "全部便签"
            NotesContract.FOLDER_STARRED -> "加星便签"
            NotesContract.FOLDER_RECYCLE_BIN -> "回收站"
            NotesContract.FOLDER_IN_CALL -> "通话中的便签"
            else -> ""
        }

        /** A11 folder order: 全部/加星/通话/回收站 top-down in the popup. */
        fun presetFolderPosition(id: Int): Int = when (id) {
            NotesContract.FOLDER_ALL -> 4
            NotesContract.FOLDER_STARRED -> 3
            NotesContract.FOLDER_IN_CALL -> 2
            NotesContract.FOLDER_RECYCLE_BIN -> 1
            else -> 0
        }
    }
}
