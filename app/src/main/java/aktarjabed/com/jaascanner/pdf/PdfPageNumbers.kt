package aktarjabed.com.jaascanner.pdf

import aktarjabed.com.jaascanner.core.FontGuessing
import aktarjabed.com.jaascanner.core.PageBox
import aktarjabed.com.jaascanner.core.PdfCoordinateMapper
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import kotlin.math.atan2
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Where a stamped line sits on the page. */
enum class NumberPosition(val label: String) {
    TopLeft("Top left"),
    TopCenter("Top centre"),
    TopRight("Top right"),
    MiddleLeft("Middle left"),
    MiddleCenter("Middle centre"),
    MiddleRight("Middle right"),
    BottomLeft("Bottom left"),
    BottomCenter("Bottom centre"),
    BottomRight("Bottom right"),
}

/**
 * Page numbers, headers, footers and Bates numbering.
 *
 * [template] may contain `{n}` (the number of this page) and `{total}` (the document's page count).
 * [start] is the number given to the first page of the document, so a Bates sequence can continue
 * from an earlier file. Numbers are stamped as ordinary page content, so they print and survive
 * every reader's "flatten" step.
 */
data class PageNumberOptions(
    val template: String = "Page {n} of {total}",
    val start: Int = 1,
    /** Zero-pad the number to this width (Bates numbering); 0 leaves it unpadded. */
    val padding: Int = 0,
    val position: NumberPosition = NumberPosition.BottomCenter,
    val fontSize: Float = 10f,
    val margin: Float = 24f,
    /** Zero-based pages to stamp; empty means every page. */
    val pages: List<Int> = emptyList(),
)

object PdfPageNumbers {

    const val MAX_TEMPLATE = 120
    const val MAX_PADDING = 12
    private const val MIN_FONT = 4f
    private const val MAX_FONT = 72f
    private const val MAX_MARGIN = 144f

    /**
     * Expands [template] for a page. `{n}`/`{total}` are replaced; any other braces stay literal.
     * [padding] zero-pads the page number, as Bates numbering commonly requires.
     */
    fun label(
        template: String,
        pageIndex: Int,
        totalPages: Int,
        start: Int = 1,
        padding: Int = 0,
    ): String {
        val number = (start + pageIndex).toString().padStart(padding.coerceIn(0, MAX_PADDING), '0')
        return template
            .take(MAX_TEMPLATE)
            .replace("{n}", number)
            .replace("{total}", totalPages.toString())
    }

    /**
     * Page-relative position of the text's baseline. [textWidthPt] is the measured width of the
     * line at [fontSizePt]; the result is (u, v) in the same displayed space as marks, both 0..1.
     */
    fun anchor(
        position: NumberPosition,
        textWidthPt: Float,
        displayedWidthPt: Float,
        displayedHeightPt: Float,
        fontSizePt: Float,
        marginPt: Float,
    ): Pair<Float, Float> {
        val width = displayedWidthPt.coerceAtLeast(1f)
        val height = displayedHeightPt.coerceAtLeast(1f)
        val margin = marginPt.coerceIn(0f, MAX_MARGIN)
        val size = fontSizePt.coerceIn(MIN_FONT, MAX_FONT)
        val textWidth = textWidthPt.coerceIn(0f, width)

        val left = when (position) {
            NumberPosition.TopLeft, NumberPosition.MiddleLeft, NumberPosition.BottomLeft -> margin
            NumberPosition.TopCenter, NumberPosition.MiddleCenter, NumberPosition.BottomCenter ->
                ((width - textWidth) / 2f).coerceIn(0f, width)
            NumberPosition.TopRight, NumberPosition.MiddleRight, NumberPosition.BottomRight ->
                (width - margin - textWidth).coerceIn(0f, width)
        }
        // v grows downwards. The baseline sits one ascent below the top margin; the descent
        // (about 0.22 em) is kept above the bottom edge.
        val top = margin + size * 0.8f
        val baseline = when (position) {
            NumberPosition.TopLeft, NumberPosition.TopCenter, NumberPosition.TopRight -> top
            NumberPosition.MiddleLeft, NumberPosition.MiddleCenter, NumberPosition.MiddleRight ->
                height / 2f + size * 0.35f
            NumberPosition.BottomLeft, NumberPosition.BottomCenter, NumberPosition.BottomRight ->
                height - margin - size * 0.22f
        }
        return (left / width).coerceIn(0f, 1f) to (baseline / height).coerceIn(0f, 1f)
    }

    /** Stamps the chosen pages of [source] into [target], leaving the original untouched. */
    suspend fun apply(source: File, target: File, options: PageNumberOptions) {
        withContext(Dispatchers.IO) {
            try {
                PDDocument.load(source).use { document ->
                    val total = document.numberOfPages
                    val pages = if (options.pages.isEmpty()) {
                        (0 until total).toList()
                    } else {
                        options.pages.distinct().filter { it in 0 until total }
                    }
                    if (pages.isEmpty()) throw PdfToolException("Choose at least one page.")
                    val fonts = HashMap<String, PDFont>()
                    val size = options.fontSize.coerceIn(MIN_FONT, MAX_FONT)
                    for (index in pages) {
                        val text = label(options.template, index, total, options.start, options.padding)
                        if (text.isBlank()) continue
                        val font = SystemFonts.pick(document, FontGuessing.guess("Helvetica"), text, fonts)
                            ?: throw PdfToolException("No font on this device can draw the page-number text.")
                        val page = document.getPage(index)
                        val crop = page.cropBox
                        val box = PageBox(crop.lowerLeftX, crop.lowerLeftY, crop.width, crop.height)
                        val rotation = page.rotation
                        val displayedWidth = PdfCoordinateMapper.displayedWidth(box, rotation)
                        val displayedHeight = if (PdfCoordinateMapper.normalizeRotation(rotation) % 180 == 0) {
                            box.height
                        } else {
                            box.width
                        }
                        val textWidth = font.getStringWidth(text) / 1000f * size
                        val (u, v) = anchor(
                            position = options.position,
                            textWidthPt = textWidth,
                            displayedWidthPt = displayedWidth,
                            displayedHeightPt = displayedHeight,
                            fontSizePt = size,
                            marginPt = options.margin,
                        )
                        val origin = PdfCoordinateMapper.point(box, rotation, u, v)
                        val along = PdfCoordinateMapper.point(box, rotation, (u + 0.01f).coerceAtMost(1f), v)
                        val angle = atan2((along.y - origin.y).toDouble(), (along.x - origin.x).toDouble())
                        PDPageContentStream(
                            document,
                            page,
                            PDPageContentStream.AppendMode.APPEND,
                            true,
                            true,
                        ).use { content ->
                            content.saveGraphicsState()
                            content.transform(Matrix.getRotateInstance(angle, origin.x, origin.y))
                            content.beginText()
                            content.setFont(font, size)
                            content.setNonStrokingColor(64, 64, 64)
                            content.newLineAtOffset(0f, 0f)
                            content.showText(text)
                            content.endText()
                            content.restoreGraphicsState()
                        }
                    }
                    document.save(target)
                }
            } catch (error: Throwable) {
                target.delete()
                throw error
            }
        }
    }
}
