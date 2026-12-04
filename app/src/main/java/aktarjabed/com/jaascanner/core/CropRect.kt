package aktarjabed.com.jaascanner.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** The part of a crop rectangle that a drag is holding. */
enum class CropHandle {
    TopLeft,
    Top,
    TopRight,
    Right,
    BottomRight,
    Bottom,
    BottomLeft,
    Left,
    Move,
}

/**
 * A rectangle over one displayed PDF page, normalised to 0..1 with the origin at the top left.
 *
 * Everything here is pure geometry so the drag behaviour and the rotation mapping can be tested
 * on the JVM. The rectangle is always in *displayed* page space: the page as the user sees it,
 * including its /Rotate value. [toUnrotated] converts it back to the page's own top-down space
 * before PDF coordinates are written.
 */
data class CropRect(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top

    /** Sorts the edges and keeps every value inside the page. */
    fun clamp(): CropRect {
        val l = min(left, right).coerceIn(0f, 1f)
        val r = max(left, right).coerceIn(0f, 1f)
        val t = min(top, bottom).coerceIn(0f, 1f)
        val b = max(top, bottom).coerceIn(0f, 1f)
        return CropRect(l, t, r, b)
    }

    /**
     * True when the rectangle is big enough to be a real crop. The default 2% is a few
     * millimetres on an A4 page, well above a 1 mm sliver, so a stray tap that collapses the box
     * to a hairline is refused.
     */
    fun isUsable(minFraction: Float = DEFAULT_MIN_FRACTION): Boolean {
        val minimum = minFraction.coerceIn(0f, 1f)
        val rect = clamp()
        // Float subtraction at the clamped boundary can land a hair below the minimum
        // (0.8f - 0.78f is 0.01999998), so compare with a tolerance rather than rejecting a
        // drag that the user placed exactly on the limit.
        val epsilon = 1e-6f
        return rect.width >= minimum - epsilon && rect.height >= minimum - epsilon
    }

    /**
     * Applies a drag delta to [handle]. Deltas are in displayed page fractions (0..1), so the
     * caller only has to divide the finger movement by the displayed page size. The opposite
     * edges stay put and the dragged edge is clamped to the page and to [minFraction].
     */
    fun withHandle(
        handle: CropHandle,
        dx: Float = 0f,
        dy: Float = 0f,
        minFraction: Float = DEFAULT_MIN_FRACTION,
    ): CropRect {
        val rect = clamp()
        val minimum = minFraction.coerceIn(0f, 1f)
        // Important: keep each coerceIn range ordered even when the minimum size is bigger than
        // the space left on one side; otherwise coerceIn would throw on a tiny starting box.
        val leftMax = (rect.right - minimum).coerceAtLeast(0f)
        val rightMin = (rect.left + minimum).coerceAtMost(1f)
        val topMax = (rect.bottom - minimum).coerceAtLeast(0f)
        val bottomMin = (rect.top + minimum).coerceAtMost(1f)

        var l = rect.left
        var t = rect.top
        var r = rect.right
        var b = rect.bottom
        when (handle) {
            CropHandle.TopLeft -> {
                l = (l + dx).coerceIn(0f, leftMax)
                t = (t + dy).coerceIn(0f, topMax)
            }
            CropHandle.Top -> t = (t + dy).coerceIn(0f, topMax)
            CropHandle.TopRight -> {
                r = (r + dx).coerceIn(rightMin, 1f)
                t = (t + dy).coerceIn(0f, topMax)
            }
            CropHandle.Right -> r = (r + dx).coerceIn(rightMin, 1f)
            CropHandle.BottomRight -> {
                r = (r + dx).coerceIn(rightMin, 1f)
                b = (b + dy).coerceIn(bottomMin, 1f)
            }
            CropHandle.Bottom -> b = (b + dy).coerceIn(bottomMin, 1f)
            CropHandle.BottomLeft -> {
                l = (l + dx).coerceIn(0f, leftMax)
                b = (b + dy).coerceIn(bottomMin, 1f)
            }
            CropHandle.Left -> l = (l + dx).coerceIn(0f, leftMax)
            CropHandle.Move -> {
                // Moving changes both edges by the same amount, so the crop keeps its size and
                // simply stops when it reaches a page edge.
                val w = rect.width
                val h = rect.height
                l = (rect.left + dx).coerceIn(0f, (1f - w).coerceAtLeast(0f))
                t = (rect.top + dy).coerceIn(0f, (1f - h).coerceAtLeast(0f))
                r = l + w
                b = t + h
            }
        }
        return CropRect(l, t, r, b).clamp()
    }

    /**
     * The handle under (or close enough to) [x], [y], in displayed page fractions. Corners win
     * over edges so they remain easy to grab on a small crop; a touch inside the rectangle moves it.
     */
    fun hitTest(x: Float, y: Float, tolerance: Float): CropHandle? {
        val rect = clamp()
        val t = tolerance.coerceAtLeast(0f)
        val middleX = (rect.left + rect.right) / 2f
        val middleY = (rect.top + rect.bottom) / 2f

        fun near(px: Float, py: Float): Boolean = abs(x - px) <= t && abs(y - py) <= t

        return when {
            near(rect.left, rect.top) -> CropHandle.TopLeft
            near(rect.right, rect.top) -> CropHandle.TopRight
            near(rect.left, rect.bottom) -> CropHandle.BottomLeft
            near(rect.right, rect.bottom) -> CropHandle.BottomRight
            near(middleX, rect.top) -> CropHandle.Top
            near(middleX, rect.bottom) -> CropHandle.Bottom
            near(rect.left, middleY) -> CropHandle.Left
            near(rect.right, middleY) -> CropHandle.Right
            x >= rect.left && x <= rect.right && y >= rect.top && y <= rect.bottom -> CropHandle.Move
            else -> null
        }
    }

    /**
     * Maps this displayed rectangle into the page's unrotated, top-down space. PDF pages may
     * carry /Rotate 90, 180 or 270; the preview is drawn in the rotated orientation, but a crop
     * box is always stored against the unrotated page.
     */
    fun toUnrotated(rotation: Int): CropRect = mapRect(rotation, inverse = false)

    /** The inverse of [toUnrotated], useful for drawing an existing crop back on screen. */
    fun toVisual(rotation: Int): CropRect = mapRect(rotation, inverse = true)

    private fun mapRect(rotation: Int, inverse: Boolean): CropRect {
        val deg = normalise(rotation)
        val (x0, y0) = mapPoint(deg, left, top, inverse)
        val (x1, y1) = mapPoint(deg, right, bottom, inverse)
        return CropRect(min(x0, x1), min(y0, y1), max(x0, x1), max(y0, y1)).clamp()
    }

    private fun mapPoint(rotation: Int, u: Float, v: Float, inverse: Boolean): Pair<Float, Float> = when {
        !inverse -> when (rotation) {
            90 -> v to (1f - u)
            180 -> (1f - u) to (1f - v)
            270 -> (1f - v) to u
            else -> u to v
        }
        else -> when (rotation) {
            90 -> (1f - v) to u
            180 -> (1f - u) to (1f - v)
            270 -> v to (1f - u)
            else -> u to v
        }
    }

    companion object {
        /** Minimum usable width and height, as a fraction of the displayed page. */
        const val DEFAULT_MIN_FRACTION = 0.02f

        private fun normalise(rotation: Int): Int {
            val wrapped = ((rotation % 360) + 360) % 360
            return (wrapped / 90) * 90
        }
    }
}
