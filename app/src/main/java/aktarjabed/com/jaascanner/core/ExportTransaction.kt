package aktarjabed.com.jaascanner.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Publish only after a successful write, and discard the private/pending output on every failure. */
internal suspend fun <T : Any> publishPendingExport(
    create: () -> T?,
    write: suspend (T) -> Boolean,
    publish: (T) -> Boolean,
    discard: (T) -> Unit,
): Boolean {
    currentCoroutineContext().ensureActive()
    val target = try {
        create()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    } ?: return false
    var published = false
    try {
        if (!write(target)) return false
        currentCoroutineContext().ensureActive()
        published = publish(target)
        return published
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        return false
    } finally {
        // The cleanup itself must not mask cancellation or block the next batch item.
        if (!published) {
            try {
                discard(target)
            } catch (_: Exception) {
                Unit
            }
        }
    }
}
