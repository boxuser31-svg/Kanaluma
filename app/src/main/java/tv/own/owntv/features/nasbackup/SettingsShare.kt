package tv.own.owntv.features.nasbackup

import android.content.Context
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import tv.own.owntv.core.database.dao.SourceDao
import tv.own.owntv.core.database.entity.SourceEntity
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.core.settings.StartupMode
import tv.own.owntv.ui.components.TouchScreen
import tv.own.owntv.ui.theme.LookOptions
import tv.own.owntv.ui.theme.PageColour

/** What a device that starts sharing settings does with its own ones. */
enum class SettingsStart { GIVE, TAKE }

/**
 * The settings that travel, by core's own names. A list of what does and not of what does not: a new setting
 * stays on its device until somebody decides that it is the viewer's and not the box's.
 *
 * Left out on purpose: decoder, engines, frame rate, sound output, buffers and quality limits (they fit one box),
 * zoom, text and panel sizes (one screen), network, proxy and folders (one place), the app's language, the
 * background picture (the picture itself is not in the file), and `direct_tune`, which core reads as an older
 * setting's value when it arrives by itself.
 */
internal object SharedSettings {
    /** The same on a TV and on a phone. */
    val everywhere: Set<String> = setOf(
        // Colours and type
        "theme_mode", "accent_color", "accent_custom", "focus_highlight_color", "focus_highlight_width",
        "main_font_family", "popup_font_family", "brand_accent_triangle",
        "clock_time_color", "clock_date_color", "clock_weather_color",
        "weather_enabled", "weather_location", "weather_fahrenheit",
        // Lists and guide
        "sort_live", "sort_guide", "sort_movies", "sort_series", "guide_show_empty", "guide_days_to_keep",
        "epg_offset_minutes", "catchup_timezone", "catchup_offset_minutes", "reminder_mode", "reminder_lead_min",
        "live_show_all_rail", "live_show_catchup_rail", "guide_follows_live_category",
        "remember_last_live", "remember_last_movies", "remember_last_series",
        "remember_cat_live", "remember_cat_movies", "remember_cat_series",
        // Watching
        "resume_mode", "timeshift_resume_mode", "auto_play_next", "seek_step_sec", "live_rewind_step_sec", "default_zoom",
        "skip_intro", "skip_recap", "skip_credits", "skip_preview", "skip_button_show",
        "recording_pre_roll_minutes", "recording_post_roll_minutes",
        "pref_audio_lang", "pref_sub_lang", "sub_search_filter", "sub_search_langs",
        "sub_style_enabled", "sub_font", "sub_color", "sub_position", "sub_bg_opacity",
        // Details of films and series
        "metadata_enabled", "metadata_mode", "metadata_language", "metadata_server_url", "open_subtitles_server_url",
        "online_lyrics", "online_covers",
    )

    /** Layout, previews and buttons: from a TV to a TV and from a phone to a phone. */
    val sameKind: Set<String> = setOf(
        "live_layout", "live_view", "guide_view", "vod_layout", "vod_view_mode", "episode_view_mode",
        "nav_style", "nav_size", "nav_length", "nav_widen", "nav_hide_after_ms", "nav_menu_mode", "nav_menu_hidden",
        "glass_scope", "glass_alpha", "settings_quick_pinned",
        "live_preview", "live_preview_audio", "guide_preview", "guide_preview_on_ok", "live_preview_on_ok", "hero_preview",
        "player_hold_ok", "player_short_ok", "player_dpad_up_down", "player_swap_channel_keys", "type_channel_numbers",
        "live_left_right_rewinds", "ch_nav_enabled", "ch_nav_up_skip", "ch_nav_down_skip",
        "settings_menu_order_live", "settings_menu_order_movie", "settings_menu_order_series", "settings_menu_order_episode",
        "settings_menu_hidden_live", "settings_menu_hidden_movie", "settings_menu_hidden_series", "settings_menu_hidden_episode",
    )

    // This app's own, beside core's. A new one of LookOptions is added here, in [SettingsShare.own] and in applyOwn.
    const val PAGE_COLOUR = "look_page_colour"
    const val TOP_MENU = "look_top_menu"

    /** Which playlist is shown: [ALL_PLAYLISTS], or one by its address, as its number differs per device. */
    const val PLAYLIST = "show_playlist"
    const val ALL_PLAYLISTS = "ALL"

    // Of one profile
    const val START = "profile_start"
    const val AUDIO_LANGUAGE = "profile_audio_language"
    const val SUBTITLE_LANGUAGE = "profile_subtitle_language"
    const val SPORTS = "profile_sports"
    val ofProfile = setOf(START, AUDIO_LANGUAGE, SUBTITLE_LANGUAGE, SPORTS)

    private val known = everywhere + ofProfile + PAGE_COLOUR + PLAYLIST

    fun travels(name: String, sameKindOfDevice: Boolean): Boolean =
        name in known || (sameKindOfDevice && (name in sameKind || name == TOP_MENU))
}

/** A setting as it was last seen here ([says]) and when its user last changed it; 0 is never since sharing began. */
internal data class Noted(val says: String, val at: Long)

/** [seen] now, against what was [noted]: only what says something else has changed. A setting that is gone keeps its time. */
internal fun note(seen: Map<String, String>, noted: Map<String, Noted>, now: Long): Map<String, Noted> =
    noted + seen.mapValues { (name, says) ->
        val before = noted[name]
        when {
            before == null -> Noted(says, 0L)
            before.says != says -> Noted(says, now)
            else -> before
        }
    }

/** The names whose newer value is [theirs]; each setting goes by itself, so two devices can change two at once. */
internal fun newer(theirs: Map<String, Long>, mine: Map<String, Noted>, sameKindOfDevice: Boolean): Set<String> =
    theirs.filter { (name, at) -> SharedSettings.travels(name, sameKindOfDevice) && at > (mine[name]?.at ?: 0L) }.keys

/** The same on every device that has this playlist, and says nothing about the account. */
internal fun playlistMark(source: SourceEntity): String = sha(
    listOf(source.type.name, source.url.trim(), if (source.mac.isNullOrBlank()) source.username.orEmpty() else source.mac.orEmpty().filter(Char::isLetterOrDigit).uppercase())
        .joinToString("|"),
).take(16)

/** [theirs] without what only fits their device: playlists by number, and what is counted while watching. */
internal fun sportsToShare(blob: JSONObject): JSONObject = JSONObject(blob.toString()).apply { SPORTS_OWN.forEach(::remove) }

/** [theirs] with this device's own parts from [mine]. */
internal fun sportsToKeep(theirs: JSONObject, mine: JSONObject?): JSONObject =
    sportsToShare(theirs).apply { SPORTS_OWN.forEach { part -> mine?.opt(part)?.let { put(part, it) } } }

private val SPORTS_OWN = listOf("sources", "played")

/**
 * Settings kept the same on the devices that share them, beside what [NasSync] always carries. Off until the user
 * turns it on, on each device. Every setting has its own time, so the newest change of each one wins, and a device
 * that starts sharing says first whether its own settings go out or the others' come in.
 */
class SettingsShare(context: Context, private val settings: SettingsRepository, private val sources: SourceDao) {
    private val prefs = context.getSharedPreferences("nas_settings", Context.MODE_PRIVATE)

    val on: Boolean get() = prefs.getBoolean(ON, false)

    fun stop() = prefs.edit().clear().apply()

    /** [profiles]: the synced profiles here, each with the mark its files carry. */
    suspend fun start(how: SettingsStart, profiles: Map<Long, String>) {
        prefs.edit().clear().putBoolean(ON, true).apply()
        val at = if (how == SettingsStart.GIVE) System.currentTimeMillis() else 0L
        profiles.forEach { (profile, group) -> save(group, seen(profile).mapValues { Noted(plain(it.value), at) }) }
    }

    /** For this device's file, or null when settings are not shared here. */
    suspend fun export(profile: Long, group: String): JSONObject? {
        if (!on) return null
        val seen = seen(profile)
        val noted = update(seen, group)
        val values = JSONObject()
        seen.forEach { (name, value) -> values.put(name, JSONObject().put(VALUE, value).put(AT, noted.getValue(name).at)) }
        return JSONObject().put(TOUCH, TouchScreen.present).put(VALUES, values)
    }

    /** Takes over what was changed later on the device that wrote [block]. Everything here follows it at once. */
    suspend fun merge(block: JSONObject?, profile: Long, group: String) {
        val values = block?.optJSONObject(VALUES) ?: return
        if (!on) return
        val mine = update(seen(profile), group)
        val theirs = values.keys().asSequence().toList().mapNotNull { name -> values.optJSONObject(name)?.takeIf { it.has(VALUE) }?.let { name to it } }.toMap()
        val take = newer(theirs.mapValues { it.value.optLong(AT) }, mine, block.optBoolean(TOUCH) == TouchScreen.present)
        if (take.isEmpty()) return
        val core = JSONObject()
        val missed = HashSet<String>()
        for (name in take) {
            val value = theirs.getValue(name).get(VALUE)
            if (name in SharedSettings.everywhere || name in SharedSettings.sameKind) core.put(name, value)
            else if (!applyOwn(name, value, profile)) missed += name
        }
        if (core.length() > 0) settings.importSettings(core)
        // As it reads here now, since a value can be fitted to this device, and as of their time: not a change made here.
        val after = seen(profile)
        save(group, mine + (take - missed).associateWith { Noted(after[it]?.let(::plain) ?: mine[it]?.says.orEmpty(), theirs.getValue(it).optLong(AT)) })
    }

    private suspend fun update(seen: Map<String, Any>, group: String): Map<String, Noted> =
        note(seen.mapValues { plain(it.value) }, noted(group), System.currentTimeMillis()).also { save(group, it) }

    /** What the shared settings say here. One that was never set is not in it. */
    private suspend fun seen(profile: Long): Map<String, Any> {
        val out = HashMap<String, Any>()
        val core = settings.exportSettings()
        for (name in SharedSettings.everywhere + SharedSettings.sameKind) core.opt(name)?.let { out[name] = if (it is JSONArray) sorted(it) else it }
        out[SharedSettings.PAGE_COLOUR] = LookOptions.colour.name
        out[SharedSettings.TOP_MENU] = LookOptions.topMenu
        val shown = settings.defaultSourceId.first()
        val playlist = if (shown > 0) sources.getAllOnce().firstOrNull { it.id == shown } else null
        out[SharedSettings.PLAYLIST] = playlist?.let(::playlistMark) ?: SharedSettings.ALL_PLAYLISTS
        val id = profile.toString()
        // A channel to start on is a number of this device's; the other choices mean the same everywhere.
        settings.exportStartupModes().optString(id).takeIf { it.isNotEmpty() && it != StartupMode.SPECIFIC_CHANNEL.name }?.let { out[SharedSettings.START] = it }
        settings.exportPreferredLanguages().optJSONObject(id)?.let { languages ->
            if (languages.has("a")) out[SharedSettings.AUDIO_LANGUAGE] = languages.getString("a")
            if (languages.has("s")) out[SharedSettings.SUBTITLE_LANGUAGE] = languages.getString("s")
        }
        settings.exportSportsConfigs().optJSONObject(id)?.let { out[SharedSettings.SPORTS] = sportsToShare(it) }
        return out
    }

    /** False when it means nothing here, such as a playlist this device does not have. */
    private suspend fun applyOwn(name: String, value: Any, profile: Long): Boolean {
        val id = profile.toString()
        val only = setOf(profile)
        when (name) {
            SharedSettings.PAGE_COLOUR -> LookOptions.chooseColour(PageColour.entries.firstOrNull { it.name == value } ?: return false)
            SharedSettings.TOP_MENU -> LookOptions.useTopMenu(value as? Boolean ?: return false)
            SharedSettings.PLAYLIST -> {
                val shown = if (value == SharedSettings.ALL_PLAYLISTS) -1L else sources.getAllOnce().firstOrNull { playlistMark(it) == value }?.id ?: return false
                if (settings.defaultSourceId.first() != shown) settings.setDefaultSource(shown)
            }
            SharedSettings.START -> settings.importStartupModes(JSONObject().put(id, value), only)
            SharedSettings.AUDIO_LANGUAGE -> settings.importPreferredLanguages(JSONObject().put(id, JSONObject().put("a", value)), only)
            SharedSettings.SUBTITLE_LANGUAGE -> settings.importPreferredLanguages(JSONObject().put(id, JSONObject().put("s", value)), only)
            SharedSettings.SPORTS -> {
                val mine = settings.exportSportsConfigs().optJSONObject(id)
                settings.importSportsConfigs(JSONObject().put(id, sportsToKeep(value as? JSONObject ?: return false, mine)), only)
            }
            else -> return false
        }
        return true
    }

    /** A set has no order of its own; written in one, it does not look changed. */
    private fun sorted(set: JSONArray) = JSONArray((0 until set.length()).map { set.getString(it) }.sorted())

    private fun plain(value: Any) = plainForm(value) { "" }

    /** The device's settings are noted once; those of a profile under its own mark. */
    private fun place(name: String, group: String) = if (name in SharedSettings.ofProfile) group else DEVICE

    private fun noted(group: String): Map<String, Noted> = listOf(DEVICE, group).flatMap { place ->
        val block = prefs.getString(NOTED + place, null)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return@flatMap emptyList()
        block.keys().asSequence().map { name -> block.getJSONObject(name).let { name to Noted(it.getString(VALUE), it.getLong(AT)) } }.toList()
    }.toMap()

    private fun save(group: String, noted: Map<String, Noted>) {
        val edit = prefs.edit()
        noted.entries.groupBy { place(it.key, group) }.forEach { (place, of) ->
            val block = JSONObject()
            of.forEach { (name, n) -> block.put(name, JSONObject().put(VALUE, n.says).put(AT, n.at)) }
            edit.putString(NOTED + place, block.toString())
        }
        edit.apply()
    }

    private companion object {
        const val ON = "on"
        const val NOTED = "noted_"
        const val DEVICE = "device"
        const val TOUCH = "touch"
        const val VALUES = "values"
        const val VALUE = "v"
        const val AT = "at"
    }
}
