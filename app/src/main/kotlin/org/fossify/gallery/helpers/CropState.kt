package org.fossify.gallery.helpers

import android.graphics.Rect

/** Everything the editor's crop tool lets the user change, so it can be put back. */
data class CropState(
    val cropRect: Rect,
    val rotatedDegrees: Int,
    val isFlippedHorizontally: Boolean,
    val isFlippedVertically: Boolean,
    val aspectRatio: Int,
    val isFramePortrait: Boolean,
)
