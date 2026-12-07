package aktarjabed.com.jaascanner.ui.outline

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import aktarjabed.com.jaascanner.AppContainer
import aktarjabed.com.jaascanner.pdf.PdfBookmarks
import aktarjabed.com.jaascanner.pdf.toUserMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class OutlineUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val rows: List<OutlineRow> = emptyList(),
)

/** Reads the PDF's own outline once; editing bookmarks happens in the viewer and is picked up next visit. */
class OutlineViewModel(
    private val container: AppContainer,
    private val documentId: Long,
) : ViewModel() {

    private val mutableState = MutableStateFlow(OutlineUiState())
    val state: StateFlow<OutlineUiState> = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            val document = try {
                container.documents.get(documentId)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                mutableState.update { it.copy(loading = false, error = error.toUserMessage()) }
                return@launch
            }
            if (document == null) {
                mutableState.update { it.copy(loading = false, error = "This document no longer exists.") }
                return@launch
            }
            try {
                val bookmarks = withContext(Dispatchers.IO) {
                    PdfBookmarks.read(container.documents.fileOf(document))
                }
                mutableState.update { it.copy(loading = false, rows = outlineRows(bookmarks)) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                mutableState.update { it.copy(loading = false, error = error.toUserMessage()) }
            }
        }
    }
}
