/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * App-local preferences (A11 NotesConfig semantics subset):
 *  - default text format mode (settings page writes it; default 1 = rich text)
 *  - current folder id/title remembered across launches
 *  - long-image signature footer toggle (prefs_key_footer_normal, default true)
 */
package org.smartiscan.notes.data

import android.content.Context
import org.smartiscan.notes.NotesContract

object NotesPrefs {
    private const val PREFS = "notes_prefs"
    private const val KEY_TEXT_FORMAT = "text_format_mode"
    private const val KEY_CURRENT_FOLDER_ID = "current_folder_id"
    private const val KEY_CURRENT_FOLDER_TITLE = "current_folder_title"
    private const val KEY_FOOTER_NORMAL = "prefs_key_footer_normal"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** A11 NotesConfig.getDefaultTextFormatMode: rich text unless the user picked otherwise. */
    fun defaultTextFormat(context: Context): Int =
        prefs(context).getInt(KEY_TEXT_FORMAT, NotesContract.FORMAT_RICH)

    fun setDefaultTextFormat(context: Context, mode: Int) {
        prefs(context).edit().putInt(KEY_TEXT_FORMAT, mode).apply()
    }

    fun currentFolderId(context: Context): Int =
        prefs(context).getInt(KEY_CURRENT_FOLDER_ID, NotesContract.FOLDER_ALL)

    fun currentFolderTitle(context: Context): String? =
        prefs(context).getString(KEY_CURRENT_FOLDER_TITLE, null)

    fun setCurrentFolder(context: Context, id: Int, title: String?) {
        prefs(context).edit()
            .putInt(KEY_CURRENT_FOLDER_ID, id)
            .putString(KEY_CURRENT_FOLDER_TITLE, title)
            .apply()
    }

    fun footerNormal(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FOOTER_NORMAL, true)

    fun setFooterNormal(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_FOOTER_NORMAL, on).apply()
    }
}
