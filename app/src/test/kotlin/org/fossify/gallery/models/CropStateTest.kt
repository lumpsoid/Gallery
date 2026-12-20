package org.fossify.gallery.models

import org.fossify.gallery.helpers.ASPECT_RATIO_FOUR_THREE
import org.fossify.gallery.helpers.ASPECT_RATIO_FREE
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CropStateTest {
    private val loaded = CropState(PixelRect(0, 0, 400, 300), 90, false, false, ASPECT_RATIO_FREE, true)

    @Test
    fun `picking a ratio or orientation alone is not an edit`() {
        val reshaped = loaded.copy(aspectRatio = ASPECT_RATIO_FOUR_THREE, isFramePortrait = false)
        assertFalse(reshaped.hasEditsComparedTo(loaded))
    }

    @Test
    fun `a new frame, turn or flip is an edit`() {
        assertTrue(loaded.copy(cropRect = PixelRect(0, 0, 300, 300)).hasEditsComparedTo(loaded))
        assertTrue(loaded.copy(rotatedDegrees = 180).hasEditsComparedTo(loaded))
        assertTrue(loaded.copy(isFlippedHorizontally = true).hasEditsComparedTo(loaded))
        assertTrue(loaded.copy(isFlippedVertically = true).hasEditsComparedTo(loaded))
    }
}
