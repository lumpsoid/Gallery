package org.fossify.gallery.helpers

import org.fossify.gallery.models.PixelRect
import kotlin.math.roundToInt
import kotlin.math.sqrt

// The cropper reads frames in the photo's own pixels, before rotation and flips, but the
// user sees and picks shapes on the photo as shown. These rules translate between the two.

private const val QUARTER_TURN = 90
private const val HALF_TURN = 180
private const val THREE_QUARTER_TURN = 270
private const val FULL_TURN = 360

/** The fixed crop ratios, by their long and short side. */
private enum class FixedRatio(val id: Int, val long: Int, val short: Int) {
    ONE_ONE(ASPECT_RATIO_ONE_ONE, 1, 1),
    FOUR_THREE(ASPECT_RATIO_FOUR_THREE, 4, 3),
    THREE_TWO(ASPECT_RATIO_THREE_TWO, 3, 2),
    SIXTEEN_NINE(ASPECT_RATIO_SIXTEEN_NINE, 16, 9),
}

/**
 * The shape of [aspectRatio] as shown, width to height, with the long side across unless
 * the frame is [portrait]. Null for Free, which has no fixed shape.
 */
fun shownRatioSides(aspectRatio: Int, portrait: Boolean): Pair<Int, Int>? {
    val ratio = FixedRatio.entries.find { it.id == aspectRatio } ?: return null
    return if (portrait) ratio.short to ratio.long else ratio.long to ratio.short
}

/** True if a photo turned by [degrees] is shown with its width and height swapped. */
fun isTurned(degrees: Int): Boolean = Math.floorMod(degrees, HALF_TURN) != 0

/** True if [image], turned by [degrees], is taller than wide on screen. */
fun isShownPortrait(image: PixelRect, degrees: Int): Boolean =
    if (isTurned(degrees)) image.width > image.height else image.height > image.width

/**
 * Gives the crop frame [current] a new shape, [shownWidth]:[shownHeight] as seen on the
 * photo turned by [degrees], without moving it away from what the user framed: it keeps
 * the same centre and the same area, then slides back inside [image], and shrinks only
 * if it still doesn't fit. [current], [image] and the result are in the photo's own pixels.
 *
 * Keeping the area, rather than fitting inside the old frame, means switching
 * 4:3 → 16:9 → 4:3 lands back where it started instead of shrinking each time.
 */
fun reshapeCropFrame(current: PixelRect, image: PixelRect, shownWidth: Int, shownHeight: Int, degrees: Int): PixelRect {
    val ratio = if (isTurned(degrees)) {
        shownHeight.toDouble() / shownWidth
    } else {
        shownWidth.toDouble() / shownHeight
    }
    val area = current.width.toDouble() * current.height

    var width = sqrt(area * ratio)
    var height = width / ratio

    // Too big for the photo in either direction: scale down, keeping the shape.
    val fit = minOf(1.0, image.width / width, image.height / height)
    width *= fit
    height *= fit

    val w = width.roundToInt().coerceIn(1, image.width)
    val h = height.roundToInt().coerceIn(1, image.height)
    val left = (current.centerX - w / 2.0).roundToInt().coerceIn(image.left, image.right - w)
    val top = (current.centerY - h / 2.0).roundToInt().coerceIn(image.top, image.bottom - h)
    return PixelRect(left, top, left + w, top + h)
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
    frame: PixelRect,
    image: PixelRect,
    degrees: Int,
    flipHorizontally: Boolean,
    flipVertically: Boolean,
): PixelRect {
    val w = image.width
    val h = image.height
    val l = frame.left - image.left
    val t = frame.top - image.top
    val r = frame.right - image.left
    val b = frame.bottom - image.top

    val turned = when (Math.floorMod(degrees, FULL_TURN)) {
        QUARTER_TURN -> PixelRect(h - b, l, h - t, r)
        HALF_TURN -> PixelRect(w - r, h - b, w - l, h - t)
        THREE_QUARTER_TURN -> PixelRect(t, w - r, b, w - l)
        else -> PixelRect(l, t, r, b)
    }

    val shownWidth = if (isTurned(degrees)) h else w
    val shownHeight = if (isTurned(degrees)) w else h
    return PixelRect(
        if (flipHorizontally) shownWidth - turned.right else turned.left,
        if (flipVertically) shownHeight - turned.bottom else turned.top,
        if (flipHorizontally) shownWidth - turned.left else turned.right,
        if (flipVertically) shownHeight - turned.top else turned.bottom,
    )
}
