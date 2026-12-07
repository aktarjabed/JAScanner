package aktarjabed.com.jaascanner.pdf

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationTextMarkup
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Real PDFBox checks for text-selection highlight and comment annotations across page rotations. */
class PdfNotesMarkupTest {

    private val directory: File = Files.createTempDirectory("pdf-notes-markup-").toFile()

    @After
    fun cleanUp() {
        directory.deleteRecursively()
    }

    private fun samplePdf(rotation: Int = 0): File {
        val file = File(directory, "sample-$rotation.pdf")
        PDDocument().use { document ->
            val page = PDPage(PDRectangle.A4)
            page.rotation = rotation
            document.addPage(page)
            document.save(file)
        }
        return file
    }

    @Test
    fun `addTextHighlight writes highlight markup with comment and appearance stream`() = runBlocking {
        val source = samplePdf(0)
        val target = File(directory, "annotated.pdf")
        val lines = listOf(
            MarkBox(0.10f, 0.20f, 0.50f, 0.23f),
            MarkBox(0.10f, 0.25f, 0.40f, 0.28f),
        )

        PdfNotes.addTextHighlight(source, target, pageIndex = 0, lines = lines, comment = "Check figure 2")

        val notes = PdfNotes.read(target)
        assertEquals(1, notes.size)
        assertEquals("Highlight", notes[0].kind)
        assertEquals("Check figure 2", notes[0].text)
        assertEquals("JAScanner", notes[0].author)
        assertEquals(0, notes[0].page)

        PDDocument.load(target).use { doc ->
            val annotations = doc.getPage(0).annotations
            assertEquals(1, annotations.size)
            val markup = annotations[0] as PDAnnotationTextMarkup
            assertEquals(PDAnnotationTextMarkup.SUB_TYPE_HIGHLIGHT, markup.subtype)
            assertEquals(16, markup.quadPoints.size)
            assertNotNull(markup.normalAppearanceStream)
            assertTrue(markup.rectangle.width > 0f)
            assertTrue(markup.rectangle.height > 0f)
        }
    }

    @Test
    fun `addTextHighlight works on rotated pages and without a comment`() = runBlocking {
        for (rotation in listOf(90, 180, 270)) {
            val source = samplePdf(rotation)
            val target = File(directory, "rotated-$rotation.pdf")
            PdfNotes.addTextHighlight(
                source = source,
                target = target,
                pageIndex = 0,
                lines = listOf(MarkBox(0.20f, 0.30f, 0.60f, 0.34f)),
                comment = "",
            )
            // Highlights without comment text do not clutter the comments list.
            assertTrue(PdfNotes.read(target).isEmpty())
            PDDocument.load(target).use { doc ->
                val markup = doc.getPage(0).annotations.single() as PDAnnotationTextMarkup
                assertEquals(8, markup.quadPoints.size)
                assertNotNull(markup.normalAppearanceStream)
            }
        }
    }
}
