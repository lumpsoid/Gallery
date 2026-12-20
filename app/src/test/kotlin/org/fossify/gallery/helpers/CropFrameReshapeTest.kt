package org.fossify.gallery.helpers

import org.fossify.gallery.models.PixelRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CropFrameReshapeTest {
    // A landscape photo, 400 × 300 in its own pixels.
    private val image = PixelRect(0, 0, 400, 300)

    // A small frame near the photo's top-left corner, so every turn and flip moves it
    // somewhere different and recognisable.
    private val corner = PixelRect(10, 20, 50, 60)

    @Test
    fun `fixed ratios are long side across unless the frame is portrait`() {
        assertEquals(16 to 9, shownRatioSides(ASPECT_RATIO_SIXTEEN_NINE, portrait = false))
        assertEquals(3 to 4, shownRatioSides(ASPECT_RATIO_FOUR_THREE, portrait = true))
        assertEquals(1 to 1, shownRatioSides(ASPECT_RATIO_ONE_ONE, portrait = true))
        assertNull(shownRatioSides(ASPECT_RATIO_FREE, portrait = false))
    }

    @Test
    fun `only quarter turns swap width and height`() {
        assertFalse(isTurned(0))
        assertTrue(isTurned(90))
        assertFalse(isTurned(180))
        assertTrue(isTurned(270))
        assertTrue(isTurned(-90))
    }

    @Test
    fun `a landscape photo shows as portrait only when turned`() {
        assertFalse(isShownPortrait(image, 0))
        assertTrue(isShownPortrait(image, 90))
        assertFalse(isShownPortrait(image, 180))
        assertTrue(isShownPortrait(image, 270))
    }

    @Test
    fun `reshaping keeps the centre and the area`() {
        val frame = PixelRect(100, 100, 220, 220)

        val reshaped = reshapeCropFrame(frame, image, 4, 3, 0)

        assertEquals(frame.centerX, reshaped.centerX, 1.0)
        assertEquals(frame.centerY, reshaped.centerY, 1.0)
        assertEquals(4.0 / 3, reshaped.width.toDouble() / reshaped.height, 0.02)
        assertAreaClose(frame, reshaped)
    }

    @Test
    fun `switching ratios and back returns to the same frame`() {
        val frame = PixelRect(100, 100, 220, 220)

        val fourThree = reshapeCropFrame(frame, image, 4, 3, 0)
        val sixteenNine = reshapeCropFrame(fourThree, image, 16, 9, 0)
        val backAgain = reshapeCropFrame(sixteenNine, image, 4, 3, 0)

        assertRectClose(fourThree, backAgain, 1)
    }

    @Test
    fun `a frame at the edge slides back inside the photo`() {
        val atRightEdge = PixelRect(340, 100, 400, 160)

        val reshaped = reshapeCropFrame(atRightEdge, image, 16, 9, 0)

        assertEquals(400, reshaped.right)
        assertEquals(atRightEdge.centerY, reshaped.centerY, 1.0)
    }

    @Test
    fun `a frame too big for the new shape shrinks to fit`() {
        val reshaped = reshapeCropFrame(image, image, 16, 9, 0)

        assertEquals(400, reshaped.width)
        assertEquals(225, reshaped.height)
    }

    @Test
    fun `on a turned photo the ratio applies as shown`() {
        val frame = PixelRect(100, 100, 220, 220)

        // 3:4 as shown on a photo turned a quarter is 4:3 in the photo's own pixels.
        val reshaped = reshapeCropFrame(frame, image, 3, 4, 90)

        assertEquals(4.0 / 3, reshaped.width.toDouble() / reshaped.height, 0.02)
    }

    @Test
    fun `an unturned unflipped frame is shown as it is`() {
        assertEquals(corner, toShownCropFrame(corner, image, 0, false, false))
    }

    @Test
    fun `a quarter turn clockwise takes the top-left to the top-right`() {
        // Shown 300 wide and 400 tall.
        assertEquals(PixelRect(240, 10, 280, 50), toShownCropFrame(corner, image, 90, false, false))
    }

    @Test
    fun `a half turn takes the top-left to the bottom-right`() {
        assertEquals(PixelRect(350, 240, 390, 280), toShownCropFrame(corner, image, 180, false, false))
    }

    @Test
    fun `three quarter turns take the top-left to the bottom-left`() {
        assertEquals(PixelRect(20, 350, 60, 390), toShownCropFrame(corner, image, 270, false, false))
    }

    @Test
    fun `flips mirror the photo as shown`() {
        assertEquals(PixelRect(350, 20, 390, 60), toShownCropFrame(corner, image, 0, true, false))
        assertEquals(PixelRect(10, 240, 50, 280), toShownCropFrame(corner, image, 0, false, true))
    }

    @Test
    fun `flips apply after the turn`() {
        // Turned to the top-right, then mirrored across the shown width (300) back to the left.
        assertEquals(PixelRect(20, 10, 60, 50), toShownCropFrame(corner, image, 90, true, false))
        // Turned to the top-right, then mirrored across the shown height (400) to the bottom.
        assertEquals(PixelRect(240, 350, 280, 390), toShownCropFrame(corner, image, 90, false, true))
    }

    @Test
    fun `every turn and flip keeps the frame's size and keeps it inside the photo`() {
        val cases = listOf(0, 90, 180, 270).flatMap { degrees ->
            listOf(false to false, true to false, false to true, true to true).map { (flipH, flipV) ->
                Triple(degrees, flipH, flipV)
            }
        }
        for ((degrees, flipH, flipV) in cases) {
            val shown = toShownCropFrame(corner, image, degrees, flipH, flipV)
            val case = "$degrees° flipH=$flipH flipV=$flipV"
            val shownWidth = if (isTurned(degrees)) 300 else 400
            val shownHeight = if (isTurned(degrees)) 400 else 300

            assertEquals(case, corner.width * corner.height, shown.width * shown.height)
            assertTrue(case, shown.left >= 0 && shown.top >= 0)
            assertTrue(case, shown.right <= shownWidth && shown.bottom <= shownHeight)
        }
    }

    private fun assertAreaClose(expected: PixelRect, actual: PixelRect) {
        val expectedArea = expected.width.toDouble() * expected.height
        val actualArea = actual.width.toDouble() * actual.height
        assertEquals(expectedArea, actualArea, expectedArea * 0.02)
    }

    private fun assertRectClose(expected: PixelRect, actual: PixelRect, tolerance: Int) {
        val close = abs(expected.left - actual.left) <= tolerance &&
            abs(expected.top - actual.top) <= tolerance &&
            abs(expected.right - actual.right) <= tolerance &&
            abs(expected.bottom - actual.bottom) <= tolerance
        assertTrue("expected $expected ± $tolerance, was $actual", close)
    }
}
