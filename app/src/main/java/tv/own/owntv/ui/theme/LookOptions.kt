package tv.own.owntv.ui.theme

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The dark theme's colours. The accent stays its own setting. */
enum class PageColour { CHARCOAL, ROYAL_BLUE }

/**
 * This app's own looks, beside core's settings: the page colour, whether the menu runs along the top, and
 * whether a silent trailer plays beside a title in Movies and Series. Royal blue with the menu along the top until
 * the user picks something else. Kept on the device in their own file; a backup has them (LookBackup).
 */
object LookOptions {
    private const val COLOUR = "page_colour"
    private const val TOP_MENU = "top_menu"
    private const val TRAILERS = "title_trailers"
    private var prefs: SharedPreferences? = null

    var colour by mutableStateOf(PageColour.ROYAL_BLUE)
        private set
    var topMenu by mutableStateOf(true)
        private set

    var trailers by mutableStateOf(true)
        private set

    /** Reads the saved choices, once per process, before the first frame is drawn. */
    fun load(context: Context) {
        if (prefs != null) return
        val saved = context.applicationContext.getSharedPreferences("look_options", Context.MODE_PRIVATE)
        prefs = saved
        colour = PageColour.entries.firstOrNull { it.name == saved.getString(COLOUR, null) } ?: PageColour.ROYAL_BLUE
        topMenu = saved.getBoolean(TOP_MENU, true)
        // A box with very little memory starts without them.
        val lowRam = context.getSystemService(android.app.ActivityManager::class.java)?.isLowRamDevice == true
        trailers = saved.getBoolean(TRAILERS, !lowRam)
    }

    fun chooseColour(value: PageColour) {
        colour = value
        prefs?.edit()?.putString(COLOUR, value.name)?.apply()
    }

    fun useTopMenu(on: Boolean) {
        topMenu = on
        prefs?.edit()?.putBoolean(TOP_MENU, on)?.apply()
    }

    fun playTrailers(on: Boolean) {
        trailers = on
        prefs?.edit()?.putBoolean(TRAILERS, on)?.apply()
    }
}
