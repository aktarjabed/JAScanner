package aktarjabed.com.jaascanner.core

import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Owns a temporary output until its library registration is complete. */
internal class PendingOutput(val file: File) {
    private var committed = false

    /** Don't let cancellation between the database write and ownership transfer erase a saved file. */
    suspend fun <T> commit(register: suspend () -> T): T {
        currentCoroutineContext().ensureActive()
        return withContext(NonCancellable) {
            check(!committed) { "Output has already been registered." }
            register().also { committed = true }
        }
    }

    suspend fun discardIfPending() {
        if (!committed) withContext(NonCancellable + Dispatchers.IO) { file.delete() }
    }
}

internal suspend fun <T> withPendingOutput(file: File, block: suspend PendingOutput.() -> T): T {
    val output = PendingOutput(file)
    try {
        return output.block()
    } finally {
        output.discardIfPending()
    }
}

internal suspend fun optionalAfterSave(block: suspend () -> Unit): Boolean = try {
    block()
    true
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    false
}
