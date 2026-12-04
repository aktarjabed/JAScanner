package aktarjabed.com.jaascanner.pdf

/**
 * Changes that apply to an already placed mark. Kept separate from [MarkGeometry] because none of
 * it depends on the page, so it is unit-tested as plain arithmetic.
 */
object MarkStyle {

    /** Whether a colour makes sense for this kind of mark. */
    fun supportsColor(mark: Mark): Boolean = when (mark) {
        is StrokeMark, is FillRectMark, is TextEditMark -> true
        is RedactMark, is StampMark, is NoteMark -> false
    }

    /**
     * Returns [mark] painted in [colorArgb]. Marks that have no colour of their own are returned
     * unchanged, so callers can offer the action for any selection without a type check first.
     * Text edits keep their detected background: only the letters change colour.
     */
    fun recolour(mark: Mark, colorArgb: Int): Mark = when (mark) {
        is StrokeMark -> mark.copy(colorArgb = colorArgb)
        is FillRectMark -> mark.copy(colorArgb = colorArgb)
        is TextEditMark -> TextEditMark(
            word = mark.word,
            newText = mark.newText,
            textArgb = colorArgb,
            backgroundArgb = mark.backgroundArgb,
            face = mark.face,
            sourceWord = mark.sourceWord,
            layoutChanged = mark.layoutChanged,
        )
        is RedactMark, is StampMark, is NoteMark -> mark
    }
}
