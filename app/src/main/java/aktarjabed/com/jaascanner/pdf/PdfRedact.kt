package aktarjabed.com.jaascanner.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.rendering.ImageType
import com.tom_roush.pdfbox.rendering.PDFRenderer
import kotlin.math.min
import kotlin.math.sqrt

/**
 * True redaction. A cover rectangle is not enough — the text underneath would still be selectable,
 * copyable and extractable. Instead the page is rendered to a picture at [DPI], the boxes are
 * painted black, and the page's content is replaced by that picture. The original glyphs, links
 * and hidden text are gone from the output.
 *
 * The page keeps its position in the document. Its rotation is baked into the picture, so the
 * replacement page is upright and is sized to match what was displayed.
 */
object PdfRedact {

    /** Rasterisation resolution. 200 dpi keeps normal 10–12 pt text crisp after redaction. */
    const val DPI = 200f

    /**
     * Cap on the rendered bitmap, so an A0 plan does not try to allocate a quarter-gigabyte bitmap.
     * Normal A4/Letter pages still render at the full [DPI]; only very large pages are reduced.
     */
    const val MAX_PIXELS = 12_000_000

    /** Replaces [pageIndex] with a rasterised copy that has [boxes] painted black. */
    fun rasterisePage(document: PDDocument, pageIndex: Int, boxes: List<RedactMark>) {
        if (boxes.isEmpty() || pageIndex !in 0 until document.numberOfPages) return
        val old = document.getPage(pageIndex)
        val box = old.cropBox
        val rotation = ((old.rotation % 360) + 360) % 360
        val widthPt = if (rotation == 90 || rotation == 270) box.height else box.width
        val heightPt = if (rotation == 90 || rotation == 270) box.width else box.height
        val areaInches = (widthPt / 72f) * (heightPt / 72f)
        val maxDpi = if (areaInches > 0f) sqrt(MAX_PIXELS / areaInches) else DPI
        val effectiveDpi = min(DPI, maxDpi).coerceAtLeast(36f)
        val bitmap = PDFRenderer(document).renderImageWithDPI(pageIndex, effectiveDpi, ImageType.RGB)
        try {
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                style = Paint.Style.FILL
            }
            for (box in boxes) {
                val left = minOf(box.u0, box.u1).coerceIn(0f, 1f) * bitmap.width
                val right = maxOf(box.u0, box.u1).coerceIn(0f, 1f) * bitmap.width
                val top = minOf(box.v0, box.v1).coerceIn(0f, 1f) * bitmap.height
                val bottom = maxOf(box.v0, box.v1).coerceIn(0f, 1f) * bitmap.height
                canvas.drawRect(left, top, right, bottom, paint)
            }

            val pageWidthPt = bitmap.width * 72f / effectiveDpi
            val pageHeightPt = bitmap.height * 72f / effectiveDpi
            val replacement = PDPage(PDRectangle(pageWidthPt, pageHeightPt))
            val image = LosslessFactory.createFromImage(document, bitmap)
            PDPageContentStream(document, replacement).use { content ->
                content.drawImage(image, 0f, 0f, pageWidthPt, pageHeightPt)
            }
            // Insert after the old page and then remove it: every other page keeps its index.
            document.pages.insertAfter(replacement, old)
            document.pages.remove(old)
        } finally {
            bitmap.recycle()
        }
    }
}
