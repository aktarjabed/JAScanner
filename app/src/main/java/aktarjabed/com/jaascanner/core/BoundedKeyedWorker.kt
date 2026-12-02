package aktarjabed.com.jaascanner.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/**
 * One worker, one running job, and a bounded FIFO of distinct pending keys. Submitters do not
 * launch coroutines or retain payloads. Work is best-effort and lives only as long as [scope].
 */
internal class BoundedKeyedWorker<K : Any>(
    scope: CoroutineScope,
    private val capacity: Int,
    private val process: suspend (K) -> Unit,
) {
    enum class Submission { Queued, Coalesced, ReplacedOldest, Unavailable }

    init {
        require(capacity > 0)
    }

    private class Active<K>(val key: K, val job: Job)

    private val monitor = Any()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val pending = LinkedHashSet<K>()
    private var active: Active<K>? = null

    private val worker = scope.launch {
        for (ignored in wake) {
            while (true) {
                val next = synchronized(monitor) {
                    val key = pending.firstOrNull() ?: return@synchronized null
                    pending.remove(key)
                    Active(key, launch(start = CoroutineStart.LAZY) {
                        try {
                            process(key)
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: Exception) {
                            // Optional work: a recoverable failure on one item cannot disable the queue.
                        }
                    }).also { active = it }
                } ?: break
                // join starts the lazy job and also waits for cancellation cleanup. New OCR work
                // must not start while the predecessor still owns native OCR/PDF resources.
                next.job.join()
                synchronized(monitor) { active = null }
            }
        }
    }.also { consumer ->
        consumer.invokeOnCompletion {
            synchronized(monitor) {
                pending.clear()
                active = null
            }
            wake.close()
        }
    }

    fun submit(key: K): Submission {
        val (result, superseded) = synchronized(monitor) {
            if (!worker.isActive) return Submission.Unavailable
            if (key in pending) return Submission.Coalesced
            val full = pending.size == capacity
            if (full) pending.remove(pending.first())
            pending.add(key)
            val replacedJob = active?.takeIf { it.key == key }?.job
            (if (full) Submission.ReplacedOldest else Submission.Queued) to replacedJob
        }
        // Cancel outside the monitor; invokeOnCompletion handlers may synchronously resume work.
        superseded?.cancel()
        wake.trySend(Unit)
        return result
    }
}
