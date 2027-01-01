/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.smartiscan.notes.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Test
import org.smartiscan.notes.model.RtfStyle
import org.smartiscan.notes.ui.Dimen

class ParagraphTypographyTest {
    @Test fun titleUsesTheBoldFamily() {
        assertEquals(700, paragraphFontWeight(RtfStyle.TYPE_TITLE))
    }

    @Test fun otherParagraphsUseTheRegularFamily() {
        for (type in listOf(RtfStyle.TYPE_NORMAL, RtfStyle.TYPE_LIST,
                RtfStyle.TYPE_TODO, RtfStyle.TYPE_QUOTE)) {
            assertEquals(400, paragraphFontWeight(type))
        }
    }

    @Test fun listHeadKeepsItsOwnA11Geometry() {
        assertEquals(85f, Dimen.LIST_PADDING_LEFT, 0f)
        assertEquals(70f, Dimen.LIST_ICON_WIDTH, 0f)
        assertEquals(120f, Dimen.LIST_PADDING_LEFT + Dimen.LIST_ICON_WIDTH / 2f, 0f)
        assertEquals(5.825f, Dimen.LIST_BULLET_RADIUS, 0f)
        assertEquals(97.5f, Dimen.TEXT_PADDING_LEFT, 0f)
    }
}
