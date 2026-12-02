package aktarjabed.com.jaascanner.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportTransactionTest {
    @Test fun uncreatedOutputDoesNotInvokeWriteOrCleanup() = runBlocking {
        assertFalse(publishPendingExport<String>(
            create = { null },
            write = { error("Must not write") },
            publish = { error("Must not publish") },
            discard = { error("Nothing to clean up") },
        ))
    }

    @Test fun missingOrEmptyOutputIsDiscardedWithoutPublishing() = runBlocking {
        val events = mutableListOf<String>()
        assertFalse(publishPendingExport(
            create = { "pending" },
            write = { events += "write"; false },
            publish = { events += "publish"; true },
            discard = { events += it },
        ))
        assertEquals(listOf("write", "pending"), events)
    }

    @Test fun failureToPublishDiscardsButSuccessDoesNot() = runBlocking {
        val discarded = mutableListOf<String>()
        for (willPublish in listOf(false, true)) {
            assertEquals(willPublish, publishPendingExport(
                create = { if (willPublish) "ready" else "pending" },
                write = { true },
                publish = { willPublish },
                discard = { discarded += it },
            ))
        }
        assertEquals(listOf("pending"), discarded)
    }

    @Test fun cancellationIsRethrownEvenIfDiscardFails() = runBlocking {
        val events = mutableListOf<String>()
        val result = runCatching {
            publishPendingExport(
                create = { "pending" },
                write = { throw CancellationException("cancelled") },
                publish = { events += "publish"; true },
                discard = { events += it; error("Provider refused cleanup") },
            )
        }
        assertTrue(result.exceptionOrNull() is CancellationException)
        assertEquals(listOf("pending"), events)
    }
}
