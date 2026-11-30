// FILE: app/src/test/java/aktarjabed/com/jaascanner/ui/home/LibraryActionTest.kt
package aktarjabed.com.jaascanner.ui.home

import aktarjabed.com.jaascanner.data.DocumentRepository.ImportTooLargeException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class LibraryActionTest {
    @Test fun oversizedImportReportsItsLimitOnce() = runBlocking {
        val messages = mutableListOf<String>()
        handleLibraryAction(messages::add) { throw ImportTooLargeException() }
        assertEquals(listOf("The file is larger than the 200 MB import limit."), messages)
    }

    @Test fun cancellationIsNotShownAsAnImportFailure() {
        assertThrows(CancellationException::class.java) {
            runBlocking { handleLibraryAction({ fail(it) }) { throw CancellationException() } }
        }
    }
}
