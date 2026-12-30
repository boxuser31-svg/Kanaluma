package tv.own.owntv.features.nasbackup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NasBackupRulesTest {
    private val hour = 3_600_000L
    private val ready = NasBackupConfig(serverId = "nas", profiles = setOf(1L), hasPassword = true)

    @Test
    fun `a name reads back as its device and time`() {
        val at = 1_798_000_000_000L
        val file = parseBackupName(backupName("BRAVIA_4K-ab12", at), 10L)
        assertEquals("BRAVIA_4K-ab12", file?.device)
        assertEquals(at, file?.at)
    }

    @Test
    fun `a backup made under the old name is still found`() {
        assertEquals("box-ab12", parseBackupName("OwnTV_box-ab12_20261229-101500.own")?.device)
        assertTrue(backupName("box-ab12", 0L).startsWith("Kanaluma_"))
    }

    @Test
    fun `files with any other name are never touched`() {
        listOf("holiday.jpg", "owntv-backup.own", "OwnTV_.own", "OwnTV_box-ab12_yesterday.own", "OwnTV_box-ab12_20261229-101500.own.part")
            .forEach { assertNull(it, parseBackupName(it)) }
    }

    @Test
    fun `only this device's oldest backups are outdated`() {
        val mine = (1..5).map { NasBackupFile("m$it", "box", it * hour, null) }
        val other = (1..5).map { NasBackupFile("o$it", "phone", it * hour, null) }
        assertEquals(listOf("m2", "m1"), outdated(mine + other, "box", keep = 3).map { it.name })
    }

    @Test
    fun `a daily backup is due after a day, or when the clock went back`() {
        assertTrue(backupDue(ready.copy(lastAt = 0L), 100 * hour))
        assertFalse(backupDue(ready.copy(lastAt = 80 * hour), 100 * hour))
        assertTrue(backupDue(ready.copy(lastAt = 76 * hour), 100 * hour))
        assertTrue(backupDue(ready.copy(lastAt = 200 * hour), 100 * hour))
        assertFalse(backupDue(ready.copy(lastAt = 0L, daily = false), 100 * hour))
        assertFalse(backupDue(NasBackupConfig(), 100 * hour))
    }

    @Test
    fun `a name found later goes on the same row`() {
        val found = listOf(FoundNas("192.168.1.5", null), FoundNas("192.168.1.9", null))
        val named = merged(found, FoundNas("192.168.1.5", "DS423"))
        assertEquals(listOf("DS423", null), named.map { it.name })
        assertEquals(named, merged(named, FoundNas("192.168.1.5", null)))
    }

    @Test
    fun `the search asks the home network and not this device`() {
        val all = neighbours("192.168.1.20")
        assertEquals(253, all.size)
        assertFalse("192.168.1.20" in all)
        assertTrue(all.all { it.startsWith("192.168.1.") })
    }

    @Test
    fun `a shared folder becomes an address`() {
        assertEquals("smb://192.168.1.5/OwnTV", shareAddress("192.168.1.5", " \\OwnTV/ "))
        assertNull(shareAddress("192.168.1.5", " / "))
    }

    @Test
    fun `an smb address splits into share and folder`() {
        assertEquals(SmbAddress("192.168.1.10", "video", listOf("OwnTV"), false), smbAddress("smb://192.168.1.10/video/OwnTV"))
        assertEquals(SmbAddress("nas", "home", emptyList(), true), smbAddress("smb3://nas/home"))
    }
}
