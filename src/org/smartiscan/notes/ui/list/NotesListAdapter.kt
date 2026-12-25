/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Cursor-backed adapter for the notes list: binds NoteEntry rows into recycled
 * NoteCardViews, ordered by the folder-specific sort (notes_pos join order for
 * original-position folders, position_in_folder otherwise).
 */
package org.smartiscan.notes.ui.list

import android.content.Context
import android.database.Cursor
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import org.smartiscan.notes.data.NotesRepository

class NotesListAdapter(
    private val context: Context,
    private val inRecycleBin: () -> Boolean
) : BaseAdapter() {

    private val entries = ArrayList<NotesRepository.NoteEntry>()

    var onStarToggle: ((Long, Boolean) -> Unit)? = null
    var onDeleteClick: ((Long) -> Unit)? = null
    var onRestoreClick: ((Long) -> Unit)? = null
    var onCardClick: ((Long) -> Unit)? = null
    var onCardLongClick: ((Int, Long) -> Unit)? = null

    fun swapCursor(cursor: Cursor?) {
        entries.clear()
        cursor?.use { c ->
            while (c.moveToNext()) {
                entries.add(NotesRepository.noteFromCursor(c))
            }
        }
        notifyDataSetChanged()
    }

    fun entries(): List<NotesRepository.NoteEntry> = entries

    /** live reorder during drag — positions are written back on drop. */
    fun moveItem(from: Int, to: Int) {
        if (from == to || from !in entries.indices || to !in entries.indices) return
        val e = entries.removeAt(from)
        entries.add(to, e)
        notifyDataSetChanged()
    }

    override fun getCount() = entries.size
    override fun getItem(position: Int) = entries[position]
    override fun getItemId(position: Int) = entries[position].id

    override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
        val card = (convertView as? NoteCardView) ?: NoteCardView(context)
        val note = entries[position]
        val bin = inRecycleBin()
        card.bind(note, bin)
        card.onStarToggle = { id, star -> onStarToggle?.invoke(id, star) }
        card.onDeleteClick = { id -> onDeleteClick?.invoke(id) }
        card.onRestoreClick = { id -> onRestoreClick?.invoke(id) }
        card.card.setOnClickListener { onCardClick?.invoke(note.id) }
        card.card.setOnLongClickListener {
            onCardLongClick?.invoke(position, note.id)
            true
        }
        return card
    }
}
