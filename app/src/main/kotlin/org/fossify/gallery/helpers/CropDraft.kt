package org.fossify.gallery.helpers

import org.fossify.gallery.models.CropState

/**
 * The crop the user left the editor with, without saving, so reopening the same photo
 * brings it back. A swipe meant to drag a handle can close the editor; this makes that
 * cost nothing. Kept in memory only, like [EditUndo].
 */
object CropDraft {
    private var draft: Pair<String, CropState>? = null

    fun save(key: String, state: CropState) {
        draft = key to state
    }

    fun clear(key: String) {
        if (draft?.first == key) {
            draft = null
        }
    }

    /** Returns the draft for [key], if any, and forgets it. */
    fun take(key: String): CropState? {
        val (draftKey, state) = draft ?: return null
        if (draftKey != key) return null
        draft = null
        return state
    }
}
