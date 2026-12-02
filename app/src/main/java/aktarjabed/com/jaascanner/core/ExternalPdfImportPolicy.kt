package aktarjabed.com.jaascanner.core

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal const val MAX_EXTERNAL_PDFS_PER_REQUEST = 16
internal const val MAX_EXTERNAL_PDFS_OUTSTANDING = 32
internal const val MAX_EXTERNAL_INTENT_ITEMS_TO_INSPECT = 64
internal const val MAX_PDF_IMPORT_BYTES = 200L * 1024 * 1024
internal const val MAX_EXTERNAL_PDF_BATCH_BYTES = 400L * 1024 * 1024

/** Main-thread queue includes the active item in its cap and suppresses duplicate pending URIs. */
internal class ExternalPdfQueue<T : Any>(private val capacity: Int = MAX_EXTERNAL_PDFS_OUTSTANDING) {
    private val pending = LinkedHashSet<T>()
    private var active: T? = null

    val hasPending: Boolean get() = pending.isNotEmpty()

    /** True when any distinct offered item did not fit. */
    fun offer(items: Iterable<T>): Boolean {
        var overflow = false
        for (item in items) {
            if (item == active || item in pending) continue
            if (pending.size + (if (active != null) 1 else 0) >= capacity) {
                overflow = true
            } else {
                pending.add(item)
            }
        }
        return overflow
    }

    fun next(): T? {
        check(active == null)
        val item = pending.firstOrNull() ?: return null
        pending.remove(item)
        active = item
        return item
    }

    fun finish() {
        active = null
    }

    fun clearPending(): Int = pending.size.also { pending.clear() }
}

internal class PdfImportFileLimit : IOException()
internal class PdfImportBatchLimit : IOException()

/** One worker owns this budget for a drain. Failed files still spend the bytes actually copied. */
internal class PdfImportBudget(initialBytes: Long = MAX_EXTERNAL_PDF_BATCH_BYTES) {
    var remaining: Long = initialBytes
        private set

    init {
        require(initialBytes >= 0)
    }

    fun consume(bytes: Int) {
        require(bytes >= 0 && bytes.toLong() <= remaining)
        remaining -= bytes
    }
}

/** Copies under explicit byte budgets, including when the source cannot report its size. */
internal suspend fun copyBoundedPdfImport(
    input: InputStream,
    output: OutputStream,
    batch: PdfImportBudget? = null,
    fileLimit: Long = MAX_PDF_IMPORT_BYTES,
): Long {
    require(fileLimit >= 0)
    val buffer = ByteArray(64 * 1024)
    var copied = 0L
    val coroutine = currentCoroutineContext()
    while (true) {
        coroutine.ensureActive()
        val fileRemaining = fileLimit - copied
        val batchRemaining = batch?.remaining ?: Long.MAX_VALUE
        val remaining = minOf(fileRemaining, batchRemaining)
        // Probe at most one byte past the limit to distinguish an exact-sized PDF from a larger one.
        val requested = if (remaining >= buffer.size) buffer.size else remaining.toInt() + 1
        val read = input.read(buffer, 0, requested)
        coroutine.ensureActive()
        if (read < 0) return copied
        if (read == 0 || read > requested) throw IOException("Invalid PDF stream read")
        val accepted = minOf(read.toLong(), remaining).toInt()
        batch?.consume(accepted)
        if (accepted != read) {
            if (batchRemaining < fileRemaining) throw PdfImportBatchLimit()
            throw PdfImportFileLimit()
        }
        output.write(buffer, 0, read)
        copied += read
    }
}
