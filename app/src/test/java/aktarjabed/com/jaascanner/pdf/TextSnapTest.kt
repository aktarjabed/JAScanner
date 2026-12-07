package aktarjabed.com.jaascanner.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextSnapTest {

    private val color = 0xFFFFEB3B.toInt()

    private fun word() = TextWord(
        text = "Invoice",
        page = 3,
        u0 = 0.20f,
        v0 = 0.10f,
        u1 = 0.60f,
        v1 = 0.13f,
        baselineV = 0.12f,
        fontSizeFrac = 0.02f,
        fontName = "Helvetica",
        flatStart = 0,
        flatEnd = 7,
    )

    @Test
    fun `highlight covers exactly the word box`() {
        val mark = TextSnap.highlight(word(), color)
        assertEquals(0.20f, mark.u0, 0.0001f)
        assertEquals(0.60f, mark.u1, 0.0001f)
        assertEquals(0.10f, mark.v0, 0.0001f)
        assertEquals(0.13f, mark.v1, 0.0001f)
        assertEquals(color, mark.colorArgb)
        assertEquals(TextSnap.HIGHLIGHT_ALPHA, mark.alpha, 0f)
    }

    @Test
    fun `underline sits below the baseline and inside the page`() {
        val mark = TextSnap.underline(word(), color, aspect = 2f)
        assertTrue(mark.v0 >= 0.12f)
        assertTrue(mark.v1 > mark.v0)
        assertTrue(mark.v1 <= 1f)
        assertEquals(mark.u0, 0.20f, 0.0001f)
        assertEquals(mark.u1, 0.60f, 0.0001f)
    }

    @Test
    fun `strikeout is centred between ascent and baseline`() {
        val mark = TextSnap.strikeout(word(), color, aspect = 2f)
        val middle = (mark.v0 + mark.v1) / 2f
        assertEquals(0.11f, middle, 0.002f)
        assertTrue(mark.v1 > mark.v0)
    }

    @Test
    fun `zero or invalid aspect still gives a sane thickness`() {
        val mark = TextSnap.underline(word(), color, aspect = 0f)
        assertTrue(mark.v1 > mark.v0)
        assertTrue(TextSnap.thickness(word(), Float.NaN) > 0f)
    }

    @Test
    fun `thickness scales with the font size`() {
        val small = word().copy(fontSizeFrac = 0.01f)
        val large = word().copy(fontSizeFrac = 0.10f)
        assertTrue(TextSnap.thickness(large, 2f) > TextSnap.thickness(small, 2f))
        assertEquals(0.0015f, TextSnap.thickness(small, 2f), 0.00001f)
    }
}
