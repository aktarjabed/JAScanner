package aktarjabed.com.jaascanner.core

import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ScopedResourcesTest {
    @Test
    fun scopedUseClosesExactlyOnce() = runBlocking {
        val resource = Any()
        val released = AtomicInteger()
        val result = withOwnedResource(
            dispatcher = Dispatchers.Default,
            acquire = { resource },
            release = {
                assertSame(resource, it)
                released.incrementAndGet()
            },
        ) { 42 }
        assertEquals(42, result)
        assertEquals(1, released.get())
    }

    @Test
    fun successfulTransferLeavesResourceOpen() = runBlocking {
        val resource = Any()
        var released = false
        val result = withOwnedResource(
            dispatcher = Dispatchers.Default,
            acquire = { resource },
            release = { released = true },
            transferOnSuccess = true,
        ) { it }
        assertSame(resource, result)
        assertFalse(released)
    }

    @Test
    fun nullTransferResultClosesResource() = runBlocking {
        val released = AtomicInteger()
        val result = withOwnedResource<Any, Any>(
            dispatcher = Dispatchers.Default,
            acquire = { Any() },
            release = { released.incrementAndGet() },
            transferOnSuccess = true,
        ) { null }
        assertNull(result)
        assertEquals(1, released.get())
    }

    @Test
    fun failedPreparationClosesResourceAndPropagatesFailure() = runBlocking {
        val failure = IOException("could not initialize the recognizer")
        val released = AtomicInteger()
        val result = runCatching {
            withOwnedResource<Any, Any>(
                dispatcher = Dispatchers.Default,
                acquire = { Any() },
                release = { released.incrementAndGet() },
                transferOnSuccess = true,
            ) { throw failure }
        }
        assertSame(failure, result.exceptionOrNull())
        assertEquals(1, released.get())
    }

    @Test
    fun cancellationDuringPreparationClosesResource() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val released = AtomicInteger()
        val child = launch {
            withOwnedResource<Any, Any>(
                dispatcher = Dispatchers.Default,
                acquire = { Any() },
                release = { released.incrementAndGet() },
                transferOnSuccess = true,
            ) {
                entered.complete(Unit)
                awaitCancellation()
            }
        }
        entered.await()
        child.cancel()
        child.join()
        assertTrue(child.isCancelled)
        assertEquals(1, released.get())
    }

    @Test
    fun cancellationAtAcquisitionDispatcherHandoffStillClosesResource() = runBlocking {
        val released = AtomicInteger()
        var used = false
        lateinit var child: Job
        child = launch(start = CoroutineStart.LAZY) {
            withOwnedResource(
                dispatcher = Dispatchers.Default,
                acquire = {
                    child.cancel()
                    Any()
                },
                release = { released.incrementAndGet() },
                transferOnSuccess = true,
            ) {
                used = true
                it
            }
        }
        child.start()
        child.join()
        assertTrue(child.isCancelled)
        assertFalse(used)
        assertEquals(1, released.get())
    }
}
