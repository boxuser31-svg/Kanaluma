package tv.own.owntv.features.shell.components

import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.tv.material3.Text
import kotlinx.coroutines.launch
import tv.own.owntv.R
import tv.own.owntv.core.nav.MainSection
import tv.own.owntv.core.settings.SettingsRepository.NavLength
import tv.own.owntv.core.settings.SettingsRepository.NavSize
import tv.own.owntv.ui.components.BrandMark
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.Wordmark
import tv.own.owntv.ui.components.rememberAppliedIcon
import tv.own.owntv.ui.stage.StageFocus
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.stage.drawBoxShadow
import tv.own.owntv.ui.stage.stageGlass
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.lookCorner
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.ownTvTween
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText
import java.text.NumberFormat

/** What the Stage rail shows right now: the Navigation setting plus where focus is (see OwnTVShell). */
enum class RailState {
    /** A 7 px accent glow at the screen edge; the items stay focusable so ◀ can still reach them. */
    HIDDEN,
    /** The 84 px icon capsule: Floating at rest, or Size = Compact. */
    CAPSULE,
    /** The chosen Size over a scrim: the floating rail while it holds focus. */
    OPEN,
    /** The chosen Size without the scrim: Navigation = Docked. */
    PINNED,
}

/**
 * What the rail's "Now Playing" item shows: the docked channel's logo, or the equalizer while Audio
 * Mode is running (there is no picture to stand for then).
 */
data class NowPlayingRail(val logoUrl: String?, val audioMode: Boolean, val playing: Boolean)

/** The rail order: Search first, Sports then the Guide right after Live TV, More last. */
private val StageRailOrder = listOf(
    MainSection.SEARCH, MainSection.HOME, MainSection.LIVE_TV, MainSection.SPORTS, MainSection.EPG,
    MainSection.MOVIES, MainSection.SERIES, MainSection.DOWNLOADS, MainSection.FILES,
)

/** The rail's width with names: Normal 280 · Wide 340 · Extra wide 400; Compact is the 84 capsule. */
private val NavSize.openWidth get() = when (this) {
    NavSize.COMPACT -> 84
    NavSize.NORMAL -> 280
    NavSize.WIDE -> 340
    NavSize.EXTRA_WIDE -> 400
}

/** The space a docked rail takes from the content, from the screen edge: 28 + 84 capsule, 24 + width with names. */
fun railDockedReserve(size: NavSize) =
    if (size == NavSize.COMPACT) (28 + 84 + 16).mpx else (24 + size.openWidth + 16).mpx

/**
 * Where content starts below the top-right cluster (34 + its 68 height + a gap) on screens that have not
 * been redrawn for Stage yet. Each screen's own phase takes this away as it gets the full canvas.
 */
val StageContentTop = 110.mpx

/**
 * The Stage navigation rail: a floating glass capsule, the rail at its
 * [size] over a scrim or docked, or only the accent glow at the edge. [count] is the number beside an
 * item (Wide and up) and [detail] the line under its name (Extra wide), null for none. [length] Full
 * runs the rail the height of the screen. Entering the rail from the content always lands on the
 * selected section, and ▶ out of it returns to exactly where the content was ([contentFocusRequester]).
 */
@Composable
fun StageRail(
    /** Along the top instead of the side ([StageTopMenu]); the rail's state, size and length then do not apply. */
    top: Boolean,
    state: RailState,
    size: NavSize,
    length: NavLength,
    selected: MainSection,
    visibleSections: Set<MainSection>,
    onSelect: (MainSection) -> Unit,
    count: (MainSection) -> Int?,
    detail: @Composable (MainSection) -> String?,
    profileName: String,
    profileLine: String,
    onSwitchProfile: () -> Unit,
    onPickAvatar: () -> Unit,
    modifier: Modifier = Modifier,
    /** The profile's drawn avatar (-1 = none) and its own picture (blank = none). */
    avatarId: Int = -1,
    avatarPath: String = "",
    selectedItemFocusRequester: FocusRequester,
    contentFocusRequester: FocusRequester,
    /** A screen's own way in, when it has one (Home returns to the exact control left from). */
    enterContent: (() -> Boolean)? = null,
    onFocused: () -> Unit,
    nowPlaying: NowPlayingRail?,
    onNowPlaying: () -> Unit,
) {
    if (top) {
        Box(modifier.fillMaxSize()) {
            StageTopMenu(
                selected, visibleSections, onSelect, profileName, onSwitchProfile, onPickAvatar, avatarId, avatarPath,
                selectedItemFocusRequester, contentFocusRequester, enterContent, onFocused, nowPlaying, onNowPlaying,
                Modifier.align(Alignment.TopStart),
            )
        }
        return
    }
    val open = (state == RailState.OPEN || state == RailState.PINNED) && size != NavSize.COMPACT
    val counts = size >= NavSize.WIDE
    val details = size == NavSize.EXTRA_WIDE
    val full = length == NavLength.FULL
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val scope = rememberCoroutineScope()
    var hasFocus by remember { mutableStateOf(false) }
    // Search, Settings and More all land on a rail item: Search has its own, Settings lives behind More.
    val focusSection = menuFocusSection(selected, visibleSections)
    val items = menuItems(visibleSections)

    // Slide in from the edge (320 ms, or a snap with animations off) when the rail leaves HIDDEN. A rail
    // that opens from the capsule already on screen widens in place instead: sliding it in from off-screen
    // made the capsule vanish and come back, a visible double take.
    val slide = remember { Animatable(0f) }
    val slideSpec: androidx.compose.animation.core.AnimationSpec<Float> = ownTvTween(320)
    val capsuleWidth = 84.mpx
    val openWidth = size.openWidth.mpx
    // The width the names are laid out at. A compact rail that widens on focus is handed Compact again the
    // moment it starts to close, and its rows measured at 84 squeezed the icons for the whole narrowing; the
    // last width with names stays until the rail is back in its capsule.
    var namesWidth by remember { mutableStateOf(maxOf(openWidth, NavSize.NORMAL.openWidth.mpx)) }
    if (openWidth > capsuleWidth) namesWidth = openWidth
    val hidden = state == RailState.HIDDEN
    val railWidth = remember { Animatable(if (open) openWidth else capsuleWidth, Dp.VectorConverter) }
    val widthSpec: androidx.compose.animation.core.AnimationSpec<Dp> = ownTvTween(320)
    var wasHidden by remember { mutableStateOf(hidden) }
    LaunchedEffect(open, hidden, openWidth) {
        val target = if (open) openWidth else capsuleWidth
        // In or out of HIDDEN the rail only slides, at its final width, exactly as before: growing while
        // it slides in would be two motions at once.
        if (hidden || wasHidden) railWidth.snapTo(target) else launch { railWidth.animateTo(target, widthSpec) }
        wasHidden = hidden
        slide.animateTo(if (hidden) -1f else 0f, slideSpec)
    }
    // Names stay laid out until the width has closed back to the capsule, so collapsing mirrors opening
    // instead of re-centring the icons in a rail that is still wide. Derived, so the rail recomposes when
    // this flips, not on every frame of the widening.
    val shown by remember(open, capsuleWidth) { derivedStateOf { open || railWidth.value > capsuleWidth } }
    // Names fade in over the second half of the widening (and out over the first half of the narrowing),
    // so a rail too narrow for them never shows them squeezed down to an ellipsis. A lambda, read in
    // each label's draw layer only.
    val namesAlpha: () -> Float = {
        ((railWidth.value - capsuleWidth) / (namesWidth - capsuleWidth).coerceAtLeast(1.mpx) * 2f - 1f).coerceIn(0f, 1f)
    }

    Box(modifier.fillMaxSize()) {
        if (state == RailState.OPEN && open) {
            Box(Modifier.fillMaxSize().background(StageColors.Scrim))
        }
        if (state == RailState.HIDDEN) RailEdgeGlow(Modifier.align(Alignment.CenterStart))

        val edge = if (shown) 24.mpx else 28.mpx
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset(x = edge)
                .then(if (full) Modifier.padding(vertical = 24.mpx).fillMaxHeight() else Modifier)
                // The animated width is read here, in layout, so each frame of the widening re-lays the
                // rail out without recomposing it.
                .layout { measurable, constraints ->
                    val w = railWidth.value.roundToPx().coerceIn(constraints.minWidth, constraints.maxWidth)
                    val placeable = measurable.measure(constraints.copy(minWidth = w, maxWidth = w))
                    layout(w, placeable.height) { placeable.place(0, 0) }
                }
                .graphicsLayer {
                    val travel = (railWidth.value + edge).toPx()
                    translationX = slide.value * travel * (if (rtl) -1f else 1f)
                }
                // Fades as it slides out, so its shadow never lingers at the edge once hidden.
                .alpha(if (state == RailState.HIDDEN) (1f + slide.value).coerceIn(0f, 1f) else 1f)
                .onFocusChanged {
                    // Every entry from the content lands on the selected section, not on whatever item
                    // happens to line up; moves inside the rail do not re-trigger this.
                    val entered = it.hasFocus && !hasFocus
                    hasFocus = it.hasFocus
                    if (it.hasFocus) onFocused()
                    if (entered) scope.launch { runCatching { selectedItemFocusRequester.requestFocus() } }
                }
                .focusProperties {
                    onExit = {
                        val out = if (rtl) FocusDirection.Left else FocusDirection.Right
                        if (requestedFocusDirection == out && enterContent != null) {
                            // Focus cannot be moved from inside a focus change: stop this one, and let
                            // the screen place focus itself on the next frame.
                            cancelFocusChange()
                            scope.launch {
                                withFrameNanos { }
                                if (!enterContent()) runCatching { contentFocusRequester.requestFocus() }
                            }
                        } else if (requestedFocusDirection == out && runCatching { contentFocusRequester.requestFocus() }.getOrDefault(false)) {
                            cancelFocusChange()
                        }
                    }
                }
                // ▶ always leaves for the content. The open rail can cover the content's left
                // column (More's sheet), and then the D-pad search finds nothing to its right and focus
                // simply stayed in the rail.
                .onKeyEvent { e ->
                    val out = if (rtl) Key.DirectionLeft else Key.DirectionRight
                    if (e.key != out) return@onKeyEvent false
                    if (e.type == KeyEventType.KeyDown) scope.launch {
                        if (enterContent?.invoke() != true) runCatching { contentFocusRequester.requestFocus() }
                    }
                    true
                }
                .focusGroup()
                .stageGlass(if (shown) 34.mpx else 42.mpx, overContent = true)
                // The open rail keeps the capsule's vertical sizes (16 padding, 58 rows, the same gaps), so
                // opening and closing only change the width: the rail never grows or shrinks in height.
                .padding(horizontal = if (shown) 16.mpx else 0.mpx, vertical = 16.mpx)
                // While it widens, the rows are laid out at the open rail's width and clipped to the
                // current one, so the icons are never squeezed in a rail still too narrow for them.
                .clipToBounds()
                .layout { measurable, constraints ->
                    val innerWidth = if (shown) (namesWidth - 32.mpx).roundToPx().coerceAtLeast(0) else null
                    val placeable = measurable.measure(
                        constraints.copy(minWidth = innerWidth ?: constraints.minWidth, maxWidth = innerWidth ?: constraints.maxWidth),
                    )
                    layout(constraints.maxWidth, placeable.height) { placeable.place(0, 0) }
                },
            horizontalAlignment = if (shown) Alignment.Start else Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.mpx),
        ) {
            RailBrand(shown, namesAlpha)
            if (nowPlaying != null) {
                RailItem(
                    icon = if (nowPlaying.audioMode) OwnTVIcon.EQ else OwnTVIcon.PLAY,
                    label = stringResource(R.string.shell_now_playing),
                    trailing = if (nowPlaying.audioMode && counts) stringResource(R.string.shell_now_playing_audio) else null,
                    detail = null,
                    open = shown,
                    namesAlpha = namesAlpha,
                    active = false,
                    accentIcon = true,
                    onClick = onNowPlaying,
                )
                RailSeparator(shown)
            }
            items.forEach { section ->
                RailItem(
                    icon = section.stageIcon,
                    label = stringResource(section.labelRes),
                    trailing = if (counts) count(section)?.let { NumberFormat.getIntegerInstance(LocalConfiguration.current.locales[0]).format(it) } else null,
                    detail = if (details) detail(section) else null,
                    open = shown,
                    namesAlpha = namesAlpha,
                    active = section == selected ||
                        (section == MainSection.MORE && selected == MainSection.SETTINGS),
                    onClick = { onSelect(section) },
                    modifier = if (section == focusSection) Modifier.focusRequester(selectedItemFocusRequester) else Modifier,
                )
            }
            RailItem(
                icon = OwnTVIcon.PALETTE, label = stringResource(R.string.looks_title), trailing = null, detail = null,
                open = shown, namesAlpha = namesAlpha, active = false, onClick = { LooksPopupState.open = true },
            )
            // Full height: the profile sits at the bottom, after the last separator.
            if (full) Spacer(Modifier.weight(1f))
            RailSeparator(shown)
            RailProfile(shown, namesAlpha, profileName, profileLine.takeIf { counts }, avatarId, avatarPath, onSwitchProfile, onPickAvatar)
        }
    }
}

/** The menu's items in order; Search and More are always there. */
private fun menuItems(visibleSections: Set<MainSection>): List<MainSection> =
    StageRailOrder.filter { it == MainSection.SEARCH || it in visibleSections } + MainSection.MORE

/** The item focus lands on when the menu is entered. */
private fun menuFocusSection(selected: MainSection, visibleSections: Set<MainSection>): MainSection = when {
    selected == MainSection.SETTINGS || selected == MainSection.MORE -> MainSection.MORE
    selected == MainSection.SEARCH || selected in visibleSections -> selected
    else -> StageRailOrder.firstOrNull { it in visibleSections } ?: MainSection.MORE
}

/** How far the content moves down to make room for [StageTopMenu]. */
val TopMenuReserve = 70.mpx

/**
 * Pages the top bar opens inside a section: Favourites in More, Recordings in Downloads. The bar asks, the
 * screen answers and says what it shows, so the right tab lights up.
 */
object TopTabs {
    /** Set by the bar, cleared by More once it is there: true = its Favourites, false = its Settings. */
    var moreRequest by mutableStateOf<Boolean?>(null)
    var recordingsRequested by mutableStateOf(false)
    /** More is on Favourites, so that tab is the open one rather than More. */
    var favouritesShown by mutableStateOf(false)
}

private enum class TopTab(val labelRes: Int, val section: MainSection) {
    HOME(MainSection.HOME.labelRes, MainSection.HOME),
    GUIDE(MainSection.EPG.labelRes, MainSection.EPG),
    LIVE_TV(MainSection.LIVE_TV.labelRes, MainSection.LIVE_TV),
    FAVOURITES(R.string.content_category_favorites, MainSection.MORE),
    MOVIES(MainSection.MOVIES.labelRes, MainSection.MOVIES),
    SERIES(MainSection.SERIES.labelRes, MainSection.SERIES),
    RECORDINGS(R.string.recording_title, MainSection.DOWNLOADS),
    SEARCH(MainSection.SEARCH.labelRes, MainSection.SEARCH),
    MORE(MainSection.MORE.labelRes, MainSection.MORE);

    val icon: OwnTVIcon get() = if (this == FAVOURITES) OwnTVIcon.FAVORITE else section.stageIcon
}

/** The sections the top bar has no tab for; More lists them while the bar is on. */
val TopBarInMore = listOf(MainSection.SPORTS, MainSection.DOWNLOADS, MainSection.FILES)

/**
 * The menu along the top left, beside the clock: named tabs, the open one lit. Entering it lands on the open
 * tab and ▼ goes back into the content, as ▶ does from the rail. Too wide for the screen, it scrolls.
 */
@Composable
private fun StageTopMenu(
    selected: MainSection,
    visibleSections: Set<MainSection>,
    onSelect: (MainSection) -> Unit,
    profileName: String,
    onSwitchProfile: () -> Unit,
    onPickAvatar: () -> Unit,
    avatarId: Int,
    avatarPath: String,
    selectedItemFocusRequester: FocusRequester,
    contentFocusRequester: FocusRequester,
    enterContent: (() -> Boolean)?,
    onFocused: () -> Unit,
    nowPlaying: NowPlayingRail?,
    onNowPlaying: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val narrow = tv.own.owntv.ui.components.narrowPage()
    // What the playlist pill and the clock leave on a squarer screen or at a large UI Zoom.
    val room = with(androidx.compose.ui.platform.LocalDensity.current) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp() } - 400.mpx
    var hasFocus by remember { mutableStateOf(false) }
    // Favourites, Recordings, Search and More are always there; the rest follow Menu items, like the rail.
    val tabs = TopTab.entries.filter {
        it.section == MainSection.MORE || it.section == MainSection.SEARCH || it.section == MainSection.DOWNLOADS || it.section in visibleSections
    }.filterNot { it == TopTab.LIVE_TV && MainSection.EPG in visibleSections } // one tab for both: the guide, whose List view is Live TV
    val open = when (selected) {
        MainSection.LIVE_TV -> tabs.firstOrNull { it == TopTab.LIVE_TV || it == TopTab.GUIDE } ?: TopTab.MORE
        MainSection.MORE -> if (TopTabs.favouritesShown) TopTab.FAVOURITES else TopTab.MORE
        else -> tabs.firstOrNull { it.section == selected } ?: TopTab.MORE
    }
    Row(
        modifier
            .padding(start = 48.mpx, top = 22.mpx)
            .onFocusChanged {
                val entered = it.hasFocus && !hasFocus
                hasFocus = it.hasFocus
                if (it.hasFocus) onFocused()
                if (entered) scope.launch { runCatching { selectedItemFocusRequester.requestFocus() } }
            }
            .onKeyEvent { e ->
                if (e.key != Key.DirectionDown) return@onKeyEvent false
                if (e.type == KeyEventType.KeyDown) scope.launch {
                    if (enterContent?.invoke() != true) runCatching { contentFocusRequester.requestFocus() }
                }
                true
            }
            .focusGroup()
            .widthIn(max = room.coerceIn(400.mpx, 1330.mpx))
            .stageGlass(32.mpx, overContent = true)
            .padding(6.mpx)
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.mpx),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (nowPlaying != null) {
            TopMenuItem(
                icon = if (nowPlaying.audioMode) OwnTVIcon.EQ else OwnTVIcon.PLAY,
                label = stringResource(R.string.shell_now_playing),
                active = false, onClick = onNowPlaying, lit = true, narrow = narrow,
            )
        }
        tabs.forEach { tab ->
            TopMenuItem(
                label = stringResource(tab.labelRes),
                icon = tab.icon.takeUnless { narrow },
                narrow = narrow,
                active = tab == open,
                onClick = {
                    when (tab) {
                        TopTab.FAVOURITES -> TopTabs.moreRequest = true
                        TopTab.MORE -> TopTabs.moreRequest = false
                        TopTab.RECORDINGS -> TopTabs.recordingsRequested = true
                        else -> Unit
                    }
                    onSelect(tab.section)
                },
                modifier = if (tab == open) Modifier.focusRequester(selectedItemFocusRequester) else Modifier,
            )
        }
        // Only its icon: the bar is full of names already.
        val looksName = stringResource(R.string.looks_title)
        StageSurface(
            onClick = { LooksPopupState.open = true },
            radius = 26.mpx,
            modifier = Modifier.size(52.mpx).semantics { contentDescription = looksName },
            contentAlignment = Alignment.Center,
        ) { focused -> OwnTVIcon(OwnTVIcon.PALETTE, if (focused) stageAccent.onAccent else StageColors.NavText, Modifier.size(24.mpx)) }
        StageSurface(
            onClick = onSwitchProfile,
            onLongClick = onPickAvatar,
            radius = 23.mpx,
            modifier = Modifier.padding(horizontal = 4.mpx).size(46.mpx),
            focusStyle = StageFocus.POSTER,
            contentAlignment = Alignment.Center,
        ) {
            RailAvatar(profileName.trim().take(1).uppercase().ifEmpty { "?" }, avatarId = avatarId, imagePath = avatarPath)
        }
    }
}

@Composable
private fun TopMenuItem(label: String, active: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, icon: OwnTVIcon? = null, lit: Boolean = false, narrow: Boolean = false) {
    val a = stageAccent
    StageSurface(
        onClick = onClick,
        radius = 26.mpx,
        modifier = modifier.height(52.mpx),
        idle = if (active) Modifier.background(a.accent.copy(alpha = 0.14f), RoundedCornerShape(26.mpx.lookCorner)) else Modifier,
        contentAlignment = Alignment.Center,
    ) { focused ->
        val tint = when {
            focused -> a.onAccent
            active || lit -> a.accent
            else -> StageColors.NavText
        }
        Row(
            Modifier.padding(horizontal = if (narrow) 13.mpx else 16.mpx),
            horizontalArrangement = Arrangement.spacedBy(10.mpx),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) OwnTVIcon(icon, tint, Modifier.size(22.mpx))
            Text(label, style = stageText(20, 700), color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.mpx))
        }
    }
}

internal val MainSection.stageIcon: OwnTVIcon
    get() = when (this) {
        MainSection.SEARCH -> OwnTVIcon.SEARCH
        MainSection.HOME -> OwnTVIcon.HOME
        MainSection.LIVE_TV -> OwnTVIcon.LIVE_TV
        MainSection.EPG -> OwnTVIcon.EPG
        MainSection.SPORTS -> OwnTVIcon.SPORTS
        MainSection.MOVIES -> OwnTVIcon.MOVIES
        MainSection.SERIES -> OwnTVIcon.SERIES
        MainSection.DOWNLOADS -> OwnTVIcon.DOWNLOADS
        MainSection.FILES -> OwnTVIcon.FOLDER
        MainSection.MORE, MainSection.SETTINGS -> OwnTVIcon.TILES
    }

/** `.edge`: 7 × 150 at the screen edge, accent, glowing 22 px at 80% and 60 px at 35%, 90% opaque. */
@Composable
private fun RailEdgeGlow(modifier: Modifier) {
    val accent = stageAccent.accent
    Box(
        modifier
            .size(7.mpx, 150.mpx)
            .alpha(0.9f)
            .drawBehind {
                val r = 7.mpx.toPx()
                drawBoxShadow(accent.copy(alpha = 0.35f), 60.mpx.toPx(), r)
                drawBoxShadow(accent.copy(alpha = 0.8f), 22.mpx.toPx(), r)
                // border-radius: 0 7 7 0 — square against the screen edge, round on the inside.
                drawRoundRect(accent, cornerRadius = CornerRadius(r))
                drawRect(accent, size = size.copy(width = size.width / 2f))
            },
    )
}

/** The mark (50), with the wordmark beside it when the rail is open (`.brandrow`, 0 10 18 padding). */
@Composable
private fun ColumnScope.RailBrand(open: Boolean, namesAlpha: () -> Float) {
    val icon = rememberAppliedIcon()
    if (!open) {
        BrandMark(icon, 50.mpx, Modifier.padding(bottom = 12.mpx))
        return
    }
    Row(
        Modifier.padding(start = 10.mpx, end = 10.mpx, bottom = 12.mpx),
        horizontalArrangement = Arrangement.spacedBy(14.mpx),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BrandMark(icon, 50.mpx)
        // The wordmark, 130 wide (`.brandrow`, `wordmarkC()`).
        Box(Modifier.graphicsLayer { alpha = namesAlpha() }) { Wordmark(130.mpx) }
    }
}

@Composable
private fun RailSeparator(open: Boolean) {
    Box(
        Modifier
            .then(if (open) Modifier.fillMaxWidth().padding(horizontal = 14.mpx, vertical = 8.mpx) else Modifier.padding(vertical = 8.mpx).width(34.mpx))
            .height(1.mpx)
            .background(StageColors.Ink.copy(alpha = 0.12f)),
    )
}

/**
 * `.frail .it`: a 58 × 58 icon tile in the capsule, a 60 high row with its label, [detail] line under it
 * and count when open.
 * Active = accent icon on accent 14%, plus the glowing dot outside the capsule; focused = FILLED.
 */
@Composable
private fun RailItem(
    icon: OwnTVIcon,
    label: String,
    trailing: String?,
    detail: String?,
    open: Boolean,
    namesAlpha: () -> Float,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accentIcon: Boolean = false,
) {
    val a = stageAccent
    val r = 20.mpx
    StageSurface(
        onClick = onClick,
        radius = r,
        // At least 60, not exactly: with a large font size the name and its detail line need more, and a
        // fixed height cut the detail line off (#7.2).
        modifier = modifier.then(if (open) Modifier.fillMaxWidth().heightIn(min = 58.mpx) else Modifier.size(58.mpx)),
        idle = if (active) Modifier.background(a.accent.copy(alpha = 0.14f), RoundedCornerShape(r.lookCorner)) else Modifier,
        contentAlignment = if (open) Alignment.CenterStart else Alignment.Center,
    ) { focused ->
        val iconTint = when {
            focused -> a.onAccent
            active || accentIcon -> a.accent
            else -> StageColors.NavText
        }
        if (!open) {
            OwnTVIcon(icon, iconTint, Modifier.size(27.mpx))
            if (active && !focused) RailActiveDot(Modifier.align(Alignment.CenterEnd).offset(x = 9.mpx))
            return@StageSurface
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.mpx, vertical = 6.mpx),
            horizontalArrangement = Arrangement.spacedBy(18.mpx),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OwnTVIcon(icon, iconTint, Modifier.size(26.mpx))
            Column(Modifier.weight(1f).graphicsLayer { alpha = namesAlpha() }) {
                Text(
                    label,
                    style = stageText(21, 600),
                    color = if (focused) a.onAccent else if (active) a.accent else StageColors.Text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (detail != null) {
                    // `.dt`: 14/500 dim, 2 px under the name; on the focused (filled) row on-accent at 80%.
                    Text(
                        detail,
                        style = stageText(14, 500),
                        color = if (focused) a.onAccent.copy(alpha = 0.8f) else StageColors.Dim,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.mpx),
                    )
                }
            }
            if (trailing != null) {
                Text(trailing, style = stageText(16, 600), color = if (focused) a.onAccent else StageColors.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.graphicsLayer { alpha = namesAlpha() })
            }
        }
    }
}

/** `.it.on::after`: 6 px, 9 px outside the capsule's item, glowing 10 px. */
@Composable
private fun RailActiveDot(modifier: Modifier) {
    val accent = stageAccent.accent
    Box(
        modifier
            .size(6.mpx)
            .drawBehind {
                drawBoxShadow(accent, 10.mpx.toPx(), size.minDimension / 2f)
                drawCircle(accent)
            },
    )
}

/**
 * The profile: the 46 px avatar alone in the capsule, avatar + name when open, with "All playlists ·
 * switch ›" under it from Size Wide up ([line]). OK switches profile; a long press changes the avatar.
 */
@Composable
private fun RailProfile(open: Boolean, namesAlpha: () -> Float, name: String, line: String?, avatarId: Int, avatarPath: String, onSwitchProfile: () -> Unit, onPickAvatar: () -> Unit) {
    val a = stageAccent
    val initial = name.trim().take(1).uppercase().ifEmpty { "?" }
    StageSurface(
        onClick = onSwitchProfile,
        onLongClick = onPickAvatar,
        radius = if (open) 20.mpx else 23.mpx,
        modifier = if (open) Modifier.padding(top = 4.mpx).fillMaxWidth().heightIn(min = 46.mpx) else Modifier.padding(top = 4.mpx).size(46.mpx),
        // Alone in the capsule the avatar covers a fill, so it takes the ring instead.
        focusStyle = if (open) StageFocus.FILLED else StageFocus.POSTER,
        contentAlignment = if (open) Alignment.CenterStart else Alignment.Center,
    ) { focused ->
        if (!open) {
            RailAvatar(initial, avatarId = avatarId, imagePath = avatarPath)
            return@StageSurface
        }
        Row(
            Modifier.padding(horizontal = 12.mpx),
            horizontalArrangement = Arrangement.spacedBy(14.mpx),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RailAvatar(initial, avatarId = avatarId, imagePath = avatarPath)
            Column(Modifier.graphicsLayer { alpha = namesAlpha() }) {
                Text(name, style = stageText(19, 700), color = if (focused) a.onAccent else StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (line != null) {
                    Text("$line ›", style = stageText(15, 400), color = if (focused) a.onAccent else StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/**
 * `.frail .av`: the profile's avatar or own picture in a circle; with neither, its initial on the orange
 * gradient, 20/800 in #2A0D12. More's profile row draws it 58 / 24.
 */
@Composable
internal fun RailAvatar(initial: String, size: Int = 46, textSize: Int = 20, avatarId: Int = -1, imagePath: String = "") {
    if (avatarId != -1 || imagePath.isNotBlank()) {
        tv.own.owntv.ui.components.OwnTVAvatar(avatarId = avatarId, imagePath = imagePath, modifier = Modifier.size(size.mpx).clip(CircleShape))
        return
    }
    Box(
        Modifier
            .size(size.mpx)
            .background(Brush.linearGradient(listOf(Color(0xFFFFB35C), Color(0xFFFF5F7A))), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(initial, style = stageText(textSize, 800), color = Color(0xFF2A0D12), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
