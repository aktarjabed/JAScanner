// FILE: app/src/main/java/aktarjabed/com/jaascanner/ui/home/LibrarySaveResults.kt
package aktarjabed.com.jaascanner.ui.home

import kotlinx.coroutines.flow.MutableSharedFlow

/** Navigation is optional after persistence. A returning Library must not replay old results. */
internal class LibrarySaveResults {
    private val savedIds = MutableSharedFlow<Long>(replay = 0)

    suspend fun saved(documentId: Long) = savedIds.emit(documentId)

    suspend fun collect(isLibraryTab: () -> Boolean, open: (Long) -> Unit) {
        savedIds.collect { id -> if (isLibraryTab()) open(id) }
    }
}
