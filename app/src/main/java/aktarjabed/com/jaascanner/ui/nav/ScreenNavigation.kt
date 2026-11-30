// FILE: app/src/main/java/aktarjabed/com/jaascanner/ui/nav/ScreenNavigation.kt
package aktarjabed.com.jaascanner.ui.nav

/** All navigation, including save completion, runs on the main thread. */
internal class ScreenNavigation(
    private val entries: MutableList<Screen>,
    private val clearOwner: (Screen) -> Unit,
) {
    val stack: List<Screen> get() = entries
    private var visit = 0L

    /** A tab switch or app lock also ends a visit without removing the stack entry. */
    fun leaveVisit() {
        visit++
    }

    fun isCurrentVisit(originId: Long): () -> Boolean {
        val originVisit = visit
        return { visit == originVisit && entries.lastOrNull()?.id == originId }
    }

    fun push(screen: Screen) {
        leaveVisit()
        entries.add(screen)
    }

    fun pop() {
        if (entries.size <= 1) return
        leaveVisit()
        clearOwner(entries.removeAt(entries.lastIndex))
    }

    fun replaceTopIfCurrent(originId: Long, screen: Screen) {
        if (entries.lastOrNull()?.id != originId) return
        if (entries.size == 1) {
            push(screen)
        } else {
            leaveVisit()
            clearOwner(entries.set(entries.lastIndex, screen))
        }
    }

    /** Capture before starting I/O. Returning to the same entry begins a different visit. */
    private fun duringVisit(open: (Long) -> Unit): (Long) -> Unit {
        val originVisit = visit
        return { id -> if (visit == originVisit && entries.isNotEmpty()) open(id) }
    }

    fun onSaved(originId: Long): (Long) -> Unit = duringVisit { id ->
        replaceTopIfCurrent(originId, Screen.Viewer(id))
    }

    /** A new Open With request supersedes older results and preserves Back history. */
    fun onExternalImport(): (Long) -> Unit {
        leaveVisit()
        return duringVisit { id -> push(Screen.Viewer(id)) }
    }

    fun clear() {
        leaveVisit()
        entries.clear()
    }
}
