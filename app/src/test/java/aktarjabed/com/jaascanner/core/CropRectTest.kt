package aktarjabed.com.jaascanner.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure geometry behind the visual crop screen. */
class CropRectTest {

    private val delta = 1e-5f

    private fun assertRect(expected: CropRect, actual: CropRect) {
        assertEquals(expected.left, actual.left, delta)
        assertEquals(expected.top, actual.top, delta)
        assertEquals(expected.right, actual.right, delta)
        assertEquals(expected.bottom, actual.bottom, delta)
    }

    @Test
    fun defaultCoversTheWholePage() {
        val rect = CropRect()
        assertEquals(0f, rect.left, delta)
        assertEquals(0f, rect.top, delta)
        assertEquals(1f, rect.right, delta)
        assertEquals(1f, rect.bottom, delta)
        assertTrue(rect.isUsable())
    }

    @Test
    fun clampSortsEdgesAndKeepsThemInsideThePage() {
        val rect = CropRect(left = 0.9f, top = -0.2f, right = -0.1f, bottom = 1.4f).clamp()
        assertEquals(0f, rect.left, delta)
        assertEquals(0f, rect.top, delta)
        assertEquals(0.9f, rect.right, delta)
        assertEquals(1f, rect.bottom, delta)
    }

    @Test
    fun draggingPastAnEdgeClampsToThePage() {
        val rect = CropRect(0.2f, 0.2f, 0.8f, 0.8f)
        val wider = rect
            .withHandle(CropHandle.Left, dx = -2f)
            .withHandle(CropHandle.Right, dx = 2f)
            .withHandle(CropHandle.Top, dy = -2f)
            .withHandle(CropHandle.Bottom, dy = 2f)
        assertEquals(0f, wider.left, delta)
        assertEquals(0f, wider.top, delta)
        assertEquals(1f, wider.right, delta)
        assertEquals(1f, wider.bottom, delta)
    }

    @Test
    fun aCropSmallerThanTheMinimumIsRefused() {
        // About 1 mm on an A4 page: far below the 2% minimum in both directions.
        val tiny = CropRect(0.4f, 0.4f, 0.4048f, 0.4034f)
        assertFalse(tiny.isUsable())
        assertFalse(tiny.isUsable(minFraction = 0.05f))
        assertTrue(CropRect(0.2f, 0.2f, 0.8f, 0.8f).isUsable())
    }

    @Test
    fun aCropExactlyAtTheMinimumIsUsable() {
        // 0.8f - 0.78f is 0.01999998 in float, a hair under the 2% minimum: a drag that lands
        // exactly on the limit must still be accepted, not rejected by rounding noise.
        val dragged = CropRect(0.2f, 0.2f, 0.8f, 0.8f).withHandle(CropHandle.Left, dx = 0.58f)
        assertEquals(0.78f, dragged.left, delta)
        assertTrue(dragged.isUsable())
        assertTrue(CropRect(0.1f, 0.1f, 0.12f, 0.12f).isUsable())
    }

    @Test
    fun aCornerDragMovesBothEdges() {
        val rect = CropRect(0.2f, 0.2f, 0.8f, 0.8f)
        val dragged = rect.withHandle(CropHandle.TopLeft, dx = 0.1f, dy = 0.15f)
        assertEquals(0.3f, dragged.left, delta)
        assertEquals(0.35f, dragged.top, delta)
        assertEquals(0.8f, dragged.right, delta)
        assertEquals(0.8f, dragged.bottom, delta)
    }

    @Test
    fun aLeftDragCannotCrossTheRightEdge() {
        val rect = CropRect(0.2f, 0.2f, 0.8f, 0.8f)
        val dragged = rect.withHandle(CropHandle.Left, dx = 2f)
        assertEquals(0.78f, dragged.left, delta)
        assertEquals(0.8f, dragged.right, delta)
        assertTrue(dragged.isUsable())
    }

    @Test
    fun movingPreservesSizeAndStopsAtPageEdges() {
        val rect = CropRect(0.2f, 0.2f, 0.5f, 0.6f)
        val moved = rect.withHandle(CropHandle.Move, dx = 0.9f, dy = -0.9f)
        assertEquals(0.7f, moved.left, delta)
        assertEquals(0f, moved.top, delta)
        assertEquals(1f, moved.right, delta)
        assertEquals(0.4f, moved.bottom, delta)
        assertEquals(rect.width, moved.width, delta)
        assertEquals(rect.height, moved.height, delta)
    }

    @Test
    fun hitTestFindsCornersEdgesAndTheInside() {
        val rect = CropRect(0.1f, 0.1f, 0.5f, 0.5f)
        assertEquals(CropHandle.TopLeft, rect.hitTest(0.11f, 0.11f, 0.03f))
        assertEquals(CropHandle.BottomRight, rect.hitTest(0.49f, 0.49f, 0.03f))
        assertEquals(CropHandle.Top, rect.hitTest(0.3f, 0.1f, 0.03f))
        assertEquals(CropHandle.Left, rect.hitTest(0.1f, 0.3f, 0.03f))
        assertEquals(CropHandle.Move, rect.hitTest(0.3f, 0.3f, 0.03f))
        assertNull(rect.hitTest(0.9f, 0.9f, 0.03f))
    }

    @Test
    fun rotationMapsAVisualRectToTheUnrotatedPage() {
        val rect = CropRect(0.1f, 0.2f, 0.4f, 0.5f)
        assertRect(CropRect(0.1f, 0.2f, 0.4f, 0.5f), rect.toUnrotated(0))
        assertRect(CropRect(0.2f, 0.6f, 0.5f, 0.9f), rect.toUnrotated(90))
        assertRect(CropRect(0.6f, 0.5f, 0.9f, 0.8f), rect.toUnrotated(180))
        assertRect(CropRect(0.5f, 0.1f, 0.8f, 0.4f), rect.toUnrotated(270))
    }

    @Test
    fun rotationMappingRoundTripsForEveryTurn() {
        val rect = CropRect(0.13f, 0.21f, 0.71f, 0.84f)
        for (rotation in listOf(0, 90, 180, 270, -90, 450)) {
            assertRect(rect, rect.toUnrotated(rotation).toVisual(rotation))
        }
    }

    @Test
    fun aZeroSizeCropIsNotUsable() {
        assertFalse(CropRect(0.5f, 0.5f, 0.5f, 0.5f).isUsable())
        assertFalse(CropRect(0.5f, 0.5f, 0.51f, 0.51f).isUsable())
    }
}
