package aktarjabed.com.jaascanner.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileReplacementTest {
    @get:Rule val directory = TemporaryFolder()

    @Test
    fun rollbackRestoresOriginalAndCommitLeavesReplacement() {
        val original = directory.newFile("document.pdf").apply { writeText("original") }
        val first = directory.newFile("first.pdf").apply { writeText("first") }
        val staged = FileReplacement.install(original, first)
        assertEquals("first", original.readText())
        assertFalse(first.exists())
        staged.rollback()
        assertEquals("original", original.readText())
        assertEquals(listOf("document.pdf"), directory.root.list()!!.toList())

        val second = directory.newFile("second.pdf").apply { writeText("second") }
        FileReplacement.install(original, second).commit()
        assertEquals("second", original.readText())
        assertEquals(listOf("document.pdf"), directory.root.list()!!.toList())
    }

    @Test
    fun failedMoveLeavesOriginalIntact() {
        val original = directory.newFile("document.pdf").apply { writeText("original") }
        val missing = directory.newFile("missing.pdf").apply { delete() }
        assertTrue(runCatching { FileReplacement.install(original, missing) }.isFailure)
        assertEquals("original", original.readText())
        assertEquals(listOf("document.pdf"), directory.root.list()!!.toList())
    }

    @Test
    fun legacyBackupIsRestoredOnlyWhenTargetIsMissing() {
        val original = directory.newFile("document.pdf").apply { writeText("original") }
        val backup = directory.newFile("document.pdf.backup-token").apply { writeText("backup") }
        assertFalse(FileReplacement.restoreMissingTarget(backup, original))
        assertEquals("original", original.readText())
        assertTrue(original.delete())
        assertTrue(FileReplacement.restoreMissingTarget(backup, original))
        assertEquals("backup", original.readText())
    }
}
