/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Design-pixel constants for the notes UI. Values are R2 (1080x2280 @400dpi) physical
 * pixels from port-a16/spec-tables/NotesSmartisan-values.md — feed them to Design.px()
 * which scales by device shortSide/1080. Never convert to dp.
 */
package org.smartiscan.notes.ui

object Dimen {
    // action bar (phone_main_actionbar_layout): 40dp bar + shadow strip, content starts at 47dp
    const val ACTIONBAR_HEIGHT = 115f
    const val CONTENT_MARGIN_TOP = 117.5f
    const val ACTIONBAR_SHADOW_HEIGHT = 5f
    const val ACTIONBAR_SIDE_PADDING = 15f
    const val ACTIONBAR_BTN_SIZE = 90f
    const val ACTIONBAR_TITLE_SIZE = 50f // TitleBarTitle 20sp
    const val TITLE_MAX_WIDTH_LIST = 545f
    const val TITLE_HEIGHT = 120f
    const val TITLE_PADDING_LEFT = 45f
    const val TITLE_PADDING_RIGHT = 32.5f

    // list card (list_notes_item.xml)
    const val ITEM_CONTENT_PADDING_LEFT = 130f
    const val ITEM_CONTENT_PADDING_RIGHT = 50f
    const val ITEM_CONTENT_PADDING_TOP = 12.5f
    const val ITEM_TIME_HEIGHT = 60f
    const val ITEM_TIME_TEXT_SIZE = 30f // 12sp
    const val ITEM_SUMMARY_TEXT_SIZE = 41.25f // 16.5sp
    const val ITEM_SUMMARY_LINESPACE = 12.5f
    const val ITEM_SUMMARY_MARGIN_TOP = 96.25f
    const val ITEM_SUMMARY_PADDING_RIGHT_PIC = 12.5f
    const val ITEM_SUMMARY_PADDING_RIGHT_NOPIC = 62.5f
    const val ITEM_CLIP_PADDING_V = 6.25f
    const val ITEM_TITLE_TEXT_SIZE = 41.25f

    // slide-to-delete (§5.3)
    const val SLIDER_DELETE_WIDTH = 395f // 158dp
    const val SLIDER_DELETE_MARGIN_LEFT = 55f
    const val SLIDER_EDGE_EXTRA = 30f
    const val SLIDER_RESTORE_PADDING = 35f

    // folder popup (§6)
    const val FOLDER_ITEM_MINI_HEIGHT = 110f
    const val FOLDER_NAME_MAX_WIDTH = 525f
    const val FOLDER_COUNT_MARGIN_LEFT = 30f
    const val FOLDER_ICON_PADDING_LEFT = 27.5f
    const val FOLDER_ICON_MARGIN_LEFT = 2.5f
    const val FOLDER_NAME_MARGIN_LEFT = 25f
    const val FOLDER_NAME_TEXT_SIZE = 37.5f
    const val FOLDER_NAME_MARGIN_RIGHT = 15f
    const val FOLDER_COUNT_TEXT_SIZE = 30f
    const val FOLDER_BOTTOM_MIN_HEIGHT = 115f // 46dp
    const val FOLDER_BOTTOM_TEXT_SIZE = 30f // 12sp bold

    // detail header (§7.2)
    const val DETAIL_HEADER_HEIGHT = 100f // top_length 40dp

    // quick input bar (§7.3)
    const val QUICKBAR_HEIGHT = 106.65f // 42.66dp
    const val QUICKBAR_BTN_TEXT_SIZE = 22.5f // 9sp
    const val QUICKBAR_BTN_MARGIN_BOTTOM = 10f

    // detail text (§7.4)
    const val TEXT_SIZE = 40f // 16sp
    const val TITLE_SIZE = 45f // 18sp
    const val QUOTE_TEXT_SIZE = 35f // 14sp
    const val IMAGE_DESCRIBE_TEXT_SIZE = 37.5f // 15sp
    const val LIST_PADDING_LEFT = 85f // rtf_list_left_padding 34dp
    const val LIST_ICON_WIDTH = 70f // rtf_list_icon_width 28dp
    const val LIST_BULLET_RADIUS = 5.825f // rtf_list_head_circle_radius 2.33dp
    const val QUOTE_LEFT_PADDING = 97.5f // 39dp
    const val QUOTE_ICON_WIDTH = 57.5f // 23dp
    const val TEXT_CURSOR_WIDTH = 5f // 2dp
    const val TEXT_PADDING_LEFT = 97.5f // 39dp
    const val TEXT_PADDING_RIGHT = 45f // 18dp

    // search bar (§5.4): padding 5/10/5.5/2 dp
    const val SEARCH_PADDING_LEFT = 27.5f
    const val SEARCH_PADDING_TOP = 20f
    const val SEARCH_PADDING_RIGHT = 28.75f
    const val SEARCH_PADDING_BOTTOM = 5f
}
