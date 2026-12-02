package aktarjabed.com.jaascanner.pdf

import java.io.File
import kotlinx.coroutines.runBlocking
import org.apache.pdfbox.cos.COSArray
import org.apache.pdfbox.cos.COSDictionary
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.text.PDFTextStripper

private fun nestedPages(output: File) {
    PDDocument().use { document ->
        val root = document.pages.cosObject
        val groups = COSArray()
        val widths = listOf(400f, 500f)
        widths.forEachIndexed { index, width ->
            val group = COSDictionary()
            val child = PDPage(PDRectangle(width, 720f))
            child.cropBox = PDRectangle(10f, 5f, width - 20f, 700f)
            PDPageContentStream(document, child).use { content ->
                content.beginText()
                content.setFont(PDType1Font.HELVETICA, 18f)
                content.newLineAtOffset(36f, 650f)
                content.showText("Plain test page $index")
                content.endText()
            }
            val leaf = child.cosObject
            group.setItem(COSName.TYPE, COSName.PAGES)
            group.setInt(COSName.COUNT, 1)
            group.setItem(COSName.PARENT, root)
            group.setItem(COSName.KIDS, COSArray().apply { add(leaf) })
            group.setInt(COSName.ROTATE, index * 90)
            for (key in listOf(COSName.MEDIA_BOX, COSName.CROP_BOX, COSName.RESOURCES)) {
                group.setItem(key, leaf.getItem(key))
                leaf.removeItem(key)
            }
            leaf.setItem(COSName.PARENT, group)
            groups.add(group)
        }
        root.setItem(COSName.KIDS, groups)
        root.setInt(COSName.COUNT, widths.size)
        document.save(output)
    }
}

private data class PageAttributes(val media: Float, val crop: Float, val rotation: Int, val fonts: Boolean)

private fun attributes(file: File): List<PageAttributes> = PDDocument.load(file).use { document ->
    document.pages.map { page ->
        PageAttributes(page.mediaBox.width, page.cropBox.width, page.rotation, page.resources?.fontNames?.any() == true)
    }
}

private fun legacyTexts(file: File): List<String> = PDDocument.load(file).use { document ->
    List(document.numberOfPages) { index ->
        PDFTextStripper().apply { startPage = index + 1; endPage = index + 1 }.getText(document).trim()
    }
}

fun main() = runBlocking {
    val input = File("nested-page-tree.pdf")
    nestedPages(input)
    val baseline = attributes(input)
    val texts = legacyTexts(input)
    check(texts.map { it.filterNot(Char::isWhitespace) } == listOf("Plaintestpage0", "Plaintestpage1")) { texts }
    check(baseline == listOf(PageAttributes(400f, 380f, 0, true), PageAttributes(500f, 480f, 90, true))) { baseline }
    check(PdfTextExtractor.pageTexts(input) == texts)
    check(PdfTextExtractor.pageTexts(input, maxPages = 1) == texts.take(1))

    val reorder = File("nested-reorder.pdf")
    PdfTools.reorderPages(input, listOf(1, 0), reorder)
    check(attributes(reorder) == baseline.reversed()) { attributes(reorder) }
    check(PdfTextExtractor.pageTexts(reorder) == texts.reversed())

    val organize = File("nested-organize.pdf")
    PdfTools.rearrange(input, listOf(PagePlan(1, 90), PagePlan(0), PagePlan(1)), organize)
    check(attributes(organize) == listOf(baseline[1].copy(rotation = 180), baseline[0], baseline[1])) { attributes(organize) }
    val organizedText = PdfTextExtractor.pageTexts(organize)
    check(organizedText == legacyTexts(organize) && organizedText.all(String::isNotBlank)) { organizedText }

    val blank = File("nested-blank.pdf")
    PdfTools.insertBlankPages(input, 1, 1, PageSizeOption.A4, blank)
    val blankAttrs = attributes(blank)
    check(blankAttrs.size == 3 && blankAttrs[0] == baseline[0] && blankAttrs[2] == baseline[1]) { blankAttrs }
    check(PdfTextExtractor.pageTexts(blank) == listOf(texts[0], "", texts[1]))
    check(PdfTextExtractor.pageTexts(blank, maxPages = 2) == listOf(texts[0], ""))

    val insert = File("nested-insert.pdf")
    PdfTools.insertFromPdf(input, input, listOf(1), 1, insert)
    check(attributes(insert) == listOf(baseline[0], baseline[1], baseline[1])) { attributes(insert) }
    check(PdfTextExtractor.pageTexts(insert) == listOf(texts[0], texts[1], texts[1]))
    check(attributes(input) == baseline && PdfTextExtractor.pageTexts(input) == texts)
    println("PASS: reorder, organizer (with rotated duplicate), blank insertion, and PDF insertion preserve inherited page attributes and readable text.")
    println("PASS: one-pass text extraction preserves blank page indices, maxPages, and the original document.")
}
