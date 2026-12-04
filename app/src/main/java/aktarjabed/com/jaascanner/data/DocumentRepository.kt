// FILE: app/src/main/java/aktarjabed/com/jaascanner/data/DocumentRepository.kt
package aktarjabed.com.jaascanner.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room.withTransaction
import aktarjabed.com.jaascanner.core.FileReplacement
import aktarjabed.com.jaascanner.core.FolderNames
import aktarjabed.com.jaascanner.core.MAX_PDF_IMPORT_BYTES
import aktarjabed.com.jaascanner.core.PdfImportBatchLimit
import aktarjabed.com.jaascanner.core.PdfImportBudget
import aktarjabed.com.jaascanner.core.PdfImportFileLimit
import aktarjabed.com.jaascanner.core.copyBoundedPdfImport
import aktarjabed.com.jaascanner.core.Formatters
import aktarjabed.com.jaascanner.core.TextSearch
import aktarjabed.com.jaascanner.core.withPendingOutput
import aktarjabed.com.jaascanner.data.db.AppDatabase
import aktarjabed.com.jaascanner.data.db.DocumentDao
import aktarjabed.com.jaascanner.data.db.DocumentEntity
import aktarjabed.com.jaascanner.data.db.DocumentSummary
import aktarjabed.com.jaascanner.data.db.FolderDao
import aktarjabed.com.jaascanner.data.db.FolderEntity
import aktarjabed.com.jaascanner.pdf.PdfPageRenderer
import aktarjabed.com.jaascanner.pdf.PdfPasswords
import aktarjabed.com.jaascanner.pdf.PdfToolException
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

private val PDF_BACKUP = Regex("([a-f0-9-]{36}\\.pdf)\\.backup-[a-f0-9-]{36}")

/** Owns the document files (filesDir/documents) and their database rows. */
class DocumentRepository(
    private val context: Context,
    private val database: AppDatabase,
    private val documentDao: DocumentDao,
    private val folderDao: FolderDao,
) {
    private val dir = File(context.filesDir, "documents").apply { mkdirs() }

    /** Serialises operations that swap a PDF file and its database row. */
    private val contentMutex = Mutex()

    /** Shared across activity instances; an outside share cannot open a second input stream. */
    internal val externalImportWorker = Mutex()

    val totals = documentDao.observeTotals()
    val summaries: Flow<List<DocumentSummary>> = documentDao.observeSummaries()
    val folders: Flow<List<FolderEntity>> = folderDao.observeAll()

    fun fileOf(document: DocumentEntity): File = File(dir, document.fileName)

    fun fileOf(summary: DocumentSummary): File = File(dir, summary.fileName)

    /** A fresh, not yet registered output file inside the documents folder. */
    fun newOutputFile(): File = File(dir, UUID.randomUUID().toString() + ".pdf")

    suspend fun get(id: Long): DocumentEntity? = documentDao.get(id)

    suspend fun getMany(ids: List<Long>): List<DocumentEntity> =
        if (ids.isEmpty()) emptyList() else documentDao.getMany(ids)

    /** Searches library text for [query] literally: a user typing a real `%` or `_` must match
     *  that character, not use it as a SQL LIKE wildcard, so both are escaped before the query
     *  (backslash first, so an escaped character is never re-escaped). */
    suspend fun idsMatchingText(query: String): List<Long> {
        val normalised = TextSearch.normalize(query.trim())
        if (normalised.isEmpty()) return emptyList()
        val escaped = normalised.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        return documentDao.idsMatchingText(escaped)
    }

    /**
     * Copies a PDF chosen in the in-app picker under the normal per-file limit. [password] is
     * only used when the picked file is encrypted; the provider's bytes are never modified.
     */
    suspend fun importFromUri(
        uri: Uri,
        name: String?,
        source: String,
        folderId: Long? = null,
        password: String? = null,
    ): DocumentEntity? = importPdf(uri, name, source, folderId, batch = null, password = password)

    /** Outside shares also spend one drain's aggregate byte budget. */
    internal suspend fun importExternalPdf(
        uri: Uri,
        batch: PdfImportBudget,
        password: String? = null,
    ): DocumentEntity? =
        importPdf(uri, null, DocumentEntity.SOURCE_IMPORT, folderId = null, batch = batch, password = password)

    private suspend fun importPdf(
        uri: Uri,
        name: String?,
        source: String,
        folderId: Long?,
        batch: PdfImportBudget?,
        password: String?,
    ): DocumentEntity? = withContext(Dispatchers.IO) {
        try {
            withPendingOutput(newOutputFile()) {
                val reported = querySize(uri)
                if (reported != null && reported > MAX_PDF_IMPORT_BYTES) throw ImportTooLargeException()
                if (reported != null && batch != null && reported > batch.remaining) throw PdfImportBatchLimit()
                val input = context.contentResolver.openInputStream(uri) ?: return@withPendingOutput null
                val total = input.use { stream ->
                    file.outputStream().use { out -> copyBoundedPdfImport(stream, out, batch) }
                }
                if (total == 0L || !looksLikePdf(file)) return@withPendingOutput null
                val displayName = name ?: queryDisplayName(uri) ?: Formatters.defaultScanName(System.currentTimeMillis())
                if (PdfPasswords.isEncrypted(file)) {
                    if (PdfPasswords.requiresPassword(file)) {
                        if (password == null) throw PasswordRequiredException()
                        decryptImported(file, password)
                    } else {
                        // Permissions-only PDFs open without a password, but stripping the
                        // encryption now means the viewer never depends on that behaviour.
                        decryptImported(file, null)
                    }
                }
                commit { registerOutput(file, Formatters.stripPdfExtension(displayName), source, folderId) }
            }
        } catch (error: PdfImportFileLimit) {
            throw ImportTooLargeException()
        } catch (error: ImportTooLargeException) {
            throw error
        } catch (error: PdfImportBatchLimit) {
            throw error
        } catch (error: PasswordRequiredException) {
            throw error
        } catch (error: PdfToolException) {
            // A wrong password needs its own message instead of "not a readable PDF".
            throw error
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    }

    /** The PDF is encrypted and the caller did not supply a password. */
    class PasswordRequiredException : Exception("This PDF is password-protected.")

    /**
     * Replaces the temporary encrypted [file] with a decrypted copy. The single pending-output
     * path is kept, so a failure deletes only the import copy and never the provider's file.
     */
    private suspend fun decryptImported(file: File, password: String?) {
        val decrypted = newOutputFile()
        try {
            if (password == null) PdfPasswords.removeEncryption(file, decrypted)
            else PdfPasswords.unlock(file, password, decrypted)
            // The encrypted attempt is finished with; removing it first avoids leaving an
            // encrypted backup beside the readable copy if the install is interrupted.
            file.delete()
            FileReplacement.install(file, decrypted).commit()
        } catch (error: Throwable) {
            decrypted.delete()
            throw error
        }
    }

    /** Size reported by the provider, or null when it does not expose one. */
    private fun querySize(uri: Uri): Long? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (index >= 0 && cursor.moveToFirst() && !cursor.isNull(index)) cursor.getLong(index) else null
        }
    } catch (error: Exception) {
        null
    }

    class ImportTooLargeException : Exception("The file is larger than the ${MAX_PDF_IMPORT_BYTES / (1024 * 1024)} MB import limit.")

    /** Registers a PDF that already sits in the documents folder. */
    suspend fun registerOutput(
        file: File,
        name: String,
        source: String,
        folderId: Long? = null,
    ): DocumentEntity = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val draft = DocumentEntity(
            name = name,
            fileName = file.name,
            pageCount = PdfPageRenderer.pageCountOrZero(file),
            sizeBytes = file.length(),
            createdAt = now,
            updatedAt = now,
            folderId = folderId,
            source = source,
        )
        draft.copy(id = documentDao.insert(draft))
    }

    /**
     * Creates a new, readable library copy of an encrypted [document]. The encrypted original
     * file and row stay untouched, so a later mistyped password can never damage the library.
     * A null [password] strips permissions-only encryption that already opens with an empty
     * password, so the platform renderer never sees an encrypted file.
     */
    suspend fun unlockToLibrary(document: DocumentEntity, password: String?): DocumentEntity =
        withContext(Dispatchers.IO) {
            withPendingOutput(newOutputFile()) {
                if (password == null) {
                    PdfPasswords.removeEncryption(fileOf(document), file)
                } else {
                    PdfPasswords.unlock(fileOf(document), password, file)
                }
                commit {
                    registerOutput(file, "${document.name} (unlocked)", document.source, document.folderId)
                }
            }
        }

    /**
     * Installs a complete, validated replacement with a single atomic same-directory rename.
     * The old path never disappears during the swap. A rollback copy stays until Room commits.
     */
    suspend fun replaceContent(document: DocumentEntity, newFile: File): DocumentEntity? =
        withContext(Dispatchers.IO) {
            try {
                val pages = PdfPageRenderer.pageCountOrZero(newFile)
                if (pages == 0 || (document.pageCount > 0 && pages != document.pageCount)) return@withContext null
                contentMutex.withLock {
                    currentCoroutineContext().ensureActive()
                    withContext(NonCancellable) {
                        var replacement: FileReplacement? = null
                        val updated = try {
                            database.withTransaction {
                                val current = documentDao.get(document.id)
                                    ?: throw IllegalStateException("The document no longer exists")
                                if (current.fileName != document.fileName ||
                                    (current.pageCount > 0 && current.pageCount != pages)
                                ) {
                                    throw IllegalStateException("The document changed while it was being saved")
                                }
                                val target = fileOf(current)
                                replacement = FileReplacement.install(target, newFile)
                                current.copy(
                                    pageCount = pages,
                                    sizeBytes = target.length(),
                                    updatedAt = System.currentTimeMillis(),
                                ).also { documentDao.update(it) }
                            }
                        } catch (error: Throwable) {
                            runCatching { replacement?.rollback() }.exceptionOrNull()?.let(error::addSuppressed)
                            throw error
                        }
                        replacement?.commit()
                        updated
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            } finally {
                newFile.delete()
            }
        }

    /** Restores legacy backups left with no canonical file by older two-rename swaps. */
    suspend fun recoverInterruptedReplacements() = withContext(Dispatchers.IO) {
        contentMutex.withLock {
            val backups = dir.listFiles().orEmpty().mapNotNull { file ->
                val match = PDF_BACKUP.matchEntire(file.name) ?: return@mapNotNull null
                match.groupValues[1] to file
            }.groupBy({ it.first }, { it.second })
            for ((name, candidates) in backups) {
                val target = File(dir, name)
                if (target.exists() || !documentDao.referencesFile(name)) continue
                for (backup in candidates.sortedByDescending { it.lastModified() }) {
                    if (PdfPageRenderer.pageCountOrZero(backup) > 0 && FileReplacement.restoreMissingTarget(backup, target)) break
                }
            }
        }
    }

    suspend fun rename(id: Long, newName: String) {
        val clean = newName.trim()
        if (clean.isNotEmpty()) documentDao.rename(id, clean, System.currentTimeMillis())
    }

    suspend fun setFavorite(id: Long, favorite: Boolean) = documentDao.setFavorite(id, favorite)

    suspend fun setFavorite(ids: List<Long>, favorite: Boolean) = database.withTransaction {
        ids.forEach { documentDao.setFavorite(it, favorite) }
    }

    suspend fun setPinned(ids: List<Long>, pinned: Boolean) = database.withTransaction {
        ids.forEach { documentDao.setPinned(it, pinned) }
    }

    suspend fun setOcrText(id: Long, text: String) =
        documentDao.setOcrText(id, text, TextSearch.normalize(text))

    /** A background job must not overwrite manual OCR or an updated source document. */
    internal suspend fun setOcrTextIfUnchanged(expected: DocumentEntity, text: String): Boolean =
        documentDao.setOcrTextIfUnchanged(
            expected.id, text, TextSearch.normalize(text), expected.fileName, expected.updatedAt, expected.ocrText,
        ) == 1

    suspend fun moveToFolder(ids: List<Long>, folderId: Long?) {
        if (ids.isNotEmpty()) documentDao.moveToFolder(ids, folderId)
    }

    suspend fun delete(ids: List<Long>) = withContext(Dispatchers.IO) {
        val documents = getMany(ids)
        contentMutex.withLock {
            // Remove the rows first: a failure there must not leave rows pointing at files that
            // are already gone. Orphan files after a failed delete are harmless and can be
            // cleaned up later; stale rows are not.
            database.withTransaction { documents.forEach { documentDao.delete(it) } }
            documents.forEach { fileOf(it).delete() }
        }
    }

    suspend fun createFolder(name: String, parentId: Long? = null): Long? {
        val clean = FolderNames.clean(name) ?: return null
        return database.withTransaction {
            if (parentId != null && folderDao.getFolder(parentId) == null) return@withTransaction null
            if (folderDao.siblings(parentId).any { it.name.equals(clean, ignoreCase = true) }) return@withTransaction null
            folderDao.insert(FolderEntity(name = clean, parentId = parentId))
        }
    }

    suspend fun folderExists(id: Long): Boolean = folderDao.countWithId(id) > 0

    /** Reject invalid labels and duplicate names within the same parent. */
    suspend fun renameFolder(id: Long, name: String): Boolean {
        val clean = FolderNames.clean(name) ?: return false
        return database.withTransaction {
            val folder = folderDao.getFolder(id) ?: return@withTransaction false
            if (folderDao.siblings(folder.parentId).any { it.id != id && it.name.equals(clean, ignoreCase = true) }) {
                return@withTransaction false
            }
            folderDao.rename(id, clean)
            true
        }
    }

    suspend fun deleteFolder(id: Long) {
        // All three steps together, so a process death mid-delete never leaves documents or
        // subfolders detached from a folder row that was itself only half-removed.
        database.withTransaction {
            folderDao.clearFolderOf(id)
            val topNames = folderDao.siblings(null).filterNot { it.id == id }.map { it.name }.toMutableSet()
            for (child in folderDao.siblings(id).sortedBy { it.id }) {
                val safeName = FolderNames.forNewParent(child.name, topNames)
                if (safeName != child.name) folderDao.rename(child.id, safeName)
                topNames.add(safeName)
            }
            folderDao.detachChildren(id)
            folderDao.delete(id)
        }
    }

    suspend fun count(): Int = documentDao.count()

    suspend fun totalSize(): Long = documentDao.totalSize()

    /** Content providers may answer a single read() with only a chunk; keep reading the header. */
    private fun looksLikePdf(file: File): Boolean = try {
        file.inputStream().use { stream ->
            val header = ByteArray(1_024)
            var total = 0
            while (total < header.size) {
                val read = stream.read(header, total, header.size - total)
                if (read < 0) break
                total += read
            }
            total >= 5 && String(header, 0, total, Charsets.ISO_8859_1).contains("%PDF-")
        }
    } catch (error: Exception) {
        false
    }

    private fun queryDisplayName(uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    } catch (error: Exception) {
        null
    }
}
