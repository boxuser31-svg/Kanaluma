package tv.own.owntv.features.epg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RulerTimesTest {
    private val slot = 30 * 60_000L
    private val start = 1_000 * slot
    private val end = start + 480 * slot

    @Test
    fun `only the times in view and one on each side are laid out`() {
        val times = rulerTimes(start, end, now = 0, firstShown = 100, shown = 8)
        assertEquals(start + 99 * slot, times.first())
        assertEquals(start + 109 * slot, times.last())
        assertEquals(11, times.size)
    }

    @Test
    fun `both ends of the guide stay inside it`() {
        assertEquals(start, rulerTimes(start, end, now = 0, firstShown = 0, shown = 8).first())
        assertTrue(rulerTimes(start, end, now = 0, firstShown = 475, shown = 8).all { it < end })
    }

    @Test
    fun `the time next to the now chip is left out`() {
        val now = start + 102 * slot + 5 * 60_000L
        assertTrue(start + 102 * slot !in rulerTimes(start, end, now, firstShown = 100, shown = 8))
    }
}
