package aktarjabed.com.jaascanner.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkStyleTest {

    private val red = 0xFFC62828.toInt()

    private fun word() = TextWord(
        text = "Total",
        page = 0,
        u0 = 0.1f,
        v0 = 0.2f,
        u1 = 0.3f,
        v1 = 0.25f,
        baselineV = 0.24f,
        fontSizeFrac = 0.02f,
        fontName = "Helvetica",
        flatStart = 0,
        flatEnd = 5,
    )

    @Test
    fun `strokes and fills take the new colour`() {
        val stroke = StrokeMark(listOf(NormPoint(0.1f, 0.1f)), 0xFF000000.toInt(), 0.004f)
        assertEquals(red, (MarkStyle.recolour(stroke, red) as StrokeMark).colorArgb)

        val fill = FillRectMark(0.1f, 0.1f, 0.2f, 0.2f, 0xFFFFEB3B.toInt(), 0.35f)
        val recoloured = MarkStyle.recolour(fill, red) as FillRectMark
        assertEquals(red, recoloured.colorArgb)
        assertEquals(0.35f, recoloured.alpha, 0f)
    }

    @Test
    fun `text edits keep their background and face`() {
        val edit = TextEditMark(word(), "Sum", 0xFF000000.toInt(), 0xFFFFFFFF.toInt(), TextFace.Print)
        val recoloured = MarkStyle.recolour(edit, red) as TextEditMark
        assertEquals(red, recoloured.textArgb)
        assertEquals(0xFFFFFFFF.toInt(), recoloured.backgroundArgb)
        assertEquals(TextFace.Print, recoloured.face)
        assertEquals("Sum", recoloured.newText)
    }

    @Test
    fun `marks without a colour are unchanged`() {
        val note = NoteMark(0.5f, 0.5f, "hello")
        assertTrue(MarkStyle.recolour(note, red) === note)
        assertFalse(MarkStyle.supportsColor(note))
        assertFalse(MarkStyle.supportsColor(RedactMark(0.1f, 0.1f, 0.2f, 0.2f)))
        assertTrue(MarkStyle.supportsColor(FillRectMark(0f, 0f, 1f, 1f, 0)))
    }
}
