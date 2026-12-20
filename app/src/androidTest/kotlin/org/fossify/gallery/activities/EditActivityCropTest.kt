package org.fossify.gallery.activities

import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.canhub.cropper.CropImageView
import org.fossify.gallery.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/**
 * Drives the real editor and the real cropper library, which the JVM tests can't: the
 * bugs found so far were all in how the editor talks to the library (its coordinates,
 * the frame it rebuilds from, its zoom animation).
 *
 * Each test opens a 2400 × 1800 photo tagged with an EXIF orientation, sets a small
 * off-centre frame, and checks that ratio changes, Free, Reset, Undo and reopening
 * keep it where it was. Frames are compared in the photo's own pixels, as `cropRect`
 * returns them.
 */
@RunWith(AndroidJUnit4::class)
class EditActivityCropTest {
    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        }
    )

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val photos = mutableListOf<File>()
    private var scenario: ActivityScenario<EditActivity>? = null

    @After
    fun cleanUp() {
        scenario?.close()
        photos.forEach { it.delete() }
    }

    @Test
    fun upright() = checkCropFrameStays(ExifInterface.ORIENTATION_NORMAL)

    @Test
    fun turnedQuarter() = checkCropFrameStays(ExifInterface.ORIENTATION_ROTATE_90)

    @Test
    fun turnedHalf() = checkCropFrameStays(ExifInterface.ORIENTATION_ROTATE_180)

    @Test
    fun turnedThreeQuarters() = checkCropFrameStays(ExifInterface.ORIENTATION_ROTATE_270)

    @Test
    fun rotatedAndFlippedByTheUser() =
        checkCropFrameStays(ExifInterface.ORIENTATION_NORMAL, R.id.bottom_rotate, R.id.bottom_flip_horizontally)

    @Test
    fun turnedAndFlippedVertically() =
        checkCropFrameStays(ExifInterface.ORIENTATION_ROTATE_90, R.id.bottom_flip_vertically)

    private fun checkCropFrameStays(orientation: Int, vararg setupButtons: Int) {
        val photo = makePhoto(orientation)
        open(photo)
        setupButtons.forEach { click(it) }

        val custom = setSmallOffCentreFrame()

        click(R.id.bottom_aspect_ratio_four_three)
        val fourThree = frame()
        assertSameCentre(custom, fourThree)
        assertSameArea(custom, fourThree)

        click(R.id.bottom_aspect_ratio_sixteen_nine)
        assertSameCentre(custom, frame())
        click(R.id.bottom_aspect_ratio_four_three)
        assertClose("4:3 → 16:9 → 4:3", fourThree, frame())

        click(R.id.bottom_aspect_ratio_free)
        assertClose("Free keeps the frame", fourThree, frame())

        click(R.id.bottom_reset)
        assertEquals("Reset brings back the whole photo", wholeImage(), frame())
        clickSnackbarAction()
        assertClose("Undo after Reset", fourThree, frame())

        pressBack()
        open(photo, reopening = true)
        assertClose("reopening restores the unsaved crop", fourThree, frame())
    }

    private fun makePhoto(orientation: Int): File {
        val file = File(context.cacheDir, "crop-test-${System.nanoTime()}.jpg")
        val bitmap = Bitmap.createBitmap(2400, 1800, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.GRAY)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 80, it) }
        ExifInterface(file.absolutePath).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
            saveAttributes()
        }
        photos += file
        return file
    }

    private fun open(photo: File, reopening: Boolean = false) {
        val intent = Intent(context, EditActivity::class.java)
            .setAction(Intent.ACTION_EDIT)
            .setDataAndType(Uri.fromFile(photo), "image/jpeg")
        scenario = ActivityScenario.launch(intent)
        waitUntil("photo loaded") { cropView().cropRect != null }
        // Reopening restores the draft right after loading, then zooms to it.
        settle()
        if (!reopening) {
            assertEquals("a photo opens uncropped", wholeImage(), frame())
        }
    }

    /** A frame on the right and upper part of the photo as shown, away from its edges. */
    private fun setSmallOffCentreFrame(): Rect = setFrameAsShown(left = 50, top = 20, right = 75, bottom = 40)

    /** Sets a frame, in percent of the photo as shown, while unzoomed, like a drag would. */
    private fun setFrameAsShown(left: Int, top: Int, right: Int, bottom: Int): Rect {
        onMain {
            val view = cropView()
            val whole = view.wholeImageRect!!
            val turned = view.rotatedDegrees % 180 != 0
            val shownWidth = if (turned) whole.height() else whole.width()
            val shownHeight = if (turned) whole.width() else whole.height()
            view.cropRect = Rect(
                shownWidth * left / 100,
                shownHeight * top / 100,
                shownWidth * right / 100,
                shownHeight * bottom / 100,
            )
        }
        // The cropper zooms in on the new frame, as it does after a drag.
        settle()
        return frame()
    }

    /** Leaves the editor the way a user does, without saving. */
    private fun pressBack() {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        val deadline = SystemClock.uptimeMillis() + TIMEOUT_MS
        while (scenario!!.state != Lifecycle.State.DESTROYED) {
            if (SystemClock.uptimeMillis() > deadline) fail("Back didn't close the editor")
            SystemClock.sleep(50)
        }
        scenario!!.close()
    }

    private fun click(id: Int) {
        onMain { it.findViewById<View>(id).performClick() }
        settle()
    }

    private fun clickSnackbarAction() {
        waitUntil("snackbar shown") {
            activity().window.decorView.findViewById<View>(com.google.android.material.R.id.snackbar_action) != null
        }
        click(com.google.android.material.R.id.snackbar_action)
    }

    private fun frame(): Rect = onMain { cropView().cropRect!! }

    private fun wholeImage(): Rect = onMain { cropView().wholeImageRect!! }

    private fun cropView(): CropImageView = activity().findViewById(R.id.crop_image_view)

    private lateinit var current: EditActivity

    private fun activity(): EditActivity {
        scenario!!.onActivity { current = it }
        return current
    }

    private fun <T> onMain(block: (EditActivity) -> T): T {
        var result: Result<T>? = null
        scenario!!.onActivity { result = runCatching { block(it) } }
        return result!!.getOrThrow()
    }

    /** Lets the cropper finish its zoom animation, which moves the frame on screen. */
    private fun settle() {
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        SystemClock.sleep(SETTLE_MS)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + TIMEOUT_MS
        while (SystemClock.uptimeMillis() < deadline) {
            if (runCatching { onMain { condition() } }.getOrDefault(false)) return
            SystemClock.sleep(50)
        }
        fail("Timed out waiting for: $what")
    }

    private fun assertSameCentre(expected: Rect, actual: Rect) {
        val close = abs(expected.exactCenterX() - actual.exactCenterX()) <= PIXEL_TOLERANCE &&
            abs(expected.exactCenterY() - actual.exactCenterY()) <= PIXEL_TOLERANCE
        assertTrue("centre moved: expected around $expected, was $actual", close)
    }

    private fun assertSameArea(expected: Rect, actual: Rect) {
        val expectedArea = expected.width().toDouble() * expected.height()
        val actualArea = actual.width().toDouble() * actual.height()
        assertEquals("area changed: $expected → $actual", expectedArea, actualArea, expectedArea * 0.03)
    }

    private fun assertClose(what: String, expected: Rect, actual: Rect) {
        val close = abs(expected.left - actual.left) <= PIXEL_TOLERANCE &&
            abs(expected.top - actual.top) <= PIXEL_TOLERANCE &&
            abs(expected.right - actual.right) <= PIXEL_TOLERANCE &&
            abs(expected.bottom - actual.bottom) <= PIXEL_TOLERANCE
        assertTrue("$what: expected $expected, was $actual", close)
    }

    private companion object {
        const val SETTLE_MS = 1200L
        const val TIMEOUT_MS = 10_000L

        // The cropper maps through screen pixels, so a photo pixel or a few of drift is
        // rounding, while every bug seen so far moved the frame by hundreds.
        const val PIXEL_TOLERANCE = 6
    }
}
