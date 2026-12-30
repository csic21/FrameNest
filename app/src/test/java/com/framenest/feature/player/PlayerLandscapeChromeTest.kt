package com.framenest.feature.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerLandscapeChromeTest {

    @Test
    fun landscapeNeverStacksActionButtonsIntoTwoRows() {
        // Landscape fullscreen keeps one action row at any width / font scale;
        // overflow scrolls horizontally instead of adding height.
        assertFalse(
            PlayerControlLayoutPolicy.useTwoActionRows(
                widthDp = 640f,
                fontScale = 1f,
                compactLandscape = true,
            ),
        )
        assertFalse(
            PlayerControlLayoutPolicy.useTwoActionRows(
                widthDp = 360f,
                fontScale = 1.3f,
                compactLandscape = true,
            ),
        )
    }

    @Test
    fun portraitKeepsExistingCompactRowRule() {
        assertTrue(
            PlayerControlLayoutPolicy.useTwoActionRows(
                widthDp = 360f,
                fontScale = 1f,
                compactLandscape = false,
            ),
        )
        assertFalse(
            PlayerControlLayoutPolicy.useTwoActionRows(
                widthDp = 600f,
                fontScale = 1f,
                compactLandscape = false,
            ),
        )
    }
}
