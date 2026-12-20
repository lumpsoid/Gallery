package org.fossify.gallery.models

/** Everything the editor's crop tool lets the user change, so it can be put back. */
data class CropState(
    /** The frame in the photo's own pixels, before rotation and flips. */
    val cropRect: PixelRect,
    val rotatedDegrees: Int,
    val isFlippedHorizontally: Boolean,
    val isFlippedVertically: Boolean,
    val aspectRatio: Int,
    val isFramePortrait: Boolean,
) {
    /**
     * True if the photo would be saved differently from [loaded]. The ratio and the
     * frame's orientation alone change nothing until the frame itself changes.
     */
    fun hasEditsComparedTo(loaded: CropState): Boolean =
        cropRect != loaded.cropRect ||
            rotatedDegrees != loaded.rotatedDegrees ||
            isFlippedHorizontally != loaded.isFlippedHorizontally ||
            isFlippedVertically != loaded.isFlippedVertically
}
