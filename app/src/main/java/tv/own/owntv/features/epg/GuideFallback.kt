@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package tv.own.owntv.features.epg

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import tv.own.owntv.core.customize.CustomizationStore
import tv.own.owntv.core.customize.CustomizeKeys
import tv.own.owntv.core.database.dao.ChannelDao
import tv.own.owntv.core.database.dao.EpgDao
import tv.own.owntv.core.database.dao.SourceDao
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.matchName
import tv.own.owntv.core.epg.EpgMatcher
import tv.own.owntv.core.epg.EpgSourceStore
import tv.own.owntv.core.epg.GuideCandidates
import tv.own.owntv.core.epg.GuideMatches
import tv.own.owntv.core.live.LiveEpgReader
import tv.own.owntv.core.live.WatchSession
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.repository.EpgRepository
import tv.own.owntv.core.repository.activeSourceIds
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.core.sync.EpgActivityTracker
import tv.own.owntv.core.sync.work.EpgSyncScheduler

/** A guide this gave a channel, and when. */
internal data class FoundGuide(val id: String, val at: Long)

/** What this did for one profile: guides it chose, ones that turned out empty, and channels the user wants left alone. */
internal data class FallbackState(
    val found: Map<String, FoundGuide> = emptyMap(),
    val empty: Map<String, Set<String>> = emptyMap(),
    val leaveAlone: Set<String> = emptySet(),
) {
    fun toJson(): String = JSONObject()
        .put(FOUND, JSONObject().also { o -> found.forEach { (k, g) -> o.put(k, JSONObject().put(ID, g.id).put(AT, g.at)) } })
        .put(EMPTY, JSONObject().also { o -> empty.forEach { (k, ids) -> o.put(k, JSONArray(ids.toList())) } })
        .put(ALONE, JSONArray(leaveAlone.toList())).toString()

    companion object {
        private const val FOUND = "found"
        private const val EMPTY = "empty"
        private const val ALONE = "alone"
        private const val ID = "id"
        private const val AT = "at"
        private fun JSONArray?.strings(): Set<String> = if (this == null) emptySet() else (0 until length()).mapTo(LinkedHashSet()) { getString(it) }

        fun parse(raw: String?): FallbackState = runCatching {
            val o = JSONObject(raw!!)
            val found = o.getJSONObject(FOUND)
            val empty = o.getJSONObject(EMPTY)
            FallbackState(
                found.keys().asSequence().associateWith { k -> found.getJSONObject(k).let { FoundGuide(it.getString(ID), it.getLong(AT)) } },
                empty.keys().asSequence().associateWith { empty.optJSONArray(it).strings() },
                o.optJSONArray(ALONE).strings(),
            )
        }.getOrDefault(FallbackState())
    }
}

/** What to do about one channel's guide. */
internal enum class GuideNeed { NONE, WAIT, SEARCH, OWN_IS_BACK }

/**
 * [chosen] is the guide the channel was matched to, [found] the one this gave it, [own] its playlist's. A guide the
 * user chose is never touched, and one given here is judged only after its source has synced again ([syncedSince]).
 */
internal fun guideNeed(chosen: String?, found: FoundGuide?, own: String?, hasProgrammes: (String) -> Boolean, syncedSince: (FoundGuide) -> Boolean, newOrder: Boolean): GuideNeed = when {
    chosen != null && chosen != found?.id -> GuideNeed.NONE
    own != null && hasProgrammes(own) -> if (chosen != null) GuideNeed.OWN_IS_BACK else GuideNeed.NONE
    chosen == null || found == null -> GuideNeed.SEARCH
    hasProgrammes(chosen) -> if (newOrder) GuideNeed.SEARCH else GuideNeed.NONE
    syncedSince(found) -> GuideNeed.SEARCH
    else -> GuideNeed.WAIT
}

/**
 * [found] without the ones that would reach another channel. Core also reads a match for a channel of another
 * playlist with the same provider number or name, so that a re-added playlist keeps its matches. Two providers
 * may use one number for different channels, and a channel with a working guide must keep it.
 */
internal fun safeFinds(found: Map<String, String>, channels: List<ChannelEntity>, matches: Map<String, String>, upcoming: Set<String>): Map<String, String> {
    if (found.isEmpty()) return found
    val names = channels.associate { CustomizeKeys.channel(it) to EpgMatcher.normalizeForEpg(it.matchName) }
    val open = channels.filter { CustomizeKeys.channel(it).let { key -> key !in matches && key !in found } }
    val byTail = open.groupBy { CustomizeKeys.tailOf(CustomizeKeys.channel(it)) }
    val byName = open.groupBy { names.getValue(CustomizeKeys.channel(it)) }
    fun hasGuide(channel: ChannelEntity) = channel.epgChannelId?.trim()?.lowercase()?.let { it in upcoming } == true
    return found.filterKeys { key ->
        val tail = CustomizeKeys.tailOf(key)
        byTail[tail].orEmpty().none { hasGuide(it) || names[CustomizeKeys.channel(it)] != names[key] } &&
            byName[EpgMatcher.normalizeForEpg(tail)].orEmpty().none(::hasGuide)
    }
}

/**
 * A channel without a guide is looked up by name in the other guide sources, in their order: the first with a
 * sure match gives its guide, and when that one stays empty after a sync the next source is tried.
 */
class GuideFallback(
    context: Context,
    private val settings: SettingsRepository,
    private val customize: CustomizationStore,
    private val channelDao: ChannelDao,
    private val sourceDao: SourceDao,
    private val epgDao: EpgDao,
    private val feeds: EpgSourceStore,
    private val matches: GuideMatches,
    private val epgRepository: EpgRepository,
    private val scheduler: EpgSyncScheduler,
    private val activity: EpgActivityTracker,
    private val watch: WatchSession,
    private val liveEpgReader: LiveEpgReader,
) {
    private val prefs = context.getSharedPreferences("guide_fallback", Context.MODE_PRIVATE)
    private val _on = MutableStateFlow(prefs.getBoolean(ON, true))
    val on = _on.asStateFlow()

    private val _changed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** Channels were given another guide, or their own back. */
    val changed = _changed.asSharedFlow()

    fun turn(on: Boolean) { prefs.edit().putBoolean(ON, on).apply(); _on.value = on }

    private fun state(profile: Long) = FallbackState.parse(prefs.getString(STATE + profile, null))
    private fun save(profile: Long, state: FallbackState) = prefs.edit().putString(STATE + profile, state.toJson()).apply()

    /** The user picked a guide for this channel, or (null) went back to the automatic one: neither is changed here again. */
    fun userChose(profile: Long, channelKey: String, guideId: String?) = synchronized(this) {
        val s = state(profile)
        save(profile, s.copy(found = s.found - channelKey, leaveAlone = if (guideId == null) s.leaveAlone + channelKey else s.leaveAlone - channelKey))
    }

    /** The guides given here for [profile], by channel: no choice of the user's. */
    fun foundBy(profile: Long): Map<String, String> = synchronized(this) { state(profile) }.found.mapValues { it.value.id }

    /** Programmes of guides no channel uses yet, from the copies of the last downloads, for Switch guide to show. */
    suspend fun load(ids: Set<String>) { if (ids.isNotEmpty()) epgRepository.storeProgrammesForIdsFromCache(ids) }

    /** For the life of the app: after every guide sync, a new order or turning it on, once nothing plays. */
    suspend fun run() {
        combine(activity.active.map { it.isEmpty() }.distinctUntilChanged(), feeds.sources.map { l -> l.map { it.id } }.distinctUntilChanged(), on, settings.activeProfileId.distinctUntilChanged()) { idle, order, on, profile ->
            Triple(idle && on && order.isNotEmpty(), order, profile)
        }.collectLatest { (go, order, profile) ->
            if (!go || profile < 0) return@collectLatest
            delay(SETTLE_MS)
            watch.watching.first { it.isEmpty() }
            try {
                pass(profile, order)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "guide fallback failed", e)
            }
        }
    }

    private suspend fun pass(profile: Long, order: List<Long>) = withContext(Dispatchers.Default) {
        val playlists = activeSourceIds(settings, sourceDao, profile, MediaType.LIVE)
        val all = GuideCandidates(epgDao).all()
        if (playlists.isEmpty() || all.isEmpty()) return@withContext
        val withProgrammes = all.filter { it.hasProgrammes }.mapTo(HashSet()) { it.epgChannelId }
        val cust = customize.observe(profile, MediaType.LIVE).first()
        val orderText = order.joinToString(",")
        val newOrder = prefs.getString(ORDER + profile, orderText) != orderText
        val before = synchronized(this@GuideFallback) { state(profile) }
        val lastSync = feeds.getAll().associate { it.id to (it.lastSyncAt ?: 0L) }
        val idsOf = (order + sourceDao.allSourceIds()).distinct().associateWith { epgDao.epgChannelIdsForSource(it).toHashSet() }
        fun syncedSince(g: FoundGuide) = System.currentTimeMillis() - g.at > GIVE_UP_MS || idsOf.any { (feed, ids) -> g.id in ids && (lastSync[feed] ?: 0L) > g.at }

        val empty = (if (newOrder) emptyMap() else before.empty).toMutableMap()
        val clear = HashSet<String>()
        val search = ArrayList<ChannelEntity>()
        val channels = channelDao.allForSources(playlists, MAX_CHANNELS)
        for (ch in channels) {
            val key = CustomizeKeys.channel(ch)
            if (key in cust.hiddenItems || key in before.leaveAlone) continue
            val chosen = cust.epgMatchResolver.epgIdFor(ch)?.trim()?.lowercase()
            val found = before.found[key]
            when (guideNeed(chosen, found, ch.epgChannelId?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }, withProgrammes::contains, ::syncedSince, newOrder)) {
                GuideNeed.OWN_IS_BACK -> clear += key
                GuideNeed.SEARCH -> {
                    if (chosen != null && chosen !in withProgrammes) empty[key] = empty[key].orEmpty() + chosen
                    search += ch
                }
                GuideNeed.NONE, GuideNeed.WAIT -> Unit
            }
        }
        // The same channels against the same guides give the same answer: not worked out again after every sync.
        val question = listOf(search.map { it.id }, all.map { it.epgChannelId }.toSet(), orderText, empty).hashCode()
        if (search.isNotEmpty() && clear.isEmpty() && question == prefs.getInt(ASKED + profile, 0)) return@withContext

        val picked = HashMap<String, String>()
        var left: List<ChannelEntity> = search
        for (ids in idsOf.values) {
            if (left.isEmpty()) break
            val prepared = EpgMatcher.prepare(all.filter { it.epgChannelId in ids }.sortedByDescending { it.hasProgrammes }.map { EpgMatcher.Candidate(it.epgChannelId, it.displayName) })
            val best = EpgMatcher.bestEpgMatchBulk(left.map { it.matchName }, prepared, EpgMatcher.AUTO_THRESHOLD)
            left = left.filterIndexed { i, ch ->
                val key = CustomizeKeys.channel(ch)
                val id = best[i]?.epgChannelId?.takeIf { it !in empty[key].orEmpty() } ?: return@filterIndexed true
                picked[key] = id
                false
            }
        }
        // Nowhere to be found any more: back to the channel's own guide.
        left.forEach { ch -> CustomizeKeys.channel(ch).let { if (it in before.found) clear += it } }
        // One that would also change another playlist's channel is not used, nor kept from before.
        val safe = safeFinds(picked, channels, cust.epgMatches - clear, withProgrammes)
        picked.keys.forEach { if (it !in safe && it in before.found) clear += it }
        val changed = safe.filter { (key, id) -> before.found[key]?.id != id }

        val now = System.currentTimeMillis()
        synchronized(this@GuideFallback) {
            // Read again: the user may have picked a guide while this was matching.
            val s = state(profile)
            save(profile, s.copy(found = s.found - clear + changed.filterKeys { it !in s.leaveAlone }.mapValues { FoundGuide(it.value, now) }, empty = empty))
        }
        prefs.edit().putString(ORDER + profile, orderText).putInt(ASKED + profile, question).apply()
        Log.i(TAG, "guide fallback searched=${search.size} given=${changed.size} cleared=${clear.size}")
        // Only over what was there when this began, never over a pick made meanwhile.
        val current = customize.observe(profile, MediaType.LIVE).first().epgMatches
        val give = changed.filterKeys { current[it] == cust.epgMatches[it] }
        if (clear.isNotEmpty()) customize.update(profile, MediaType.LIVE) { it.copy(epgMatches = it.epgMatches - clear) }
        if (give.isEmpty()) { if (clear.isNotEmpty()) { liveEpgReader.clearCache(); _changed.tryEmit(Unit) }; return@withContext }
        if (give.size <= FEW) {
            matches.match(profile, give)
        } else {
            // Many at once would not fit in memory read from the copies: their sources are synced instead, which stores as it reads.
            customize.update(profile, MediaType.LIVE) { it.copy(epgMatches = it.epgMatches + give) }
            val wanted = give.values.toSet()
            order.filter { feed -> idsOf[feed].orEmpty().any(wanted::contains) }.forEach { scheduler.enqueueAfterRunning(it, REASON, epgDao.countForSources(listOf(it))) }
        }
        liveEpgReader.clearCache()
        _changed.tryEmit(Unit)
    }

    private companion object {
        const val TAG = "GuideFallback"
        const val REASON = "fallback"
        const val ON = "on"
        const val STATE = "state_"
        const val ORDER = "order_"
        const val ASKED = "asked_"
        const val SETTLE_MS = 25_000L
        const val GIVE_UP_MS = 36L * 3600 * 1000
        const val MAX_CHANNELS = 20_000
        const val FEW = 120
    }
}
