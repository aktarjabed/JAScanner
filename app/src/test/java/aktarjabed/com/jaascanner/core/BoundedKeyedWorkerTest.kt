package aktarjabed.com.jaascanner.core

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class BoundedKeyedWorkerTest {
    @Test
    fun fifoCoalescesPendingDuplicatesAndEvictsOldestOnlyAtCapacity() = runBlocking {
        val scope = CoroutineScope(SupervisorJob(coroutineContext[Job]) + Dispatchers.Default)
        try {
            withTimeout(5_000) {
                val started = Channel<Int>(Channel.UNLIMITED)
                val finishFirst = CompletableDeferred<Unit>()
                val queue = BoundedKeyedWorker<Int>(scope, capacity = 2) { id ->
                    started.send(id)
                    if (id == 1) finishFirst.await()
                }

                assertEquals(BoundedKeyedWorker.Submission.Queued, queue.submit(1))
                assertEquals(1, started.receive())
                assertEquals(BoundedKeyedWorker.Submission.Queued, queue.submit(2))
                assertEquals(BoundedKeyedWorker.Submission.Coalesced, queue.submit(2))
                assertEquals(BoundedKeyedWorker.Submission.Queued, queue.submit(3))
                assertEquals(BoundedKeyedWorker.Submission.ReplacedOldest, queue.submit(4))
                assertFalse(started.tryReceive().isSuccess)
                finishFirst.complete(Unit)
                assertEquals(3, started.receive())
                assertEquals(4, started.receive())
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun activeReplacementDoesNotStartUntilNativeCleanupCompletes() = runBlocking {
        val scope = CoroutineScope(SupervisorJob(coroutineContext[Job]) + Dispatchers.Default)
        val finishCleanup = CompletableDeferred<Unit>()
        try {
            withTimeout(5_000) {
                val firstStarted = CompletableDeferred<Unit>()
                val cleanupStarted = CompletableDeferred<Unit>()
                val replacementStarted = CompletableDeferred<Unit>()
                var startedCount = 0
                val queue = BoundedKeyedWorker<Int>(scope, capacity = 2) {
                    if (++startedCount == 1) {
                        try {
                            firstStarted.complete(Unit)
                            kotlinx.coroutines.awaitCancellation()
                        } finally {
                            cleanupStarted.complete(Unit)
                            withContext(NonCancellable) { finishCleanup.await() }
                        }
                    } else {
                        replacementStarted.complete(Unit)
                    }
                }
                queue.submit(42)
                firstStarted.await()

                assertEquals(BoundedKeyedWorker.Submission.Queued, queue.submit(42))
                cleanupStarted.await()
                assertEquals(BoundedKeyedWorker.Submission.Coalesced, queue.submit(42))
                assertFalse(replacementStarted.isCompleted)
                finishCleanup.complete(Unit)
                replacementStarted.await()
                assertEquals(2, startedCount)
            }
        } finally {
            finishCleanup.complete(Unit)
            scope.cancel()
        }
    }

    @Test
    fun recoverableItemFailureDoesNotStopLaterItems() = runBlocking {
        val scope = CoroutineScope(SupervisorJob(coroutineContext[Job]) + Dispatchers.Default)
        try {
            withTimeout(5_000) {
                val successful = CompletableDeferred<Int>()
                val queue = BoundedKeyedWorker<Int>(scope, capacity = 2) { id ->
                    if (id == 1) throw IOException("sample failure")
                    successful.complete(id)
                }
                queue.submit(1)
                queue.submit(2)
                assertEquals(2, successful.await())
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun cancellingOwnerStopsActiveWorkAndRejectsFutureSubmissions() = runBlocking {
        val owner = SupervisorJob(coroutineContext[Job])
        val scope = CoroutineScope(owner + Dispatchers.Default)
        try {
            withTimeout(5_000) {
                val started = CompletableDeferred<Unit>()
                val finished = CompletableDeferred<Unit>()
                val queue = BoundedKeyedWorker<Int>(scope, capacity = 2) { id ->
                    assertEquals(1, id)
                    try {
                        started.complete(Unit)
                        kotlinx.coroutines.awaitCancellation()
                    } finally {
                        finished.complete(Unit)
                    }
                }
                queue.submit(1)
                started.await()
                queue.submit(2)
                owner.cancel()
                joinAll(owner)
                assertEquals(BoundedKeyedWorker.Submission.Unavailable, queue.submit(3))
                assertEquals(Unit, finished.await())
            }
        } finally {
            scope.cancel()
        }
    }
}
