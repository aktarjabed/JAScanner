package aktarjabed.com.jaascanner.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalPdfImportPolicyTest {
    @Test fun orderlyBulkQueueRetainsFirstItemsAndDeduplicatesCopies() {
        val queue = ExternalPdfQueue<String>(capacity = 3)
        assertFalse(queue.offer(listOf("invoice", "inventory", "invoice")))
        assertEquals("invoice", queue.next())
        assertTrue(queue.offer(listOf("invoice", "supplier", "rejected")))
        queue.finish()
        assertEquals("inventory", queue.next())
        queue.finish()
        assertEquals("supplier", queue.next())
        queue.finish()
        assertNull(queue.next())
    }

    @Test fun exactLengthsAtBothLimitsCopyNormally() = runBlocking {
        val bytes = "small fixture".toByteArray()
        val target = ByteArrayOutputStream()
        val budget = PdfImportBudget(bytes.size.toLong())
        val copied = copyBoundedPdfImport(ByteArrayInputStream(bytes), target, budget, bytes.size.toLong())
        assertEquals(bytes.size.toLong(), copied)
        assertArrayEquals(bytes, target.toByteArray())
        assertEquals(0L, budget.remaining)
    }

    @Test fun regularFilesSpendOneSharedBudget() = runBlocking {
        val budget = PdfImportBudget(9)
        val pdfA = ByteArrayInputStream(byteArrayOf(1, 2, 3, 4))
        val pdfB = ByteArrayInputStream(byteArrayOf(6, 7, 8, 9, 10))
        assertEquals(4L, copyBoundedPdfImport(pdfA, ByteArrayOutputStream(), budget, fileLimit = 7))
        assertEquals(5L, copyBoundedPdfImport(pdfB, ByteArrayOutputStream(), budget, fileLimit = 7))
        assertEquals(0L, budget.remaining)
    }

    @Test fun fullBatchRejectsAdditionalFileWithoutWritingIt() = runBlocking {
        val budget = PdfImportBudget(2)
        val output = ByteArrayOutputStream()
        val error = runCatching {
            copyBoundedPdfImport(ByteArrayInputStream(byteArrayOf(1, 2, 3)), output, budget, fileLimit = 10)
        }.exceptionOrNull()
        assertTrue(error is PdfImportBatchLimit)
        assertEquals(0, output.size())
        assertEquals(0L, budget.remaining)
    }

    @Test fun perFileLimitRemainsSeparateFromAggregate() = runBlocking {
        val budget = PdfImportBudget(10)
        val output = ByteArrayOutputStream()
        val error = runCatching {
            copyBoundedPdfImport(ByteArrayInputStream(byteArrayOf(0, 1, 2, 3, 4)), output, budget, fileLimit = 4)
        }.exceptionOrNull()
        assertTrue(error is PdfImportFileLimit)
        assertEquals(0, output.size())
        assertEquals(6L, budget.remaining)
    }

    @Test fun cancellationIsNotTreatedAsUnreadableOrCommitted() = runBlocking {
        val output = ByteArrayOutputStream()
        var cancelled = false
        val job = launch {
            cancel()
            try {
                copyBoundedPdfImport(ByteArrayInputStream(byteArrayOf(1)), output)
            } catch (error: CancellationException) {
                cancelled = true
                throw error
            }
        }
        job.join()
        assertTrue(cancelled)
        assertEquals(0, output.size())
    }
}
