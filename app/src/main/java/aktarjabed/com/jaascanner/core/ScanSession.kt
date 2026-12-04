// FILE: app/src/main/java/aktarjabed/com/jaascanner/core/ScanSession.kt
package aktarjabed.com.jaascanner.core

import java.io.File

/** One picture taken by the in-app camera, waiting to become a PDF page. */
data class CapturedPage(val file: File)

/**
 * The pages captured in one camera session. Kept out of Compose so the add/remove/limit rules can
 * be unit-tested without a camera: the screen only renders [count] and asks for [snapshot] when
 * the user taps Done.
 */
class ScanSession(val maxPages: Int = 200) {

    private val pages = mutableListOf<CapturedPage>()

    private var saving = false
    private var closed = false

    val count: Int get() = pages.size
    val isEmpty: Boolean get() = pages.isEmpty()
    val isFull: Boolean get() = pages.size >= maxPages

    /** Adds a captured picture; returns false (and the caller deletes it) once the limit is reached. */
    fun add(page: CapturedPage): Boolean {
        if (isFull || closed || saving) return false
        pages += page
        return true
    }

    /** Removes the most recent page, returning it so the caller can delete its file. */
    fun removeLast(): CapturedPage? = if (saving || pages.isEmpty()) null else pages.removeAt(pages.lastIndex)

    /**
     * Removes one page the user deleted in review, so the page limit counts only pages that still
     * exist. The caller deletes the file; a missing page is not an error (a delayed tap can arrive
     * after another page removed it).
     */
    fun remove(page: CapturedPage): Boolean {
        if (saving || closed) return false
        return pages.remove(page)
    }

    /** A copy, so saving cannot be changed by a picture arriving at the same moment. */
    fun snapshot(): List<CapturedPage> = pages.toList()

    fun beginSave(): List<CapturedPage> {
        if (closed || saving || isEmpty) return emptyList()
        saving = true
        return snapshot()
    }

    fun finishSave(committed: Boolean) {
        saving = false
        if (committed || closed) clear()
    }

    fun close() {
        closed = true
        if (!saving) clear()
    }

    /** Deletes every captured file. Used when the session is finished or abandoned. */
    fun clear() {
        if (saving) return
        pages.forEach { it.file.delete() }
        pages.clear()
    }
}
