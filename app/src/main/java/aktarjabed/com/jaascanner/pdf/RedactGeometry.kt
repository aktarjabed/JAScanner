package aktarjabed.com.jaascanner.pdf

/**
 * Turns a dragged rectangle (or a tap) into a redaction box. A box smaller than [MIN_SIZE] on
 * either axis is treated as a stray tap and rejected, so a user cannot accidentally bake a
 * one-pixel redaction into a page (which would also cost a full page rasterisation).
 */
object RedactGeometry {

    /** Smallest redaction side, as a fraction of the page width (and, separately, height). */
    const val MIN_SIZE = 0.01f

    fun of(a: NormPoint, b: NormPoint): RedactMark? {
        val u0 = minOf(a.u, b.u).coerceIn(0f, 1f)
        val u1 = maxOf(a.u, b.u).coerceIn(0f, 1f)
        val v0 = minOf(a.v, b.v).coerceIn(0f, 1f)
        val v1 = maxOf(a.v, b.v).coerceIn(0f, 1f)
        if (u1 - u0 < MIN_SIZE || v1 - v0 < MIN_SIZE) return null
        return RedactMark(u0, v0, u1, v1)
    }
}
