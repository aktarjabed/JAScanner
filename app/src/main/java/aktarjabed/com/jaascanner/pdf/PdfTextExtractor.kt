package aktarjabed.com.jaascanner.pdf

import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.io.Writer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Reads the embedded text layer of a PDF (not OCR). Scanned pages without a text layer return "". */
object PdfTextExtractor {

    private const val MAX_TEXT_CHARS = 8_000_000
    private const val MAX_PAGE_RESULTS = 100_000
    private const val PDF_MEMORY_BYTES = 8L * 1024 * 1024

    suspend fun pageTexts(file: File, password: String = "", maxPages: Int = Int.MAX_VALUE): List<String> =
        withContext(Dispatchers.IO) {
            // Only one pass through the page tree. Each finished page drains its text immediately.
            // A result always has a slot for a blank page so search and OCR retain correct indices.
            PDDocument.load(file, password, MemoryUsageSetting.setupMixed(PDF_MEMORY_BYTES)).use { document ->
                val count = minOf(document.numberOfPages, maxPages).coerceAtLeast(0)
                if (count > MAX_PAGE_RESULTS) throw PdfToolException("Too many pages to read as text.")
                if (count == 0) return@use emptyList()
                val pages = MutableList(count) { "" }
                val writer = PageWriter { ensureActive() }
                val stripper = object : PDFTextStripper() {
                    override fun processPage(page: PDPage) {
                        ensureActive()
                        super.processPage(page)
                    }

                    override fun endPage(page: PDPage) {
                        pages[currentPageNo - 1] = writer.takePage()
                    }
                }.apply { endPage = count }
                stripper.writeText(document, writer)
                pages
            }
        }

    private class PageWriter(private val checkActive: () -> Unit) : Writer() {
        private val pageText = StringBuilder()
        private var remaining = MAX_TEXT_CHARS

        override fun write(cbuf: CharArray, off: Int, len: Int) {
            consume(len)
            pageText.append(cbuf, off, len)
        }

        override fun write(str: String, off: Int, len: Int) {
            consume(len)
            pageText.append(str, off, off + len)
        }

        override fun write(c: Int) {
            consume(1)
            pageText.append(c.toChar())
        }

        private fun consume(length: Int) {
            checkActive()
            if (length > remaining) {
                throw PdfToolException("This PDF has too much text to read at once. Split it into smaller documents.")
            }
            remaining -= length
        }

        fun takePage(): String = pageText.toString().trim().also { pageText.clear() }

        override fun flush() = Unit
        override fun close() = Unit
    }

    /** Zero-based indices of the pages whose text contains [query] (case-insensitive). */
    fun pagesContaining(texts: List<String>, query: String): List<Int> {
        val needle = query.trim()
        if (needle.isEmpty()) return emptyList()
        return texts.indices.filter { texts[it].contains(needle, ignoreCase = true) }
    }
}
