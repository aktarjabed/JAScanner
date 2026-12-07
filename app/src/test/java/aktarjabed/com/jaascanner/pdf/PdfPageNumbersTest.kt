package aktarjabed.com.jaascanner.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfPageNumbersTest {

    @Test
    fun `template expands number and total`() {
        assertEquals("Page 4 of 10", PdfPageNumbers.label("Page {n} of {total}", 3, 10))
        assertEquals("Bates 7", PdfPageNumbers.label("Bates {n}", 6, 9, start = 1))
    }

    @Test
    fun `padding zero-fills the number for Bates sequences`() {
        assertEquals("Bates 0007", PdfPageNumbers.label("Bates {n}", 6, 9, padding = 4))
        assertEquals("Bates 7", PdfPageNumbers.label("Bates {n}", 6, 9, padding = 0))
        // A number wider than the padding is left intact rather than truncated.
        assertEquals("Bates 12345", PdfPageNumbers.label("Bates {n}", 0, 1, start = 12345, padding = 3))
    }

    @Test
    fun `start number offsets the sequence`() {
        assertEquals("Page 42 of 50", PdfPageNumbers.label("Page {n} of {total}", 2, 50, start = 40))
    }

    @Test
    fun `unknown braces stay literal`() {
        assertEquals("{date} 2", PdfPageNumbers.label("{date} {n}", 1, 1))
    }

    @Test
    fun `centre anchors are centred`() {
        val (u, _) = PdfPageNumbers.anchor(
            NumberPosition.BottomCenter, textWidthPt = 100f, displayedWidthPt = 600f,
            displayedHeightPt = 800f, fontSizePt = 10f, marginPt = 24f,
        )
        assertEquals(250f / 600f, u, 0.0001f)
    }

    @Test
    fun `right anchors leave the margin`() {
        val (u, _) = PdfPageNumbers.anchor(
            NumberPosition.TopRight, textWidthPt = 100f, displayedWidthPt = 600f,
            displayedHeightPt = 800f, fontSizePt = 10f, marginPt = 24f,
        )
        assertEquals((600f - 24f - 100f) / 600f, u, 0.0001f)
    }

    @Test
    fun `vertical anchors point at the right band`() {
        val top = PdfPageNumbers.anchor(NumberPosition.TopLeft, 50f, 600f, 800f, 10f, 24f).second
        val middle = PdfPageNumbers.anchor(NumberPosition.MiddleLeft, 50f, 600f, 800f, 10f, 24f).second
        val bottom = PdfPageNumbers.anchor(NumberPosition.BottomLeft, 50f, 600f, 800f, 10f, 24f).second
        assertTrue(top < middle)
        assertTrue(middle < bottom)
        assertTrue(bottom <= 1f)
    }

    @Test
    fun `oversized text and tiny pages are clamped into the page`() {
        val (u, v) = PdfPageNumbers.anchor(
            NumberPosition.TopLeft, textWidthPt = 5000f, displayedWidthPt = 100f,
            displayedHeightPt = 50f, fontSizePt = 10f, marginPt = 1000f,
        )
        assertTrue(u in 0f..1f)
        assertTrue(v in 0f..1f)
    }
}
