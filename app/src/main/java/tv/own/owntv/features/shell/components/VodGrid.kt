package tv.own.owntv.features.shell.components

import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.lookCorner
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText
import kotlin.math.ceil

/*
 * The Movies / Series poster grid: how many whole rows fit, a stand-in for a title still loading, and
 * the remote's ▲▼. Every row has the same height, loaded or not, which is what keeps the posters still.
 */

/** Space between two rows of posters. */
internal val VodRowGap = 30.mpx

/** The Cinematic toolbar over the grid: the search field and the tools, all this high. */
internal val VodToolHeight = 48.mpx

/** The tallest and the shortest poster the Cinematic grid draws. */
private val PosterMax = 294.mpx
private val PosterMin = 180.mpx

/**
 * The height of a poster so that whole rows of them fill [room], as many rows as fit without a poster
 * getting shorter than [min]. [caption] is what a poster has under its artwork (see [vodCaptionHeight]).
 */
internal fun vodPosterHeight(room: Dp, caption: Dp, gap: Dp = VodRowGap, min: Dp = PosterMin, max: Dp = PosterMax): Dp {
    fun height(rows: Int) = (room + gap) / rows - caption - gap
    var rows = ceil((room + gap) / (max + caption + gap)).toInt().coerceAtLeast(1)
    if (rows > 1 && height(rows) < min) rows--
    return height(rows).coerceIn(min, max)
}

/** The gap and the one-line title under a poster's artwork, as [tv.own.owntv.ui.stage.StagePoster] draws them. */
@Composable
internal fun vodCaptionHeight(compact: Boolean): Dp {
    val measurer = rememberTextMeasurer()
    val style = stageText(if (compact) 15.5f else 17f, 600)
    val density = LocalDensity.current
    val line = remember(measurer, style, density) { with(density) { measurer.measure("Ag", style, maxLines = 1).size.height.toDp() } }
    return 12.mpx + line
}

/**
 * A title whose page is still loading: an empty plate exactly as big as its poster. Drawing nothing made
 * its row 0 high, so the rows below jumped up and then down again as the titles arrived.
 */
@Composable
internal fun VodPosterPlaceholder(width: Dp, height: Dp, caption: Dp) {
    Column {
        Box(Modifier.size(width, height).background(StageColors.Ink.copy(alpha = 0.06f), RoundedCornerShape(StageRadii.Poster.lookCorner)))
        Spacer(Modifier.height(caption))
    }
}

/** The first row to show so that [row] is on screen, moving as little as possible, when [rows] whole rows fit. */
internal fun firstRowShowing(row: Int, first: Int, rows: Int): Int = when {
    row < first -> row
    row > first + rows - 1 -> row - rows + 1
    else -> first
}

/** Where ▲ or ▼ goes from title [from]: the same column, the last title when the last row is shorter, null past either end. */
internal fun verticalStep(from: Int, down: Boolean, columns: Int, count: Int): Int? {
    val to = if (down) from + columns else from - columns
    return when {
        to < 0 -> null
        to < count -> to
        (count - 1) / columns > from / columns -> count - 1
        else -> null
    }
}

/** Shows title [i] without moving a list that already shows it. */
internal suspend fun LazyGridState.showItem(i: Int) {
    val info = layoutInfo
    val shown = info.visibleItemsInfo.firstOrNull { it.index == i }
    val still = shown != null && shown.offset.y >= info.viewportStartOffset && shown.offset.y + shown.size.height <= info.viewportEndOffset
    if (!still) scrollToItem(i)
}

/**
 * Moves the poster grid with ▲▼ by title number, as [VodStepper] does for the List view. The system's
 * focus search only knows the posters laid out, and the row above or below often was not: it then
 * took the nearest poster that was, in the first or the last column. Here the column is kept, whole rows
 * scroll, and a title still loading gets the focus when it arrives. A held key counts from [target], and
 * waits for a title that is not [loaded] yet, so it never outruns the list.
 */
@OptIn(ExperimentalFoundationApi::class)
internal class VodGridStepper(
    private val scope: CoroutineScope,
    private val loaded: (Int) -> Boolean,
    private val state: () -> LazyGridState,
) {
    private val requesters = HashMap<Int, FocusRequester>()
    fun focus(i: Int): FocusRequester = requesters.getOrPut(i) { FocusRequester() }
    var target: Int? = null
        private set
    private var job: Job? = null

    /** The grid's own scrolling when a poster takes focus: none while a step scrolls, else just enough to show it. */
    val scrollSpec = object : BringIntoViewSpec {
        override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = when {
            target != null -> 0f
            offset < 0f || size > containerSize -> offset
            offset + size > containerSize -> offset + size - containerSize
            else -> 0f
        }
    }

    /** ▲ or ▼ on title [index] of [count]; false when the key should leave the grid. */
    fun step(index: Int, down: Boolean, count: Int): Boolean {
        if (target?.let { it < count && !loaded(it) } == true) return true
        val columns = state().layoutInfo.maxSpan.coerceAtLeast(1)
        val to = verticalStep(target ?: index, down, columns, count) ?: return target != null || down
        stepTo(to)
        return true
    }

    fun stepTo(i: Int) {
        // A held key: the last step is still on its way, so this one doesn't glide, or the highlight lags behind.
        val held = target != null
        job?.cancel()
        target = i
        job = scope.launch {
            val me = coroutineContext[Job]
            try {
                val scroll = launch { runCatching { scrollToRowOf(i, glide = !held) } }
                // Its page can still be on its way from the database; the next key press ends the wait.
                var focused = false
                var frames = 0
                while (!focused && frames++ < FOCUS_WAIT_FRAMES) {
                    focused = runCatching { focus(i).requestFocus() }.getOrDefault(false)
                    withFrameNanos { }
                }
                scroll.join()
            } finally {
                if (job === me) target = null
            }
        }
    }

    private suspend fun scrollToRowOf(i: Int, glide: Boolean) {
        val grid = state()
        val info = grid.layoutInfo
        val columns = info.maxSpan.coerceAtLeast(1)
        val top = info.visibleItemsInfo.firstOrNull() ?: return grid.scrollToItem(i)
        val pitch = top.size.height + info.mainAxisItemSpacing
        val end = info.viewportEndOffset - info.afterContentPadding
        val rows = ((end + info.mainAxisItemSpacing + 1) / pitch).coerceAtLeast(1)
        // Mid-scroll the top row is partly gone; the first whole one is what the user sees as the top.
        val topRow = top.index / columns
        val first = if (top.offset.y < -1) topRow + 1 else topRow
        val to = firstRowShowing(i / columns, first, rows)
        val delta = top.offset.y + (to - topRow) * pitch
        if (delta == 0) return
        if (glide) grid.animateScrollBy(delta.toFloat(), tween(SCROLL_MS)) else grid.scrollBy(delta.toFloat())
    }

    private companion object {
        const val SCROLL_MS = 160
        /** About five seconds. */
        const val FOCUS_WAIT_FRAMES = 300
    }
}

/**
 * Holds focus while another category's titles load. Focus used to stay on a poster of the old category,
 * and when that poster went, the system put focus on the search field, or failed inside the grid's layout.
 */
internal class VodFocusPark {
    internal val requester = FocusRequester()

    /** True only while [take] moves focus here; no key can reach the spot otherwise. */
    var taking = false
        private set
    var focused by mutableStateOf(false)
        internal set

    fun take() {
        taking = true
        runCatching { requester.requestFocus() }
        taking = false
    }
}

@Composable
internal fun VodFocusParkSpot(park: VodFocusPark) {
    Box(
        Modifier
            .focusRequester(park.requester)
            .onFocusChanged { park.focused = it.isFocused }
            .focusProperties { canFocus = park.taking || park.focused }
            .focusable(),
    )
}

/** Returns once the list that replaces this one has arrived, or shortly after when none seems to come. */
internal suspend fun <T : Any> LazyPagingItems<T>.awaitNextList(idOf: (T) -> Long) {
    fun firstId() = if (itemCount > 0) peek(0)?.let(idOf) else null
    val old = firstId()
    withTimeoutOrNull(NEW_LIST_STARTS_MS) { snapshotFlow { loadState.refresh is LoadState.Loading || firstId() != old }.first { it } }
    withTimeoutOrNull(NEW_LIST_LOADS_MS) { snapshotFlow { loadState.refresh is LoadState.Loading }.first { !it } }
}

private const val NEW_LIST_STARTS_MS = 700L
private const val NEW_LIST_LOADS_MS = 10_000L
