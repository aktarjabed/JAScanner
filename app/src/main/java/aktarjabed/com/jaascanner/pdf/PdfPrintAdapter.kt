// FILE: app/src/main/java/aktarjabed/com/jaascanner/pdf/PdfPrintAdapter.kt
package aktarjabed.com.jaascanner.pdf

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.OperationCanceledException
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.TreeSet
import java.util.concurrent.Executors

/** Sends an existing PDF file to the system print dialog (which also offers "Save as PDF"). */
class PdfFilePrintAdapter(
    private val file: File,
    private val jobName: String,
    private val pageCount: Int,
) : PrintDocumentAdapter() {

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    override fun onLayout(
        oldAttributes: PrintAttributes?,
        newAttributes: PrintAttributes?,
        cancellationSignal: CancellationSignal?,
        callback: LayoutResultCallback,
        extras: Bundle?,
    ) {
        if (cancellationSignal?.isCanceled == true) {
            callback.onLayoutCancelled()
            return
        }
        val info = PrintDocumentInfo.Builder(jobName)
            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(if (pageCount > 0) pageCount else PrintDocumentInfo.PAGE_COUNT_UNKNOWN)
            .build()
        callback.onLayoutFinished(info, true)
    }

    override fun onWrite(
        pages: Array<out PageRange>?,
        destination: ParcelFileDescriptor,
        cancellationSignal: CancellationSignal?,
        callback: WriteResultCallback,
    ) {
        worker.execute {
            val result = runCatching {
                ParcelFileDescriptor.AutoCloseOutputStream(destination).use { output ->
                    writePages(pages, output, cancellationSignal)
                }
            }
            main.post {
                val error = result.exceptionOrNull()
                when {
                    cancellationSignal?.isCanceled == true || error is OperationCanceledException ->
                        callback.onWriteCancelled()
                    error != null -> callback.onWriteFailed(error.message ?: "Could not print the document.")
                    else -> callback.onWriteFinished(result.getOrThrow())
                }
            }
        }
    }

    private fun writePages(
        pages: Array<out PageRange>?,
        output: FileOutputStream,
        signal: CancellationSignal?,
    ): Array<PageRange> {
        signal?.throwIfCanceled()
        if (pages.isNullOrEmpty() || pages.any { it == PageRange.ALL_PAGES }) {
            FileInputStream(file).use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    signal?.throwIfCanceled()
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                }
            }
            return arrayOf(PageRange.ALL_PAGES)
        }
        return PDDocument.load(file).use { document ->
            val count = document.numberOfPages
            val selected = TreeSet<Int>()
            for (range in pages) {
                signal?.throwIfCanceled()
                for (page in maxOf(0, range.start)..minOf(count - 1, range.end)) selected.add(page)
            }
            require(selected.isNotEmpty()) { "No pages were selected." }
            for (page in count - 1 downTo 0) {
                signal?.throwIfCanceled()
                if (page !in selected) document.removePage(page)
            }
            signal?.throwIfCanceled()
            document.save(output)
            rangesOf(selected)
        }
    }

    override fun onFinish() {
        worker.shutdown()
        super.onFinish()
    }

    /** Turns a set of page indices into the smallest list of contiguous ranges. */
    private fun rangesOf(pages: Set<Int>): Array<PageRange> {
        val result = ArrayList<PageRange>()
        var start = -1
        var previous = -1
        for (page in pages.sorted()) {
            if (start < 0) {
                start = page
            } else if (page != previous + 1) {
                result.add(PageRange(start, previous))
                start = page
            }
            previous = page
        }
        if (start >= 0) result.add(PageRange(start, previous))
        return result.toTypedArray()
    }

    companion object {
        fun print(activity: Activity, file: File, jobName: String, pageCount: Int) {
            val manager = activity.getSystemService(Context.PRINT_SERVICE) as PrintManager
            manager.print(jobName, PdfFilePrintAdapter(file, jobName, pageCount), PrintAttributes.Builder().build())
        }
    }
}
