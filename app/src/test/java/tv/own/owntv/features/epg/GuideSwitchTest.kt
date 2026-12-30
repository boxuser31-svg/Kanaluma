package tv.own.owntv.features.epg

import org.junit.Assert.assertEquals
import org.junit.Test

class GuideSwitchTest {
    private fun choice(id: String) = GuideChoice(id, id, emptyList(), null)
    private val choices = listOf(choice("a"), choice("b"), choice("c"))

    @Test fun theGuideInUseComesFirstAndTheRestKeepTheirOrder() =
        assertEquals(listOf("c", "a", "b"), currentFirst(choices, "C").map { it.epgChannelId })

    @Test fun withoutOneInUseTheBestNameMatchStaysFirst() =
        assertEquals(listOf("a", "b", "c"), currentFirst(choices, null).map { it.epgChannelId })
}
