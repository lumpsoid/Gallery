package org.fossify.gallery.helpers

import android.graphics.Rect
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Gives the crop frame [current] a new shape, [ratioWidth]:[ratioHeight], without moving
 * it away from what the user framed: it keeps the same centre and the same area, then
 * slides back inside [image], and shrinks only if it still doesn't fit.
 *
 * Keeping the area, rather than fitting inside the old frame, means switching
 * 4:3 → 16:9 → 4:3 lands back where it started instead of shrinking each time.
 * All rects are in the same coordinates; the ratio must already be in those coordinates.
 */
fun reshapeCropFrame(current: Rect, image: Rect, ratioWidth: Int, ratioHeight: Int): Rect {
    val ratio = ratioWidth.toDouble() / ratioHeight
    val area = current.width().toDouble() * current.height()

    var width = sqrt(area * ratio)
    var height = width / ratio

    // Too big for the photo in either direction: scale down, keeping the shape.
    val fit = minOf(1.0, image.width() / width, image.height() / height)
    width *= fit
    height *= fit

    val w = width.roundToInt().coerceIn(1, image.width())
    val h = height.roundToInt().coerceIn(1, image.height())
    val left = (current.exactCenterX() - w / 2.0).roundToInt().coerceIn(image.left, image.right - w)
    val top = (current.exactCenterY() - h / 2.0).roundToInt().coerceIn(image.top, image.bottom - h)
    return Rect(left, top, left + w, top + h)
}
