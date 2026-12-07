package aktarjabed.com.jaascanner.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RedactGeometryTest {

    @Test
    fun `a backwards drag is normalised`() {
        val mark = RedactGeometry.of(NormPoint(0.8f, 0.7f), NormPoint(0.2f, 0.3f))!!
        assertEquals(0.2f, mark.u0, 0.0001f)
        assertEquals(0.3f, mark.v0, 0.0001f)
        assertEquals(0.8f, mark.u1, 0.0001f)
        assertEquals(0.7f, mark.v1, 0.0001f)
    }

    @Test
    fun `a stray tap is rejected`() {
        assertNull(RedactGeometry.of(NormPoint(0.5f, 0.5f), NormPoint(0.505f, 0.9f)))
        assertNull(RedactGeometry.of(NormPoint(0.5f, 0.5f), NormPoint(0.9f, 0.505f)))
    }

    @Test
    fun `drag beyond the page is clamped`() {
        val mark = RedactGeometry.of(NormPoint(-0.4f, -0.2f), NormPoint(1.4f, 1.2f))!!
        assertEquals(0f, mark.u0, 0f)
        assertEquals(0f, mark.v0, 0f)
        assertEquals(1f, mark.u1, 0f)
        assertEquals(1f, mark.v1, 0f)
    }
}
