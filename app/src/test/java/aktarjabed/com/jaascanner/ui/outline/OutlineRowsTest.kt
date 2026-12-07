package aktarjabed.com.jaascanner.ui.outline

import aktarjabed.com.jaascanner.pdf.Bookmark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OutlineRowsTest {

    @Test
    fun nestingBecomesIndentationAndKeepsPages() {
        val rows = outlineRows(
            listOf(
                Bookmark("Chapter 1", 0, 0),
                Bookmark("Section 1.1", 2, 1),
                Bookmark("Detail", 4, 2),
            ),
        )

        assertEquals(listOf(0, 16, 32), rows.map { it.indentDp })
        assertEquals(listOf(0, 1, 2), rows.map { it.level })
        assertEquals(listOf(0, 2, 4), rows.map { it.page })
    }

    @Test
    fun levelIsClampedToTheSupportedRange() {
        val rows = outlineRows(
            listOf(
                Bookmark("Too shallow", 0, -3),
                Bookmark("Too deep", 1, 9),
            ),
        )

        assertEquals(listOf(0, 6), rows.map { it.level })
        assertEquals(listOf(0, 96), rows.map { it.indentDp })
    }

    @Test
    fun blankTitlesAreDroppedAndOrderIsPreserved() {
        val rows = outlineRows(
            listOf(
                Bookmark("First", 0, 0),
                Bookmark("   ", 1, 0),
                Bookmark("Second", 2, 0),
            ),
        )

        assertEquals(listOf("First", "Second"), rows.map { it.title })
    }

    @Test
    fun emptyOutlineGivesNoRows() {
        assertTrue(outlineRows(emptyList()).isEmpty())
    }

    @Test
    fun pageNumbersPassThroughUnchanged() {
        val rows = outlineRows(listOf(Bookmark("Index", 41, 0)))
        assertEquals(41, rows.single().page)
    }
}
