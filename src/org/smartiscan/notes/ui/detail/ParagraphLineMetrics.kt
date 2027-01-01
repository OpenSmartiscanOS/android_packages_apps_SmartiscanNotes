/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.smartiscan.notes.ui.detail

/** Values calculated from the active font, in physical pixels. */
internal data class ParagraphLineMetrics(
    val naturalLineHeight: Int,
    val extraLineSpacing: Int,
    val verticalPadding: Int,
) {
    fun minimumHeight(headHeight: Int): Int =
        maxOf(naturalLineHeight, headHeight) + verticalPadding * 2

    /** The paragraph head belongs to the first font line, including multiline text. */
    fun headCenterY(): Int = verticalPadding + naturalLineHeight / 2
}

/**
 * The reference stationery reserves a 12dp bottom gap at its original density,
 * reduced by 18 percent of the complete font bounds. Font padding itself is off.
 * Derive the resulting baseline and grid spacing from the selected typeface.
 */
internal fun paragraphLineMetrics(
    paperPitch: Int,
    marginBottom: Int,
    top: Int,
    bottom: Int,
    ascent: Int,
    descent: Int,
): ParagraphLineMetrics {
    require(paperPitch > 0 && marginBottom >= 0 && bottom >= top && descent >= ascent)
    val natural = descent - ascent
    val complete = bottom - top
    return ParagraphLineMetrics(
        naturalLineHeight = natural,
        extraLineSpacing = paperPitch - natural,
        verticalPadding = ((paperPitch - (marginBottom - complete * 0.18f)) - complete).toInt(),
    )
}
