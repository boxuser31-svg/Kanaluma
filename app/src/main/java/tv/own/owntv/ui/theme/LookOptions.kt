package tv.own.owntv.ui.theme

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The dark theme's colours. The accent stays its own setting. */
enum class PageColour { CHARCOAL, ROYAL_BLUE }

/**
 * This app's own looks, beside core's settings: the page colour, whether the menu runs along the top, and
 * whether a trailer plays behind a title in Movies and Series. Royal blue with the menu along the top until
 * the user picks something else. Kept on the device in their own file; a backup has them (LookBackup).
 */
object LookOptions {
    private const val COLOUR = "page_colour"
    private const val TOP_MENU = "top_menu"
    private const val TRAILERS = "title_trailers"
    private const val LOOK = "look"
    private const val LOOK_COLOURS = "look_colours"
    private const val OWN = "own_look"
    private var prefs: SharedPreferences? = null

    var colour by mutableStateOf(PageColour.ROYAL_BLUE)
        private set
    var topMenu by mutableStateOf(true)
        private set

    var trailers by mutableStateOf(true)
        private set

    /** The ready-made look that is on; null = the user's own. */
    var look by mutableStateOf<Look?>(null)
        private set
    /** The look's page colours are on; picking a page colour in Settings turns only them off. */
    private var lookColours by mutableStateOf(true)
    /** The user's own settings from before the first look ([LookSwitcher] writes and reads them). */
    var own: String? = null
        private set

    /** The colours of the look that is on, when it has its own. */
    val lookPalette: Look? get() = look?.takeIf { lookColours && it.palette != null }

    /** The part of the app's round corners that is left. */
    val corners: Float get() = look?.corners ?: 1f
    val shadows: Boolean get() = look?.shadows ?: true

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
        look = Looks.byId(saved.getString(LOOK, null))
        lookColours = saved.getBoolean(LOOK_COLOURS, true)
        own = saved.getString(OWN, null)
    }

    fun chooseColour(value: PageColour) {
        colour = value
        lookColours = false
        prefs?.edit()?.putString(COLOUR, value.name)?.putBoolean(LOOK_COLOURS, false)?.apply()
    }

    /** Waits for the disk: the look's own settings are written right after. */
    suspend fun keepOwn(settings: String) {
        own = settings
        withContext(Dispatchers.IO) { prefs?.edit()?.putString(OWN, settings)?.commit() }
    }

    /** null = back to the user's own, whose copy is then no longer needed. */
    fun wear(value: Look?) {
        look = value
        lookColours = true
        if (value == null) own = null
        prefs?.edit()?.putString(LOOK, value?.id)?.putBoolean(LOOK_COLOURS, true)?.putString(OWN, own)?.apply()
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
