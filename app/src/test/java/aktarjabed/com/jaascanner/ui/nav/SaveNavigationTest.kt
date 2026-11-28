// FILE: app/src/test/java/aktarjabed/com/jaascanner/ui/nav/SaveNavigationTest.kt
package aktarjabed.com.jaascanner.ui.nav

import aktarjabed.com.jaascanner.ui.home.LibrarySaveResults
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class SaveNavigationTest {
    private val stack = mutableListOf<Screen>(Screen.Home)
    private val cleared = mutableListOf<Screen>()

    /** Capture the entry at save time, then invoke the completion after navigating. */
    private fun startSave(origin: Screen): (Long) -> Unit {
        stack.add(origin)
        return { documentId ->
            stack.replaceTopIfCurrent(origin.id, Screen.Viewer(documentId), cleared::add)
        }
    }

    @Test
    fun leavingEditorForLibraryBeforeSaveFinishesKeepsLibrary() {
        val finishSave = startSave(Screen.Editor(10))
        stack.removeAt(stack.lastIndex)

        finishSave(11)

        assertEquals(listOf(Screen.Home), stack)
        assertEquals(emptyList<Screen>(), cleared)
    }

    @Test
    fun coveredPagesCannotReplaceAnotherDocumentsViewer() {
        val pages = Screen.Pages(10)
        val otherViewer = Screen.Viewer(20)
        val finishSave = startSave(pages)
        stack.add(otherViewer)

        finishSave(11)

        assertEquals(listOf(Screen.Home, pages, otherViewer), stack)
        assertEquals(emptyList<Screen>(), cleared)
    }

    @Test
    fun reopeningTheSameDocumentDoesNotGiveTheNewEditorTheOldSave() {
        val finishSave = startSave(Screen.Editor(10))
        stack.removeAt(stack.lastIndex)
        val reopened = Screen.Editor(10)
        stack.add(reopened)

        finishSave(11)

        assertEquals(listOf(Screen.Home, reopened), stack)
        assertEquals(emptyList<Screen>(), cleared)
    }

    @Test
    fun currentCardSaveOpensItsViewerOnceAndClearsOnlyTheCardOwner() {
        val previous = Screen.Viewer(10)
        val cards = Screen.Cards()
        stack.add(previous)
        val finishSave = startSave(cards)

        finishSave(20)
        val viewer = stack.last() as Screen.Viewer
        finishSave(21)

        assertEquals(20L, viewer.documentId)
        assertEquals(listOf(Screen.Home, previous, viewer), stack)
        assertEquals(listOf(cards), cleared)
    }

    @Test
    fun cameraSaveAfterHostTeardownCannotRecreateTheStack() {
        val finishSave = startSave(Screen.CameraScan())
        stack.clear()

        finishSave(11)

        assertEquals(emptyList<Screen>(), stack)
        assertEquals(emptyList<Screen>(), cleared)
    }

    @Test
    fun libraryResultKeepsTheRootAndCannotCoverAnOpenDocument() {
        val first = Screen.Viewer(10)
        stack.replaceTopIfCurrent(Screen.Home.id, first, cleared::add)
        stack.replaceTopIfCurrent(Screen.Home.id, Screen.Viewer(20), cleared::add)

        assertEquals(listOf(Screen.Home, first), stack)
        assertEquals(emptyList<Screen>(), cleared)
    }

    @Test
    fun libraryOpensOnlyLiveResultsFromTheSelectedTab() = runBlocking {
        val results = LibrarySaveResults()
        val opened = mutableListOf<Long>()
        var librarySelected = true
        fun showHome() = launch(start = CoroutineStart.UNDISPATCHED) {
            results.collect(isLibraryTab = { librarySelected }, open = opened::add)
        }

        val home = showHome()
        results.saved(10)
        librarySelected = false
        results.saved(20)
        home.cancelAndJoin()
        results.saved(30)

        librarySelected = true
        val returnedHome = showHome()
        results.saved(40)
        returnedHome.cancelAndJoin()

        assertEquals(listOf(10L, 40L), opened)
    }
}
