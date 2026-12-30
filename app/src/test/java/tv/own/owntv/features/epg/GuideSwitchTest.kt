package tv.own.owntv.features.epg

import org.junit.Assert.assertEquals
import org.junit.Test

class GuideSwitchTest {
    private fun choice(id: String, feed: String?) = GuideChoice(id, id, feed)

    @Test fun everySourceIsShownWithItsBestAndTheBestSourceFirst() = assertEquals(
        listOf("a", "b", "d", "e"),
        perSource(listOf(choice("a", "UK"), choice("b", "UK"), choice("c", "UK"), choice("d", "US"), choice("e", null)), 2).map { it.epgChannelId },
    )
}
