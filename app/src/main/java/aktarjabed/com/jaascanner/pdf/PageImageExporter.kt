package aktarjabed.com.jaascanner.pdf

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Environment
import android.provider.MediaStore
import aktarjabed.com.jaascanner.core.Formatters
import aktarjabed.com.jaascanner.core.publishPendingExport
import java.io.File
import java.util.UUID
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Renders PDF pages to JPEG files, for sharing or saving to the gallery. */
object PageImageExporter {

    private const val EXPORT_WIDTH_PX = 1654 // about A4 at 200 dpi

    suspend fun renderToFiles(
        context: Context,
        pdf: File,
        baseName: String,
        pages: List<Int>,
        quality: Int = 90,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): List<File> {
        // Keep ownership in the caller context, so cancellation while returning from IO also
        // removes the private batch rather than losing the only reference to it.
        val batchDir = File(File(context.cacheDir, "share"), UUID.randomUUID().toString())
        var returned = false
        try {
            val result = withContext(Dispatchers.IO) {
                val renderer = PdfPageRenderer.open(pdf)
                    ?: throw PdfToolException("Could not open this PDF.")
                try {
                    val unique = LinkedHashSet<Int>()
                    for (index in pages) {
                        if (index < 0 || index >= renderer.pageCount) {
                            throw PdfToolException("Page ${index + 1} is outside this document (1-${renderer.pageCount}).")
                        }
                        unique.add(index)
                    }
                    if (unique.isEmpty()) return@withContext emptyList()
                    if (!batchDir.mkdirs()) throw PdfToolException("Could not create temporary image files.")
                    val safeName = Formatters.safeFileName(baseName)
                    unique.mapIndexed { position, index ->
                        currentCoroutineContext().ensureActive()
                        val bitmap = renderer.render(index, EXPORT_WIDTH_PX)
                            ?: throw PdfToolException("Could not render page ${index + 1}.")
                        val file = File(batchDir, "$safeName-page-${index + 1}.jpg")
                        try {
                            file.outputStream().use { output ->
                                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)) {
                                    throw PdfToolException("Could not encode page ${index + 1} as JPEG.")
                                }
                            }
                            if (file.length() == 0L) throw PdfToolException("Could not write page ${index + 1}.")
                        } finally {
                            bitmap.recycle()
                        }
                        currentCoroutineContext().ensureActive()
                        onProgress(position + 1, unique.size)
                        file
                    }
                } finally {
                    withContext(NonCancellable) { renderer.release() }
                }
            }
            returned = true
            return result
        } finally {
            if (!returned) withContext(NonCancellable + Dispatchers.IO) {
                runCatching { batchDir.deleteRecursively() }
            }
        }
    }

    /** Copies the images into Pictures/JAScanner. Needs no storage permission on Android 10+. */
    suspend fun saveToGallery(context: Context, files: List<File>): Int = withContext(Dispatchers.IO) {
        var saved = 0
        val resolver = context.contentResolver
        for (file in files) {
            currentCoroutineContext().ensureActive()
            if (!file.isFile || file.length() == 0L) continue
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/JAScanner")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val published = publishPendingExport(
                create = { resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) },
                write = { uri ->
                    val output = resolver.openOutputStream(uri) ?: return@publishPendingExport false
                    output.use { out ->
                        file.inputStream().use { input ->
                            val buffer = ByteArray(64 * 1024)
                            var copied = false
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                out.write(buffer, 0, read)
                                copied = copied || read > 0
                            }
                            copied
                        }
                    }
                },
                publish = { uri ->
                    val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                    resolver.update(uri, done, null, null) > 0
                },
                discard = { uri -> resolver.delete(uri, null, null) },
            )
            if (published) saved++
        }
        saved
    }
}
