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

/**
 * Turns a crop frame from the photo's own pixels, which is what the cropper's `cropRect`
 * returns, into the photo as shown, rotated by [degrees] and then flipped, which is what
 * its `cropRect` setter expects. Without this, a frame read and written back on a rotated
 * or flipped photo lands transposed or mirrored.
 *
 * [image] is the whole photo in its own pixels. The cropper turns the photo clockwise
 * first and flips it on screen after, so the flips apply to the shown width and height.
 */
fun toShownCropFrame(
    frame: Rect,
    image: Rect,
    degrees: Int,
    flipHorizontally: Boolean,
    flipVertically: Boolean,
): Rect {
    val w = image.width()
    val h = image.height()
    val l = frame.left - image.left
    val t = frame.top - image.top
    val r = frame.right - image.left
    val b = frame.bottom - image.top

    val turned = when (Math.floorMod(degrees, 360)) {
        90 -> Rect(h - b, l, h - t, r)
        180 -> Rect(w - r, h - b, w - l, h - t)
        270 -> Rect(t, w - r, b, w - l)
        else -> Rect(l, t, r, b)
    }

    val isTurned = Math.floorMod(degrees, 180) != 0
    val shownWidth = if (isTurned) h else w
    val shownHeight = if (isTurned) w else h
    return Rect(
        if (flipHorizontally) shownWidth - turned.right else turned.left,
        if (flipVertically) shownHeight - turned.bottom else turned.top,
        if (flipHorizontally) shownWidth - turned.left else turned.right,
        if (flipVertically) shownHeight - turned.top else turned.bottom,
    )
}
