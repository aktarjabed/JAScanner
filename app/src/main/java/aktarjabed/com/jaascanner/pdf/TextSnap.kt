package aktarjabed.com.jaascanner.pdf

import kotlin.math.max

/**
 * Builds marks that sit exactly on a word of the page's real text, using the word box that
 * [PdfTextRuns] already works out. The marks are ordinary fills and strokes when saved, so they
 * still show in any PDF reader, but their geometry follows the text rather than the finger.
 *
 * [aspect] is page height divided by page width: [TextWord.fontSizeFrac] is a fraction of the
 * width, while v coordinates are fractions of the height.
 */
object TextSnap {

    /** Highlight fills are translucent so the word stays readable underneath. */
    const val HIGHLIGHT_ALPHA = 0.38f

    /** A text highlight exactly covers the word's box. */
    fun highlight(word: TextWord, colorArgb: Int): FillRectMark =
        FillRectMark(word.u0, word.v0, word.u1, word.v1, colorArgb, HIGHLIGHT_ALPHA)

    /** A line just under the word's baseline. */
    fun underline(word: TextWord, colorArgb: Int, aspect: Float): FillRectMark {
        val thickness = thickness(word, aspect)
        val top = (word.baselineV + thickness * 0.5f).coerceIn(0f, 1f)
        return FillRectMark(word.u0, top, word.u1, (top + thickness).coerceIn(0f, 1f), colorArgb)
    }

    /** A line through the middle of the letters, between the ascent top and the baseline. */
    fun strikeout(word: TextWord, colorArgb: Int, aspect: Float): FillRectMark {
        val thickness = thickness(word, aspect)
        val middle = ((word.v0 + word.baselineV) / 2f).coerceIn(0f, 1f)
        val top = (middle - thickness / 2f).coerceIn(0f, 1f)
        return FillRectMark(word.u0, top, word.u1, (top + thickness).coerceIn(0f, 1f), colorArgb)
    }

    /** Line thickness as a fraction of the page height, scaled to the word's font size. */
    fun thickness(word: TextWord, aspect: Float): Float {
        val safeAspect = if (aspect.isFinite() && aspect > 0f) aspect else 1f
        val asHeightFraction = word.fontSizeFrac / safeAspect
        return max(0.0015f, asHeightFraction * 0.075f)
    }
}
