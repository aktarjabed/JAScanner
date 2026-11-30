// FILE: app/src/test/java/aktarjabed/com/jaascanner/ui/nav/SaveNavigationTest.kt
package aktarjabed.com.jaascanner.ui.nav

import org.junit.Assert.assertEquals
import org.junit.Test

class SaveNavigationTest {
    private val stack = mutableListOf<Screen>(Screen.Home)
    private val cleared = mutableListOf<Screen>()

    private val nav = ScreenNavigation(stack, cleared::add)

    /** Capture the entry at save time, then invoke the completion after navigating. */
    private fun startSave(origin: Screen): (Long) -> Unit {
        nav.push(origin)
        return nav.onSaved(origin.id)
    }

    @Test
    fun leavingEditorForLibraryBeforeSaveFinishesKeepsLibrary() {
        val editor = Screen.Editor(10)
        val finishSave = startSave(editor)
        nav.pop()

        finishSave(11)

        assertEquals(listOf(Screen.Home), stack)
        assertEquals(listOf(editor), cleared)
    }

    @Test
    fun coveredPagesCannotReplaceAnotherDocumentsViewer() {
        val pages = Screen.Pages(10)
        val otherViewer = Screen.Viewer(20)
        val finishSave = startSave(pages)
        nav.push(otherViewer)

        finishSave(11)

        assertEquals(listOf(Screen.Home, pages, otherViewer), stack)
        assertEquals(emptyList<Screen>(), cleared)
    }

    @Test
    fun reopeningTheSameDocumentDoesNotGiveTheNewEditorTheOldSave() {
        val editor = Screen.Editor(10)
        val finishSave = startSave(editor)
        nav.pop()
        val reopened = Screen.Editor(10)
        nav.push(reopened)

        finishSave(11)

        assertEquals(listOf(Screen.Home, reopened), stack)
        assertEquals(listOf(editor), cleared)
    }

    @Test
    fun currentCardSaveOpensItsViewerOnceAndClearsOnlyTheCardOwner() {
        val previous = Screen.Viewer(10)
        val cards = Screen.Cards()
        nav.push(previous)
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
        nav.clear()

        finishSave(11)

        assertEquals(emptyList<Screen>(), stack)
        assertEquals(emptyList<Screen>(), cleared)
    }

    @Test
    fun libraryResultKeepsTheRootAndCannotCoverAnOpenDocument() {
        val first = Screen.Viewer(10)
        nav.replaceTopIfCurrent(Screen.Home.id, first)
        nav.replaceTopIfCurrent(Screen.Home.id, Screen.Viewer(20))

        assertEquals(listOf(Screen.Home, first), stack)
        assertEquals(emptyList<Screen>(), cleared)
    }

    @Test
    fun leavingAndReturningToLibraryBeforeTheSaveFinishesKeepsLibrary() {
        val finishSave = nav.onSaved(Screen.Home.id)
        val viewer = Screen.Viewer(17)
        nav.push(viewer)
        nav.pop()

        finishSave(20)

        assertEquals(listOf(Screen.Home), stack)
        assertEquals(listOf(viewer), cleared)
    }

    @Test
    fun libraryTabRoundTripInvalidatesOnlyThePreviousSave() {
        val oldSave = nav.onSaved(Screen.Home.id)
        nav.leaveVisit() // Library to Settings
        nav.leaveVisit() // Settings to Library
        val newSave = nav.onSaved(Screen.Home.id)

        oldSave(20)
        assertEquals(listOf(Screen.Home), stack)
        newSave(30)

        assertEquals(30L, (stack.last() as Screen.Viewer).documentId)
        assertEquals(emptyList<Screen>(), cleared)
    }

    @Test
    fun editorSaveCannotNavigateAfterLockAndUnlock() {
        val editor = Screen.Editor(10)
        val finishSave = startSave(editor)
        nav.leaveVisit() // Lock covers the editor without changing its stack entry.

        finishSave(20)

        assertEquals(listOf(Screen.Home, editor), stack)
        assertEquals(emptyList<Screen>(), cleared)
    }

    @Test
    fun externalImportCannotCoverAnotherDocumentOpenedWhileCopying() {
        val finishImport = nav.onExternalImport()
        val viewer = Screen.Viewer(20)
        nav.push(viewer)

        finishImport(30)

        assertEquals(listOf(Screen.Home, viewer), stack)
        assertEquals(emptyList<Screen>(), cleared)
    }

    @Test
    fun latestExternalOpenPreservesBackHistoryAndSupersedesTheOlderRequest() {
        val previous = Screen.Viewer(10)
        nav.push(previous)
        val older = nav.onExternalImport()
        val latest = nav.onExternalImport()

        older(20)
        assertEquals(listOf(Screen.Home, previous), stack)
        latest(30)
        assertEquals(30L, (stack.last() as Screen.Viewer).documentId)
        assertEquals(emptyList<Screen>(), cleared)
        nav.pop()
        assertEquals(listOf(Screen.Home, previous), stack)
    }

    @Test
    fun pendingScannerLaunchExpiresAfterLibraryTabRoundTrip() {
        val isCurrent = nav.isCurrentVisit(Screen.Home.id)
        assertEquals(true, isCurrent())
        nav.leaveVisit()
        nav.leaveVisit()
        assertEquals(false, isCurrent())
        assertEquals(true, nav.isCurrentVisit(Screen.Home.id)())
    }
}
