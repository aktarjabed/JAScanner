package aktarjabed.com.jaascanner.pdf

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Decryption helpers against a real PDFBox fixture made by the app's own [PdfTools.protect]. */
class PdfPasswordsTest {

    private val directory: File = Files.createTempDirectory("pdf-passwords-").toFile()
    private val password = "correct horse 42"

    @After
    fun cleanUp() {
        directory.deleteRecursively()
    }

    private fun plain(name: String, pages: Int = 2): File {
        val file = File(directory, name)
        PDDocument().use { document ->
            repeat(pages) { document.addPage(PDPage()) }
            document.save(file)
        }
        return file
    }

    private fun encrypted(name: String, secret: String = password): File {
        val source = plain("$name-source.pdf")
        val target = File(directory, name)
        runBlocking { PdfTools.protect(source, secret, target) }
        return target
    }

    @Test
    fun anEncryptedFileIsDetectedAndNeedsAPassword() {
        val file = encrypted("locked.pdf")
        assertTrue(PdfPasswords.isEncrypted(file))
        assertTrue(PdfPasswords.requiresPassword(file))
    }

    @Test
    fun aPlainFileIsNotEncryptedAndNeedsNoPassword() {
        val file = plain("plain.pdf")
        assertFalse(PdfPasswords.isEncrypted(file))
        assertFalse(PdfPasswords.requiresPassword(file))
    }

    @Test
    fun theRightPasswordWritesAReadableCopyAndLeavesTheOriginal() = runBlocking {
        val source = encrypted("locked.pdf")
        val sourceBytes = source.readBytes()
        val target = File(directory, "unlocked.pdf")

        PdfPasswords.unlock(source, password, target)

        assertTrue(target.exists())
        assertArrayEquals(sourceBytes, source.readBytes())
        PDDocument.load(target).use { document ->
            assertFalse(document.isEncrypted)
            assertEquals(2, document.numberOfPages)
        }
    }

    @Test
    fun aWrongPasswordFailsAndLeavesNoCopy() = runBlocking {
        val source = encrypted("locked.pdf")
        val target = File(directory, "wrong.pdf")
        try {
            PdfPasswords.unlock(source, "not the password", target)
            fail("The wrong password was accepted")
        } catch (error: PdfToolException) {
            assertEquals("That password did not work.", error.message)
        }
        assertFalse(target.exists())
        assertTrue(source.exists())
    }

    @Test
    fun anUnprotectedFileIsRefusedRatherThanCopied() = runBlocking {
        val source = plain("plain.pdf")
        val target = File(directory, "not-locked.pdf")
        try {
            PdfPasswords.unlock(source, password, target)
            fail("A plain PDF was treated as protected")
        } catch (error: PdfToolException) {
            assertEquals("This PDF is not password-protected.", error.message)
        }
        assertFalse(target.exists())
    }

    @Test
    fun removingEncryptionOpensAnEmptyPasswordFile() = runBlocking {
        // A permissions-only PDF opens with ""; the app strips that encryption before viewing.
        // PdfTools.protect refuses empty passwords, so the fixture is protected directly.
        val source = File(directory, "permissions.pdf")
        PDDocument().use { document ->
            document.addPage(PDPage())
            document.addPage(PDPage())
            val policy = StandardProtectionPolicy("", "", AccessPermission())
            policy.encryptionKeyLength = 128
            policy.setPreferAES(true)
            document.protect(policy)
            document.save(source)
        }
        assertTrue(PdfPasswords.isEncrypted(source))
        assertFalse(PdfPasswords.requiresPassword(source))
        val target = File(directory, "stripped.pdf")

        PdfPasswords.removeEncryption(source, target)

        PDDocument.load(target).use { document ->
            assertFalse(document.isEncrypted)
            assertEquals(2, document.numberOfPages)
        }
    }

    private fun assertArrayEquals(expected: ByteArray, actual: ByteArray) {
        assertEquals(expected.size, actual.size)
        for (index in expected.indices) {
            assertEquals("byte $index", expected[index], actual[index])
        }
    }
}
