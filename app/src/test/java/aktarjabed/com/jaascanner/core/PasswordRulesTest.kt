package aktarjabed.com.jaascanner.core

import aktarjabed.com.jaascanner.pdf.PdfPasswords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PasswordRulesTest {
    @Test
    fun blankPasswordIsRejected() {
        assertEquals("Enter the password.", PdfPasswords.validatePassword(""))
    }

    @Test
    fun whitespaceOnlyPasswordIsRejected() {
        assertEquals("Enter the password.", PdfPasswords.validatePassword("   \t\n"))
    }

    @Test
    fun passwordOverTheLimitIsRejected() {
        val tooLong = "a".repeat(PdfPasswords.MAX_PASSWORD_LENGTH + 1)
        assertEquals(
            "The password is too long (maximum 256 characters).",
            PdfPasswords.validatePassword(tooLong),
        )
    }

    @Test
    fun passwordAtTheLimitIsAccepted() {
        assertNull(PdfPasswords.validatePassword("a".repeat(PdfPasswords.MAX_PASSWORD_LENGTH)))
    }

    @Test
    fun ordinaryPasswordIsAccepted() {
        assertNull(PdfPasswords.validatePassword("correct horse battery staple"))
    }

    @Test
    fun aPasswordContainingSpacesIsAccepted() {
        // Spaces can be part of a real password and must not be rejected outright.
        assertNull(PdfPasswords.validatePassword("  correct horse  "))
    }
}
