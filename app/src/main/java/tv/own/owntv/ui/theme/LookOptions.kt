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
 * top. Kept on the device in their own file, so they are not part of a backup or Local sync.
 */
object LookOptions {
    private const val COLOUR = "page_colour"
    private const val TOP_MENU = "top_menu"
    private var prefs: SharedPreferences? = null

    var colour by mutableStateOf(PageColour.CHARCOAL)
        private set
    var topMenu by mutableStateOf(false)
        private set

    /** Reads the saved choices, once per process, before the first frame is drawn. */
    fun load(context: Context) {
        if (prefs != null) return
        val saved = context.applicationContext.getSharedPreferences("look_options", Context.MODE_PRIVATE)
        prefs = saved
        colour = PageColour.entries.firstOrNull { it.name == saved.getString(COLOUR, null) } ?: PageColour.CHARCOAL
        topMenu = saved.getBoolean(TOP_MENU, false)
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
