package aktarjabed.com.jaascanner.pdf

import aktarjabed.com.jaascanner.core.PageBox
import aktarjabed.com.jaascanner.core.PdfCoordinateMapper
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure geometry and text formatting for selecting words directly in the PDF viewer.
 * All coordinates are normalized fractions (0..1) of the page as displayed: u right, v down.
 */
object TextSelection {

    private const val SAME_LINE_TOLERANCE_FACTOR = 0.6f
    private const val MIN_LINE_HEIGHT_FRAC = 0.005f

    /** Index of the word under ([u], [v]), or the nearest word within [tolerance], or null. */
    fun wordIndexAt(words: List<TextWord>, u: Float, v: Float, tolerance: Float = 0.02f): Int? {
        if (words.isEmpty() || !u.isFinite() || !v.isFinite()) return null
        val direct = words.indexOfFirst { u in it.u0..it.u1 && v in it.v0..it.v1 }
        if (direct >= 0) return direct
        val maxDistSq = tolerance * tolerance
        var bestIndex: Int? = null
        var bestDistSq = Float.POSITIVE_INFINITY
        for (index in words.indices) {
            val word = words[index]
            val dx = maxOf(word.u0 - u, 0f, u - word.u1)
            val dy = maxOf(word.v0 - v, 0f, v - word.v1)
            val distSq = dx * dx + dy * dy
            if (distSq <= maxDistSq && distSq < bestDistSq) {
                bestDistSq = distSq
                bestIndex = index
            }
        }
        return bestIndex
    }

    /** Inclusive word index range between [anchorIndex] and [targetIndex], or null if invalid. */
    fun rangeBetween(words: List<TextWord>, anchorIndex: Int, targetIndex: Int): IntRange? {
        if (anchorIndex !in words.indices || targetIndex !in words.indices) return null
        return min(anchorIndex, targetIndex)..max(anchorIndex, targetIndex)
    }

    /** Groups selected words in [range] into consecutive same-line runs in reading order. */
    fun lineGroups(words: List<TextWord>, range: IntRange): List<List<TextWord>> {
        if (words.isEmpty() || range.isEmpty()) return emptyList()
        val start = range.first.coerceAtLeast(0)
        val end = range.last.coerceAtMost(words.lastIndex)
        if (start > end) return emptyList()

        val groups = ArrayList<MutableList<TextWord>>()
        var current = mutableListOf(words[start])
        for (i in (start + 1)..end) {
            val prev = current.last()
            val next = words[i]
            if (isSameVisualLine(prev, next)) {
                current.add(next)
            } else {
                groups.add(current)
                current = mutableListOf(next)
            }
        }
        groups.add(current)
        return groups
    }

    /** Formats the selected words with spaces within lines and newlines between lines. */
    fun joinedText(words: List<TextWord>, range: IntRange): String {
        val groups = lineGroups(words, range)
        if (groups.isEmpty()) return ""
        return groups.joinToString("\n") { line ->
            val sb = StringBuilder()
            for (word in line) {
                val part = word.text
                if (part.isEmpty()) continue
                if (sb.isNotEmpty() && !sb.last().isWhitespace() && !part.first().isWhitespace()) {
                    sb.append(' ')
                }
                sb.append(part)
            }
            sb.toString().trim()
        }.trim()
    }

    /** One bounding highlight rectangle per visual line covered by [range]. */
    fun lineBoxes(words: List<TextWord>, range: IntRange): List<MarkBox> =
        lineGroups(words, range).map { line ->
            val u0 = line.minOf { it.u0 }.coerceIn(0f, 1f)
            val v0 = line.minOf { it.v0 }.coerceIn(0f, 1f)
            val u1 = line.maxOf { it.u1 }.coerceIn(0f, 1f)
            val v1 = line.maxOf { it.v1 }.coerceIn(0f, 1f)
            MarkBox(min(u0, u1), min(v0, v1), max(u0, u1), max(v0, v1))
        }

    /**
     * Converts a displayed-space [line] box into PDF quadPoints `[tlX, tlY, trX, trY, blX, blY, brX, brY]`
     * as expected by PDF text-markup annotations across any page /Rotate.
     */
    fun quadPoints(box: PageBox, rotation: Int, line: MarkBox): FloatArray {
        val tl = PdfCoordinateMapper.point(box, rotation, line.u0, line.v0)
        val tr = PdfCoordinateMapper.point(box, rotation, line.u1, line.v0)
        val bl = PdfCoordinateMapper.point(box, rotation, line.u0, line.v1)
        val br = PdfCoordinateMapper.point(box, rotation, line.u1, line.v1)
        return floatArrayOf(tl.x, tl.y, tr.x, tr.y, bl.x, bl.y, br.x, br.y)
    }

    /** Bounding box `[x, y, width, height]` in PDF space enclosing all [quads], or null if empty. */
    fun boundingRect(quads: List<FloatArray>): FloatArray? {
        if (quads.isEmpty()) return null
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (q in quads) {
            var i = 0
            while (i + 1 < q.size) {
                val x = q[i]
                val y = q[i + 1]
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                i += 2
            }
        }
        if (!minX.isFinite() || !minY.isFinite()) return null
        return floatArrayOf(minX, minY, (maxX - minX).coerceAtLeast(1f), (maxY - minY).coerceAtLeast(1f))
    }

    private fun isSameVisualLine(prev: TextWord, next: TextWord): Boolean {
        val height = max(prev.v1 - prev.v0, next.v1 - next.v0).coerceAtLeast(MIN_LINE_HEIGHT_FRAC)
        if (abs(next.baselineV - prev.baselineV) > height * SAME_LINE_TOLERANCE_FACTOR) return false
        val backStepAllowance = (prev.u1 - prev.u0).coerceAtLeast(0.01f) * 0.25f
        return next.u0 >= prev.u0 - backStepAllowance
    }
}
