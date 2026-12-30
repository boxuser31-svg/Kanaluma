package tv.own.owntv.features.epg

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.own.owntv.core.customize.SectionCustomizations
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.live.LiveKey

/** Which channels the guide lists once groups are turned off. */
class GuideHiddenGroupsTest {
    private fun channel(id: Long, group: Long?) = ChannelEntity(id = id, sourceId = 1, categoryId = group, name = "C$id", streamUrl = "u", remoteId = "$id")
    private val rows = listOf(channel(1, 10), channel(2, 20), channel(3, null), channel(4, 20))
    private fun ids(cust: SectionCustomizations, filter: LiveKey?) = visibleGuideRows(rows, cust, setOf(20L), filter).map { it.id }

    @Test fun `All channels leaves out the groups that are off and keeps channels without a group`() {
        assertEquals(listOf(1L, 3L), ids(SectionCustomizations(), null))
        assertEquals(listOf(1L, 3L), ids(SectionCustomizations(), LiveKey.All))
        assertEquals(listOf(1L, 3L), ids(SectionCustomizations(), LiveKey.Catchup))
    }

    @Test fun `Favourites keeps a channel whose group is off, but not a hidden channel`() {
        assertEquals(listOf(1L, 2L, 3L), ids(SectionCustomizations(hiddenItems = mapOf("1:4" to "C4")), LiveKey.Favorites))
    }
}
