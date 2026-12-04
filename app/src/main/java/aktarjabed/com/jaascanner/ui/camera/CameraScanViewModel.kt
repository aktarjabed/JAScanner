// FILE: app/src/main/java/aktarjabed/com/jaascanner/ui/camera/CameraScanViewModel.kt
package aktarjabed.com.jaascanner.ui.camera

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import aktarjabed.com.jaascanner.AppContainer
import aktarjabed.com.jaascanner.core.CapturedPage
import aktarjabed.com.jaascanner.core.Formatters
import aktarjabed.com.jaascanner.core.ReviewPage
import aktarjabed.com.jaascanner.core.ScanReview
import aktarjabed.com.jaascanner.core.ScanSession
import aktarjabed.com.jaascanner.data.db.DocumentEntity
import aktarjabed.com.jaascanner.pdf.ImageFilter
import aktarjabed.com.jaascanner.pdf.ImagePageSpec
import aktarjabed.com.jaascanner.pdf.PageSizeOption
import aktarjabed.com.jaascanner.pdf.PdfTools
import aktarjabed.com.jaascanner.pdf.toUserMessage
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Captures pages with the phone's own camera and turns them into a document, for phones where
 * Google's document scanner is missing or out of date. The camera itself lives in the screen;
 * this holds the page list so a rotation or a trip to another app does not lose captured pages.
 *
 * After the last picture the user reviews the pages (order, rotation, clean-up) before the PDF is
 * written, so [ScanSession] keeps owning the captured files while [review] holds those choices.
 */
class CameraScanViewModel(private val container: AppContainer) : ViewModel() {

    private val session = ScanSession(MAX_PAGES)
    private var reviewModel = ScanReview()

    /**
     * Once review has been opened the review list is the truth for page count and order. It stays
     * around when the user goes back to the camera to add more pages.
     */
    private var reviewStarted = false

    var pageCount by mutableIntStateOf(0)
        private set
    var saving by mutableStateOf(false)
        private set
    var progress by mutableIntStateOf(0)
        private set
    var total by mutableIntStateOf(0)
        private set
    var reviewMode by mutableStateOf(false)
        private set
    var review by mutableStateOf<List<ReviewPage>>(emptyList())
        private set

    /** Adds a captured file; a file that does not fit is deleted and false is returned. */
    fun add(file: File): Boolean {
        val added = session.add(CapturedPage(file))
        if (!added) {
            file.delete()
            return false
        }
        if (reviewStarted) {
            reviewModel = ScanReview(reviewModel.snapshot() + ReviewPage(file))
            publishReview()
        }
        pageCount = if (reviewStarted) review.size else session.count
        return added
    }

    fun removeLast(): Boolean {
        val removed = session.removeLast() ?: return false
        if (reviewStarted) {
            val index = reviewModel.snapshot().indexOfFirst { it.file == removed.file }
            if (index >= 0) reviewModel.remove(index)
            publishReview()
        }
        removed.file.delete()
        pageCount = if (reviewStarted) review.size else session.count
        return true
    }

    /** Shows the review step without saving; pages already reviewed keep their edits. */
    fun startReview() {
        if (reviewMode) return
        val captured = session.snapshot()
            .map { it.file }
            .filter { it.exists() }
        val capturedFiles = captured.toSet()
        // Deleted pages are gone from disk, so filtering by existence also filters them out of a
        // review that was started before the user went back to the camera.
        val kept = if (reviewStarted) reviewModel.snapshot().filter { it.file in capturedFiles } else emptyList()
        val keptFiles = kept.mapTo(HashSet()) { it.file }
        reviewModel = ScanReview(kept + captured.filterNot { it in keptFiles }.map { ReviewPage(it) })
        reviewStarted = true
        publishReview()
        reviewMode = true
        pageCount = review.size
    }

    /** Returns to the live camera; captured pages and their review edits are kept. */
    fun backToCamera() {
        reviewMode = false
        pageCount = if (reviewStarted) review.size else session.count
    }

    fun rotate(index: Int) {
        reviewModel.rotate(index)
        publishReview()
    }

    fun move(from: Int, to: Int) {
        reviewModel.move(from, to)
        publishReview()
    }

    fun remove(index: Int) {
        if (index !in review.indices) return
        val file = review[index].file
        reviewModel.remove(index)
        // Drop it from the capture session too, otherwise a page deleted here would keep counting
        // against MAX_PAGES and block new pictures after going back to the camera.
        session.remove(CapturedPage(file))
        file.delete()
        publishReview()
        pageCount = review.size
    }

    fun setFilter(index: Int, filter: ImageFilter) {
        reviewModel.setFilter(index, filter)
        publishReview()
    }

    fun applyFilterToAll(filter: ImageFilter) {
        reviewModel.applyFilterToAll(filter)
        publishReview()
    }

    fun discard() {
        session.clear()
        reviewModel = ScanReview()
        reviewStarted = false
        review = emptyList()
        reviewMode = false
        pageCount = 0
    }

    fun save(context: Context, onSaved: (Long) -> Unit) {
        if (saving) return
        // Kept for callers that save without opening review first (the screen always opens it).
        if (!reviewStarted) startReview()
        val pages = reviewModel.snapshot()
        if (pages.isEmpty()) {
            container.messenger.post("Take at least one picture first.")
            return
        }
        if (session.beginSave().isEmpty()) {
            container.messenger.post("Take at least one picture first.")
            return
        }
        val appContext = context.applicationContext
        saving = true
        progress = 0
        total = pages.size
        container.appScope.launch(Dispatchers.Main.immediate) {
            val target = container.documents.newOutputFile()
            var committed = false
            try {
                PdfTools.imagesToPdf(
                    context = appContext,
                    pages = pages.map {
                        ImagePageSpec(
                            uri = it.file.toUri(),
                            rotationQuarterTurns = it.rotationQuarterTurns,
                            filter = it.filter,
                        )
                    },
                    option = PageSizeOption.Fit,
                    target = target,
                ) { done, _ -> progress = done }
                val settings = container.settings.settings.first()
                val folderId = settings.defaultFolderId
                    ?.takeIf { container.documents.folderExists(it) }
                val name = Formatters.defaultScanName(System.currentTimeMillis())
                val saved = withContext(NonCancellable) {
                    container.documents.registerOutput(target, name, DocumentEntity.SOURCE_SCAN, folderId)
                        .also { committed = true }
                }
                if (settings.autoOcr) container.ocrIndexer.indexInBackground(saved.id)
                onSaved(saved.id)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                container.messenger.post(error.toUserMessage())
            } finally {
                if (!committed) target.delete()
                session.finishSave(committed)
                if (committed) {
                    reviewModel = ScanReview()
                    reviewStarted = false
                    review = emptyList()
                    reviewMode = false
                    pageCount = 0
                } else {
                    // Keep the review on a failed save so the user can retry without retaking pictures.
                    pageCount = review.size
                }
                saving = false
            }
        }
    }

    override fun onCleared() {
        session.close()
    }

    private fun publishReview() {
        review = reviewModel.snapshot()
    }

    companion object {
        /** Enough for a long document while keeping the cache folder bounded. */
        const val MAX_PAGES = 50
    }
}
