package tv.own.owntv.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.size.Dimension
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import java.io.IOException

/**
 * Asks TMDB for a picture in the size it is shown at. Playlists link posters 600 wide, or in full size, and a
 * poster in the grid is a third of that: several times the bytes to download and to decode for every tile.
 * A size TMDB does not have for a picture falls back to the playlist's own link.
 */
internal class TmdbSizeInterceptor : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val width = (chain.size.width as? Dimension.Pixels)?.px
        val height = (chain.size.height as? Dimension.Pixels)?.px
        val url = chain.request.data.toString()
        val smaller = if (width == null || height == null) null else tmdbUrlFor(url, width, height)
        if (smaller == null) return chain.proceed()
        val result = chain.withRequest(chain.request.newBuilder().data(smaller).build()).proceed()
        // Not for a connection that failed: the same host would only be waited for twice.
        return if (result is ErrorResult && result.throwable !is IOException) chain.proceed() else result
    }
}

private val TmdbPicture = Regex("""^(https?://image\.tmdb\.org/t/p/)([a-z0-9_]+)(/[^/]+\.(?:jpg|jpeg|png|webp))$""", RegexOption.IGNORE_CASE)

/** The widths TMDB makes of a picture that is wider than what it is shown at. */
private val TmdbWidths = listOf(185, 342, 500, 780, 1280)

/** [url] in the smallest TMDB size that still fills [width] × [height] pixels, or null to leave it as it is. */
internal fun tmdbUrlFor(url: String, width: Int, height: Int): String? {
    val (base, size, file) = TmdbPicture.matchEntire(url)?.destructured ?: return null
    val has = if (size == "original") Int.MAX_VALUE else Regex("""^w(\d+)""").find(size)?.groupValues?.get(1)?.toIntOrNull() ?: return null
    // A wide picture ("original" and w1280 are backdrops too) in an upright place is filled by its height, at 16:9.
    val upright = height > width
    val need = when {
        !upright -> width
        has >= 1280 -> maxOf(width, height * 16 / 9)
        else -> maxOf(width, height * 2 / 3)
    }
    val fits = TmdbWidths.firstOrNull { it >= need } ?: return null
    return if (fits < has) "${base}w$fits$file" else null
}

/** How long the titles must stand still before the next ones are fetched, so a held key fetches only what it stops at. */
private const val PRELOAD_SETTLE_MS = 150L
private const val PRELOAD_ROWS = 2

/** The items to fetch ahead: [ahead] past the last one shown, or before the first one when moving [up]. */
internal fun preloadRange(first: Int, last: Int, count: Int, ahead: Int, up: Boolean): IntRange =
    if (up) maxOf(0, first - ahead) until first else (last + 1)..minOf(count - 1, last + ahead)

/** Fetches the posters of the next two rows while the ones on screen are looked at. [urlAt] must not load a page. */
@Composable
internal fun PreloadPosters(grid: LazyGridState, list: LazyListState, usesList: Boolean, count: Int, urlAt: (Int) -> String?) {
    val context = LocalPlatformContext.current
    val itemCount by rememberUpdatedState(count)
    val url by rememberUpdatedState(urlAt)
    LaunchedEffect(grid, list, usesList) {
        val loader = SingletonImageLoader.get(context)
        var lastFirst = 0
        val asked = LinkedHashSet<String>()
        snapshotFlow {
            if (usesList) {
                val shown = list.layoutInfo.visibleItemsInfo
                // A list row's poster is 66 × 99 of its 118 height.
                if (shown.isEmpty()) null else PosterWindow(shown.first().index, shown.last().index, shown.size, shown.first().size * 66 / 118)
            } else {
                val shown = grid.layoutInfo.visibleItemsInfo
                if (shown.isEmpty()) null else PosterWindow(shown.first().index, shown.last().index, PRELOAD_ROWS * (shown.maxOf { it.column } + 1), shown.first().size.width)
            }
        }.distinctUntilChanged().collectLatest { window ->
            if (window == null || window.posterWidth <= 0) return@collectLatest
            delay(PRELOAD_SETTLE_MS)
            val up = window.first < lastFirst
            lastFirst = window.first
            for (i in preloadRange(window.first, window.last, itemCount, window.ahead, up)) {
                val poster = url(i)?.takeIf { it.isNotBlank() } ?: continue
                if (!asked.add(poster)) continue
                if (asked.size > 400) asked.remove(asked.first())
                loader.enqueue(ImageRequest.Builder(context).data(poster).size(window.posterWidth, window.posterWidth * 3 / 2).build())
            }
        }
    }
}

private data class PosterWindow(val first: Int, val last: Int, val ahead: Int, val posterWidth: Int)
