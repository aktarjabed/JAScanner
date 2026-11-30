// FILE: app/src/main/java/aktarjabed/com/jaascanner/ui/AppViewModel.kt
package aktarjabed.com.jaascanner.ui

import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewModelScope
import aktarjabed.com.jaascanner.AppContainer
import aktarjabed.com.jaascanner.data.AppSettings
import aktarjabed.com.jaascanner.data.DocumentRepository.ImportTooLargeException
import aktarjabed.com.jaascanner.data.LockGrace
import aktarjabed.com.jaascanner.data.db.DocumentEntity
import aktarjabed.com.jaascanner.ui.nav.Screen
import aktarjabed.com.jaascanner.ui.nav.ScreenNavigation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** One of these per screen on the back stack, so a screen's ViewModels die when it is popped. */
class ScreenOwner : ViewModelStoreOwner {
    override val viewModelStore: ViewModelStore = ViewModelStore()
}

enum class LockState { Checking, SettingsUnavailable, Locked, Unlocked }

/** Holds the back stack, the app-lock state and requests that arrive from outside (intents). */
class AppViewModel(private val container: AppContainer) : ViewModel() {

    internal val navigation = ScreenNavigation(mutableStateListOf<Screen>(Screen.Home), ::clearOwner)
    val stack: List<Screen> get() = navigation.stack

    var lockState by mutableStateOf(LockState.Checking)
        private set

    var pendingScan by mutableStateOf(false)
        private set

    /** A page the viewer should scroll to the next time it shows [first] (set by the page organiser). */
    var pendingJump by mutableStateOf<Pair<Long, Int>?>(null)
        private set

    private val owners = HashMap<Long, ScreenOwner>()
    private var lockEnabled = false
    private var lockGraceMs = LockGrace.Seconds30.milliseconds
    private var stoppedAtMs = 0L

    /**
     * PDFs handed to us by another app while JAScanner is locked or still checking settings.
     * A ViewModel survives rotation, so the URIs are held here rather than in the Activity. Nothing
     * is copied into the library until [lockState] is [LockState.Unlocked].
     */
    private val pendingExternalUris = mutableListOf<Uri>()

    var settings by mutableStateOf<AppSettings?>(null)
        private set

    init {
        observeSettings()
    }

    private fun observeSettings() {
        viewModelScope.launch {
            container.settings.settingsReads.collect { value ->
                settings = value
                if (value == null) {
                    navigation.leaveVisit()
                    lockState = LockState.SettingsUnavailable
                } else {
                    onSettingsLoaded(value)
                }
            }
        }
    }

    fun retrySettings() {
        if (lockState != LockState.SettingsUnavailable) return
        lockState = LockState.Checking
        observeSettings()
    }

    fun ownerFor(screen: Screen): ScreenOwner = owners.getOrPut(screen.id) { ScreenOwner() }

    fun push(screen: Screen) = navigation.push(screen)

    fun pop() = navigation.pop()

    private fun clearOwner(screen: Screen) {
        owners.remove(screen.id)?.viewModelStore?.clear()
    }

    /** Pops the current screen and pushes [screen] in its place. */
    fun replaceTop(screen: Screen) {
        stack.lastOrNull()?.let { replaceTopIfCurrent(it.id, screen) }
    }

    fun replaceTopIfCurrent(originId: Long, screen: Screen) = navigation.replaceTopIfCurrent(originId, screen)

    fun popToHome() {
        while (stack.size > 1) pop()
    }

    // --- Requests from outside the app -----------------------------------------------------

    fun openExternalPdf(uri: Uri) = openExternalPdfs(listOf(uri))

    /** Queues everything the share sheet or a file manager handed us until the app is unlocked. */
    fun openExternalPdfs(uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (lockState != LockState.Unlocked) {
            pendingExternalUris.addAll(uris)
            return
        }
        importExternal(uris)
    }

    private fun importExternal(uris: List<Uri>) {
        val openImported = navigation.onExternalImport()
        viewModelScope.launch {
            var imported = 0
            var unreadable = 0
            var tooLarge = 0
            var firstImportedId: Long? = null
            for (uri in uris) {
                try {
                    val document = container.documents.importFromUri(uri, null, DocumentEntity.SOURCE_IMPORT)
                    if (document == null) {
                        unreadable++
                    } else {
                        imported++
                        if (firstImportedId == null) firstImportedId = document.id
                        if (container.settings.settings.first().autoOcr) {
                            container.ocrIndexer.indexInBackground(document.id)
                        }
                    }
                } catch (error: ImportTooLargeException) {
                    tooLarge++
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    unreadable++
                }
            }
            val parts = mutableListOf<String>()
            if (imported == 1) parts += "Imported 1 PDF."
            if (imported > 1) parts += "Imported $imported PDFs."
            if (unreadable > 0) parts += "$unreadable file(s) could not be read as PDFs."
            if (tooLarge > 0) parts += "$tooLarge file(s) were over the 200 MB import limit."
            if (parts.isNotEmpty()) container.messenger.post(parts.joinToString(" "))
            if (imported == 1) firstImportedId?.let(openImported)
        }
    }

    /** Imports anything that arrived while locked, once the lock is gone. */
    private fun drainPendingImports() {
        if (lockState != LockState.Unlocked || pendingExternalUris.isEmpty()) return
        val queued = pendingExternalUris.toList()
        pendingExternalUris.clear()
        importExternal(queued)
    }

    fun requestJump(documentId: Long, page: Int) {
        pendingJump = documentId to page
    }

    fun clearJump() {
        pendingJump = null
    }

    fun requestScan() {
        pendingScan = true
    }

    fun consumeScanRequest() {
        pendingScan = false
    }

    // --- App lock --------------------------------------------------------------------------

    private fun onSettingsLoaded(settings: AppSettings) {
        lockEnabled = settings.appLock
        lockGraceMs = settings.lockGrace.milliseconds
        if (!lockEnabled) {
            lockState = LockState.Unlocked
        } else if (lockState == LockState.Checking) {
            lock()
        }
        drainPendingImports()
    }

    fun onActivityStopped() {
        stoppedAtMs = SystemClock.elapsedRealtime()
        // "Immediately" has no grace window: lock as soon as the app leaves the foreground.
        if (lockState == LockState.Unlocked && lockEnabled && lockGraceMs == 0L) lock()
    }

    fun onActivityStarted() {
        val away = SystemClock.elapsedRealtime() - stoppedAtMs
        if (lockEnabled && lockState == LockState.Unlocked && stoppedAtMs != 0L && lockGraceMs > 0L && away >= lockGraceMs) {
            lock()
        }
    }

    private fun lock() {
        if (lockState != LockState.Locked) navigation.leaveVisit()
        lockState = LockState.Locked
    }

    fun unlock() {
        if (lockState != LockState.Locked || settings?.appLock != true) return
        lockState = LockState.Unlocked
        drainPendingImports()
    }

    override fun onCleared() {
        // App-scoped saves may still call back after the activity has finished.
        navigation.clear()
        owners.values.forEach { it.viewModelStore.clear() }
        owners.clear()
    }
}
