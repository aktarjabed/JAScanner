package aktarjabed.com.jaascanner.pdf

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Password checks and decryption. Android's [android.graphics.pdf.PdfRenderer] cannot decrypt a
 * password-protected file, so the app has to use PDFBox and store a readable copy instead.
 */
object PdfPasswords {
    const val MAX_PASSWORD_LENGTH = 256

    /**
     * True when the file is encrypted at all, including files that open with an empty password.
     * Only [requiresPassword] tells whether the user must actually be asked.
     */
    fun isEncrypted(file: File): Boolean = try {
        PDDocument.load(file).use { it.isEncrypted }
    } catch (error: InvalidPasswordException) {
        true
    } catch (error: Exception) {
        false
    }

    /** True only when an empty password cannot open the file, so a prompt is really needed. */
    fun requiresPassword(file: File): Boolean = try {
        PDDocument.load(file).use { false }
    } catch (error: InvalidPasswordException) {
        true
    } catch (error: Exception) {
        false
    }

    /**
     * Validation is pure so the dialog and the JVM tests agree on the same rules. The password
     * itself is not trimmed before decryption: spaces can be part of a real password.
     */
    fun validatePassword(password: String): String? {
        val trimmed = password.trim()
        return when {
            trimmed.isEmpty() -> "Enter the password."
            trimmed.length > MAX_PASSWORD_LENGTH -> "The password is too long (maximum $MAX_PASSWORD_LENGTH characters)."
            else -> null
        }
    }

    /**
     * Writes a decrypted copy to [target]; [source] is never modified. A failed attempt must not
     * leave a half-written file behind that a later import could mistake for a valid PDF.
     */
    suspend fun unlock(source: File, password: String, target: File) {
        validatePassword(password)?.let { throw PdfToolException(it) }
        decrypt(source, password, target, requireEncryption = true)
    }

    /**
     * Strips encryption from a permissions-only PDF (one an empty password already opens), so
     * the platform renderer never has to deal with an encrypted file at all.
     */
    suspend fun removeEncryption(source: File, target: File) {
        decrypt(source, "", target, requireEncryption = false)
    }

    private suspend fun decrypt(source: File, password: String, target: File, requireEncryption: Boolean) {
        withContext(Dispatchers.IO) {
            try {
                PDDocument.load(source, password).use { document ->
                    if (requireEncryption && !document.isEncrypted) {
                        throw PdfToolException("This PDF is not password-protected.")
                    }
                    document.isAllSecurityToBeRemoved = true
                    document.save(target)
                }
            } catch (error: Throwable) {
                target.delete()
                throw when (error) {
                    is CancellationException -> error
                    is PdfToolException -> error
                    is InvalidPasswordException -> PdfToolException("That password did not work.")
                    else -> error
                }
            }
        }
    }
}
