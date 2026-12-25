/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * rtf_style column JSON model (A11 TextAttInfo/ImageAttInfo.generateStyleJson):
 * top-level JSONObject keyed by paragraph index ("0","1",...); each entry:
 *   type      1 normal | 2 image | 3 title | 4 quote | 5 list | 6 todo
 *   length    paragraph src length; when this paragraph and the next are both text,
 *             length is (src+"\n").length() — the +1 must round-trip exactly (A11 getStyleJson(true))
 *   bold      JSONArray of "start,length" NoteRange strings, only when non-empty
 *   alignment 1 when centered (gravity 17), absent otherwise
 *   ck        todo checked 1/0, only for todo paragraphs
 *   content   image paragraphs only: the HTML-encoded image tag
 */
package org.smartiscan.notes.model

import org.json.JSONArray
import org.json.JSONObject

object RtfStyle {
    const val TYPE_NORMAL = 1
    const val TYPE_IMAGE = 2
    const val TYPE_TITLE = 3
    const val TYPE_QUOTE = 4
    const val TYPE_LIST = 5
    const val TYPE_TODO = 6

    const val KEY_TYPE = "type"
    const val KEY_LENGTH = "length"
    const val KEY_BOLD = "bold"
    const val KEY_ALIGNMENT = "alignment"
    const val KEY_CHECKED = "ck"
    const val KEY_CONTENT = "content"

    data class NoteRange(val start: Int, val length: Int) {
        override fun toString(): String = "$start,$length"

        companion object {
            fun valueOf(s: String): NoteRange? {
                val parts = s.split(",")
                if (parts.size < 2) return null
                return try {
                    NoteRange(parts[0].trim().toInt(), parts[1].trim().toInt())
                } catch (e: NumberFormatException) {
                    null
                }
            }
        }
    }

    data class ParagraphStyle(
        val type: Int,
        val length: Int,
        val bold: List<NoteRange> = emptyList(),
        val centered: Boolean = false,
        val checked: Boolean = false,
        val content: String? = null
    ) {
        fun toJson(): JSONObject {
            val o = JSONObject()
            o.put(KEY_TYPE, type)
            if (type == TYPE_IMAGE) {
                o.put(KEY_CONTENT, content ?: "")
                return o
            }
            o.put(KEY_LENGTH, length)
            if (bold.isNotEmpty()) {
                val arr = JSONArray()
                for (r in bold) arr.put(r.toString())
                o.put(KEY_BOLD, arr)
            }
            if (centered) o.put(KEY_ALIGNMENT, 1)
            if (type == TYPE_TODO) o.put(KEY_CHECKED, if (checked) 1 else 0)
            return o
        }

        companion object {
            fun fromJson(o: JSONObject): ParagraphStyle? {
                val type = o.optInt(KEY_TYPE, -1)
                if (type == -1) return null
                if (type == TYPE_IMAGE) {
                    return ParagraphStyle(type = type, length = 0, content = o.optString(KEY_CONTENT, ""))
                }
                val bold = mutableListOf<NoteRange>()
                val arr = o.optJSONArray(KEY_BOLD)
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        NoteRange.valueOf(arr.optString(i, ""))?.let { bold.add(it) }
                    }
                }
                return ParagraphStyle(
                    type = type,
                    length = o.optInt(KEY_LENGTH, 0),
                    bold = bold,
                    centered = o.optInt(KEY_ALIGNMENT, 0) == 1,
                    checked = o.optInt(KEY_CHECKED, 0) == 1
                )
            }
        }
    }

    /** serialize paragraph styles in index order to the top-level JSON string. */
    fun serialize(styles: List<ParagraphStyle>): String {
        val root = JSONObject()
        styles.forEachIndexed { index, style ->
            root.put(index.toString(), style.toJson())
        }
        return root.toString()
    }

    /** parse the rtf_style column; null when absent/invalid. Indices come back sorted. */
    fun parse(rtfStyle: String?): List<Pair<Int, ParagraphStyle>>? {
        if (rtfStyle.isNullOrEmpty()) return null
        return try {
            val root = JSONObject(rtfStyle)
            val out = mutableListOf<Pair<Int, ParagraphStyle>>()
            for (key in root.keys()) {
                val idx = key.toIntOrNull() ?: continue
                val obj = root.optJSONObject(key) ?: continue
                ParagraphStyle.fromJson(obj)?.let { out.add(idx to it) }
            }
            out.sortedBy { it.first }
        } catch (e: Exception) {
            null
        }
    }
}
