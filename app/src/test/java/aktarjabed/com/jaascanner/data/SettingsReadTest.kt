// FILE: app/src/test/java/aktarjabed/com/jaascanner/data/SettingsReadTest.kt
package aktarjabed.com.jaascanner.data

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SettingsReadTest {
    @Test fun firstRunAndReadFailureAreDistinct() = runBlocking {
        assertEquals(listOf(AppSettings()), flowOf(AppSettings()).reportReadFailure().toList())
        val failed = flow<AppSettings> { throw IOException("storage unavailable") }
        assertEquals(listOf(null), failed.reportReadFailure().toList())
    }

    @Test fun aLaterReadFailureRemovesTheLastKnownValue() = runBlocking {
        val locked = AppSettings(appLock = true, blockScreenshots = true)
        val updates = flow { emit(locked); throw IOException() }
        assertEquals(listOf(locked, null), updates.reportReadFailure().toList())
    }

    @Test fun cancellationPropagates() {
        assertThrows(CancellationException::class.java) {
            runBlocking { flow<AppSettings> { throw CancellationException() }.reportReadFailure().toList() }
        }
    }
}
