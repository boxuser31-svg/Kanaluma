package tv.own.owntv.features.nasbackup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.own.owntv.core.customize.SectionCustomizations

class NasSyncTest {
    private val group = syncGroup("Roli")
    private fun file(device: String, at: Long, g: String = group) = parseSyncName(syncName(device, g, at))!!

    @Test fun aNameReadsBack() {
        val f = file("BRAVIA_4K-ab12", 1_798_000_000_000L)
        assertEquals("BRAVIA_4K-ab12", f.device)
        assertEquals(group, f.group)
        assertEquals(1_798_000_000_000L, f.at)
    }

    @Test fun backupsAndSyncFilesAreNeverMistakenForEachOther() {
        assertNull(parseSyncName(backupName("box-ab12", 0L)))
        assertNull(parseBackupName(syncName("box-ab12", group, 0L)))
        assertNull(parseSyncName("holiday.jpg"))
    }

    @Test fun profilesMeetByNameWhateverItsCase() {
        assertEquals(syncGroup("Roli"), syncGroup(" roli "))
        assertNotEquals(syncGroup("Roli"), syncGroup("Kids"))
    }

    @Test fun onlyTheNewestOfEachOtherDeviceIsMergedOnce() {
        val old = file("tv", 1_000_000L)
        val new = file("tv", 9_000_000L)
        val files = listOf(new, old, file("me", 9_000_000L), file("phone", 5_000_000L), file("kidsbox", 5_000_000L, syncGroup("Kids")))
        assertEquals(listOf("phone", "tv"), toMerge(files, "me", group) { null }.map { it.device })
        assertEquals(listOf("phone"), toMerge(files, "me", group) { d -> new.name.takeIf { d == "tv" } }.map { it.device })
    }

    @Test fun aChangeCountsFromWhenItWasMadeHere() {
        assertEquals(50L, changedAt("b", "a", 10L, joining = false, now = 50L))
        assertEquals(10L, changedAt("a", "a", 10L, joining = false, now = 50L))
    }

    @Test fun aDeviceThatJoinsTakesWhatIsThereAndTheFirstOneGivesIt() {
        assertEquals(0L, changedAt("a", null, 0L, joining = true, now = 50L))
        assertEquals(50L, changedAt("a", null, 0L, joining = false, now = 50L))
    }

    @Test fun whatWasHiddenBeforeJoiningStaysHidden() {
        val here = SectionCustomizations(hiddenCategories = setOf("1:10", "1:11"), hiddenItems = mapOf("1:5" to "Shop"))
        val theirs = SectionCustomizations(hiddenCategories = setOf("1:12"), categoryNames = mapOf("1:12" to "News"), epgMatches = mapOf("1:7" to "bbc"))
        val merged = theirs.keepingHidden(here)
        assertEquals(setOf("1:10", "1:11", "1:12"), merged.hiddenCategories)
        assertEquals(mapOf("1:5" to "Shop"), merged.hiddenItems)
        assertEquals(theirs.categoryNames, merged.categoryNames)
        assertEquals(theirs.epgMatches, merged.epgMatches)
        assertEquals(merged, merged.keepingHidden(here))
    }
}
