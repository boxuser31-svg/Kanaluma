package tv.own.owntv.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import tv.own.owntv.core.theme.AccentColor

/**
 * OwnTV's resolved Material 3 color roles for the current theme + accent. Read as `OwnTVTheme.colors`.
 *
 * Exposes the full M3 surface-container tiers and primary/secondary/tertiary roles the MD3 UI needs.
 * A few legacy aliases (`panel`/`card`/`rail`/`textPrimary`/`textSecondary`/`accent`) map onto M3
 * roles so older components keep working.
 */
@Immutable
data class OwnTVColors(
    val isDark: Boolean,
    // Surfaces
    val background: Color,
    val surface: Color,
    val surfaceContainerLowest: Color,
    val surfaceContainerLow: Color,
    val surfaceContainer: Color,
    val surfaceContainerHigh: Color,
    val surfaceContainerHighest: Color,
    val onSurface: Color,
    val onSurfaceVariant: Color,
    val outline: Color,
    val outlineVariant: Color,
    // Primary
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    // Secondary
    val secondary: Color,
    val onSecondary: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,
    // Tertiary
    val tertiary: Color,
    val onTertiary: Color,
    val tertiaryContainer: Color,
    val onTertiaryContainer: Color,
    // Focus / status
    val focusBorder: Color,
    val focusGlow: Color,
    val favorite: Color,
    /**
     * The accent as it must look on the player's chrome, which is always dark scrim over video no
     * matter which theme the app is in. [primary] can't be used there: on the light theme it is the
     * deep tone M3 picks for a light surface (teal becomes #006B5E), which all but disappears against
     * a dark HUD. This is the same accent resolved for dark surfaces, so the seek bar and the active
     * buttons stay readable — and on the dark theme it is simply [primary].
     */
    val accentOnVideo: Color,
    /** Text/icon colour for content drawn ON [accentOnVideo] — e.g. the count inside a badge. */
    val onAccentOnVideo: Color,
) {
    // Legacy aliases used by existing components.
    val textPrimary: Color get() = onSurface
    val textSecondary: Color get() = onSurfaceVariant
    val panel: Color get() = surfaceContainerLow
    val card: Color get() = surfaceContainerHigh
    val rail: Color get() = surfaceContainer
    val accent: Color get() = primary
}

/**
 * Parses "#RRGGBB" / "RRGGBB" (also 8-digit AARRGGBB) into a [Color]; null when invalid.
 *
 * The parsing itself is core's, so the mobile app reads a user's custom accent identically.
 */
fun parseAccentHex(hex: String): Color? =
    tv.own.owntv.core.theme.parseAccentHex(hex)?.let { Color(it) }

/** The four M3 primary roles, resolved either from a preset or generated from a custom seed. */
private data class AccentRoles(
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
)

/**
 * Generate tonal primary roles from an arbitrary seed color (the custom hex accent).
 * The derivation is core's [tv.own.owntv.core.theme.accentRolesFromSeed]; this only wraps its
 * values in [Color].
 */
private fun rolesFrom(seed: Color, isDark: Boolean): AccentRoles {
    val roles = tv.own.owntv.core.theme.accentRolesFromSeed(
        seed = seed.toArgb().toLong() and 0xFFFFFFFFL,
        isDark = isDark,
    )
    return AccentRoles(
        primary = Color(roles.primary),
        onPrimary = Color(roles.onPrimary),
        primaryContainer = Color(roles.primaryContainer),
        onPrimaryContainer = Color(roles.onPrimaryContainer),
    )
}

/**
 * Build the resolved M3 tokens for a theme (dark/light) and accent. A valid [customAccent] hex
 * overrides the preset (its tonal roles are generated from the seed color).
 *
 * [focusHighlight] recolors the focus ring and its glow only: the accent still owns buttons,
 * chips and containers, so a loud focus color does not repaint the whole app. Blank = the accent.
 */
fun ownTvColors(
    isDark: Boolean,
    accent: AccentColor,
    customAccent: String = "",
    focusHighlight: String = "",
    pageColour: PageColour = PageColour.CHARCOAL,
    /** The ready-made look that is on: its accent is used as it is, and its own page colours when it has them. */
    look: Look? = null,
    lookPalette: Look? = null,
): OwnTVColors {
    val exact = look?.takeIf { it.light == !isDark && it.accentHex.equals(customAccent, ignoreCase = true) }?.let {
        val accentColor = Color(0xFF000000 or it.accent)
        val on = Color(0xFF000000 or it.onAccent)
        AccentRoles(accentColor, on, accentColor, on)
    }
    val roles = exact ?: parseAccentHex(customAccent)?.let { rolesFrom(it, isDark) } ?: AccentRoles(
        primary = accent.primary(isDark),
        onPrimary = accent.onPrimary(isDark),
        primaryContainer = accent.primaryContainer(isDark),
        onPrimaryContainer = accent.onPrimaryContainer(isDark),
    )
    val primary = roles.primary
    // Always the dark-surface tone of the same accent: the player HUD is dark chrome in every theme.
    val onVideoRoles = exact?.takeIf { isDark } ?: parseAccentHex(customAccent)?.let { rolesFrom(it, true) } ?: AccentRoles(
        primary = accent.primary(true),
        onPrimary = accent.onPrimary(true),
        primaryContainer = accent.primaryContainer(true),
        onPrimaryContainer = accent.onPrimaryContainer(true),
    )
    val focus = parseAccentHex(focusHighlight) ?: primary
    val blue = pageColour == PageColour.ROYAL_BLUE
    val colors = if (isDark) {
        OwnTVColors(
            isDark = true,
            background = if (blue) Color(0xFF0C3D8D) else Color(0xFF17191C),
            surface = if (blue) Color(0xFF0A2E6E) else Color(0xFF1C1F23),
            surfaceContainerLowest = if (blue) Color(0xFF061E4A) else Color(0xFF131518),
            surfaceContainerLow = if (blue) Color(0xFF0A2E6E) else Color(0xFF1F2226),
            surfaceContainer = if (blue) Color(0xFF0F356F) else Color(0xFF24272C),
            surfaceContainerHigh = if (blue) Color(0xFF123B7A) else Color(0xFF2C3036),
            surfaceContainerHighest = if (blue) Color(0xFF1C4C92) else Color(0xFF353A41),
            onSurface = DarkOnSurface,
            onSurfaceVariant = DarkOnSurfaceVariant,
            outline = DarkOutline,
            outlineVariant = DarkOutlineVariant,
            primary = primary,
            onPrimary = roles.onPrimary,
            primaryContainer = roles.primaryContainer,
            onPrimaryContainer = roles.onPrimaryContainer,
            secondary = DarkSecondary,
            onSecondary = DarkOnSecondary,
            secondaryContainer = DarkSecondaryContainer,
            onSecondaryContainer = DarkOnSecondaryContainer,
            tertiary = DarkTertiary,
            onTertiary = DarkOnTertiary,
            tertiaryContainer = DarkTertiaryContainer,
            onTertiaryContainer = DarkOnTertiaryContainer,
            focusBorder = focus,
            focusGlow = focus.copy(alpha = 0.40f),
            favorite = DarkError,
            accentOnVideo = onVideoRoles.primary,
            onAccentOnVideo = onVideoRoles.onPrimary,
        )
    } else {
        OwnTVColors(
            isDark = false,
            background = LightBackground,
            surface = LightSurface,
            surfaceContainerLowest = LightSurfaceContainerLowest,
            surfaceContainerLow = LightSurfaceContainerLow,
            surfaceContainer = LightSurfaceContainer,
            surfaceContainerHigh = LightSurfaceContainerHigh,
            surfaceContainerHighest = LightSurfaceContainerHighest,
            onSurface = LightOnSurface,
            onSurfaceVariant = LightOnSurfaceVariant,
            outline = LightOutline,
            outlineVariant = LightOutlineVariant,
            primary = primary,
            onPrimary = roles.onPrimary,
            primaryContainer = roles.primaryContainer,
            onPrimaryContainer = roles.onPrimaryContainer,
            secondary = LightSecondary,
            onSecondary = LightOnSecondary,
            secondaryContainer = LightSecondaryContainer,
            onSecondaryContainer = LightOnSecondaryContainer,
            tertiary = LightTertiary,
            onTertiary = LightOnTertiary,
            tertiaryContainer = LightTertiaryContainer,
            onTertiaryContainer = LightOnTertiaryContainer,
            focusBorder = focus,
            focusGlow = focus.copy(alpha = 0.28f),
            favorite = LightError,
            accentOnVideo = onVideoRoles.primary,
            onAccentOnVideo = onVideoRoles.onPrimary,
        )
    }
    val own = lookPalette?.takeIf { it.light == !isDark } ?: return colors
    val surfaces = own.surfaces ?: return colors
    val palette = own.palette ?: return colors
    return colors.copy(
        background = surfaces.background, surface = surfaces.surface, surfaceContainerLowest = surfaces.lowest,
        surfaceContainerLow = surfaces.low, surfaceContainer = surfaces.container, surfaceContainerHigh = surfaces.high,
        surfaceContainerHighest = surfaces.highest, onSurface = palette.text, onSurfaceVariant = palette.muted,
    )
}

val LocalOwnTVColors = staticCompositionLocalOf { ownTvColors(isDark = true, accent = AccentColor.TEAL) }
