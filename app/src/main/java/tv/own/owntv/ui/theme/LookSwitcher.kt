package tv.own.owntv.ui.theme

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.core.theme.AccentColor
import tv.own.owntv.core.theme.AppFontFamily
import tv.own.owntv.core.theme.BackgroundStyle
import tv.own.owntv.core.theme.ThemeMode

/**
 * Puts a [Look] on, and takes it off again. A look writes the ordinary settings, so Settings keeps working
 * under it; what the user had chosen themselves is saved first and comes back with [restoreOwn]. Going from
 * one look to another keeps that first copy.
 */
class LookSwitcher(private val settings: SettingsRepository) {
    private val lock = Mutex()

    suspend fun apply(look: Look) = lock.withLock {
        withContext(NonCancellable) {
            // On the disk before anything changes: a box switched off half-way still has the user's own settings.
            if (LookOptions.own == null) LookOptions.keepOwn(own().toString())
            settings.setThemeMode(if (look.light) ThemeMode.LIGHT else ThemeMode.DARK)
            settings.setCustomAccent(look.accentHex)
            settings.setFocusHighlight(look.focusHex.takeIf { look.focusRing != look.accent }.orEmpty())
            settings.setLiveLayout(look.live)
            settings.setVodLayout(look.vod)
            // A look with its menu at the side reserves room for it; hiding it is the user's own choice.
            if (!look.topMenu) settings.setNavStyle(SettingsRepository.NavStyle.DOCKED)
            settings.setBackgroundStyle(if (look.pageLights) BackgroundStyle.STAGE else BackgroundStyle.PLAIN)
            settings.setBackgroundAccentLight(look.pageLights)
            settings.setFontCustomization(settings.fontCustomization.first().copy(mainFamily = look.font, popupFamily = look.font))
            LookOptions.useTopMenu(look.topMenu)
            LookOptions.wear(look)
        }
    }

    /** The user's own settings from before the first look; nothing to do when no look is on. */
    suspend fun restoreOwn() = lock.withLock {
        withContext(NonCancellable) {
            val own = LookOptions.own?.let { runCatching { JSONObject(it) }.getOrNull() }
            if (own != null) {
                own.pick<ThemeMode>("theme")?.let { settings.setThemeMode(it) }
                own.pick<AccentColor>("accent")?.let { settings.setAccent(it) }
                settings.setCustomAccent(own.optString("customAccent"))
                settings.setFocusHighlight(own.optString("focus"))
                own.pick<SettingsRepository.LiveLayout>("live")?.let { settings.setLiveLayout(it) }
                own.pick<SettingsRepository.VodLayout>("vod")?.let { settings.setVodLayout(it) }
                own.pick<SettingsRepository.NavStyle>("nav")?.let { settings.setNavStyle(it) }
                own.pick<BackgroundStyle>("background")?.let { settings.setBackgroundStyle(it) }
                settings.setBackgroundAccentLight(own.optBoolean("accentLight", true))
                val font = settings.fontCustomization.first()
                settings.setFontCustomization(
                    font.copy(
                        mainFamily = AppFontFamily.fromStored(own.optString("font"), font.mainFamily),
                        popupFamily = AppFontFamily.fromStored(own.optString("popupFont"), font.popupFamily),
                    ),
                )
                LookOptions.useTopMenu(own.optBoolean("topMenu", true))
            }
            LookOptions.wear(null)
        }
    }

    private suspend fun own() = JSONObject().apply {
        put("theme", settings.themeMode.first().name)
        put("accent", settings.accent.first().name)
        put("customAccent", settings.customAccent.first())
        put("focus", settings.focusHighlight.first())
        put("live", settings.liveLayout.first().name)
        put("vod", settings.vodLayout.first().name)
        put("nav", settings.navStyle.first().name)
        val background = settings.backgroundConfig.first()
        put("background", background.style.name)
        put("accentLight", background.accentLight)
        val font = settings.fontCustomization.first()
        put("font", font.mainFamily.name)
        put("popupFont", font.popupFamily.name)
        put("topMenu", LookOptions.topMenu)
    }

    private inline fun <reified T : Enum<T>> JSONObject.pick(key: String): T? = enumValues<T>().firstOrNull { it.name == optString(key) }
}
