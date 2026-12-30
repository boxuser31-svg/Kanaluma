package tv.own.owntv.features.nasbackup

import android.content.Context
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.koin.core.context.GlobalContext
import tv.own.owntv.core.backup.BackupContainer
import tv.own.owntv.core.backup.BackupCrypto
import tv.own.owntv.core.backup.BackupManager
import tv.own.owntv.core.customize.CustomizationStore
import tv.own.owntv.core.customize.SectionCustomizations
import tv.own.owntv.core.database.dao.ProfileDao
import tv.own.owntv.core.database.dao.SourceDao
import tv.own.owntv.core.download.DownloadServer
import tv.own.owntv.core.download.DownloadServerProfileStore
import tv.own.owntv.core.live.WatchSession
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.repository.SeriesRepository
import tv.own.owntv.core.sync.ImportFinalizer
import tv.own.owntv.core.sync.SyncContentTypes
import tv.own.owntv.core.sync.work.CatalogSyncScheduler
import tv.own.owntv.features.epg.GuideFallback

/** One device's latest copy of one profile. [group] stands for the profile's name: only the same name is merged. */
internal data class NasSyncFile(val name: String, val device: String, val group: String, val at: Long)

private const val PREFIX = "KanalumaSync_"
private const val SUFFIX = ".own"
private const val STAMP = "yyyyMMdd-HHmmss"

internal fun sha(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(Locale.ROOT, it) }

internal fun syncGroup(profileName: String): String = sha(profileName.trim().lowercase()).take(8)

internal fun syncName(device: String, group: String, at: Long): String =
    PREFIX + device + "_" + group + "_" + SimpleDateFormat(STAMP, Locale.ROOT).format(Date(at)) + SUFFIX

/** Null for any other file, so nothing else in the folder is read or deleted. */
internal fun parseSyncName(name: String): NasSyncFile? {
    if (!name.startsWith(PREFIX) || !name.endsWith(SUFFIX)) return null
    val parts = name.removePrefix(PREFIX).removeSuffix(SUFFIX).split('_')
    if (parts.size < 3 || parts.last().length != STAMP.length || parts[parts.size - 2].length != 8) return null
    val device = parts.dropLast(2).joinToString("_").ifEmpty { return null }
    val at = runCatching { SimpleDateFormat(STAMP, Locale.ROOT).apply { isLenient = false }.parse(parts.last())?.time }.getOrNull() ?: return null
    return NasSyncFile(name, device, parts[parts.size - 2], at)
}

/** The newest file of every other device in [group] that this device has not merged yet ([merged]: device to file name). */
internal fun toMerge(files: List<NasSyncFile>, self: String, group: String, merged: (String) -> String?): List<NasSyncFile> =
    files.filter { it.device != self && it.group == group }.groupBy { it.device }.values
        .map { of -> of.maxBy { it.at } }.filter { merged(it.device) != it.name }.sortedBy { it.at }

/**
 * [value] as text, without what differs between two files that say the same: the order of its fields, the salt, and
 * what a device measures or notes by itself. Two devices would otherwise answer each other's files for ever.
 */
internal fun plainForm(value: Any?, unseal: (JSONObject) -> String): String = when (value) {
    is JSONObject ->
        if (value.has("iv") && value.has("ct")) unseal(value)
        else value.keys().asSequence().filterNot { it in PASSING }.sorted().joinToString(",", "{", "}") { it + ":" + plainForm(value.opt(it), unseal) }
    is JSONArray -> (0 until value.length()).joinToString(",", "[", "]") { plainForm(value.opt(it), unseal) }
    is String -> inner(value)?.let { plainForm(it, unseal) } ?: value
    else -> value.toString()
}

/** Some fields are JSON written as text. */
private fun inner(text: String): Any? = when (text.trimStart().firstOrNull()) {
    '{' -> runCatching { JSONObject(text) }.getOrNull()
    '[' -> runCatching { JSONArray(text) }.getOrNull()
    else -> null
}

private const val CHANGED = "kanalumaChanged"
private const val SETTINGS = "kanalumaSettings"
private const val SHOWN_PLAYLIST = "defaultSourceId"
private val PASSING = setOf("crypto", "lastSyncAt", "lastError", "maxConnections", "maxConnectionsProbedAt", "hlsSupported", CHANGED)

/**
 * The parts core replaces as a whole. Favourites, history and positions carry a time each and need no help; these
 * do not, so each file says when its part was last changed by its user and only a newer one is let in.
 */
internal enum class SyncPart(val section: BackupManager.Section, val fields: List<String>) {
    CUSTOMIZE(BackupManager.Section.CUSTOMIZE, listOf("customizations", "homeConfigs", "hideNewCategories", "tmdbOverrides")),
    SOURCES(BackupManager.Section.SOURCES, listOf("sources", "epgSources", "playlistAutoRefresh", "epgAutoRefresh", "epgUseLogos", "defaultSourceId")),
}

/**
 * This, with everything [before] had hidden hidden as well. A device that joins takes the others' choices as a
 * whole, and the groups and channels it had hidden until then must not come back with them.
 */
internal fun SectionCustomizations.keepingHidden(before: SectionCustomizations): SectionCustomizations =
    copy(hiddenCategories = hiddenCategories + before.hiddenCategories, hiddenItems = before.hiddenItems + hiddenItems)

/** When a part was last changed here: now when it [says] something else than last time, and never on a device just joining. */
internal fun changedAt(says: String, before: String?, beforeAt: Long, joining: Boolean, now: Long): Long = when {
    before == null -> if (joining) 0L else now
    says != before -> now
    else -> beforeAt
}

enum class NasSyncProblem { UNREACHABLE, PASSWORD, FAILED }

data class NasSyncStatus(
    val on: Boolean = false,
    val busy: Boolean = false,
    val lastAt: Long = 0L,
    /** Other devices seen in the folder with a profile of the same name. */
    val devices: Int = 0,
    /** Others are there, but only with profiles of another name. */
    val otherNames: Boolean = false,
    val problem: NasSyncProblem? = null,
    /** Settings are shared as well. */
    val settings: Boolean = false,
)

/**
 * Devices kept the same through the backup folder on the NAS. Each writes its own file there and merges the
 * others' into itself with core's merge, the one Local sync uses: the newest change wins and what was removed
 * stays removed. No device ever writes another's file, so two at once cannot damage anything.
 */
class NasSync(
    context: Context,
    private val store: NasBackupStore,
    private val backups: BackupManager,
    private val series: SeriesRepository,
    private val guides: GuideFallback,
    private val server: DownloadServer,
    private val servers: DownloadServerProfileStore,
    private val upload: NasUpload,
    private val profiles: ProfileDao,
    private val sources: SourceDao,
    private val importFinalizer: ImportFinalizer,
    private val catalogSync: CatalogSyncScheduler,
    private val watch: WatchSession,
    private val customize: CustomizationStore,
) {
    private val prefs = context.getSharedPreferences("nas_sync", Context.MODE_PRIVATE)
    private val cache = context.cacheDir
    private val lock = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val shared: SettingsShare = GlobalContext.get().get()
    private val _status = MutableStateFlow(NasSyncStatus(on = prefs.getBoolean(ON, false), lastAt = prefs.getLong(LAST, 0L), settings = shared.on))
    val status = _status.asStateFlow()

    fun turn(on: Boolean) {
        prefs.edit().putBoolean(ON, on).apply()
        _status.value = _status.value.copy(on = on, problem = null)
        if (on) syncNow()
    }

    /** Settings shared from now on, starting [how] the user chose; null stops it and leaves every setting as it is. */
    suspend fun shareSettings(how: SettingsStart?) {
        lock.withLock {
            if (how == null) shared.stop()
            else {
                val here = store.config.value.profiles.mapNotNull { id -> profiles.getById(id)?.let { id to syncGroup(it.name) } }.toMap()
                shared.start(how, here)
                // The others' files may have been merged before their settings were wanted.
                prefs.edit().apply { prefs.all.keys.filter { it.startsWith(MERGED) }.forEach(::remove) }.apply()
            }
            _status.value = _status.value.copy(settings = shared.on)
        }
        syncNow()
    }

    fun syncNow() { scope.launch { pass() } }

    /** Main thread, once. When the app opens, every quarter of an hour while it is open, after watching, and when it closes. */
    fun start() {
        var job: Job? = null
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                job?.cancel()
                job = scope.launch {
                    delay(OPEN_MS)
                    while (true) {
                        if (watch.watching.value.isEmpty()) pass()
                        delay(EVERY_MS)
                    }
                }
            }

            override fun onStop(owner: LifecycleOwner) {
                job?.cancel()
                job = scope.launch { delay(CLOSE_MS); pass() }
            }
        })
        scope.launch {
            watch.watching.map { it.isEmpty() }.distinctUntilChanged().drop(1).collect { stopped -> if (stopped) { delay(CLOSE_MS); pass() } }
        }
    }

    private suspend fun pass() = lock.withLock {
        val config = store.config.value
        if (!_status.value.on || !config.ready) return@withLock
        _status.value = _status.value.copy(busy = true)
        var problem: NasSyncProblem? = null
        try {
            problem = exchange(config)
            if (problem == null) prefs.edit().putLong(LAST, System.currentTimeMillis()).apply()
        } catch (e: CancellationException) {
            _status.value = _status.value.copy(busy = false)
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "NAS sync failed: ${e.javaClass.simpleName}")
            problem = problemOf(e)
        }
        _status.value = _status.value.copy(busy = false, problem = problem, lastAt = prefs.getLong(LAST, 0L))
    }

    private fun problemOf(e: Throwable) = when (e) {
        is BackupManager.WrongPasswordException -> NasSyncProblem.PASSWORD
        is IOException -> NasSyncProblem.UNREACHABLE
        else -> NasSyncProblem.FAILED
    }

    private suspend fun exchange(config: NasBackupConfig): NasSyncProblem? {
        val nas = servers.byId(config.serverId)?.takeUnless { it.readOnly } ?: throw IOException("No server")
        val password = store.password() ?: throw IOException("No password")
        val files = server.entries(nas, config.folders).filterNot { it.folder }.mapNotNull { parseSyncName(it.name) }
        var problem: NasSyncProblem? = null
        var received = false
        val groups = HashSet<String>()
        for (id in config.profiles) {
            val profile = profiles.getById(id) ?: continue
            val group = syncGroup(profile.name).also(groups::add)
            val waiting = toMerge(files, store.device, group) { prefs.getString(merged(group, it), null) }
            var mine = write(id, group, password, joining = files.any { it.device != store.device && it.group == group })
            try {
                var any = false
                for (file in waiting) {
                    val copy = File(folder(), file.name)
                    try {
                        val bytes = server.read(nas, server.fileUrl(nas, config.folders, file.name), MAX_BYTES) ?: throw IOException("Too large")
                        withContext(Dispatchers.IO) { copy.apply { parentFile?.mkdirs() }.writeBytes(bytes) }
                        merge(copy, id, group, password)
                        prefs.edit().putString(merged(group, file.device), file.name).apply()
                        any = true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // One device's file must not stop the others, nor this device's own from going out.
                        Log.w(TAG, "a device's file was not merged: ${e.javaClass.simpleName}")
                        problem = problemOf(e)
                    } finally {
                        copy.parentFile?.deleteRecursively()
                    }
                }
                if (any) {
                    received = true
                    mine.file.parentFile?.deleteRecursively()
                    mine = write(id, group, password, joining = false)
                }
                val there = files.filter { it.device == store.device && it.group == group }
                if (there.isEmpty() || mine.says != prefs.getString(SAID + group, null)) {
                    val name = syncName(store.device, group, System.currentTimeMillis())
                    upload.put(nas, config.folders, name, mine.file)
                    prefs.edit().putString(SAID + group, mine.says).apply()
                    there.filter { it.name != name }.forEach { old -> runCatching { upload.delete(nas, config.folders, old.name) } }
                }
            } finally {
                withContext(Dispatchers.IO) { mine.file.parentFile?.deleteRecursively() }
            }
        }
        val others = files.filter { it.device != store.device }
        val same = others.filter { it.group in groups }.mapTo(HashSet()) { it.device }
        _status.value = _status.value.copy(devices = same.size, otherNames = same.isEmpty() && others.isNotEmpty())
        if (received) fetchNewPlaylists()
        return problem
    }

    private class Written(val file: File, val says: String)

    private fun folder() = File(cache, "nas-sync/${UUID.randomUUID()}")

    /** This device's own file for [profile], with the times its parts were last changed. */
    private suspend fun write(profile: Long, group: String, password: String, joining: Boolean): Written = withContext(Dispatchers.IO) {
        val file = File(backups.export(folder(), SECTIONS, password, setOf(profile), recordAsBackup = false).getOrThrow())
        val payload = BackupContainer.open(file, password)
        val json = JSONObject(payload.json)
        val unseal = unsealer(json, password)
        val now = System.currentTimeMillis()
        val changed = JSONObject()
        for (part in SyncPart.entries) {
            val says = partSays(json, part, unseal)
            val at = changedAt(says, prefs.getString(part.name + group, null), prefs.getLong(part.name + AT + group, 0L), joining, now)
            prefs.edit().putString(part.name + group, says).putLong(part.name + AT + group, at).apply()
            changed.put(part.name, at)
        }
        shared.export(profile, group)?.let { json.put(SETTINGS, it) }
        val says = sha(plainForm(json, unseal) + changed)
        file.writeBytes(BackupContainer.pack(payload.copy(json = json.put(CHANGED, changed).toString()), password))
        Written(file, says)
    }

    private suspend fun merge(file: File, profile: Long, group: String, password: String) {
        val theirs = withContext(Dispatchers.IO) { readOrRefuse(file, password) }
        // Which playlist is shown is a setting. Core would also only ever bring one playlist and never "all".
        if (theirs.has(SHOWN_PLAYLIST)) withContext(Dispatchers.IO) {
            val payload = BackupContainer.open(file, password)
            val json = JSONObject(payload.json).apply { remove(SHOWN_PLAYLIST) }
            file.writeBytes(BackupContainer.pack(payload.copy(json = json.toString()), password))
        }
        val changed = theirs.optJSONObject(CHANGED) ?: JSONObject()
        val joining = prefs.getLong(SyncPart.SOURCES.name + AT + group, 0L) == 0L
        val newer = SyncPart.entries.filter { changed.optLong(it.name, 0L) > prefs.getLong(it.name + AT + group, 0L) }
        val sections = SECTIONS - SyncPart.entries.map { it.section }.toSet() + newer.map { it.section }
        // Never changed here since it joined: what it had hidden before is only in this device's own settings.
        val hiddenBefore = if (SyncPart.CUSTOMIZE in newer && prefs.getLong(SyncPart.CUSTOMIZE.name + AT + group, 0L) == 0L)
            HIDEABLE.associateWith { customize.observe(profile, it).first() } else emptyMap()
        backups.import(file, sections, password, BackupManager.ImportMode.MERGE, deviceSettings = false, intoProfile = profile).getOrThrow()
        var keptHidden = false
        hiddenBefore.forEach { (type, before) ->
            customize.update(profile, type) { theirs -> theirs.keepingHidden(before).also { if (it != theirs) keptHidden = true } }
        }
        // As of theirs, not as of now: it would otherwise pass for a change made here and be sent back as one.
        if (newer.isNotEmpty()) {
            val after = withContext(Dispatchers.IO) {
                val out = File(backups.export(folder(), SECTIONS, password, setOf(profile), recordAsBackup = false).getOrThrow())
                try { JSONObject(BackupContainer.open(out, password).json) } finally { out.parentFile?.deleteRecursively() }
            }
            val unseal = unsealer(after, password)
            prefs.edit().apply { newer.forEach { putString(it.name + group, partSays(after, it, unseal)); putLong(it.name + AT + group, changed.optLong(it.name)) } }.apply()
            // What it had hidden is news to the others, so it goes out as a change made now.
            if (keptHidden) prefs.edit().putLong(SyncPart.CUSTOMIZE.name + AT + group, System.currentTimeMillis()).apply()
            // A device that joins with a playlist the others lack brings it along.
            fun playlists(json: JSONObject) = json.optJSONArray(SyncPart.SOURCES.fields.first())?.length() ?: 0
            if (joining && SyncPart.SOURCES in newer && playlists(after) > playlists(theirs)) prefs.edit().putLong(SyncPart.SOURCES.name + AT + group, System.currentTimeMillis()).apply()
        }
        // Last, when the playlists are here that a setting can name.
        shared.merge(theirs.optJSONObject(SETTINGS), profile, group)
        // An episode watched elsewhere waits for its show's episodes; those few shows are loaded now.
        runCatching { series.loadEpisodesForPendingRecords() }.onFailure { if (it is CancellationException) throw it }
    }

    private fun readOrRefuse(file: File, password: String): JSONObject = try {
        JSONObject(BackupContainer.open(file, password).json)
    } catch (e: IOException) {
        throw e
    } catch (_: Exception) {
        throw BackupManager.WrongPasswordException()
    }

    private fun unsealer(json: JSONObject, password: String): (JSONObject) -> String {
        val key = BackupCrypto.deriveKey(password, json.optJSONObject("crypto"))
        return { sealed -> key?.let { BackupCrypto.decrypt(it, sealed) }.orEmpty() }
    }

    /** Guides found by the app itself are no change by the user: they must not win over one made on another device. */
    private fun partSays(json: JSONObject, part: SyncPart, unseal: (JSONObject) -> String): String {
        val own = JSONObject()
        for (field in part.fields) {
            val value = json.opt(field) ?: continue
            own.put(field, if (field == part.fields.first() && part == SyncPart.CUSTOMIZE) withoutFoundGuides(value) else value)
        }
        return sha(plainForm(own, unseal))
    }

    private fun withoutFoundGuides(customizations: Any): Any {
        if (customizations !is JSONObject) return customizations
        val out = JSONObject(customizations.toString())
        for (k in out.keys().asSequence().toList()) {
            val profile = k.removePrefix("cust_").substringBefore('_').toLongOrNull() ?: continue
            val section = runCatching { JSONObject(out.getString(k)) }.getOrNull() ?: continue
            val picks = section.optJSONObject("epgMatch") ?: continue
            guides.foundBy(profile).forEach { (key, id) -> if (picks.optString(key) == id) picks.remove(key) }
            if (picks.length() == 0) section.remove("epgMatch")
            out.put(k, section.toString())
        }
        return out
    }

    /** A playlist that came from another device arrives without its channels: it is loaded like a new one. */
    private suspend fun fetchNewPlaylists() = sources.getAllOnce().forEach { source ->
        val has = importFinalizer.contentCounts(source.id)
        if (has.channels + has.movies + has.series == 0) catalogSync.enqueueSync(source.id, reason = "restore", contentTypes = SyncContentTypes.enabledOf(source))
    }

    private fun merged(group: String, device: String) = "$MERGED${group}_$device"

    private companion object {
        const val TAG = "NasSync"
        val HIDEABLE = listOf(MediaType.LIVE, MediaType.MOVIE, MediaType.SERIES)
        const val ON = "on"
        const val LAST = "last"
        const val SAID = "said_"
        const val MERGED = "merged_"
        const val AT = "_at_"
        const val MAX_BYTES = 64L * 1024 * 1024
        const val OPEN_MS = 4_000L
        const val CLOSE_MS = 3_000L
        const val EVERY_MS = 15 * 60_000L

        /** Playlists too, since the file is locked with the password. Settings travel apart, when the user wants that: [SettingsShare]. */
        val SECTIONS = BackupManager.Section.entries.toSet() - BackupManager.Section.SETTINGS
    }
}
