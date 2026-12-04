// FILE: app/src/main/java/aktarjabed/com/jaascanner/AppContainer.kt
package aktarjabed.com.jaascanner

import android.content.Context
import aktarjabed.com.jaascanner.core.Messenger
import aktarjabed.com.jaascanner.data.DocumentRepository
import aktarjabed.com.jaascanner.data.SettingsRepository
import aktarjabed.com.jaascanner.data.ShareFiles
import aktarjabed.com.jaascanner.data.SignatureStore
import aktarjabed.com.jaascanner.data.db.AppDatabase
import aktarjabed.com.jaascanner.ocr.OcrEngine
import aktarjabed.com.jaascanner.ocr.OcrIndexer
import aktarjabed.com.jaascanner.ui.components.ThumbnailLoader
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex

/** Hand-written dependency container: one instance for the whole process. */
class AppContainer(context: Context) {

    /** Outlives every screen; used for work that must finish even if the user navigates away. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * Serialises read-modify-write changes to a document's contents. A per-screen mutex is not
     * enough: two viewer screens can edit the same PDF, and the second would otherwise read the
     * original before the first installed its copy and overwrite that change.
     */
    val contentMutex = Mutex()

    val messenger = Messenger()
    val database = AppDatabase.build(context)
    val settings = SettingsRepository(context)
    val documents = DocumentRepository(context, database, database.documentDao(), database.folderDao())
    val signatures = SignatureStore(context)
    val ocr = OcrEngine()
    val ocrIndexer = OcrIndexer(documents, ocr, settings, appScope, messenger)
    val thumbnails = ThumbnailLoader()

    init {
        appScope.launch(Dispatchers.IO) {
            try {
                documents.recoverInterruptedReplacements()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Keep any unrecoverable backup intact rather than risking early deletion.
            }
            // Older QR shares left this private intermediate outside staged-share retention.
            File(context.cacheDir, "qr-code.png").delete()
            ShareFiles.removeExpired(File(context.cacheDir, "share"))
        }
    }
}

val Context.container: AppContainer
    get() = (applicationContext as JAScannerApp).container
