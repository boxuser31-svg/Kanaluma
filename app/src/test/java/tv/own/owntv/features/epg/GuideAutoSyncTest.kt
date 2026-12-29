package tv.own.owntv.features.epg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.own.owntv.core.epg.EpgSource
import tv.own.owntv.core.settings.EpgAutoRefresh
import tv.own.owntv.core.settings.EpgRefresh

class GuideAutoSyncTest {
    private val guide = EpgSource(id = -1, name = "Mine", url = "https://example.com/guide.xml.gz")
    private val bigUs = EpgSource(id = -2, name = "US", url = "https://www.open-epg.com/files/unitedstates.xml.gz")

    @Test
    fun `a guide with no choice refreshes daily, the large US one waits`() {
        assertEquals(DAILY, refreshToStore(guide, null, upgrade = false))
        assertEquals(EpgRefresh.OFF, refreshToStore(bigUs, null, upgrade = false))
    }

    @Test
    fun `an old off is turned on once, a later off is kept`() {
        assertEquals(DAILY, refreshToStore(guide, EpgRefresh.OFF, upgrade = true))
        assertNull(refreshToStore(guide, EpgRefresh.OFF, upgrade = false))
    }

    @Test
    fun `any other choice is never changed`() {
        assertNull(refreshToStore(guide, EpgRefresh(EpgAutoRefresh.HOURS_6), upgrade = true))
        assertNull(refreshToStore(bigUs, DAILY, upgrade = true))
    }
}
