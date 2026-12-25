/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Markdown smart keyboard behavior (A11 EditKeyProcessor format==2 branch):
 * Enter continuation of quote/list/numbered-list markers, empty-marker Enter
 * deletes the mark, number auto-increment with renumbering of following items.
 *
 * Key evidence facts replicated here:
 *  - quote continuation relies on Editable.insert NOT moving the cursor when
 *    inserting exactly at the selection position: insert "> " then let the
 *    default enter insert the newline BEFORE it, yielding "\n> ".
 *  - list continuation consumes the event and inserts "\n<tag>" manually.
 *  - numbered lists parse the leading integer, insert "\n<n+1>. " and renumber
 *    subsequent lines (NStringUtils.adjustListNumber semantics).
 */
package org.smartiscan.notes.model

import android.widget.EditText

object MarkdownKeys {

    /** text of the current line (paragraph) up to the cursor position [i]. */
    private fun lineBeforeCursor(text: String, i: Int): String {
        val start = text.lastIndexOf('\n', (i - 1).coerceAtLeast(0)).let {
            if (it < 0 || it >= i) 0 else it + 1
        }
        return text.substring(start, i.coerceAtMost(text.length))
    }

    private fun lineStart(text: String, i: Int): Int {
        if (i <= 0) return 0
        val nl = text.lastIndexOf('\n', i - 1)
        return if (nl < 0) 0 else nl + 1
    }

    /** leading unordered list tag of the line, or null: "- ", "* ", "+ ". */
    fun parseListTag(line: String): String? {
        if (line.length >= 2 && line[1] == ' ' && (line[0] == '-' || line[0] == '*' || line[0] == '+')) {
            return line.substring(0, 2)
        }
        return null
    }

    /** line consists of only a list tag (nothing typed after it). */
    fun isListTagOnly(line: String): Boolean {
        val t = parseListTag(line) ?: return false
        return line.length <= 2 || line.substring(2).isBlank()
    }

    private fun numberListMatch(line: String): Int? {
        val m = Regex("^(\\d+)\\.\\s").find(line) ?: return null
        return m.groupValues[1].toIntOrNull()
    }

    private fun isNumberTagOnly(line: String): Boolean {
        val m = Regex("^(\\d+)\\.\\s").find(line) ?: return false
        return line.length == m.value.length || line.substring(m.value.length).isBlank()
    }

    /**
     * Handle ENTER in a markdown editor. Returns true if the event was consumed
     * (caller must not let the default newline happen), false if the default
     * newline insertion should proceed (possibly after content manipulation).
     *
     * [i] is the cursor position (selectionStart==selectionEnd assumed by caller
     * for simplicity; selections fall through to default behavior).
     */
    fun processEnter(edit: EditText, i: Int): Boolean {
        val ed = edit.text ?: return false
        val text = ed.toString()
        val before = lineBeforeCursor(text, i)

        // quote: empty "> " mark -> delete mark, consume
        if (before == "> ") {
            ed.delete(i - 2, i)
            return true
        }
        // quote continuation: insert "\n> " manually, consume. (A11 relied on
        // Editable.insert not moving the cursor — untrue on A16 — so we insert
        // the newline ourselves exactly like the list continuation.)
        if (before.startsWith("> ") || before == ">") {
            if (lineStart(text, i) == i || i == 0) return false
            ed.insert(i, "\n> ")
            return true
        }
        // unordered list: empty tag -> delete, consume
        if (isListTagOnly(before)) {
            ed.delete(i - 2, i)
            return true
        }
        // unordered list continuation: insert "\n<tag>" manually, consume
        val tag = parseListTag(before)
        if (tag != null) {
            if (lineStart(text, i) == i || i == 0) return false
            ed.insert(i, "\n" + tag)
            return true
        }
        // numbered list: empty tag -> delete and renumber following items down
        if (isNumberTagOnly(before)) {
            val start = lineStart(text, i)
            ed.delete(start, i)
            adjustListNumbers(ed.toString(), start, -1)?.let { adjusted ->
                // renumbering is rare and small: apply wholesale
                ed.replace(0, ed.length, adjusted)
            }
            return true
        }
        // numbered continuation: "\n<n+1>. "
        val n = numberListMatch(before)
        if (n != null && lineStart(text, i) != i && i != 0) {
            val insertion = "\n" + (n + 1) + ". "
            ed.insert(i, insertion)
            // renumber only the lines AFTER the inserted one (mid-list splits):
            // scanning starts at the line following the insertion end
            val after = ed.toString()
            val insertEnd = i + insertion.length
            var nextLineStart = after.indexOf('\n', insertEnd)
            if (nextLineStart >= 0) {
                nextLineStart += 1
                adjustListNumbers(after, nextLineStart, 0, startNumber = n + 2)?.let { adjusted ->
                    ed.replace(0, ed.length, adjusted)
                }
            }
            return true
        }
        return false
    }

    /**
     * Renumber consecutive numbered-list lines from the line containing [fromPos]
     * forward: the first numbered line keeps or receives [startNumber] (or its own
     * number plus [delta] when startNumber < 0), and each directly following
     * numbered line is renumbered consecutively. Scanning stops at the first line
     * that is neither blank nor a numbered item. Returns adjusted text or null.
     */
    fun adjustListNumbers(text: String, fromPos: Int, delta: Int, startNumber: Int = -1): String? {
        val lines = text.split("\n").toMutableList()
        var charPos = 0
        var startIdx = -1
        for ((idx, line) in lines.withIndex()) {
            if (charPos <= fromPos && fromPos < charPos + line.length + 1) { startIdx = idx; break }
            charPos += line.length + 1
        }
        if (startIdx < 0) startIdx = lines.size - 1
        var changed = false
        var expected = startNumber
        var started = false
        for (idx in startIdx until lines.size) {
            val line = lines[idx]
            val m = Regex("^(\\d+)\\.\\s").find(line)
            if (m != null) {
                val cur = m.groupValues[1].toIntOrNull() ?: continue
                val target = when {
                    expected > 0 -> expected
                    !started && delta != 0 -> cur + delta
                    else -> cur
                }
                if (target != cur && target > 0) {
                    lines[idx] = line.replaceFirst(Regex("^\\d+"), target.toString())
                    changed = true
                }
                expected = target + 1
                started = true
            } else if (line.isBlank()) {
                continue
            } else {
                break
            }
        }
        return if (changed) lines.joinToString("\n") else null
    }
}
