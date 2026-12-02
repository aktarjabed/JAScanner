package aktarjabed.com.jaascanner.core

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Owns the resource from the moment it is acquired, including the cancellable dispatcher handoff.
 * By default it is always released; a successful, non-null result can take ownership explicitly.
 */
internal suspend fun <R : Any, T : Any> withOwnedResource(
    dispatcher: CoroutineDispatcher,
    acquire: () -> R?,
    release: suspend (R) -> Unit,
    transferOnSuccess: Boolean = false,
    use: suspend (R) -> T?,
): T? {
    var pending: R? = null
    try {
        val resource = withContext(dispatcher) { acquire().also { pending = it } } ?: return null
        currentCoroutineContext().ensureActive()
        val result = use(resource)
        currentCoroutineContext().ensureActive()
        if (result != null && transferOnSuccess) pending = null
        return result
    } finally {
        pending?.let { resource ->
            withContext(NonCancellable + dispatcher) { release(resource) }
        }
    }
}
