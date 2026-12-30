package tv.own.owntv.features.epg

import org.junit.Assert.assertEquals
import org.junit.Test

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
}
