// FILE: app/src/androidTest/java/aktarjabed/com/jaascanner/ui/PagesSaveNavigationDeviceTest.kt
package aktarjabed.com.jaascanner.ui

import android.graphics.pdf.PdfDocument
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.platform.app.InstrumentationRegistry
import aktarjabed.com.jaascanner.JAScannerApp
import aktarjabed.com.jaascanner.data.db.DocumentEntity
import aktarjabed.com.jaascanner.pdf.PdfPageRenderer
import aktarjabed.com.jaascanner.ui.nav.Screen
import aktarjabed.com.jaascanner.ui.pages.PagesViewModel
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PagesSaveNavigationDeviceTest {
    @Test
    fun leavingPagesDuringSaveKeepsViewerAndWritesReadableCopy() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val container = (context.applicationContext as JAScannerApp).container
        val repo = container.documents
        val name = "pages-navigation-" + UUID.randomUUID()
        val file = repo.newOutputFile()
        val host = ScreenOwner()
        try {
            val pdf = PdfDocument()
            try {
                pdf.finishPage(pdf.startPage(PdfDocument.PageInfo.Builder(128, 128, 1).create()))
                file.outputStream().use(pdf::writeTo)
            } finally {
                pdf.close()
            }
            val original = repo.registerOutput(file, name, DocumentEntity.SOURCE_IMPORT)
            val viewer = Screen.Viewer(original.id)
            val origin = Screen.Pages(original.id)
            val app = withContext(Dispatchers.Main) {
                val factory = viewModelFactory { initializer { AppViewModel(container) } }
                ViewModelProvider.create(host, factory)[AppViewModel::class]
            }
            val pages = withContext(Dispatchers.Main) {
                app.push(viewer)
                app.push(origin)
                val factory = viewModelFactory { initializer { PagesViewModel(container, original.id) } }
                ViewModelProvider.create(app.ownerFor(origin), factory)[PagesViewModel::class]
            }
            withTimeout(90_000L) { pages.state.first { !it.loading } }
            val completed = CompletableDeferred<Long>()
            val viewerOwner = withContext(Dispatchers.Main) {
                val owner = app.ownerFor(viewer)
                pages.selectAll()
                pages.duplicateSelected()
                val navigate = app.navigation.onSaved(origin.id)
                pages.save { id ->
                    navigate(id)
                    completed.complete(id)
                }
                // The completion also runs on Main, so it cannot win this race.
                assertTrue(pages.state.value.saving)
                app.pop()
                owner
            }

            val savedId = withTimeout(90_000L) { completed.await() }
            val saved = requireNotNull(repo.get(savedId))
            assertEquals(2, saved.pageCount)
            assertEquals(2, PdfPageRenderer.pageCountOrZero(repo.fileOf(saved)))
            assertEquals(1, requireNotNull(repo.get(original.id)).pageCount)
            withContext(Dispatchers.Main) {
                assertEquals(listOf(Screen.Home, viewer), app.stack)
                assertSame(viewerOwner, app.ownerFor(viewer))
            }
        } finally {
            withContext(Dispatchers.Main) { host.viewModelStore.clear() }
            val testIds = repo.summaries.first()
                .filter { it.name == name || it.name == "$name (pages changed)" }
                .map { it.id }
            repo.delete(testIds)
            file.delete()
        }
    }
}
