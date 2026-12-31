/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Image attachment tags inside the detail text (A11 ImageAttInfo/NotesUtil):
 *   <image w=%d h=%d describe=%s name=%s>
 * describe is HTML-encoded in the stored form and decoded in memory; name is the bare
 * attachment file name inside the image_attch directory (Notes_* once persisted).
 */
package org.smartiscan.notes.model

import java.util.Locale
import org.smartiscan.notes.NotesContract

object ImageTag {
    const val PREFIX_DESCRIBE = "describe="
    const val PREFIX_NAME = "name="

    fun build(width: Int, height: Int, describe: String, name: String, encodeDescribe: Boolean = true): String {
        val des = if (encodeDescribe) encodeHtml(describe) else describe
        return String.format(Locale.ENGLISH, "<image w=%d h=%d describe=%s name=%s>", width, height, des, name)
    }

    data class Parsed(val width: Int, val height: Int, val describe: String, val name: String, val tag: String)

    private val fullRegex = NotesContract.IMAGE_TAG_REGEX

    fun parse(tag: String): Parsed? {
        if (!tag.startsWith("<image ")) return null
        return try {
            val wStart = tag.indexOf("w=") + 2
            val wEnd = tag.indexOf(" ", wStart)
            val hStart = tag.indexOf("h=") + 2
            val hEnd = tag.indexOf(" ", hStart)
            val dStart = tag.indexOf(PREFIX_DESCRIBE) + PREFIX_DESCRIBE.length
            val dEnd = tag.lastIndexOf(PREFIX_NAME) - 1
            val nStart = tag.lastIndexOf(PREFIX_NAME) + PREFIX_NAME.length
            val nEnd = tag.length - 1
            if (wEnd <= wStart || hEnd <= hStart || nEnd <= nStart) return null
            val describeRaw = if (dEnd > dStart) tag.substring(dStart, dEnd) else ""
            Parsed(
                width = tag.substring(wStart, wEnd).toInt(),
                height = tag.substring(hStart, hEnd).toInt(),
                describe = decodeHtml(describeRaw),
                name = tag.substring(nStart, nEnd),
                tag = tag
            )
        } catch (e: Exception) {
            null
        }
    }

    fun findAll(detail: String): List<MatchResult> {
        if (detail.isEmpty()) return emptyList()
        return fullRegex.findAll(detail).toList()
    }

    fun parseAll(detail: String): List<Parsed> {
        return findAll(detail).mapNotNull { parse(it.value) }
    }

    fun firstImageName(detail: String?): String? {
        if (detail.isNullOrEmpty()) return null
        val m = fullRegex.find(detail) ?: return null
        val p = parse(m.value) ?: return null
        return p.name.ifEmpty { null }
    }

    fun imageNames(detail: String?): List<String> {
        if (detail.isNullOrEmpty()) return emptyList()
        return parseAll(detail).map { it.name }.filter { it.isNotEmpty() }
    }

    /** A11 NStringUtils.EncodeHtml: & " space < > newline (note the custom &brnn;). */
    fun encodeHtml(s: String): String {
        return s.replace("&", "&amp;")
            .replace("\"", "&quot;")
            .replace(" ", "&nbsp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\n", "&brnn;")
    }

    /** A11 NStringUtils.DecodeHtml (replacement order significant). */
    fun decodeHtml(s: String): String {
        return s.replace("&quot;", "\"")
            .replace("&nbsp;", " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
            .replace("&brnn;", "\n")
    }
}
