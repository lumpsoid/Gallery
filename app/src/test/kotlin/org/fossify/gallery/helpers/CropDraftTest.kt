package org.fossify.gallery.helpers

import org.fossify.gallery.models.CropState
import org.fossify.gallery.models.PixelRect
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CropDraftTest {
    private val state = CropState(PixelRect(1, 2, 3, 4), 90, false, true, ASPECT_RATIO_FREE, false)

    @After
    fun forgetDraft() {
        CropDraft.clear(PHOTO)
        CropDraft.clear(OTHER_PHOTO)
    }

    @Test
    fun `a saved draft comes back once for the same photo`() {
        CropDraft.save(PHOTO, state)

        assertEquals(state, CropDraft.take(PHOTO))
        assertNull(CropDraft.take(PHOTO))
    }

    @Test
    fun `another photo doesn't get the draft, and doesn't use it up`() {
        CropDraft.save(PHOTO, state)

        assertNull(CropDraft.take(OTHER_PHOTO))
        assertEquals(state, CropDraft.take(PHOTO))
    }

    @Test
    fun `clearing only drops the draft of the same photo`() {
        CropDraft.save(PHOTO, state)

        CropDraft.clear(OTHER_PHOTO)
        assertEquals(state, CropDraft.take(PHOTO))
    }

    @Test
    fun `a newer draft replaces the older one`() {
        CropDraft.save(OTHER_PHOTO, state)
        CropDraft.save(PHOTO, state)

        assertNull(CropDraft.take(OTHER_PHOTO))
    }

    private companion object {
        const val PHOTO = "file:///photo.jpg"
        const val OTHER_PHOTO = "file:///other.jpg"
    }
}
