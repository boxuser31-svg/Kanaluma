package tv.own.owntv.features.epg

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.own.owntv.core.database.entity.ChannelEntity

class GuideFallbackTest {
    private fun need(chosen: String?, found: String?, own: String?, full: Set<String> = emptySet(), synced: Boolean = false, newOrder: Boolean = false) =
        guideNeed(chosen, found?.let { FoundGuide(it, 0L) }, own, full::contains, { synced }, newOrder)

    @Test fun aChannelWithItsOwnGuideIsLeftAlone() = assertEquals(GuideNeed.NONE, need(null, null, "own", setOf("own")))
    @Test fun oneWithoutAnyGuideIsLookedUp() {
        assertEquals(GuideNeed.SEARCH, need(null, null, null))
        assertEquals(GuideNeed.SEARCH, need(null, null, "own"))
    }
    @Test fun aGuideTheUserPickedIsNeverReplacedEvenWhenEmpty() {
        assertEquals(GuideNeed.NONE, need("mine", null, null, synced = true, newOrder = true))
        assertEquals(GuideNeed.NONE, need("mine", "given", null, synced = true))
    }
    @Test fun anEmptyOneIsReplacedOnlyAfterItsSourceSynced() {
        assertEquals(GuideNeed.WAIT, need("given", "given", null))
        assertEquals(GuideNeed.SEARCH, need("given", "given", null, synced = true))
    }
    @Test fun aWorkingOneIsLookedUpAgainOnlyForANewOrder() {
        assertEquals(GuideNeed.NONE, need("given", "given", null, setOf("given"), synced = true))
        assertEquals(GuideNeed.SEARCH, need("given", "given", null, setOf("given"), newOrder = true))
    }
    @Test fun theChannelsOwnGuideComesBack() = assertEquals(GuideNeed.OWN_IS_BACK, need("given", "given", "own", setOf("own", "given")))

    private fun channel(id: String, own: String?, name: String, source: Long = 1) =
        ChannelEntity(sourceId = source, name = name, streamUrl = "http://example.com/$id", epgChannelId = own, remoteId = id)

    @Test fun aFindMustNotReachAnotherPlaylistsChannelWithTheSameNumber() {
        val found = mapOf("1:7" to "x")
        val news = channel("7", null, "News")
        assertEquals(emptyMap<String, String>(), safeFinds(found, listOf(news, channel("7", null, "Sport", source = 2)), emptyMap(), emptySet()))
        assertEquals(emptyMap<String, String>(), safeFinds(found, listOf(news, channel("7", "own", "News", source = 2)), emptyMap(), setOf("own")))
        assertEquals(found, safeFinds(found, listOf(news, channel("7", null, "News", source = 2)), emptyMap(), emptySet()))
        assertEquals(found, safeFinds(found, listOf(news, channel("7", "own", "Sport", source = 2)), mapOf("2:7" to "own"), setOf("own")))
    }
}
