// FILE: app/src/main/java/aktarjabed/com/jaascanner/data/ShareFiles.kt
package aktarjabed.com.jaascanner.data

import java.io.File
import java.nio.file.Files

internal object ShareFiles {
    private const val RETENTION_MS = 7L * 24 * 60 * 60 * 1000

    fun stage(root: File, source: File, name: String): File {
        require(name.isNotBlank() && File(name).name == name && name != "." && name != "..")
        Files.createDirectories(root.toPath())
        val dir = Files.createTempDirectory(root.toPath(), "share-").toFile()
        try {
            return source.copyTo(File(dir, name))
        } catch (error: Exception) {
            dir.deleteRecursively()
            throw error
        }
    }

    fun removeExpired(root: File, now: Long = System.currentTimeMillis()) {
        root.listFiles()?.filter { it.lastModified() < now - RETENTION_MS }?.forEach { it.deleteRecursively() }
    }
}
