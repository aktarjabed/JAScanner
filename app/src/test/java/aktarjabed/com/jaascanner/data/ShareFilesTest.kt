// FILE: app/src/test/java/aktarjabed/com/jaascanner/data/ShareFilesTest.kt
package aktarjabed.com.jaascanner.data

import java.io.File
import java.io.IOException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ShareFilesTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun laterShareCannotReplaceAnEarlierShareWithTheSameDisplayName() {
        val root = temp.newFolder()
        val source = temp.newFile().apply { writeText("first") }
        val first = ShareFiles.stage(root, source, "Invoice.pdf")
        source.writeText("second")
        val second = ShareFiles.stage(root, source, "Invoice.pdf")
        ShareFiles.removeExpired(root)
        assertNotEquals(first, second)
        assertEquals(first.name, second.name)
        assertEquals("first", first.readText())
        assertEquals("second", second.readText())
    }

    @Test fun failedCopyLeavesNoStagedDirectory() {
        val root = temp.newFolder()
        assertThrows(IOException::class.java) { ShareFiles.stage(root, File(root, "missing"), "Copy.pdf") }
        assertTrue(root.listFiles().orEmpty().isEmpty())
    }
}
