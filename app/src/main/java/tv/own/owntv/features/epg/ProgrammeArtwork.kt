package tv.own.owntv.features.epg

import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import org.koin.compose.koinInject
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.metadata.MetadataImages
import tv.own.owntv.core.metadata.MetadataProvider
import tv.own.owntv.core.metadata.MetadataSearchResult
import tv.own.owntv.core.metadata.TitleNormalizer
import tv.own.owntv.core.settings.SettingsRepository

/** How long the cursor rests on a programme before its picture is asked for, so scrolling costs nothing. */
private const val ART_DELAY_MS = 700L

/** A film slot is at least this long; anything shorter is only looked up as a series. */
private const val FILM_MIN_MS = 75L * 60 * 1000

/** The answers so far, "no picture" (an empty address) included. Failed lookups are not kept. */
private val artCache = LruCache<ArtQuery, String>(500)

internal data class ArtQuery(val title: String, val year: Int?, val film: Boolean, val maybeFilm: Boolean)

/** What to look up for a programme, or null when it has no usable title. */
internal fun artQuery(title: String, year: Int?, categories: String?, episode: String?, durationMs: Long): ArtQuery? {
    val clean = TitleNormalizer.normalize(title.replaceFirst(LISTING_PREFIX, ""))
    if (clean.query.isBlank()) return null
    val knownYear = year ?: clean.year
    val filmCategory = categories != null && FILM_CATEGORY.containsMatchIn(categories)
    val longSingle = episode == null && durationMs >= FILM_MIN_MS
    val film = episode == null && (filmCategory || (longSingle && knownYear != null))
    return ArtQuery(clean.query, knownYear, film, film || longSingle)
}

// "New: Friends", "FILM: Toy Story" — words the listings add in front of a title.
private val LISTING_PREFIX = Regex("""(?i)^\s*(?:new|film|movie|live|premiere)\s*:\s*""")
private val FILM_CATEGORY = Regex("""(?i)\b(?:movies?|films?|játékfilm)\b""")

/** Letters and digits only, so "Law & Order" and "law and order" compare as the same title. */
internal fun artTitleKey(title: String): String =
    title.lowercase().replace("&", "and").filter { it.isLetterOrDigit() }

/**
 * The hit that really is this title. A wrong picture is worse than none, so the title has to be the same;
 * the one exception is a longer title with a single hit, which is how a translated title comes back.
 */
internal fun pickArt(title: String, hits: List<MetadataSearchResult>): MetadataSearchResult? {
    val key = artTitleKey(title)
    val same = hits.filter { artTitleKey(it.title) == key || it.originalTitle?.let(::artTitleKey) == key }
    return same.filter { it.posterPath != null }.maxByOrNull { it.popularity }
        ?: hits.singleOrNull()?.takeIf { same.isEmpty() && key.length >= 8 }
}

/** The programme's poster from TMDB, else TVmaze; null while looking, when there is none, or with TMDB off. */
@Composable
internal fun rememberProgrammeArt(programme: EpgProgrammeEntity?): String? {
    val provider: MetadataProvider = koinInject()
    val settings: SettingsRepository = koinInject()
    val client: OkHttpClient = koinInject()
    val query = programme?.let { artQuery(it.title, it.year, it.categories, it.episode, it.stopMs - it.startMs) }
    // The query travels with its answer, so the last programme's picture never shows on the next one.
    val found by produceState<Pair<ArtQuery, String>?>(null, query) {
        value = null
        if (query == null || !settings.metadataConfig().enabled) return@produceState
        val url = artCache.get(query) ?: run {
            delay(ART_DELAY_MS)
            findArt(query, provider, client)?.also { artCache.put(query, it) }
        }
        value = url?.let { query to it }
    }
    return found?.takeIf { it.first == query }?.second?.takeIf { it.isNotEmpty() }
}

/** A picture's address, "" when nobody has one, or null when a lookup failed and is worth trying again. */
private suspend fun findArt(query: ArtQuery, provider: MetadataProvider, client: OkHttpClient): String? {
    var failed = false
    suspend fun film(): String? {
        val hits = provider.searchMovie(query.title, query.year)
        if (hits == null) failed = true
        return MetadataImages.poster(hits?.let { pickArt(query.title, it) }?.posterPath)
    }
    suspend fun series(): String? {
        // No year: a guide gives the episode's, TMDB wants the first one.
        val hits = provider.searchTv(query.title)
        if (hits == null) failed = true
        MetadataImages.poster(hits?.let { pickArt(query.title, it) }?.posterPath)?.let { return it }
        return try {
            tvMazePoster(query.title, client)
        } catch (_: IOException) {
            failed = true
            null
        }
    }
    val url = if (query.film) film() ?: series() else series() ?: if (query.maybeFilm) film() else null
    return url ?: if (failed) null else ""
}

/** TVmaze's poster for a series of exactly this name. Free, without a key. */
private suspend fun tvMazePoster(title: String, client: OkHttpClient): String? = runInterruptible(Dispatchers.IO) {
    val url = "https://api.tvmaze.com/singlesearch/shows".toHttpUrl().newBuilder().addQueryParameter("q", title).build()
    client.newCall(Request.Builder().url(url).build()).execute().use { response ->
        if (response.code == 404) return@use null
        if (!response.isSuccessful) throw IOException()
        try {
            val show = JSONObject(response.body.string())
            if (artTitleKey(show.optString("name")) != artTitleKey(title)) return@use null
            show.optJSONObject("image")?.optString("medium")?.takeIf { it.startsWith("https://") }
        } catch (_: JSONException) {
            null
        }
    }
}
