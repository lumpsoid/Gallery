package org.fossify.gallery.models

import kotlin.math.abs

/**
 * A rectangle in whole pixels, edges exclusive at right and bottom. A plain value, so the
 * crop rules can be tested on the JVM; the editor converts to and from Android's Rect
 * where it talks to the cropper.
 */
data class PixelRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
    val centerX get() = (left + right) / 2.0
    val centerY get() = (top + bottom) / 2.0

    /**
     * True if this frame is [previous] moved: same size, give or take the pixel the
     * cropper rounds to, but a different place.
     */
    fun isMovedFrom(previous: PixelRect): Boolean {
        val sameSize = abs(width - previous.width) <= 1 && abs(height - previous.height) <= 1
        return sameSize && (left != previous.left || top != previous.top)
    }
}
