package tv.own.owntv.ui.theme

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import tv.own.owntv.R
import tv.own.owntv.core.settings.SettingsRepository.LiveLayout
import tv.own.owntv.core.settings.SettingsRepository.VodLayout
import tv.own.owntv.core.theme.AppFontFamily

/** The backgrounds of [OwnTVColors], darkest to lightest on a dark look. */
@Immutable
data class LookSurfaces(
    val background: Color, val surface: Color, val lowest: Color, val low: Color,
    val container: Color, val high: Color, val highest: Color,
)

/** How a look draws the TV Guide. [Look.guide] null = the app's own guide. */
@Immutable
data class GuideLook(
    val cell: Color,
    val now: Color,
    val focus: Color,
    val focusInk: Color,
    /** The line round every programme, or only at its start ([startLine]). */
    val line: Color = Color.Transparent,
    val startLine: Boolean = false,
    /** Behind the channel's name. */
    val channel: Color = Color.Transparent,
    /** The titles of what is on now and of the rest; null = the text colour. */
    val nowInk: Color? = null,
    val laterInk: Color? = null,
    /** The line at the time it is; null = the accent. */
    val nowLine: Color? = null,
    /** Row height, the gap between rows, and the space left around a programme, in design pixels. */
    val row: Int = 56,
    val gap: Int = 6,
    val inset: Float = 3f,
    /** Each programme's times under its title. Without them the rows can be lower. */
    val times: Boolean = true,
    /** The groups stay on screen beside the guide. */
    val groups: Boolean = false,
    /** The video stands at the left of the programme's text instead of the right. */
    val videoLeft: Boolean = false,
)

/** One ready-made look: colours and layout together. A new one is one more entry in [Looks.all]. */
@Immutable
data class Look(
    /** Saved on the device and in backups: never change it. */
    val id: String,
    @StringRes val nameRes: Int,
    @StringRes val lineRes: Int,
    val accent: Long,
    val onAccent: Long,
    /** null = the app's own royal blue. */
    val palette: StagePalette? = null,
    val surfaces: LookSurfaces? = null,
    val focusRing: Long = accent,
    val topMenu: Boolean = false,
    val live: LiveLayout = LiveLayout.STAGE,
    val vod: VodLayout = VodLayout.CINEMATIC,
    val font: AppFontFamily = AppFontFamily.PLUS_JAKARTA_SANS,
    /** 1 = the app's round corners, 0 = square. */
    val corners: Float = 1f,
    /** The soft lights over the page; without them it is one plain colour, the least to draw. */
    val pageLights: Boolean = false,
    /** Shadows and glows, which cost the box the most to draw. */
    val shadows: Boolean = false,
    val guide: GuideLook? = null,
    /** Large buttons for the sections at the top of Home. */
    val homeTiles: Boolean = false,
) {
    val light: Boolean get() = palette?.isLight == true
    val accentHex: String get() = hex(accent)
    val focusHex: String get() = hex(focusRing)

    private fun hex(c: Long) = "#%06X".format(java.util.Locale.ROOT, c and 0xFFFFFF)
}

private fun c(rgb: Long) = Color(0xFF000000 or rgb)

private fun surfaces(background: Long, lowest: Long, low: Long, container: Long, high: Long, highest: Long) =
    LookSurfaces(c(background), c(low), c(lowest), c(low), c(container), c(high), c(highest))

private fun dark(
    page: Long, panel: Long, text: Long, muted: Long, dim: Long,
    top: Long = page, middle: Long = page, bottom: Long = page,
) = StagePalette.Dark.copy(
    text = c(text), muted = c(muted), dim = c(dim), itemText = c(text), menuItemText = c(text), tagText = c(muted), body = c(muted), navText = c(muted),
    page = c(page), glassTint = c(panel), glassOff = c(panel), wash = c(page),
    pageTop = c(top), pageMiddle = c(middle), pageBottom = c(bottom), pagePlain = c(page),
)

object Looks {
    val Kanaluma = Look(
        "kanaluma", R.string.looks_kanaluma, R.string.looks_kanaluma_line,
        accent = 0xFFB866, onAccent = 0x1D1000, topMenu = true, pageLights = true, shadows = true,
    )
    val SlateGrid = Look(
        "slate_grid", R.string.looks_slate_grid, R.string.looks_slate_grid_line,
        accent = 0x6FB7FF, onAccent = 0x06182A, focusRing = 0xEEF1F4, corners = 0.15f,
        palette = dark(page = 0x16191D, panel = 0x20252B, text = 0xEEF1F4, muted = 0xAAB3BC, dim = 0x87919B),
        surfaces = surfaces(0x16191D, 0x0F1215, 0x1B1F24, 0x20252B, 0x2D343C, 0x3A424B),
        guide = GuideLook(
            cell = c(0x20252B), now = c(0x2D343C), focus = c(0xEEF1F4), focusInk = c(0x14181C), channel = c(0x1B1F24),
            row = 56, gap = 2, inset = 1f, groups = true, videoLeft = true,
        ),
    )
    val Aurora = Look(
        "aurora", R.string.looks_aurora, R.string.looks_aurora_line,
        accent = 0x7DF0C8, onAccent = 0x04251B, topMenu = true, pageLights = true,
        palette = dark(page = 0x0B1020, panel = 0x141D36, text = 0xF4F6FF, muted = 0xBCC6E2, dim = 0x8E9AC0, top = 0x2A2560, middle = 0x0F1530, bottom = 0x0B1020)
            .copy(lightWarm = c(0x1F8F80), lightCool = c(0x3A2F86)),
        surfaces = surfaces(0x0B1020, 0x080C18, 0x141D36, 0x1A2542, 0x22304F, 0x2B3A62),
        guide = GuideLook(cell = c(0x1A2542), now = c(0x28375F), focus = c(0x7DF0C8), focusInk = c(0x04251B), groups = true),
    )
    val BigTiles = Look(
        "big_tiles", R.string.looks_big_tiles, R.string.looks_big_tiles_line,
        accent = 0xFF8A5C, onAccent = 0x2A0D00, focusRing = 0xFFFFFF, homeTiles = true,
        palette = dark(page = 0x1C1440, panel = 0x2A2057, text = 0xFFFFFF, muted = 0xD0C8EE, dim = 0xA79DCF),
        surfaces = surfaces(0x1C1440, 0x150F33, 0x2A2057, 0x322765, 0x3C3078, 0x483B8C),
    )
    val ClassicList = Look(
        "classic_list", R.string.looks_classic_list, R.string.looks_classic_list_line,
        accent = 0x35B8D6, onAccent = 0x06191E, corners = 0.2f, live = LiveLayout.SEPARATE, vod = VodLayout.SEPARATE,
        palette = dark(page = 0x1B2023, panel = 0x23292D, text = 0xF2F4F4, muted = 0xB3BDC0, dim = 0x8B969A),
        surfaces = surfaces(0x1B2023, 0x13171A, 0x23292D, 0x2A3135, 0x333B3F, 0x3E474C),
    )
    val ClassicGuide = Look(
        "classic_guide", R.string.looks_classic_guide, R.string.looks_classic_guide_line,
        accent = 0xFFD23F, onAccent = 0x1A1A1A, focusRing = 0xFFFFFF, topMenu = true, corners = 0.2f,
        palette = dark(page = 0x0B1A4A, panel = 0x152A78, text = 0xFFFFFF, muted = 0xC5D0F2, dim = 0x93A3D6),
        surfaces = surfaces(0x0B1A4A, 0x081338, 0x152A78, 0x1D3180, 0x2A3F97, 0x3950B4),
        guide = GuideLook(
            cell = c(0x1D3180), now = c(0x2F49AD), focus = c(0xFFD23F), focusInk = c(0x141414), line = c(0x4A60BD), channel = c(0x2A3F97),
            nowLine = c(0xFF5A4D), row = 52, gap = 3, inset = 1.5f, times = false,
        ),
    )
    val Midnight = Look(
        "midnight", R.string.looks_midnight, R.string.looks_midnight_line,
        accent = 0xFFB347, onAccent = 0x201200, focusRing = 0xFFE0B0,
        palette = dark(page = 0x000000, panel = 0x121211, text = 0xF3F1EC, muted = 0xAAA69D, dim = 0x8A867C),
        surfaces = surfaces(0x000000, 0x000000, 0x0E0E0D, 0x161614, 0x201F1D, 0x2B2926),
        guide = GuideLook(cell = c(0x121211), now = c(0x24221F), focus = c(0xFFB347), focusInk = c(0x201200), videoLeft = true),
    )
    val RetroText = Look(
        "retro_text", R.string.looks_retro_text, R.string.looks_retro_text_line,
        accent = 0xFFFF3C, onAccent = 0x000000, topMenu = true, corners = 0f, font = AppFontFamily.MONOSPACE,
        palette = dark(page = 0x000000, panel = 0x1A2590, text = 0xFFFFFF, muted = 0xE4E4E4, dim = 0xA0A0A0),
        surfaces = surfaces(0x000000, 0x000000, 0x10175C, 0x1A2590, 0x2433B4, 0x2A3BDC),
        guide = GuideLook(
            cell = Color.Transparent, now = Color.Transparent, focus = c(0xFFFF3C), focusInk = Color.Black, line = c(0x2A3BDC), startLine = true,
            nowInk = c(0x5CFF5C), laterInk = c(0x4FF0FF), nowLine = c(0xFF5C5C), row = 46, gap = 2, inset = 1f, times = false,
        ),
    )
    val Daylight = Look(
        "daylight", R.string.looks_daylight, R.string.looks_daylight_line,
        accent = 0xA8432A, onAccent = 0xFFFFFF,
        palette = StagePalette.Light.copy(
            text = c(0x22201B), muted = c(0x5D574B), dim = c(0x6B6457), itemText = c(0x22201B), menuItemText = c(0x22201B), body = c(0x3D392F), navText = c(0x5D574B),
            page = c(0xF3EFE6), pagePlain = c(0xF3EFE6), glassTint = c(0xFBF9F4), glassOff = c(0xFBF9F4), wash = c(0xF3EFE6), ink = c(0x2A2416),
        ),
        surfaces = surfaces(0xF3EFE6, 0xFFFFFF, 0xFBF9F4, 0xEFE9DC, 0xE8E2D4, 0xDFD7C6),
    )

    /** In the order the Looks pop-up shows them. */
    val all = listOf(Kanaluma, SlateGrid, Aurora, BigTiles, ClassicList, ClassicGuide, Midnight, RetroText, Daylight)

    fun byId(id: String?): Look? = all.firstOrNull { it.id == id }
}
