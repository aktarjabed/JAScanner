package aktarjabed.com.jaascanner.ui.viewer

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import aktarjabed.com.jaascanner.AppContainer
import aktarjabed.com.jaascanner.data.db.DocumentEntity
import aktarjabed.com.jaascanner.pdf.Bookmark
import aktarjabed.com.jaascanner.pdf.NoteInfo
import aktarjabed.com.jaascanner.pdf.PdfBookmarks
import aktarjabed.com.jaascanner.pdf.PdfNotes
import aktarjabed.com.jaascanner.pdf.PdfPageSource
import aktarjabed.com.jaascanner.pdf.toUserMessage
import aktarjabed.com.jaascanner.pdf.PdfTextExtractor
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class ViewerUiState(
    val document: DocumentEntity? = null,
    val source: PdfPageSource? = null,
    val loading: Boolean = true,
    val unreadable: Boolean = false,
    val searchQuery: String = "",
    val searching: Boolean = false,
    val searchMatches: List<Int> = emptyList(),
    val searchIndex: Int = 0,
    /** Null until a search has run; false when the PDF has no embedded text (a plain scan). */
    val hasTextLayer: Boolean? = null,
    val bookmarks: List<Bookmark> = emptyList(),
    val notes: List<NoteInfo> = emptyList(),
    val panelLoading: Boolean = false,
    val panelBusy: Boolean = false,
)

class ViewerViewModel(
    private val container: AppContainer,
    private val documentId: Long,
) : ViewModel() {

    private val mutableState = MutableStateFlow(ViewerUiState())
    val state: StateFlow<ViewerUiState> = mutableState.asStateFlow()

    private var pageTexts: List<String>? = null

    /** Text extraction runs once for the whole document and is shared by every search keystroke. */
    private var extraction: Deferred<List<String>>? = null
    private var searchJob: Job? = null
    private var panelJob: Job? = null

    init {
        viewModelScope.launch {
            try {
                load()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                mutableState.update { it.copy(loading = false, unreadable = true) }
                container.messenger.post(error.toUserMessage())
            }
        }
    }

    private suspend fun load() {
        // Start from a clean slate: a failed re-open must not leave marks or search hits from a
        // document that is no longer loaded.
        mutableState.update {
            it.copy(
                loading = true,
                unreadable = false,
                searchMatches = emptyList(),
                searchIndex = 0,
                searching = false,
                hasTextLayer = null,
                bookmarks = emptyList(),
                notes = emptyList(),
                panelLoading = false,
                panelBusy = false,
            )
        }
        val document = container.documents.get(documentId)
        if (document == null) {
            mutableState.update { it.copy(loading = false, unreadable = true) }
            return
        }
        publishSource(document, resetPanel = false)
    }

    /** Run only in viewModelScope on Main, so publication and onCleared cannot interleave. */
    private suspend fun publishSource(document: DocumentEntity, resetPanel: Boolean) {
        val source = PdfPageSource.open(container.documents.fileOf(document))
        var published = false
        try {
            currentCoroutineContext().ensureActive()
            val old = mutableState.value.source
            if (resetPanel) {
                pageTexts = null
                extraction?.cancel()
                extraction = null
                searchJob?.cancel()
                panelJob?.cancel()
            }
            mutableState.update {
                val fresh = it.copy(document = document, source = source, loading = false, unreadable = source == null)
                if (!resetPanel) fresh else fresh.copy(
                    searchMatches = emptyList(),
                    searchIndex = 0,
                    searching = false,
                    hasTextLayer = null,
                    bookmarks = emptyList(),
                    notes = emptyList(),
                    panelLoading = false,
                )
            }
            published = true
            old?.release()
            if (resetPanel && source != null && viewModelScope.isActive) loadPanel()
        } finally {
            if (!published) source?.release()
        }
    }

    fun file(): File? = mutableState.value.document?.let { container.documents.fileOf(it) }

    private suspend fun reloadDocument() {
        val document = container.documents.get(documentId) ?: return
        mutableState.update { it.copy(document = document) }
    }

    fun toggleFavorite() {
        val document = mutableState.value.document ?: return
        viewModelScope.launch {
            container.documents.setFavorite(document.id, !document.favorite)
            reloadDocument()
        }
    }

    fun rename(name: String) {
        viewModelScope.launch {
            container.documents.rename(documentId, name)
            reloadDocument()
        }
    }

    fun delete(onDone: () -> Unit) {
        viewModelScope.launch {
            container.documents.delete(listOf(documentId))
            container.messenger.post("Document deleted.")
            onDone()
        }
    }

    suspend fun saveCopyTo(context: Context, uri: Uri): Boolean {
        val source = file() ?: return false
        return withContext(Dispatchers.IO) {
            try {
                val output = context.contentResolver.openOutputStream(uri) ?: return@withContext false
                output.use { out -> source.inputStream().use { it.copyTo(out) } }
                true
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                false
            }
        }
    }

    fun search(query: String) {
        searchJob?.cancel()
        // Clear immediately: during the debounce old matches must not look current or let
        // Next/Prev jump to pages from a previous query.
        mutableState.update {
            it.copy(
                searchQuery = query,
                searchMatches = emptyList(),
                searchIndex = 0,
                searching = query.isNotBlank(),
                hasTextLayer = null,
            )
        }
        if (query.isBlank()) return
        val target = file() ?: run {
            mutableState.update { it.copy(searching = false) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            val texts = pageTexts ?: try {
                val running = extraction ?: viewModelScope.async { PdfTextExtractor.pageTexts(target) }.also { extraction = it }
                running.await().also { pageTexts = it }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                ensureActive()
                extraction = null
                mutableState.update { it.copy(searching = false) }
                container.messenger.post(error.toUserMessage())
                return@launch
            }
            val (matches, hasText) = withContext(Dispatchers.Default) {
                PdfTextExtractor.pagesContaining(texts, query) to texts.any { it.isNotBlank() }
            }
            // Do not publish these results over the next query's freshly cleared state.
            ensureActive()
            mutableState.update {
                it.copy(
                    searching = false,
                    searchMatches = matches,
                    searchIndex = 0,
                    hasTextLayer = hasText,
                )
            }
        }
    }

    /** Reads the bookmarks and comments stored in the PDF, for the Marks panel. */
    fun loadPanel() {
        val target = file() ?: return
        panelJob?.cancel()
        panelJob = viewModelScope.launch {
            mutableState.update {
                it.copy(panelLoading = true, bookmarks = emptyList(), notes = emptyList())
            }
            val bookmarks = try {
                PdfBookmarks.read(target)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                emptyList()
            }
            val notes = try {
                PdfNotes.read(target)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                emptyList()
            }
            ensureActive()
            mutableState.update { it.copy(bookmarks = bookmarks, notes = notes, panelLoading = false) }
        }
    }

    fun addBookmark(title: String, page: Int) =
        change("Bookmark added.") { source, target -> PdfBookmarks.add(source, target, title, page) }

    fun removeBookmark(bookmark: Bookmark) =
        change("Bookmark removed.") { source, target -> PdfBookmarks.remove(source, target, bookmark) }

    fun removeNote(note: NoteInfo) =
        change("Comment removed.") { source, target -> PdfNotes.remove(source, target, note) }

    /**
     * Small changes that live inside the PDF (bookmarks, comments) are written into the same
     * document. The new file is checked first; if anything fails the document stays as it was.
     */
    private fun change(done: String, work: suspend (source: File, target: File) -> Unit) {
        container.appScope.launch(Dispatchers.Main.immediate) {
            // Bookmarks and comments rewrite the same PDF. The app-wide mutex serialises them
            // across every viewer screen, so two quick taps (or two open documents) cannot both
            // read the old file and overwrite each other; read the latest only once it is this
            // operation's turn.
            container.contentMutex.withLock {
                val document = mutableState.value.document ?: return@withLock
                if (viewModelScope.isActive) mutableState.update { it.copy(panelBusy = true) }
                val target = container.documents.newOutputFile()
                try {
                    work(container.documents.fileOf(document), target)
                    val updated = container.documents.replaceContent(document, target)
                    if (updated == null) {
                        container.messenger.post("That change could not be saved. The document is unchanged.")
                        return@withLock
                    }
                    // Commit belongs to the app scope, but replacement renderers belong to the
                    // viewer. Awaiting this refresh also keeps successive mutations in order;
                    // closing the viewer cancels the refresh without undoing a committed change.
                    viewModelScope.launch {
                        try {
                            publishSource(updated, resetPanel = true)
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            container.messenger.post("Change saved. Reopen the document to see it.")
                        }
                    }.join()
                    container.messenger.post(done)
                } catch (error: CancellationException) {
                    target.delete()
                    throw error
                } catch (error: Throwable) {
                    target.delete()
                    container.messenger.post(error.toUserMessage())
                } finally {
                    if (viewModelScope.isActive) mutableState.update { it.copy(panelBusy = false) }
                }
            }
        }
    }

    fun stepMatch(delta: Int) {
        mutableState.update { current ->
            if (current.searchMatches.isEmpty()) {
                current
            } else {
                current.copy(searchIndex = (current.searchIndex + delta).mod(current.searchMatches.size))
            }
        }
    }

    fun clearSearch() {
        searchJob?.cancel()
        mutableState.update { it.copy(searchQuery = "", searchMatches = emptyList(), searchIndex = 0, searching = false) }
    }

    private companion object {
        const val SEARCH_DEBOUNCE_MS = 250L
    }

    override fun onCleared() {
        val source = mutableState.value.source ?: return
        mutableState.update { it.copy(source = null) }
        container.appScope.launch { source.release() }
    }
}
