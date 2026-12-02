package aktarjabed.com.jaascanner.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfRasterBudgetTest {
    @Test fun normalPageKeepsRequestedWidth() {
        assertEquals(RasterSize(800, 1120), boundedRenderSize(500, 700, 800))
    }

    @Test fun validLongReceiptIsBoundedWithoutChangingItsShape() {
        val size = requireNotNull(boundedRenderSize(100, 5000, 2048))
        assertTrue(size.height <= 8192)
        assertTrue(size.width.toLong() * size.height <= 4_194_304L)
        assertTrue(size.height.toFloat() / size.width in 49f..51f)
    }

    @Test fun allIntSizedInputsRespectBothDimensionAndPixelLimits() {
        for (width in listOf(1, 100, 1000, Int.MAX_VALUE)) {
            for (height in listOf(1, 100, 1000, Int.MAX_VALUE)) {
                val size = requireNotNull(boundedRenderSize(width, height, Int.MAX_VALUE))
                assertTrue(size.width in 1..8192)
                assertTrue(size.height in 1..8192)
                assertTrue(size.width.toLong() * size.height <= 4_194_304L)
            }
        }
        assertNull(boundedRenderSize(0, 10, 800))
        assertNotNull(boundedRenderSize(100, 100, 0))
    }
}
