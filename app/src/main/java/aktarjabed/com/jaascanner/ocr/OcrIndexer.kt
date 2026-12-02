package aktarjabed.com.jaascanner.ocr

import aktarjabed.com.jaascanner.core.BoundedKeyedWorker
import aktarjabed.com.jaascanner.core.Messenger
import aktarjabed.com.jaascanner.data.DocumentRepository
import aktarjabed.com.jaascanner.data.SettingsRepository
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first

/** Extracts text from a document and stores it so the library search can find it. */
class OcrIndexer(
    private val repository: DocumentRepository,
    private val engine: OcrEngine,
    private val settings: SettingsRepository,
    scope: CoroutineScope,
    private val messenger: Messenger,
) {
    private val background = BoundedKeyedWorker<Long>(scope, MAX_PENDING_DOCUMENTS) { id ->
        indexDocument(id, announce = false, requireAutoOcr = true)
    }
    private val lastOverflowNoticeNanos = AtomicLong(0L)

    fun indexInBackground(documentId: Long) {
        if (background.submit(documentId) != BoundedKeyedWorker.Submission.ReplacedOldest) return
        val now = System.nanoTime()
        val last = lastOverflowNoticeNanos.get()
        if ((last == 0L || now - last >= OVERFLOW_NOTICE_INTERVAL_NANOS) &&
            lastOverflowNoticeNanos.compareAndSet(last, now)
        ) {
            messenger.post("Automatic text indexing is busy. Some PDFs may need manual text recognition.")
        }
    }

    /** Explicit indexing is not gated by the background queue or the Auto OCR preference. */
    suspend fun index(documentId: Long, announce: Boolean): Boolean =
        indexDocument(documentId, announce, requireAutoOcr = false)

    private suspend fun indexDocument(documentId: Long, announce: Boolean, requireAutoOcr: Boolean): Boolean {
        try {
            val preferences = settings.settings.first()
            if (requireAutoOcr && !preferences.autoOcr) return false
            val document = repository.get(documentId) ?: return false
            // A delayed automatic job must not knowingly replace text from a manual OCR run.
            if (requireAutoOcr && document.ocrText.isNotBlank()) return false
            currentCoroutineContext().ensureActive()
            val texts = try {
                engine.recognizePdf(repository.fileOf(document), preferences.ocrLanguage, MAX_PAGES)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (announce) messenger.post("Text recognition failed on this device.")
                return false
            }
            val text = buildString {
                for (page in texts) {
                    if (length == MAX_CHARS) break
                    val part = if (isEmpty()) page.trimStart() else page
                    if (isNotEmpty()) append("\n\n", 0, minOf(2, MAX_CHARS - length))
                    append(part, 0, minOf(part.length, MAX_CHARS - length))
                }
            }.trim()
            if (text.isEmpty()) {
                if (announce) messenger.post("No text was found.")
                return false
            }
            if (requireAutoOcr && !settings.settings.first().autoOcr) return false
            currentCoroutineContext().ensureActive()
            if (requireAutoOcr) {
                if (!repository.setOcrTextIfUnchanged(document, text)) return false
            } else {
                repository.setOcrText(documentId, text)
            }
            if (announce) messenger.post("Text indexed. You can now search for it in the library.")
            return true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (announce) messenger.post("Could not finish indexing text.")
            return false
        }
    }

    private companion object {
        const val MAX_PENDING_DOCUMENTS = 32
        const val OVERFLOW_NOTICE_INTERVAL_NANOS = 60_000_000_000L
        const val MAX_PAGES = 500
        const val MAX_CHARS = 400_000
    }
}
