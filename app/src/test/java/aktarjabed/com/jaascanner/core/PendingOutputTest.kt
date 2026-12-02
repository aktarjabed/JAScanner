package aktarjabed.com.jaascanner.core

import java.io.File
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PendingOutputTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun failedRegistrationDiscardsOnlyFailedOutput() = runBlocking {
        val file = populatedOutput()
        val error = runCatching {
            withPendingOutput(file) { commit { throw IOException("Registration failed") } }
        }.exceptionOrNull()
        assertTrue(error is IOException)
        assertFalse(file.exists())
    }

    @Test fun failedFollowUpCannotDeleteRegisteredOutput() = runBlocking {
        val file = populatedOutput()
        val outcome = withPendingOutput(file) {
            val id = commit { 42L }
            assertEquals(42L, id)
            optionalAfterSave { throw IOException("No OCR index available") }
        }
        assertFalse(outcome)
        assertEquals("PDF", file.readText())
    }

    @Test fun cancellationBeforeRegistrationRemovesOutput() = runBlocking {
        val file = populatedOutput()
        val began = CompletableDeferred<Unit>()
        val hold = CompletableDeferred<Unit>()
        val job = launch {
            withPendingOutput(file) {
                began.complete(Unit)
                hold.await()
                commit { error("Registration should not start") }
            }
        }
        began.await()
        job.cancelAndJoin()
        assertFalse(file.exists())
    }

    @Test fun cancellationInRegistrationLeavesCommittedFile() = runBlocking {
        val file = populatedOutput()
        val began = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        var didRegister = false
        val job = launch {
            withPendingOutput(file) {
                commit {
                    began.complete(Unit)
                    finish.await()
                    didRegister = true
                }
                yield()
            }
        }
        began.await()
        job.cancel()
        finish.complete(Unit)
        job.join()
        assertTrue(didRegister)
        assertEquals("PDF", file.readText())
    }

    private fun populatedOutput(): File = folder.newFile().apply { writeText("PDF") }
}
