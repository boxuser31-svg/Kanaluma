@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class) // flatMapLatest

package tv.own.owntv.features.epg

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import org.koin.core.context.GlobalContext
import tv.own.owntv.core.epg.EpgSource
import tv.own.owntv.core.epg.EpgSourceStore
import tv.own.owntv.core.repository.SourceRepository
import tv.own.owntv.core.settings.EpgAutoRefresh
import tv.own.owntv.core.settings.EpgRefresh
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.core.sync.AutoRefresh
import tv.own.owntv.core.sync.work.EpgSyncScheduler

/** The free guides the app starts with. epgshare01 first: it reaches further ahead, and the order is the priority. */
private val EPGSHARE = listOf("UK" to "UK1", "US" to "US2", "Hungary" to "HU1")
    .map { (name, file) -> "$name guide" to "https://epgshare01.online/epgshare01/epg_ripper_$file.xml.gz" }
private const val OPEN_EPG_US = "https://www.open-epg.com/files/unitedstates.xml.gz"
private val OPEN_EPG = listOf(
    "Open-EPG UK" to "https://www.open-epg.com/files/unitedkingdom.xml.gz",
    "Open-EPG Hungary" to "https://www.open-epg.com/files/hungary.xml.gz",
    "Open-EPG US" to OPEN_EPG_US,
)
private val PRELOADED = (EPGSHARE + OPEN_EPG).mapTo(HashSet()) { it.second }

/** Every guide's refresh when nothing else was chosen for it. */
internal val DAILY = EpgRefresh(EpgAutoRefresh.HOURS_24)

/** What a guide without a choice of its own starts on. The US Open-EPG file is over 40 MB, so that one waits to be asked for. */
internal fun startingRefresh(url: String): EpgRefresh = if (url == OPEN_EPG_US) EpgRefresh.OFF else DAILY

/** The refresh to store for [source], or null to leave it. [upgrade]: the one time an "off" from before this existed is turned on. */
internal fun refreshToStore(source: EpgSource, stored: EpgRefresh?, upgrade: Boolean): EpgRefresh? = when {
    stored == null -> startingRefresh(source.url)
    upgrade && stored.mode == EpgAutoRefresh.OFF -> startingRefresh(source.url).takeIf { it != stored }
    else -> null
}

/**
 * Guides that keep themselves up to date: the preloaded feeds, a 24-hour refresh for every guide that has
 * none chosen, and a check in the background, since core only looks when the app opens or comes back.
 */
object GuideAutoSync {
    suspend fun run(context: Context) {
        val koin = GlobalContext.get()
        val store = koin.get<EpgSourceStore>()
        val settings = koin.get<SettingsRepository>()
        val playlists = koin.get<SourceRepository>()
        val scheduler = koin.get<EpgSyncScheduler>()
        val prefs = context.getSharedPreferences("preloaded_guides", Context.MODE_PRIVATE)

        // Each set once, so a guide the user deletes stays deleted.
        for ((flag, guides) in listOf("added" to EPGSHARE, "open_epg_added" to OPEN_EPG)) {
            if (prefs.getBoolean(flag, false)) continue
            guides.forEach { (name, url) -> store.ensure(name, url) }
            prefs.edit().putBoolean(flag, true).apply()
        }

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "guide-refresh-check",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<GuideRefreshWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build(),
        )

        // A guide keeps only the channels the playlists have, so nothing is fetched before one has loaded.
        val playlistLoaded = settings.activeProfileId
            .flatMapLatest { pid -> if (pid < 0) flowOf(emptyList()) else playlists.observeSources(pid) }
            .map { list -> list.any { it.lastSyncAt != null } }
            .distinctUntilChanged()
        combine(store.sources, playlistLoaded) { guides, loaded -> if (loaded) guides else emptyList() }.collectLatest { guides ->
            if (guides.isEmpty()) return@collectLatest
            delay(2_000) // whoever just added a guide stores its own choice first
            val upgrade = !prefs.getBoolean("daily_default", false)
            val stored = settings.epgAutoRefresh.first()
            guides.forEach { guide ->
                val refresh = refreshToStore(guide, stored[guide.id], upgrade) ?: return@forEach
                settings.setEpgAutoRefresh(guide.id, refresh)
                // A guide added by hand or with a playlist is fetched by what added it.
                if (refresh == DAILY && guide.lastSyncAt == null && guide.url in PRELOADED) {
                    scheduler.enqueueSync(guide.id, AutoRefresh.REASON, policy = ExistingWorkPolicy.KEEP)
                }
            }
            if (upgrade) prefs.edit().putBoolean("daily_default", true).apply()
        }
    }
}

/** Every few hours: core's own check, which refreshes what is older than its setting and waits while something plays. */
class GuideRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        GlobalContext.get().get<AutoRefresh>().check(includeStartup = false)
        return Result.success()
    }
}
