package aktarjabed.com.jaascanner.pdf

import aktarjabed.com.jaascanner.core.PageBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextSelectionTest {

    private fun word(
        text: String,
        u0: Float,
        v0: Float,
        u1: Float,
        v1: Float,
        baselineV: Float = v1 - 0.005f,
    ) = TextWord(
        text = text,
        page = 0,
        u0 = u0,
        v0 = v0,
        u1 = u1,
        v1 = v1,
        baselineV = baselineV,
        fontSizeFrac = 0.02f,
        fontName = "Helvetica",
        flatStart = 0,
        flatEnd = text.length,
    )

    private val sampleWords = listOf(
        word("Hello", 0.10f, 0.10f, 0.20f, 0.13f, 0.125f),
        word("world", 0.22f, 0.10f, 0.32f, 0.13f, 0.125f),
        word("second", 0.10f, 0.16f, 0.23f, 0.19f, 0.185f),
        word("line", 0.25f, 0.16f, 0.34f, 0.19f, 0.185f),
    )

    @Test
    fun `wordIndexAt hits direct box and nearby tolerance`() {
        assertEquals(0, TextSelection.wordIndexAt(sampleWords, 0.15f, 0.11f))
        assertEquals(1, TextSelection.wordIndexAt(sampleWords, 0.33f, 0.12f, tolerance = 0.02f))
        assertNull(TextSelection.wordIndexAt(sampleWords, 0.90f, 0.90f, tolerance = 0.02f))
        assertNull(TextSelection.wordIndexAt(sampleWords, Float.NaN, 0.10f))
    }

    @Test
    fun `rangeBetween handles forward and backward selection`() {
        assertEquals(1..3, TextSelection.rangeBetween(sampleWords, 1, 3))
        assertEquals(1..3, TextSelection.rangeBetween(sampleWords, 3, 1))
        assertNull(TextSelection.rangeBetween(sampleWords, -1, 2))
        assertNull(TextSelection.rangeBetween(sampleWords, 0, 99))
    }

    @Test
    fun `joinedText preserves spaces within lines and newlines across lines`() {
        assertEquals("Hello world\nsecond line", TextSelection.joinedText(sampleWords, 0..3))
        assertEquals("world\nsecond", TextSelection.joinedText(sampleWords, 1..2))
        assertEquals("", TextSelection.joinedText(emptyList(), 0..0))
    }

    @Test
    fun `lineBoxes merges words per visual line`() {
        val boxes = TextSelection.lineBoxes(sampleWords, 0..3)
        assertEquals(2, boxes.size)
        assertEquals(MarkBox(0.10f, 0.10f, 0.32f, 0.13f), boxes[0])
        assertEquals(MarkBox(0.10f, 0.16f, 0.34f, 0.19f), boxes[1])
    }

    @Test
    fun `quadPoints and boundingRect map rotated pages into PDF user space`() {
        val pageBox = PageBox(0f, 0f, 600f, 800f)
        val line = MarkBox(0.25f, 0.20f, 0.75f, 0.30f)

        val q0 = TextSelection.quadPoints(pageBox, 0, line)
        assertEquals(150f, q0[0], 0.1f) // tl.x
        assertEquals(640f, q0[1], 0.1f) // tl.y = 800 - 0.2*800
        assertEquals(450f, q0[2], 0.1f) // tr.x
        assertEquals(560f, q0[5], 0.1f) // bl.y = 800 - 0.3*800

        val rect0 = TextSelection.boundingRect(listOf(q0))!!
        assertEquals(150f, rect0[0], 0.1f)
        assertEquals(560f, rect0[1], 0.1f)
        assertEquals(300f, rect0[2], 0.1f)
        assertEquals(80f, rect0[3], 0.1f)

        val q90 = TextSelection.quadPoints(pageBox, 90, line)
        val rect90 = TextSelection.boundingRect(listOf(q90))!!
        assertTrue(rect90[2] > 0f && rect90[3] > 0f)
        assertEquals(0.20f * 600f, rect90[0], 0.1f)
        assertEquals(0.25f * 800f, rect90[1], 0.1f)
    }
}
