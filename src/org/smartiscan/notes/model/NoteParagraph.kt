/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * In-memory paragraph model for the detail editor and the (detail, rtf_style)
 * round-trip. Parsing rules verified against A11 DetailListContentHelper /
 * TextAttInfo.getStyleJson(true):
 *  - detail is one continuous string; image paragraphs embed their full
 *    <image ...> tag inline; text paragraphs are separated by "\n".
 *  - a text style's length INCLUDES the trailing "\n" only when both this
 *    paragraph and the next one are text — that is exactly what the serializer
 *    writes, so parse must consume the same convention.
 *  - notes without rtf_style (or formatting_mode plaintext/markdown display
 *    fallback) are a single TYPE_NORMAL paragraph holding the whole detail.
 */
package org.smartiscan.notes.model

class NoteParagraph(
    var type: Int,
    var text: String,
    var image: ImageTag.Parsed? = null,
    val bold: MutableList<RtfStyle.NoteRange> = mutableListOf(),
    var centered: Boolean = false,
    var checked: Boolean = false
) {
    val isImage: Boolean get() = type == RtfStyle.TYPE_IMAGE

    companion object {
        fun parse(detail: String?, rtfStyle: String?): MutableList<NoteParagraph> {
            val src = detail ?: ""
            val styles = RtfStyle.parse(rtfStyle)
            if (styles == null || styles.isEmpty()) {
                // plaintext / no styles: single normal paragraph per line-break split
                // is NOT what A11 does — plain mode keeps ONE edit text. But for the
                // mixed view rendering, a note without styles shows as one paragraph.
                return mutableListOf(NoteParagraph(RtfStyle.TYPE_NORMAL, src))
            }
            val out = mutableListOf<NoteParagraph>()
            var pos = 0
            for ((i, entry) in styles.withIndex()) {
                val style = entry.second
                if (style.type == RtfStyle.TYPE_IMAGE) {
                    val tag = style.content ?: ""
                    // the tag occupies exactly tag.length chars in detail
                    val imageTag = ImageTag.parse(tag)
                    out.add(NoteParagraph(RtfStyle.TYPE_IMAGE, "", imageTag))
                    pos += tag.length
                    // image tags in detail are typically followed by "\n" which
                    // belongs to the NEXT text paragraph's length accounting
                    continue
                }
                var len = style.length
                val nextIsText = styles.getOrNull(i + 1)?.second?.type != RtfStyle.TYPE_IMAGE && i + 1 < styles.size
                // length includes trailing newline when next is also text; strip it for the buffer
                var sliceEnd = (pos + len).coerceAtMost(src.length)
                var slice = if (pos <= src.length) src.substring(pos, sliceEnd) else ""
                if (nextIsText && slice.endsWith("\n")) {
                    slice = slice.substring(0, slice.length - 1)
                }
                pos = sliceEnd
                out.add(NoteParagraph(
                    type = style.type,
                    text = slice,
                    bold = style.bold.toMutableList(),
                    centered = style.centered,
                    checked = style.checked
                ))
            }
            if (out.isEmpty()) out.add(NoteParagraph(RtfStyle.TYPE_NORMAL, ""))
            return out
        }

        /** serialize back to (detail, rtf_style) exactly as A11 generates them. */
        fun serialize(paragraphs: List<NoteParagraph>): Pair<String, String> {
            val detail = StringBuilder()
            val styles = ArrayList<RtfStyle.ParagraphStyle>()
            for ((i, p) in paragraphs.withIndex()) {
                if (p.isImage) {
                    val tag = p.image?.let {
                        ImageTag.build(it.width, it.height, it.describe, it.name)
                    } ?: ""
                    detail.append(tag)
                    styles.add(RtfStyle.ParagraphStyle(type = RtfStyle.TYPE_IMAGE, length = 0, content = tag))
                    continue
                }
                // A11 getContent(formatting 1): "\n" is appended ONLY between two
                // consecutive text paragraphs — never before/after images, never at end.
                val nextIsText = i + 1 < paragraphs.size && !paragraphs[i + 1].isImage
                detail.append(p.text)
                var len = p.text.length
                if (nextIsText) {
                    detail.append('\n')
                    len += 1
                }
                styles.add(RtfStyle.ParagraphStyle(
                    type = p.type,
                    length = len,
                    bold = p.bold.toList(),
                    centered = p.centered,
                    checked = p.checked
                ))
            }
            return detail.toString() to RtfStyle.serialize(styles)
        }
    }
}
