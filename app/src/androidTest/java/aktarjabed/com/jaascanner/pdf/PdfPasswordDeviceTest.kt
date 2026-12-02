package aktarjabed.com.jaascanner.pdf

import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PdfPasswordDeviceTest {
    @Test
    fun passwordProtectionRejectsWrongPasswordAndRoundTrips() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "pdf-password-")
            .toFile()
        val original = File(directory, "original.pdf")
        val protected = File(directory, "protected.pdf")
        val unlocked = File(directory, "unlocked.pdf")
        val password = "Synthetic test PDF 42!"
        try {
            PDDocument().use { document ->
                document.addPage(PDPage())
                document.addPage(PDPage())
                document.save(original)
            }
            PdfTools.protect(original, password, protected)
            try {
                PdfTools.unlock(protected, "wrong test password", unlocked)
                fail("Unlock accepted the wrong password")
            } catch (_: InvalidPasswordException) {
                assertFalse(unlocked.exists())
            }
            PDDocument.load(protected, password).use { document ->
                assertTrue(document.isEncrypted)
                assertEquals(2, document.numberOfPages)
            }
            PdfTools.unlock(protected, password, unlocked)
            PDDocument.load(unlocked).use { document ->
                assertFalse(document.isEncrypted)
                assertEquals(2, document.numberOfPages)
            }
        } finally {
            directory.deleteRecursively()
        }
    }
}
