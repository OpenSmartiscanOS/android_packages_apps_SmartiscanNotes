/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Detail-text level helpers mirroring A11 NotesUtil: title generation, image-tag
 * stripping, case-insensitive search including image descriptions.
 */
package org.smartiscan.notes.model

import org.smartiscan.notes.NotesContract

object DetailText {

    /** A11 NotesUtil.generateTitle: image tags become newlines, then formatTitle;
     *  empty title on an image-only note yields the "image note" placeholder handled by caller. */
    fun generateTitle(detail: String?): String {
        if (detail.isNullOrEmpty()) return ""
        return formatTitle(replaceImageTags(detail, "\n"))
    }

    fun hasImage(detail: String?): Boolean {
        return !detail.isNullOrEmpty() && NotesContract.IMAGE_TAG_REGEX.containsMatchIn(detail)
    }

    /** A11 formatTitle: trim, first line, at most 80 code points. */
    fun formatTitle(s: String): String {
        var t = s.trim()
        if (t.contains("\n")) {
            t = t.substring(0, t.indexOf("\n")).trim()
        }
        val cps = t.codePoints().toArray()
        return if (cps.size > 80) String(cps, 0, 80) else t
    }

    fun replaceImageTags(detail: String, replacement: String): String {
        return detail.replace(NotesContract.IMAGE_TAG_REGEX, replacement)
    }

    fun deleteImageTags(detail: String): String {
        return detail.replace(NotesContract.IMAGE_TAG_REGEX, "")
    }

    /** A11 findStrInTextIgnCase. */
    fun containsIgnoreCase(text: String, needle: String): Boolean {
        if (needle.isEmpty()) return true
        return text.lowercase().contains(needle.lowercase())
    }

    /**
     * A11 isContainsSearchText: the detail is scanned segment by segment around image tags;
     * the image description participates in search, the tag markup itself does not.
     */
    fun isContainsSearchText(detail: String?, search: String): Boolean {
        if (detail.isNullOrEmpty()) return false
        val matcher = NotesContract.IMAGE_TAG_REGEX.findAll(detail)
        var i = 0
        for (m in matcher) {
            val start = m.range.first
            val end = m.range.last + 1
            val tag = m.value
            val dStart = tag.indexOf(ImageTag.PREFIX_DESCRIBE) + ImageTag.PREFIX_DESCRIBE.length
            val dEnd = tag.indexOf(ImageTag.PREFIX_NAME) - 1
            val des = if (dEnd > dStart) tag.substring(dStart, dEnd) + " " else ""
            if (containsIgnoreCase(des, search)) return true
            if (i < start && containsIgnoreCase(detail.substring(i, start), search)) return true
            i = end
        }
        return i < detail.length && containsIgnoreCase(detail.substring(i), search)
    }

    /** search selection shared by folder search and the global-search call (A11 createSearchSelection). */
    fun createSearchSelection(): String =
        "(detail like ? COLLATE NOCASE OR call_search_number like ? COLLATE NOCASE OR call_search_name like ? COLLATE NOCASE )"

    fun searchArgs(key: String): Array<String> {
        val k = "%$key%"
        return arrayOf(k, k, k)
    }
}
