/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.smartiscan.notes.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Test

class ParagraphLineMetricsTest {
    private fun regular() = paragraphLineMetrics(105, 30, -43, 11, -37, 10)
    private fun quote() = paragraphLineMetrics(105, 30, -37, 10, -32, 9)

    @Test fun regularBaselineUsesFullFontBoundsAndNoFontPadding() {
        val lines = regular()
        assertEquals(47, lines.naturalLineHeight)
        assertEquals(58, lines.extraLineSpacing)
        assertEquals(30, lines.verticalPadding)
        assertEquals(107, lines.minimumHeight(0))
        assertEquals(67, lines.verticalPadding - (-37))
    }

    @Test fun listHeadAddsItsOwnHeightWithoutMovingTextBaseline() {
        val lines = regular()
        assertEquals(130, lines.minimumHeight(70))
        assertEquals(53, lines.headCenterY())
        assertEquals(47, lines.naturalLineHeight)
    }

    @Test fun quoteUsesItsSmallerFontMetricsAndHeadHeight() {
        val lines = quote()
        assertEquals(41, lines.naturalLineHeight)
        assertEquals(64, lines.extraLineSpacing)
        assertEquals(36, lines.verticalPadding)
        assertEquals(129, lines.minimumHeight(57))
        assertEquals(68, lines.verticalPadding - (-32))
    }

    @Test fun multilineHeadRemainsOnTheFirstFontLine() {
        val lines = regular()
        val oneLineHeight = lines.minimumHeight(70)
        val threeLineHeight = maxOf(lines.naturalLineHeight + 105 * 2, 70) + lines.verticalPadding * 2
        assertEquals(130, oneLineHeight)
        assertEquals(317, threeLineHeight)
        assertEquals(53, lines.headCenterY())
    }

    @Test fun gridFollowsTheThemePaperPitch() {
        val lines = paragraphLineMetrics(120, 30, -43, 11, -37, 10)
        assertEquals(73, lines.extraLineSpacing)
        assertEquals(45, lines.verticalPadding)
        assertEquals(160, lines.minimumHeight(70))
    }

    @Test fun typefaceMetricsAreNotAConstantFourPixelOffset() {
        val a = regular()
        val b = paragraphLineMetrics(105, 30, -40, 8, -34, 8)
        assertEquals(35, b.verticalPadding)
        assertEquals(112, b.minimumHeight(0))
        assertEquals(5, b.verticalPadding - a.verticalPadding)
    }

    @Test fun largeTextPreservesTheMeasuredGridFormula() {
        val lines = paragraphLineMetrics(105, 30, -100, 25, -90, 20)
        assertEquals(-5, lines.extraLineSpacing)
        assertEquals(-27, lines.verticalPadding)
        assertEquals(56, lines.minimumHeight(0))
    }

    @Test(expected = IllegalArgumentException::class) fun invalidPitchIsRejected() {
        paragraphLineMetrics(0, 30, -44, 10, -38, 9)
    }
}
