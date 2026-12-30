package tv.own.owntv.features.customize

import org.junit.Assert.assertEquals
import org.junit.Test

class GroupsMatchingTest {
    private fun group(name: String, playlist: String? = null) = CustomizeCatRow(name, 1, name, name, hidden = false, renamed = false, providerName = playlist)
    private val groups = listOf(group("UK Sport", "Home"), group("US News", "Home"), group("Films", "Sport box"))

    @Test fun nothingTypedMeansEveryGroup() = assertEquals(groups, groupsMatching(groups, "  "))

    @Test fun theNameOrThePlaylistCounts() =
        assertEquals(listOf("UK Sport", "Films"), groupsMatching(groups, " sport").map { it.displayName })
}
