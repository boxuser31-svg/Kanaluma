package tv.own.owntv.ui.theme

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The dark theme's colours. The accent stays its own setting. */
enum class PageColour { CHARCOAL, ROYAL_BLUE }

/**
 * This app's own two looks, beside core's settings: the page colour and whether the menu runs along the
 * top. Royal blue with the menu along the top until
 * the user picks something else. Kept on the device in their own file; a backup has them (LookBackup).
 */
object LookOptions {
    private const val COLOUR = "page_colour"
    private const val TOP_MENU = "top_menu"
    private var prefs: SharedPreferences? = null

    var colour by mutableStateOf(PageColour.ROYAL_BLUE)
        private set
    var topMenu by mutableStateOf(true)
        private set

    /** Reads the saved choices, once per process, before the first frame is drawn. */
    fun load(context: Context) {
        if (prefs != null) return
        val saved = context.applicationContext.getSharedPreferences("look_options", Context.MODE_PRIVATE)
        prefs = saved
        colour = PageColour.entries.firstOrNull { it.name == saved.getString(COLOUR, null) } ?: PageColour.ROYAL_BLUE
        topMenu = saved.getBoolean(TOP_MENU, true)
    }

    fun chooseColour(value: PageColour) {
        colour = value
        prefs?.edit()?.putString(COLOUR, value.name)?.apply()
    }

    fun useTopMenu(on: Boolean) {
        topMenu = on
        prefs?.edit()?.putBoolean(TOP_MENU, on)?.apply()
    }
}
