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

import org.smartiscan.notes.NotesContract

class NoteParagraph(
    var type: Int,
    var text: String,
    var image: ImageTag.Parsed? = null,
    val bold: MutableList<RtfStyle.NoteRange> = mutableListOf(),
    var centered: Boolean = false,
    var checked: Boolean = false,
    var level: Int = 1
) {
    val isImage: Boolean get() = type == RtfStyle.TYPE_IMAGE

    companion object {
        private val IMAGE_TAG_REGEX = NotesContract.IMAGE_TAG_REGEX

        /** A11 parse model: the detail text itself carries <image> tags inline —
         *  they ALWAYS split into image paragraphs, even when rtf_style is empty
         *  (share-imported image notes carry no styles at all). Within the text
         *  chunks between images, rtf entries split text-text paragraph boundaries
         *  by their length accounting (text followed by another text paragraph
         *  includes the trailing newline; text followed by an image does not). */
        /** A tag-shaped segment that fails strict parsing (e.g. overflowing digits) is
         *  user-visible literal text, never a crash — imported/shared data is untrusted. */
        private fun imageOrText(tag: String): NoteParagraph {
            val parsed = ImageTag.parse(tag)
            return if (parsed != null) NoteParagraph(RtfStyle.TYPE_IMAGE, "", parsed)
            else NoteParagraph(RtfStyle.TYPE_NORMAL, tag)
        }

        fun parse(detail: String?, rtfStyle: String?): MutableList<NoteParagraph> {
            val src = detail ?: ""
            val styles = RtfStyle.parse(rtfStyle)

            // phase 1: split detail into ordered segments — text chunk or image tag
            data class Seg(val text: String?, val tag: String?)
            val segs = ArrayList<Seg>()
            var cursor = 0
            for (m in IMAGE_TAG_REGEX.findAll(src)) {
                if (m.range.first > cursor) segs.add(Seg(src.substring(cursor, m.range.first), null))
                segs.add(Seg(null, m.value))
                cursor = m.range.last + 1
            }
            if (cursor < src.length) segs.add(Seg(src.substring(cursor), null))
            if (segs.isEmpty()) segs.add(Seg("", null))

            // phase 2: walk rtf entries in order; image entries consume image segments,
            // text entries consume length-measured slices of the current text chunk
            val out = mutableListOf<NoteParagraph>()
            var segIdx = 0
            var chunkOff = 0 // consumed chars inside the current text segment
            if (!styles.isNullOrEmpty()) {
                for (entry in styles) {
                    val style = entry.second
                    if (style.type == RtfStyle.TYPE_IMAGE) {
                        // advance to the next image segment
                        while (segIdx < segs.size && segs[segIdx].tag == null) {
                            // unconsumed remainder of a text chunk becomes a normal paragraph;
                            // verbatim — newlines adjacent to images are user content
                            val rem = segs[segIdx].text!!.substring(chunkOff)
                            if (rem.isNotEmpty()) out.add(NoteParagraph(RtfStyle.TYPE_NORMAL, rem))
                            segIdx++
                            chunkOff = 0
                        }
                        if (segIdx < segs.size) {
                            out.add(imageOrText(segs[segIdx].tag ?: ""))
                            segIdx++
                            chunkOff = 0
                        }
                        continue
                    }
                    // text entry: consume from the current text chunk
                    while (segIdx < segs.size && segs[segIdx].tag != null) {
                        segIdx++ // skip image with no entry (should not happen when serialized consistently)
                        chunkOff = 0
                    }
                    if (segIdx >= segs.size) break
                    val chunk = segs[segIdx].text!!
                    var len = style.length
                    val sliceEnd = (chunkOff + len).coerceAtMost(chunk.length)
                    var slice = chunk.substring(chunkOff.coerceAtMost(chunk.length), sliceEnd)
                    // newline belongs to boundary accounting only between two text paragraphs
                    if (slice.endsWith("\n")) slice = slice.substring(0, slice.length - 1)
                    chunkOff = sliceEnd
                    if (chunkOff >= chunk.length) {
                        segIdx++
                        chunkOff = 0
                    }
                    out.add(NoteParagraph(
                        type = style.type,
                        text = slice,
                        bold = style.bold.toMutableList(),
                        centered = style.centered,
                        checked = style.checked
                    ))
                }
            }
            // phase 3: anything not covered by entries (or no styles at all)
            while (segIdx < segs.size) {
                val seg = segs[segIdx]
                if (seg.tag != null) {
                    out.add(imageOrText(seg.tag))
                } else {
                    val rem = (seg.text ?: "").substring(chunkOff.coerceAtMost((seg.text ?: "").length))
                    if (rem.isNotEmpty() || out.isEmpty()) {
                        out.add(NoteParagraph(RtfStyle.TYPE_NORMAL, rem))
                    }
                }
                segIdx++
                chunkOff = 0
            }
            if (out.isEmpty()) out.add(NoteParagraph(RtfStyle.TYPE_NORMAL, ""))
            return out
        }

        /** Markdown subset parsing (spec §7.5): the detail text itself carries the
         *  markdown syntax; each line becomes one paragraph. Image tags still use
         *  the <image> form inline. Returns paragraphs with type/centered/bold/level. */
        fun parseMarkdown(detail: String?): MutableList<NoteParagraph> {
            val src = detail ?: ""
            if (src.isEmpty()) return mutableListOf(NoteParagraph(RtfStyle.TYPE_NORMAL, ""))
            val out = mutableListOf<NoteParagraph>()
            // split into segments: image tags break lines just like they do in RTF mode
            val lines = src.split("\n".toRegex()).toMutableList()
            for (rawLine in lines) {
                // inline image tags split the line further
                val segments = ArrayList<Any>() // String or ImageTag.Parsed
                var rest = rawLine
                while (true) {
                    val m = NotesContract.IMAGE_TAG_REGEX.find(rest) ?: break
                    if (m.range.first > 0) segments.add(rest.substring(0, m.range.first))
                    ImageTag.parse(m.value)?.let { segments.add(it) }
                    rest = rest.substring(m.range.last + 1)
                }
                if (rest.isNotEmpty() || segments.isEmpty()) segments.add(rest)
                for ((si, seg) in segments.withIndex()) {
                    if (seg is ImageTag.Parsed) {
                        out.add(NoteParagraph(RtfStyle.TYPE_IMAGE, "", seg))
                        continue
                    }
                    var line = seg as String
                    if (line.isEmpty() && segments.size > 1) continue
                    out.add(parseMarkdownLine(line))
                }
            }
            if (out.isEmpty()) out.add(NoteParagraph(RtfStyle.TYPE_NORMAL, ""))
            return out
        }

        private fun parseMarkdownLine(rawLine: String): NoteParagraph {
            var line = rawLine.trimStart()
            var type = RtfStyle.TYPE_NORMAL
            var centered = false
            var level = 1
            var checked = false

            // centered wrapper [...] — outermost, may wrap bold or title
            if (line.startsWith("[") && line.endsWith("]") && line.length > 2 &&
                !line.startsWith("[ ]") && !line.startsWith("[x]") && !line.startsWith("[X]")) {
                centered = true
                line = line.substring(1, line.length - 1)
            }
            // title marks consume leading #s
            var hashes = 0
            while (hashes < line.length && line[hashes] == '#') hashes++
            if (hashes in 1..3) {
                type = RtfStyle.TYPE_TITLE
                level = hashes
                line = line.substring(hashes).trimStart()
            } else if (line.startsWith(">")) {
                type = RtfStyle.TYPE_QUOTE
                line = line.substring(1).trimStart()
                // quote-list combination keeps quote type with list semantics merged;
                // A11 maps >- / >* / >+ to quoted list items — represented as quote here
                if (line.startsWith("- ") || line.startsWith("* ") || line.startsWith("+ ")) {
                    line = line.substring(2)
                }
            } else if (line.startsWith("- ") || line.startsWith("* ") || line.startsWith("+ ")) {
                type = RtfStyle.TYPE_LIST
                line = line.substring(2)
            } else if (line.matches(Regex("^\\d+\\.\\s.*"))) {
                type = RtfStyle.TYPE_LIST
                line = line.replaceFirst(Regex("^\\d+\\.\\s"), "")
            }

            // inline bold **...** (legacy __ normalized at write time)
            val bold = mutableListOf<RtfStyle.NoteRange>()
            val sb = StringBuilder()
            var i = 0
            while (i < line.length) {
                val open = line.indexOf("**", i)
                if (open < 0) { sb.append(line.substring(i)); break }
                val close = line.indexOf("**", open + 2)
                if (close < 0) { sb.append(line.substring(i)); break }
                sb.append(line.substring(i, open))
                val boldStart = sb.length
                sb.append(line.substring(open + 2, close))
                bold.add(RtfStyle.NoteRange(boldStart, close - open - 2))
                i = close + 2
            }
            return NoteParagraph(type, sb.toString(), null, bold, centered, checked, level)
        }

        /** Markdown EDIT-model parsing (spec §4.2): the detail raw text is the
         *  source of truth — text blocks are split ONLY around image tags and
         *  keep their raw markdown content including real newlines. This is the
         *  editing representation; parseMarkdown above is the render model. */
        fun parseMarkdownEdit(detail: String?): MutableList<NoteParagraph> {
            val src = detail ?: ""
            val out = mutableListOf<NoteParagraph>()
            var pos = 0
            var textStart = 0
            while (true) {
                val m = NotesContract.IMAGE_TAG_REGEX.find(src, pos) ?: break
                if (m.range.first > textStart) {
                    out.add(NoteParagraph(RtfStyle.TYPE_NORMAL, src.substring(textStart, m.range.first)))
                }
                ImageTag.parse(m.value)?.let { tag ->
                    out.add(NoteParagraph(RtfStyle.TYPE_IMAGE, "", tag))
                }
                pos = m.range.last + 1
                textStart = pos
            }
            if (textStart < src.length) {
                out.add(NoteParagraph(RtfStyle.TYPE_NORMAL, src.substring(textStart)))
            }
            if (out.isEmpty()) out.add(NoteParagraph(RtfStyle.TYPE_NORMAL, ""))
            // editing fillers: empty text blocks before/after/between images so the
            // user always has somewhere to click. They serialize back to nothing
            // (empty strings concatenate away), so raw-text round-trip is exact.
            val filled = mutableListOf<NoteParagraph>()
            for ((i, para) in out.withIndex()) {
                if (para.isImage && (i == 0 || out[i - 1].isImage)) {
                    filled.add(NoteParagraph(RtfStyle.TYPE_NORMAL, ""))
                }
                filled.add(para)
            }
            if (filled.last().isImage) filled.add(NoteParagraph(RtfStyle.TYPE_NORMAL, ""))
            return filled
        }

        /** Markdown edit serialization: direct concatenation of text srcs and image
         *  tags — no newlines added anywhere (spec §4.2 直接拼接). The raw text the
         *  user typed is reproduced exactly. */
        fun serializeMarkdownEdit(paragraphs: List<NoteParagraph>): String {
            val sb = StringBuilder()
            for (p in paragraphs) {
                if (p.isImage) {
                    sb.append(p.image?.let { ImageTag.build(it.width, it.height, it.describe, it.name) } ?: "")
                } else {
                    sb.append(p.text)
                }
            }
            return sb.toString()
        }

        /** serialize paragraphs back to markdown text (spec §7.5 write side). */
        fun serializeMarkdown(paragraphs: List<NoteParagraph>): String {
            val sb = StringBuilder()
            for ((i, p) in paragraphs.withIndex()) {
                if (p.isImage) {
                    sb.append(p.image?.let { ImageTag.build(it.width, it.height, it.describe, it.name) } ?: "")
                } else {
                    var body = p.text
                    // inline bold reconstruction, back to front
                    for (r in p.bold.sortedByDescending { it.start }) {
                        val st = r.start.coerceIn(0, body.length)
                        val en = (r.start + r.length).coerceIn(0, body.length)
                        if (st < en) {
                            body = body.substring(0, en) + "**" + body.substring(en)
                            body = body.substring(0, st) + "**" + body.substring(st)
                        }
                    }
                    val mark = when (p.type) {
                        RtfStyle.TYPE_TITLE -> "#".repeat(p.level.coerceIn(1, 3)) + " "
                        RtfStyle.TYPE_LIST -> "- "
                        RtfStyle.TYPE_QUOTE -> "> "
                        RtfStyle.TYPE_TODO -> "- "
                        else -> ""
                    }
                    var lineOut = mark + body
                    if (p.centered) lineOut = "[$lineOut]"
                    sb.append(lineOut)
                }
                if (i + 1 < paragraphs.size) sb.append('\n')
            }
            return sb.toString()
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
