package aktarjabed.com.jaascanner.core

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/** A same-directory replacement: the target is never renamed away before its successor is ready. */
internal class FileReplacement private constructor(
    private val target: File,
    private val backup: File?,
) {
    fun commit() {
        // An undeletable backup doesn't invalidate the committed file.
        backup?.delete()
    }

    /** Leave the backup available for recovery if rollback itself is interrupted or fails. */
    fun rollback() {
        if (backup != null) {
            move(backup, target)
        } else {
            Files.deleteIfExists(target.toPath())
        }
    }

    companion object {
        fun install(target: File, replacement: File): FileReplacement {
            require(target.absoluteFile.parentFile == replacement.absoluteFile.parentFile && target != replacement)
            var backup: File? = null
            if (target.isFile) {
                val candidate = File(target.parentFile, "${target.name}.backup-${UUID.randomUUID()}")
                try {
                    Files.createLink(candidate.toPath(), target.toPath())
                } catch (_: IOException) {
                    copyBackup(target, candidate)
                } catch (_: UnsupportedOperationException) {
                    copyBackup(target, candidate)
                }
                backup = candidate
            }
            try {
                move(replacement, target)
                return FileReplacement(target, backup)
            } catch (failure: Throwable) {
                backup?.delete()
                throw failure
            }
        }

        private fun copyBackup(target: File, candidate: File) {
            val temporary = Files.createTempFile(target.parentFile!!.toPath(), ".pdf-backup-", ".tmp")
            try {
                Files.copy(target.toPath(), temporary, StandardCopyOption.REPLACE_EXISTING)
                move(temporary.toFile(), candidate)
            } finally {
                temporary.toFile().delete()
            }
        }

        private fun move(from: File, to: File) {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        }

        /** Recovers a legacy or interrupted replacement only when its canonical target is absent. */
        fun restoreMissingTarget(backup: File, target: File): Boolean {
            if (target.exists() || !backup.isFile) return false
            move(backup, target)
            return true
        }
    }
}
