package tv.own.owntv.features.nasbackup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NasUpdateRulesTest {
    private fun app(code: Int, version: String, abi: String = "arm") = NasApp(appName(abi, code, version), abi, code, version, null)

    @Test
    fun `a name reads back as its version`() {
        assertEquals(NasApp("KanalumaApp_arm_604000_6.0.4.apk", "arm", 604000, "6.0.4", 9L), parseAppName(appName("arm", 604000, "6.0.4"), 9L))
    }

    @Test
    fun `files with any other name are never touched`() {
        listOf("Kanaluma-6.0.3.apk", "KanalumaApp_arm_604000_6.0.4.apk.part", "KanalumaApp_mips_604000_6.0.4.apk", "KanalumaApp_arm_x_6.0.4.apk", "Kanaluma_box-ab12_20261229-101500.own")
            .forEach { assertNull(it, parseAppName(it)) }
        // The backups in the same folder are not taken for the app, nor the app for a backup.
        assertNull(parseBackupName(appName("arm", 604000, "6.0.4")))
        assertNull(parseSyncName(appName("arm", 604000, "6.0.4")))
    }

    @Test
    fun `the newest version for this processor is offered`() {
        val files = listOf(app(604000, "6.0.4"), app(605000, "6.0.5"), app(606000, "6.0.6", "x86"))
        assertEquals("6.0.5", newerApp(files, "arm", 603000, null)?.version)
        assertNull(newerApp(files, "arm", 605000, null))
        assertNull(newerApp(files, "arm", 610000, null))
    }

    @Test
    fun `the version the user went back from is not offered again`() {
        val files = listOf(app(604000, "6.0.4"))
        assertNull(newerApp(files, "arm", 603000, "6.0.4"))
        assertEquals("6.0.5", newerApp(files + app(605000, "6.0.5"), "arm", 604005, "6.0.4")?.version)
    }

    @Test
    fun `test builds and versions gone back to are neither passed on nor taken`() {
        assertTrue(shareable(603000, debug = false))
        assertFalse(shareable(603000, debug = true))
        assertFalse(shareable(9_999_999, debug = false))
        assertFalse(shareable(604005, debug = false))
        assertNull(newerApp(listOf(app(9_999_999, "99.99.99"), app(604005, "6.0.3")), "arm", 603000, null))
    }

    @Test
    fun `this version is put there once and only older ones are removed`() {
        val files = listOf(app(602000, "6.0.2"), app(603000, "6.0.3"), app(602000, "6.0.2", "x86"))
        assertTrue(appMissing(files, "arm", 604000))
        assertFalse(appMissing(files, "arm", 603000))
        assertTrue(appMissing(files, "x86", 603000))
        assertEquals(listOf("KanalumaApp_arm_602000_6.0.2.apk"), olderApps(files, "arm", 603000).map { it.name })
    }
}
