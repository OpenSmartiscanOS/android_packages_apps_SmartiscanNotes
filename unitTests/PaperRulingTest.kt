/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.smartiscan.notes.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Test

class PaperRulingTest {
    @Test fun footerContinuesTheLastRowsRuling() {
        assertEquals(-2, paperTileTop(107, 105))
        assertEquals(-24, paperTileTop(129, 105))
        assertEquals(0, paperTileTop(210, 105))
        assertEquals(0, paperTileTop(0, 105))
    }
}
