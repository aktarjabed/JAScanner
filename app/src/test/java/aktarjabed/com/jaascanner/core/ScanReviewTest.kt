// FILE: app/src/test/java/aktarjabed/com/jaascanner/core/ScanReviewTest.kt
package aktarjabed.com.jaascanner.core

import aktarjabed.com.jaascanner.pdf.ImageFilter
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The review step's page rules, isolated from Compose and the camera. */
class ScanReviewTest {

    private fun page(name: String, rotation: Int = 0, filter: ImageFilter = ImageFilter.Enhanced): ReviewPage =
        ReviewPage(File("$name.jpg"), rotation, filter)

    private fun names(pages: List<ReviewPage>): List<String> = pages.map { it.file.nameWithoutExtension }

    @Test
    fun rotatingTwiceIsAHalfTurnAndFourTimesIsIdentity() {
        val review = ScanReview(listOf(page("a")))
        review.rotate(0)
        review.rotate(0)
        assertEquals(2, review.snapshot()[0].rotationQuarterTurns)
        review.rotate(0)
        review.rotate(0)
        assertEquals(0, review.snapshot()[0].rotationQuarterTurns)
    }

    @Test
    fun moveKeepsTheRemainingPagesInOrder() {
        val review = ScanReview(listOf(page("a"), page("b"), page("c"), page("d")))
        review.move(0, 2)
        assertEquals(listOf("b", "c", "a", "d"), names(review.snapshot()))
        review.move(3, 0)
        assertEquals(listOf("d", "b", "c", "a"), names(review.snapshot()))
    }

    @Test
    fun removeKeepsTheOrderOfTheOtherPages() {
        val review = ScanReview(listOf(page("a"), page("b"), page("c")))
        review.remove(1)
        assertEquals(listOf("a", "c"), names(review.snapshot()))
        review.remove(99)
        assertEquals(2, review.size)
    }

    @Test
    fun filterAppliesOnlyWhereSet() {
        val review = ScanReview(listOf(page("a"), page("b")))
        review.setFilter(1, ImageFilter.Grayscale)
        assertEquals(ImageFilter.Enhanced, review.snapshot()[0].filter)
        assertEquals(ImageFilter.Grayscale, review.snapshot()[1].filter)
    }

    @Test
    fun applyFilterToAllChangesEveryPage() {
        val review = ScanReview(listOf(page("a"), page("b"), page("c")))
        review.applyFilterToAll(ImageFilter.BlackWhite)
        assertTrue(review.snapshot().all { it.filter == ImageFilter.BlackWhite })
    }

    @Test
    fun emptyReviewCannotBeSaved() {
        val review = ScanReview()
        assertTrue(review.isEmpty)
        assertFalse(review.canSave)
        review.remove(0)
        review.rotate(0)
        assertTrue(review.isEmpty)
    }
}
