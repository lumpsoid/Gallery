package org.fossify.gallery.helpers

/**
 * The last time the editor overwrote a photo, and where it kept the original.
 * The editor runs in its own task and can't return a result to the viewer,
 * so it leaves this here for the viewer to offer "Undo" when it comes back.
 */
object EditUndo {
    private const val MAX_AGE_MS = 60_000L

    data class Entry(val path: String, val backupPath: String, val savedAt: Long)

    private var entry: Entry? = null

    fun record(path: String, backupPath: String) {
        entry = Entry(path, backupPath, System.currentTimeMillis())
    }

    /** Returns the pending undo for [path], if it is recent, and forgets it. */
    fun take(path: String): Entry? {
        val current = entry ?: return null
        entry = null
        val isRecent = System.currentTimeMillis() - current.savedAt < MAX_AGE_MS
        return current.takeIf { isRecent && it.path.equals(path, ignoreCase = true) }
    }
}
