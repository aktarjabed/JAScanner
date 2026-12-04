// FILE: app/src/main/java/aktarjabed/com/jaascanner/core/ScanReview.kt
package aktarjabed.com.jaascanner.core

import aktarjabed.com.jaascanner.pdf.ImageFilter
import java.io.File

/**
 * One captured picture as it will be saved: the file on disk plus the clean-up choices made in
 * the review step. Plain data so the rotation/order/filter rules can be tested without Android.
 */
data class ReviewPage(
    val file: File,
    val rotationQuarterTurns: Int = 0,
    val filter: ImageFilter = ImageFilter.Enhanced,
)

/**
 * The ordered pages shown in the review step. Kept out of Compose and off the camera so the
 * operations that change an already-taken page can be unit-tested: the screen only renders
 * [snapshot] and the view model applies one operation per user action.
 *
 * Bad indices are ignored instead of throwing: a delayed click can arrive after the page it
 * referenced was already deleted by a faster one.
 */
class ScanReview(initialPages: List<ReviewPage> = emptyList()) {

    private val pages = initialPages.mapTo(mutableListOf()) { it.normalized() }

    val size: Int get() = pages.size
    val isEmpty: Boolean get() = pages.isEmpty()

    /** A PDF needs at least one page; an empty review must not offer Save. */
    val canSave: Boolean get() = pages.isNotEmpty()

    /** Adds one clockwise quarter turn; four turns return to the starting orientation. */
    fun rotate(index: Int) {
        if (index !in pages.indices) return
        val page = pages[index]
        pages[index] = page.copy(rotationQuarterTurns = (page.rotationQuarterTurns + 1) % 4)
    }

    /** Moves the page at [from] so it sits at [to]; every other page keeps its relative order. */
    fun move(from: Int, to: Int) {
        if (from !in pages.indices || to !in pages.indices || from == to) return
        val page = pages.removeAt(from)
        pages.add(to, page)
    }

    fun remove(index: Int) {
        if (index !in pages.indices) return
        pages.removeAt(index)
    }

    fun setFilter(index: Int, filter: ImageFilter) {
        if (index !in pages.indices) return
        pages[index] = pages[index].copy(filter = filter)
    }

    fun applyFilterToAll(filter: ImageFilter) {
        for (index in pages.indices) pages[index] = pages[index].copy(filter = filter)
    }

    /** A copy, so saving cannot change while a thumbnail finishes decoding. */
    fun snapshot(): List<ReviewPage> = pages.toList()

    private fun ReviewPage.normalized(): ReviewPage =
        if (rotationQuarterTurns in 0..3) this else copy(rotationQuarterTurns = ((rotationQuarterTurns % 4) + 4) % 4)
}
