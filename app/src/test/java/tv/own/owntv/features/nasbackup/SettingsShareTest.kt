package tv.own.owntv.features.nasbackup

import androidx.datastore.preferences.core.Preferences
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.database.entity.SourceEntity
import tv.own.owntv.core.model.SourceType

class SettingsShareTest {
    /** One device: what its settings say and when each was changed, sharing through [file] like the NAS does. */
    private class Device(vararg start: Pair<String, String>, how: SettingsStart, at: Long, val touch: Boolean = false) {
        val here = start.toMap().toMutableMap()
        var noted = here.mapValues { Noted(it.value, if (how == SettingsStart.GIVE) at else 0L) }
        fun file(now: Long): Map<String, Noted> { noted = note(here, noted, now); return noted.filterKeys { it in here } }
        fun merge(from: Device, now: Long): Set<String> {
            val theirs = from.file(now)
            noted = note(here, noted, now)
            val take = newer(theirs.mapValues { it.value.at }, noted, from.touch == touch)
            take.forEach { here[it] = theirs.getValue(it).says }
            noted = noted + take.associateWith { theirs.getValue(it) }
            return take
        }
    }

    private val playlist = SharedSettings.PLAYLIST

    @Test fun allPlaylistsReachesTheOtherDevice() {
        val a = Device(playlist to "one", how = SettingsStart.GIVE, at = 10)
        val b = Device(playlist to "one", how = SettingsStart.TAKE, at = 20)
        b.merge(a, 30)
        a.here[playlist] = SharedSettings.ALL_PLAYLISTS
        b.merge(a, 40)
        assertEquals(SharedSettings.ALL_PLAYLISTS, b.here[playlist])
        // And back again, without the two answering each other for ever.
        assertEquals(emptySet<String>(), a.merge(b, 50))
        b.here[playlist] = "one"
        a.merge(b, 60)
        assertEquals("one", a.here[playlist])
        assertEquals(emptySet<String>(), b.merge(a, 70))
    }

    @Test fun joiningNeverReplacesWhatTheOthersHave() {
        val a = Device("accent_color" to "BLUE", how = SettingsStart.GIVE, at = 10)
        val b = Device("accent_color" to "RED", "resume_mode" to "ASK", how = SettingsStart.TAKE, at = 20)
        assertEquals(emptySet<String>(), a.merge(b, 30))
        b.merge(a, 30)
        assertEquals("BLUE", b.here["accent_color"])
        assertEquals("ASK", b.here["resume_mode"])
    }

    @Test fun twoSettingsChangedOnTwoDevicesBothStay() {
        val a = Device("accent_color" to "BLUE", "resume_mode" to "ASK", how = SettingsStart.GIVE, at = 10)
        val b = Device("accent_color" to "BLUE", "resume_mode" to "ASK", how = SettingsStart.TAKE, at = 10)
        b.merge(a, 20)
        a.here["accent_color"] = "RED"
        b.here["resume_mode"] = "ALWAYS"
        a.merge(b, 30)
        b.merge(a, 40)
        for (d in listOf(a, b)) assertEquals(mapOf("accent_color" to "RED", "resume_mode" to "ALWAYS"), d.here.toMap())
    }

    @Test fun layoutStaysBetweenDevicesOfOneKind() {
        val tv = Device("live_layout" to "STAGE", "accent_color" to "RED", how = SettingsStart.GIVE, at = 10)
        val box = Device("live_layout" to "SEPARATE", how = SettingsStart.TAKE, at = 10)
        val phone = Device("live_layout" to "SEPARATE", how = SettingsStart.TAKE, at = 10, touch = true)
        assertEquals(setOf("live_layout", "accent_color"), box.merge(tv, 20))
        assertEquals(setOf("accent_color"), phone.merge(tv, 20))
    }

    @Test fun whatFitsOneBoxNeverTravelsWhateverAFileSays() {
        for (name in listOf("hw_decoding", "live_engine", "vod_engine", "auto_frame_rate", "surround_mode", "ui_zoom_percent", "font_size_percent",
            "panel_w_live_cat", "proxy_host", "download_root", "bg_image_path", "direct_tune", "max_video_height"))
            assertFalse(name, SharedSettings.travels(name, sameKindOfDevice = true))
    }

    /** A name core does not have would silently never travel. */
    @Test fun everySharedNameIsASettingOfCore() {
        val keys = Class.forName("tv.own.owntv.core.settings.SettingsRepository\$Keys")
        val one = keys.getDeclaredField("INSTANCE").apply { isAccessible = true }.get(null)
        val names = keys.declaredFields.filter { Preferences.Key::class.java.isAssignableFrom(it.type) }
            .map { it.isAccessible = true; (it.get(one) as Preferences.Key<*>).name }.toSet()
        assertTrue(names.size > 100)
        val menus = SharedSettings.sameKind.filter { it.startsWith("settings_menu_") }.toSet()
        assertEquals(emptySet<String>(), SharedSettings.everywhere + SharedSettings.sameKind - menus - names)
        assertEquals(emptySet<String>(), SharedSettings.everywhere intersect SharedSettings.sameKind)
    }

    @Test fun aPlaylistIsKnownByItsAddressAndNotItsNumber() {
        val here = SourceEntity(id = 1, name = "A", type = SourceType.XTREAM, url = "http://host", username = "u")
        assertEquals(playlistMark(here), playlistMark(here.copy(id = 7, name = "B", password = "new")))
        assertNotEquals(playlistMark(here), playlistMark(here.copy(username = "v")))
    }

    @Test fun sportsLeavePlaylistNumbersAndCountsBehind() {
        fun blob(team: String, source: Int) = JSONObject().put("teams", JSONArray().put(team)).put("sources", JSONArray().put(source)).put("played", JSONObject().put("t", source))
        val shared = sportsToShare(blob("x", 1))
        assertFalse(shared.has("sources") || shared.has("played"))
        val kept = sportsToKeep(shared, blob("y", 2))
        assertEquals("x", kept.getJSONArray("teams").getString(0))
        assertEquals(2, kept.getJSONArray("sources").getInt(0))
    }
}
