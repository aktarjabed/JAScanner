package aktarjabed.com.jaascanner.ui.cards

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import androidx.annotation.MainThread
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import aktarjabed.com.jaascanner.AppContainer
import aktarjabed.com.jaascanner.core.optionalAfterSave
import aktarjabed.com.jaascanner.core.withPendingOutput
import aktarjabed.com.jaascanner.data.db.DocumentEntity
import aktarjabed.com.jaascanner.pdf.ImageFilter
import aktarjabed.com.jaascanner.pdf.PdfTools
import aktarjabed.com.jaascanner.pdf.toUserMessage
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One side of a card (front, back, ...); [photo] is a private copy of the picture once captured. */
data class CardSide(val label: String, val photo: File? = null, val id: String = UUID.randomUUID().toString())

data class CardScanState(
    val sides: List<CardSide> = defaultSides(2),
    val onePage: Boolean = true,
    val filter: ImageFilter = ImageFilter.Enhanced,
    val saving: Boolean = false,
    val copying: Boolean = false,
    /** Set when a camera/gallery picture could not be copied, so the screen can show a real error. */
    val pictureError: String? = null,
)

const val MAX_SIDES = 20

fun sideLabel(index: Int): String = when (index) {
    0 -> "Front"
    1 -> "Back"
    else -> "Side ${index + 1}"
}

fun defaultSides(count: Int): List<CardSide> = List(count) { CardSide(sideLabel(it)) }

class CardScanViewModel(private val container: AppContainer) : ViewModel() {

    private val mutableState = MutableStateFlow(CardScanState())
    val state: StateFlow<CardScanState> = mutableState.asStateFlow()

    // Mutations are confined to the main thread. A token distinguishes older rescans of
    // the same side, while the side's stable id prevents a removed slot from being reused.
    private val pendingCopies = mutableMapOf<String, Long>()
    private var copySequence = 0L
    private var closed = false

    @MainThread
    fun addSide() = mutableState.update { current ->
        if (closed || current.saving || current.sides.size >= MAX_SIDES) current
        else current.copy(sides = current.sides + CardSide(sideLabel(current.sides.size)))
    }

    @MainThread
    fun removeLastSide() {
        val current = mutableState.value
        if (closed || current.saving || current.sides.size <= 1) return
        val removed = current.sides.last()
        pendingCopies.remove(removed.id)
        mutableState.value = current.copy(sides = current.sides.dropLast(1), copying = pendingCopies.isNotEmpty())
        removed.photo?.delete()
    }

    @MainThread
    fun setOnePage(value: Boolean) = mutableState.update {
        if (closed || it.saving) it else it.copy(onePage = value)
    }

    @MainThread
    fun setFilter(value: ImageFilter) = mutableState.update {
        if (closed || it.saving) it else it.copy(filter = value)
    }

    @MainThread
    fun clearSide(sideId: String) {
        val current = mutableState.value
        if (closed || current.saving) return
        val old = current.sides.firstOrNull { it.id == sideId } ?: return
        pendingCopies.remove(sideId)
        mutableState.value = current.copy(
            sides = current.sides.map { if (it.id == sideId) it.copy(photo = null) else it },
            copying = pendingCopies.isNotEmpty(),
        )
        old.photo?.delete()
    }

    /** Copies a short-lived scanner or picker URI into a draft-owned cache file. */
    @MainThread
    fun setSide(context: Context, sideId: String, uri: Uri) {
        val current = mutableState.value
        if (closed || current.saving || current.sides.none { it.id == sideId }) return
        val token = ++copySequence
        pendingCopies[sideId] = token
        mutableState.value = current.copy(copying = true, pictureError = null)
        val appContext = context.applicationContext
        val file = File(File(appContext.cacheDir, "cards"), UUID.randomUUID().toString() + ".jpg")
        viewModelScope.launch {
            var accepted = false
            try {
                withContext(Dispatchers.IO) {
                    file.parentFile?.mkdirs()
                    val stream = appContext.contentResolver.openInputStream(uri) ?: error("No picture stream")
                    stream.use { input -> file.outputStream().use { output -> input.copyTo(output) } }
                    check(file.length() > 0L) { "Empty picture" }
                }
                if (closed || pendingCopies[sideId] != token) return@launch
                val latest = mutableState.value
                val side = latest.sides.firstOrNull { it.id == sideId } ?: return@launch
                mutableState.value = latest.copy(
                    pictureError = null,
                    sides = latest.sides.map { if (it.id == sideId) it.copy(photo = file) else it },
                )
                accepted = true
                side.photo?.delete()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (!closed && pendingCopies[sideId] == token) {
                    mutableState.update { it.copy(pictureError = "That picture could not be read.") }
                }
            } finally {
                // This also runs if cancellation happens after the blocking copy returns,
                // before withContext could hand the result to the main thread.
                if (!accepted) file.delete()
                if (pendingCopies[sideId] == token) {
                    pendingCopies.remove(sideId)
                    mutableState.update { it.copy(copying = pendingCopies.isNotEmpty()) }
                }
            }
        }
    }

    @MainThread
    fun save(context: Context, onSaved: (Long) -> Unit) {
        val current = mutableState.value
        if (closed || current.saving || current.copying) return
        val photos = current.sides.mapNotNull { it.photo }
        if (photos.isEmpty()) {
            container.messenger.post("Capture at least one side first.")
            return
        }
        val appContext = context.applicationContext
        mutableState.value = current.copy(saving = true)
        container.appScope.launch(Dispatchers.Main.immediate) {
            var registered = false
            try {
                withPendingOutput(container.documents.newOutputFile()) {
                    PdfTools.cardsToPdf(appContext, photos.map { it.toUri() }, current.onePage, current.filter, file)
                    val settings = container.settings.settings.first()
                    val folderId = settings.defaultFolderId?.takeIf { container.documents.folderExists(it) }
                    val name = "Card " + SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.US).format(Date())
                    val saved = commit {
                        container.documents.registerOutput(file, name, DocumentEntity.SOURCE_SCAN, folderId)
                            .also { registered = true }
                    }
                    if (settings.autoOcr) optionalAfterSave { container.ocrIndexer.indexInBackground(saved.id) }
                    optionalAfterSave { onSaved(saved.id) }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                container.messenger.post(error.toUserMessage())
            } catch (error: OutOfMemoryError) {
                container.messenger.post(error.toUserMessage())
            } finally {
                // Keep the unchanged inputs for another attempt unless the save consumed
                // them or the user left the draft permanently while the save ran.
                if (registered || closed) {
                    photos.forEach { it.delete() }
                    mutableState.update { state -> state.copy(sides = state.sides.map { it.copy(photo = null) }) }
                }
                mutableState.update { it.copy(saving = false) }
            }
        }
    }

    override fun onCleared() {
        closed = true
        pendingCopies.clear()
        if (!mutableState.value.saving) mutableState.value.sides.forEach { it.photo?.delete() }
    }
}
