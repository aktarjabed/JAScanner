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
import aktarjabed.com.jaascanner.core.ExternalPdfQueue
import aktarjabed.com.jaascanner.core.MAX_EXTERNAL_PDFS_OUTSTANDING
import aktarjabed.com.jaascanner.core.MAX_EXTERNAL_PDFS_PER_REQUEST
import aktarjabed.com.jaascanner.core.PdfImportBatchLimit
import aktarjabed.com.jaascanner.core.PdfImportBudget
import aktarjabed.com.jaascanner.data.AppSettings
import aktarjabed.com.jaascanner.data.DocumentRepository.ImportTooLargeException
import aktarjabed.com.jaascanner.data.DocumentRepository.PasswordRequiredException
import aktarjabed.com.jaascanner.data.LockGrace
import aktarjabed.com.jaascanner.pdf.PdfPasswords
import aktarjabed.com.jaascanner.pdf.toUserMessage
import aktarjabed.com.jaascanner.ui.nav.Screen
import aktarjabed.com.jaascanner.ui.nav.ScreenNavigation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One of these per screen on the back stack, so a screen's ViewModels die when it is popped. */
class ScreenOwner : ViewModelStoreOwner {
    override val viewModelStore: ViewModelStore = ViewModelStore()
}

enum class LockState { Checking, SettingsUnavailable, Locked, Unlocked }

/** One outside share held at the password prompt; [busy] and [error] drive the dialog. */
data class SharedPasswordImport(val uri: Uri, val busy: Boolean = false, val error: String? = null)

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
    private var activityStarted = false

    /** Holds short-lived grants across rotation and while the app is waiting for unlock. */
    private val pendingExternal = ExternalPdfQueue<Uri>()
    private var externalImportJob: Job? = null
    private var externalIntakeLimited = false

    /** A shared PDF waiting for its password; the rest of the share queue waits behind it. */
    private val pendingSharedPasswordState = MutableStateFlow<SharedPasswordImport?>(null)
    val pendingSharedPassword: StateFlow<SharedPasswordImport?> = pendingSharedPasswordState.asStateFlow()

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

    /**
     * Pushes [screen] only when [originId] is still on top, keeping the origin in the back stack.
     * Used by Home: its app-scoped import/scan callbacks finish after the user may have navigated
     * away, and must not drop a viewer on top of an unrelated screen. Replacing Home instead
     * would remove the only place Back can return to.
     */
    fun pushIfCurrent(originId: Long, screen: Screen) {
        if (stack.lastOrNull()?.id != originId) return
        push(screen)
    }

    fun popToHome() {
        while (stack.size > 1) pop()
    }

    // --- Requests from outside the app -----------------------------------------------------

    fun openExternalPdf(uri: Uri) = openExternalPdfs(listOf(uri))

    /** Enqueues a bounded number of outside shares; a locked or stopped activity opens no new PDF. */
    fun openExternalPdfs(uris: Collection<Uri>, intakeLimited: Boolean = false) {
        if (uris.isEmpty()) return
        val busy = pendingExternal.offer(uris.take(MAX_EXTERNAL_PDFS_PER_REQUEST))
        externalIntakeLimited = externalIntakeLimited || intakeLimited || busy || uris.size > MAX_EXTERNAL_PDFS_PER_REQUEST
        drainPendingImports()
    }

    private fun drainPendingImports() {
        if (!activityStarted || lockState != LockState.Unlocked || externalImportJob != null || !pendingExternal.hasPending) return
        // One share is held at the password prompt: keep the rest queued so two prompts can never
        // race and the held file is not skipped while the user is typing.
        if (pendingSharedPasswordState.value != null) return

        // Assign before launch: even a coroutine that completes without suspending clears this
        // slot exactly once, rather than leaving a completed Job masquerading as an active drain.
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val worker = container.documents.externalImportWorker
            if (!worker.tryLock()) {
                pendingExternal.clearPending()
                externalIntakeLimited = false
                externalImportJob = null
                container.messenger.post("Another PDF import is open. Share these files again when it finishes.")
                return@launch
            }
            try {
                importQueuedPdfs(navigation.onExternalImport())
            } finally {
                worker.unlock()
                externalImportJob = null
                drainPendingImports()
            }
        }
        externalImportJob = job
        job.start()
    }

    private suspend fun importQueuedPdfs(openImported: (Long) -> Unit) {
        val budget = PdfImportBudget()
        var imported = 0
        var unreadable = 0
        var tooLarge = 0
        var exceedsBatch = 0
        var firstImportedId: Long? = null
        var attempted = 0
        var batchCountLimited = 0
        val autoOcr = settings?.autoOcr == true
        while (activityStarted && lockState == LockState.Unlocked) {
            if (attempted >= MAX_EXTERNAL_PDFS_OUTSTANDING) {
                batchCountLimited = pendingExternal.clearPending()
                break
            }
            val uri = pendingExternal.next() ?: break
            attempted++
            try {
                if (budget.remaining == 0L) {
                    exceedsBatch++
                    continue
                }
                val document = container.documents.importExternalPdf(uri, budget)
                if (document == null) {
                    unreadable++
                    continue
                }
                imported++
                if (firstImportedId == null) firstImportedId = document.id
                // Indexing is best-effort after the durable import; its shared worker is bounded.
                if (autoOcr) container.ocrIndexer.indexInBackground(document.id)
            } catch (error: ImportTooLargeException) {
                tooLarge++
            } catch (error: PasswordRequiredException) {
                // Hold this share and ask for its password; the rest of the queue resumes after.
                pendingSharedPasswordState.value = SharedPasswordImport(uri)
                break
            } catch (error: PdfImportBatchLimit) {
                exceedsBatch++
            } catch (error: CancellationException) {
                throw error
            } finally {
                pendingExternal.finish()
            }
        }
        val parts = mutableListOf<String>()
        if (imported == 1) parts += "Imported 1 PDF."
        if (imported > 1) parts += "Imported $imported PDFs."
        if (unreadable > 0) parts += "$unreadable file(s) could not be read as PDFs."
        if (tooLarge > 0) parts += "$tooLarge file(s) were over the 200 MiB per-file limit."
        if (exceedsBatch > 0) parts += "$exceedsBatch file(s) did not fit the 400 MiB batch limit. Share them separately."
        if (batchCountLimited > 0) parts += "$batchCountLimited file(s) went over the $MAX_EXTERNAL_PDFS_OUTSTANDING-file batch limit. Share them separately."
        if (externalIntakeLimited) {
            parts += "Some files were not queued. Share up to $MAX_EXTERNAL_PDFS_PER_REQUEST PDFs at a time ($MAX_EXTERNAL_PDFS_OUTSTANDING outstanding)."
            externalIntakeLimited = false
        }
        if (parts.isNotEmpty()) container.messenger.post(parts.joinToString(" "))
        if (imported == 1 && activityStarted && lockState == LockState.Unlocked && !pendingExternal.hasPending) {
            firstImportedId?.let(openImported)
        }
    }

    /**
     * Retries the held share with [password]. A wrong password keeps the prompt open with the
     * reason, and no file is left behind because the import copy is only committed on success.
     */
    fun submitSharedPassword(password: String) {
        val pending = pendingSharedPasswordState.value ?: return
        if (pending.busy) return
        PdfPasswords.validatePassword(password)?.let { problem ->
            pendingSharedPasswordState.update { it?.copy(error = problem) }
            return
        }
        pendingSharedPasswordState.update { it?.copy(busy = true, error = null) }
        viewModelScope.launch {
            val worker = container.documents.externalImportWorker
            if (!worker.tryLock()) {
                pendingSharedPasswordState.value = null
                container.messenger.post("Another PDF import is open. Share the file again when it finishes.")
                drainPendingImports()
                return@launch
            }
            try {
                val document = container.documents.importExternalPdf(pending.uri, PdfImportBudget(), password)
                pendingSharedPasswordState.value = null
                if (document == null) {
                    container.messenger.post("That file is not a readable PDF.")
                } else {
                    if (settings?.autoOcr == true) container.ocrIndexer.indexInBackground(document.id)
                    navigation.onExternalImport()(document.id)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: ImportTooLargeException) {
                pendingSharedPasswordState.value = null
                container.messenger.post(error.message.orEmpty())
            } catch (error: Throwable) {
                // Keep the dialog open so the user can fix a typo; the import copy is already gone.
                pendingSharedPasswordState.update { it?.copy(busy = false, error = error.toUserMessage()) }
            } finally {
                worker.unlock()
                drainPendingImports()
            }
        }
    }

    /** Gives up on the held share; the rest of the queue resumes. */
    fun cancelSharedPassword() {
        pendingSharedPasswordState.value = null
        drainPendingImports()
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
        activityStarted = false
        stoppedAtMs = SystemClock.elapsedRealtime()
        // "Immediately" has no grace window: lock as soon as the app leaves the foreground.
        if (lockState == LockState.Unlocked && lockEnabled && lockGraceMs == 0L) lock()
    }

    fun onActivityStarted() {
        val away = SystemClock.elapsedRealtime() - stoppedAtMs
        if (lockEnabled && lockState == LockState.Unlocked && stoppedAtMs != 0L && lockGraceMs > 0L && away >= lockGraceMs) {
            lock()
        }
        activityStarted = true
        stoppedAtMs = 0
        drainPendingImports()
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
        pendingExternal.clearPending()
        navigation.clear()
        owners.values.forEach { it.viewModelStore.clear() }
        owners.clear()
    }
}
