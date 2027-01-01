/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.smartiscan.notes.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class BarThemeTest {
    @Test fun immersiveBarUsesTheSeamlessResource() {
        assertEquals("app.notes.titlebar.bg_immerse", notesTitleBarResourceKey(true))
    }

    @Test fun ordinaryBarKeepsItsOwnResource() {
        assertEquals("app.notes.titlebar.bg", notesTitleBarResourceKey(false))
    }
}
