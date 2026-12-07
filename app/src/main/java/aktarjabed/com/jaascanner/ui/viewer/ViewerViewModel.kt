package aktarjabed.com.jaascanner.ui.viewer

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import aktarjabed.com.jaascanner.AppContainer
import aktarjabed.com.jaascanner.data.db.DocumentEntity
import aktarjabed.com.jaascanner.pdf.Bookmark
import aktarjabed.com.jaascanner.pdf.MarkBox
import aktarjabed.com.jaascanner.pdf.NoteInfo
import aktarjabed.com.jaascanner.pdf.PdfBookmarks
import aktarjabed.com.jaascanner.pdf.PdfNotes
import aktarjabed.com.jaascanner.pdf.PdfPageSource
import aktarjabed.com.jaascanner.pdf.PdfPasswords
import aktarjabed.com.jaascanner.pdf.PdfTextRuns
import aktarjabed.com.jaascanner.pdf.TextSelection
import aktarjabed.com.jaascanner.pdf.TextWord
import aktarjabed.com.jaascanner.pdf.toUserMessage
import aktarjabed.com.jaascanner.pdf.PdfTextExtractor
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.File
import java.util.concurrent.ConcurrentHashMap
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
    /** The open failed because the file is encrypted; the viewer should ask for a password. */
    val passwordRequired: Boolean = false,
    val passwordBusy: Boolean = false,
    val passwordError: String? = null,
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
    val selectMode: Boolean = false,
    val selectedPage: Int? = null,
    val selectedRange: IntRange? = null,
    val selectedText: String = "",
    val selectedBoxes: List<MarkBox> = emptyList(),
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
    private val pageWords = ConcurrentHashMap<Int, List<TextWord>>()
    private val wordJobs = ConcurrentHashMap<Int, Deferred<List<TextWord>>>()
    private var selectionAnchor: Int? = null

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
                passwordRequired = false,
                passwordBusy = false,
                passwordError = null,
                searchMatches = emptyList(),
                searchIndex = 0,
                searching = false,
                hasTextLayer = null,
                bookmarks = emptyList(),
                notes = emptyList(),
                panelLoading = false,
                panelBusy = false,
                selectedPage = null,
                selectedRange = null,
                selectedText = "",
                selectedBoxes = emptyList(),
            )
        }
        clearWordCaches()
        val document = container.documents.get(documentId)
        if (document == null) {
            mutableState.update { it.copy(loading = false, unreadable = true) }
            return
        }
        publishSource(document, resetPanel = false)
    }

    /** Run only in viewModelScope on Main, so publication and onCleared cannot interleave. */
    private suspend fun publishSource(initial: DocumentEntity, resetPanel: Boolean) {
        var document = initial
        var file = container.documents.fileOf(document)
        var source = PdfPageSource.open(file)
        if (source == null && withContext(Dispatchers.IO) { PdfPasswords.isEncrypted(file) } &&
            !withContext(Dispatchers.IO) { PdfPasswords.requiresPassword(file) }
        ) {
            // A permissions-only PDF opens with an empty password, so asking for one would be a
            // dead end. Strip the encryption into a readable copy instead, as the import does.
            try {
                document = container.documents.unlockToLibrary(document, password = null)
                file = container.documents.fileOf(document)
                source = PdfPageSource.open(file)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                // Leave it "unreadable": the dialog cannot accept the empty password it needs.
            }
        }
        // PdfRenderer gives no reason for a null open. Only a file PDFBox sees as encrypted *and*
        // not openable with an empty password should become a prompt; a damaged file stays plain
        // "unreadable" and offers no dialog.
        val encrypted = source == null && withContext(Dispatchers.IO) {
            PdfPasswords.isEncrypted(file) && PdfPasswords.requiresPassword(file)
        }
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
                clearWordCaches()
            }
            mutableState.update {
                val fresh = it.copy(
                    document = document,
                    source = source,
                    loading = false,
                    unreadable = source == null,
                    passwordRequired = encrypted,
                    passwordBusy = false,
                    passwordError = null,
                )
                if (!resetPanel) fresh else fresh.copy(
                    searchMatches = emptyList(),
                    searchIndex = 0,
                    searching = false,
                    hasTextLayer = null,
                    bookmarks = emptyList(),
                    notes = emptyList(),
                    panelLoading = false,
                    selectedPage = null,
                    selectedRange = null,
                    selectedText = "",
                    selectedBoxes = emptyList(),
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

    /** After unlocking, the viewer shows a new row, so actions must follow it, not the old id. */
    private fun activeDocumentId(): Long = mutableState.value.document?.id ?: documentId

    /**
     * Decrypts the open document into a new library copy and switches the viewer to it. The
     * encrypted original is left in the library untouched.
     */
    fun openWithPassword(password: String) {
        PdfPasswords.validatePassword(password)?.let { problem ->
            mutableState.update { it.copy(passwordError = problem) }
            return
        }
        val document = mutableState.value.document ?: return
        if (mutableState.value.passwordBusy) return
        viewModelScope.launch {
            mutableState.update { it.copy(passwordBusy = true, passwordError = null) }
            try {
                val unlocked = container.documents.unlockToLibrary(document, password)
                publishSource(unlocked, resetPanel = true)
                container.messenger.post("Unlocked copy created.")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                val message = error.toUserMessage()
                // Keep the prompt open with the reason, so a mistyped password can be retried.
                mutableState.update { it.copy(passwordBusy = false, passwordError = message) }
                container.messenger.post(message)
            }
        }
    }

    fun dismissPasswordPrompt() {
        mutableState.update { it.copy(passwordRequired = false, passwordBusy = false, passwordError = null) }
    }

    private suspend fun reloadDocument() {
        val document = container.documents.get(activeDocumentId()) ?: return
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
            container.documents.rename(activeDocumentId(), name)
            reloadDocument()
        }
    }

    fun delete(onDone: () -> Unit) {
        viewModelScope.launch {
            container.documents.delete(listOf(activeDocumentId()))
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

    fun toggleSelectMode() {
        val next = !mutableState.value.selectMode
        setSelectMode(next)
    }

    fun setSelectMode(enabled: Boolean) {
        if (!enabled) clearTextSelection()
        mutableState.update { it.copy(selectMode = enabled) }
    }

    fun clearTextSelection() {
        selectionAnchor = null
        mutableState.update {
            it.copy(selectedPage = null, selectedRange = null, selectedText = "", selectedBoxes = emptyList())
        }
    }

    fun preloadWords(page: Int) {
        if (page < 0 || pageWords.containsKey(page)) return
        viewModelScope.launch { ensureWords(page) }
    }

    fun cachedWordIndexAt(page: Int, u: Float, v: Float, tolerance: Float = 0.02f): Int? {
        val words = pageWords[page] ?: return null
        return TextSelection.wordIndexAt(words, u, v, tolerance)
    }

    fun startWordDrag(page: Int, u: Float, v: Float): Boolean {
        val words = pageWords[page] ?: return false
        val index = TextSelection.wordIndexAt(words, u, v) ?: return false
        selectionAnchor = index
        publishSelection(page, words, index..index)
        return true
    }

    fun updateWordDrag(page: Int, u: Float, v: Float) {
        val words = pageWords[page] ?: return
        val anchor = selectionAnchor ?: return
        if (mutableState.value.selectedPage != page) return
        val target = TextSelection.wordIndexAt(words, u, v, tolerance = 0.045f) ?: return
        val range = TextSelection.rangeBetween(words, anchor, target) ?: return
        publishSelection(page, words, range)
    }

    fun tapSelectWord(page: Int, u: Float, v: Float) {
        viewModelScope.launch {
            val words = ensureWords(page)
            if (words.isEmpty()) {
                clearTextSelection()
                container.messenger.post("No selectable text on this page. Use Text to run OCR.")
                return@launch
            }
            val hit = TextSelection.wordIndexAt(words, u, v)
            if (hit == null) {
                clearTextSelection()
                return@launch
            }
            val current = mutableState.value
            val anchor = selectionAnchor
            if (current.selectedPage == page && anchor != null) {
                if (hit == anchor && current.selectedRange == hit..hit) {
                    clearTextSelection()
                } else {
                    TextSelection.rangeBetween(words, anchor, hit)?.let { publishSelection(page, words, it) }
                }
            } else {
                selectionAnchor = hit
                publishSelection(page, words, hit..hit)
            }
        }
    }

    fun highlightSelection() {
        val current = mutableState.value
        val page = current.selectedPage ?: return
        val boxes = current.selectedBoxes
        if (boxes.isEmpty()) return
        clearTextSelection()
        change("Selection highlighted.") { source, target ->
            PdfNotes.addTextHighlight(source, target, page, boxes)
        }
    }

    fun commentOnSelection(comment: String) {
        val clean = comment.trim()
        if (clean.isEmpty()) return
        val current = mutableState.value
        val page = current.selectedPage ?: return
        val boxes = current.selectedBoxes
        if (boxes.isEmpty()) return
        clearTextSelection()
        change("Comment added.") { source, target ->
            PdfNotes.addTextHighlight(source, target, page, boxes, comment = clean)
        }
    }

    private fun publishSelection(page: Int, words: List<TextWord>, range: IntRange) {
        val text = TextSelection.joinedText(words, range)
        val boxes = TextSelection.lineBoxes(words, range)
        mutableState.update {
            it.copy(
                selectMode = true,
                selectedPage = page,
                selectedRange = range,
                selectedText = text,
                selectedBoxes = boxes,
            )
        }
    }

    private suspend fun ensureWords(page: Int): List<TextWord> {
        pageWords[page]?.let { return it }
        val target = file() ?: return emptyList()
        val deferred = wordJobs.computeIfAbsent(page) {
            viewModelScope.async(Dispatchers.IO) {
                try {
                    PDDocument.load(target).use { pdf ->
                        if (page !in 0 until pdf.numberOfPages) emptyList()
                        else PdfTextRuns.analyse(pdf, page).words
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    emptyList()
                }
            }
        }
        return try {
            deferred.await().also { pageWords[page] = it }
        } finally {
            wordJobs.remove(page, deferred)
        }
    }

    private fun clearWordCaches() {
        selectionAnchor = null
        pageWords.clear()
        wordJobs.values.forEach { it.cancel() }
        wordJobs.clear()
    }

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
