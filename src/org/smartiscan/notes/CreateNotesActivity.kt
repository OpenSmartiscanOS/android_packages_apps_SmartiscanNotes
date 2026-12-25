/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Create-by-intent entry (A11 CreateNotesActivity): SEND / SEND_MULTIPLE of text and images,
 * the in-call note protocol (extras call_info / connectionsAdress), and the bare "NewNotes"
 * data marker. Builds the detail off the main thread, inserts the note and opens it in edit
 * mode. Video/audio mime types are rejected with a toast, like A11.
 */
package org.smartiscan.notes

import android.app.Activity
import android.content.ContentUris
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import java.util.concurrent.Executors
import org.smartiscan.notes.data.NotesPrefs
import org.smartiscan.notes.data.NotesRepository

open class CreateNotesActivity : Activity() {

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    protected open fun handleIntent(intent: Intent?) {
        if (intent == null) {
            finish()
            return
        }
        val action = intent.action
        val data = intent.data
        val folderId = NotesPrefs.currentFolderId(this)

        when {
            data != null && data.toString() == NotesContract.EXTRA_PARAM_NEW_NOTE -> {
                insertAndOpen("", folderId, null, null)
            }
            intent.getBooleanExtra(NotesContract.EXTRA_SHOW_EDIT_MODE, false) -> {
                val callInfo = intent.getStringExtra(NotesContract.EXTRA_CALL_INFO)
                val numbers = intent.getStringArrayExtra(NotesContract.EXTRA_CONNECTIONS_ADDRESS)
                insertAndOpen("", folderId, callInfo, numbers)
            }
            Intent.ACTION_SEND == action || Intent.ACTION_SEND_MULTIPLE == action -> {
                val type = intent.type
                if (type != null && type.contains("video")) {
                    Toast.makeText(this, R.string.unsupport_file_type, Toast.LENGTH_SHORT).show()
                    insertAndOpen("", folderId, null, null)
                    return
                }
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                val uris = ArrayList<Uri>()
                if (Intent.ACTION_SEND_MULTIPLE == action) {
                    @Suppress("DEPRECATION")
                    intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let { uris.addAll(it) }
                } else {
                    @Suppress("DEPRECATION")
                    (intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))?.let { uris.add(it) }
                }
                worker.execute {
                    val detail = NoteFactory.buildShareDetail(this, text, uris, type) ?: ""
                    main.post { insertAndOpen(detail, folderId, null, null) }
                }
            }
            else -> insertAndOpen("", folderId, null, null)
        }
    }

    private fun insertAndOpen(
        detail: String,
        folderId: Int,
        callInfo: String?,
        callNumbers: Array<String>?
    ) {
        worker.execute {
            val values = NoteFactory.buildInsertValues(this, detail, folderId, callInfo, callNumbers)
            val uri = NotesRepository.insertNote(this, values)
            main.post {
                if (uri == null) {
                    finish()
                    return@post
                }
                openNote(ContentUris.parseId(uri), edit = true)
            }
        }
    }

    /** hand the new note to the main activity in edit mode (detail UI is stage 3). */
    protected open fun openNote(noteId: Long, edit: Boolean) {
        val i = Intent(this, NotesActivity::class.java).apply {
            putExtra(NotesContract.EXTRA_NOTES_ID, noteId)
            putExtra(EXTRA_OPEN_IN_EDIT, edit)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        startActivity(i)
        finish()
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_OPEN_IN_EDIT = "org.smartiscan.notes.extra.OPEN_IN_EDIT"
    }
}
