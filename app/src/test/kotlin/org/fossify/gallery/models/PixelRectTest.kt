package org.fossify.gallery.models

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PixelRectTest {
    private val frame = PixelRect(100, 100, 200, 150)

    @Test
    fun `same size in a new place is a move`() {
        assertTrue(PixelRect(120, 90, 220, 140).isMovedFrom(frame))
    }

    @Test
    fun `a pixel of rounding in size still counts as a move`() {
        assertTrue(PixelRect(120, 90, 221, 139).isMovedFrom(frame))
    }

    @Test
    fun `a resize is not a move`() {
        assertFalse(PixelRect(100, 100, 260, 150).isMovedFrom(frame))
        // Dragging the top-left handle changes the place and the size.
        assertFalse(PixelRect(80, 100, 200, 150).isMovedFrom(frame))
    }

    @Test
    fun `staying put is not a move`() {
        assertFalse(frame.isMovedFrom(frame))
    }
}
