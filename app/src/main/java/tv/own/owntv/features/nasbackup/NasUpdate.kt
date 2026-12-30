package tv.own.owntv.features.nasbackup

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.core.context.GlobalContext
import tv.own.owntv.BuildConfig
import tv.own.owntv.core.database.dao.DownloadDao
import tv.own.owntv.core.database.dao.RecordingDao
import tv.own.owntv.core.download.DownloadServer
import tv.own.owntv.core.download.DownloadServerProfileStore
import tv.own.owntv.core.goback.GoBack
import tv.own.owntv.core.live.WatchSession

/** The app itself, in the backup folder on the NAS. */
internal data class NasApp(val name: String, val abi: String, val code: Int, val version: String, val bytes: Long?)

private val APP_NAME = Regex("KanalumaApp_(arm|x86)_([0-9]{1,9})_([0-9]+(?:\\.[0-9]+){1,3})\\.apk")

/** What a build without a version of its own is numbered (app/build.gradle.kts). */
private const val LOCAL_BUILD = 9_999_999

internal fun appName(abi: String, code: Int, version: String): String = "KanalumaApp_${abi}_${code}_$version.apk"

/** Null for any other file, so nothing else in the folder is ever installed or deleted. */
internal fun parseAppName(name: String, bytes: Long? = null): NasApp? {
    val (abi, code, version) = APP_NAME.matchEntire(name)?.destructured ?: return null
    return NasApp(name, abi, code.toIntOrNull() ?: return null, version, bytes)
}

/** Only a real release goes to the other devices: not a test build, and not an older version put back by "Go back". */
internal fun shareable(code: Int, debug: Boolean): Boolean = !debug && code != LOCAL_BUILD && !GoBack.isGoBackBuild(code)

/** The newest version there for this processor when it is newer than [mine], but never the one the user went back from. */
internal fun newerApp(files: List<NasApp>, abi: String, mine: Int, left: String?): NasApp? =
    files.filter { it.abi == abi && it.code != LOCAL_BUILD && !GoBack.isGoBackBuild(it.code) && it.version != left }.maxByOrNull { it.code }?.takeIf { it.code > mine }

internal fun appMissing(files: List<NasApp>, abi: String, mine: Int): Boolean = files.none { it.abi == abi && it.code >= mine }

/** Older versions on the NAS, for this processor only. */
internal fun olderApps(files: List<NasApp>, abi: String, mine: Int): List<NasApp> = files.filter { it.abi == abi && it.code < mine }

enum class NasUpdateProblem { UNREACHABLE, IN_USE, NO_SPACE, WRONG_FILE, REFUSED, FAILED }

data class NasUpdateStatus(
    val on: Boolean = true,
    val busy: Boolean = false,
    /** A version that is downloaded and checked, waiting for a press. */
    val ready: String? = null,
    /** This version is on the NAS for the other devices. */
    val shared: Boolean = false,
    val problem: NasUpdateProblem? = null,
)

/**
 * New versions passed on through the backup folder on the NAS. A device with a newer version than the folder
 * puts its own installed, signed package there; a device with an older one takes it from there. Android only
 * accepts a package signed with the key of the installed one, so the folder cannot bring in anything else.
 *
 * From Android 12 an app may update itself without a question. That is done while the app is not on screen,
 * because installing closes it. Everything else waits as [NasUpdateStatus.ready] for the user.
 */
class NasUpdate(
    private val context: Context,
    private val store: NasBackupStore,
    private val server: DownloadServer,
    private val servers: DownloadServerProfileStore,
    private val files: NasUpload,
    private val watch: WatchSession,
    private val downloads: DownloadDao,
    private val recordings: RecordingDao,
) {
    private val prefs = context.getSharedPreferences("nas_update", Context.MODE_PRIVATE)
    private val installer = ApkInstaller(context)
    private val lock = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val folder = File(context.filesDir, "nas-update")
    private val abi = if (Build.SUPPORTED_ABIS.firstOrNull() == "x86_64") "x86" else "arm"
    private val _status = MutableStateFlow(NasUpdateStatus(on = prefs.getBoolean(ON, true)))
    val status = _status.asStateFlow()

    /** The package behind [NasUpdateStatus.ready]. */
    @Volatile
    private var waiting: Pair<NasApp, File>? = null

    /** A version Android wants to ask about although an app may update itself: it is not tried without a question again. */
    private var mustAsk = 0

    private val onScreen get() = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    fun turn(on: Boolean) {
        prefs.edit().putBoolean(ON, on).apply()
        _status.update { it.copy(on = on, problem = null) }
        if (on) checkNow() else scope.launch { lock.withLock { drop() } }
    }

    /** Asked for by the user, so a version that was refused before is tried again. */
    fun checkNow() {
        prefs.edit().remove(REFUSED).apply()
        scope.launch { pass() }
    }

    /** Main thread, once: a little after the app opens, now and then while it is open, and after it closes. */
    fun start() {
        var job: Job? = null
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                job?.cancel()
                job = scope.launch {
                    delay(OPEN_MS)
                    while (true) { pass(); delay(EVERY_MS) }
                }
            }

            override fun onStop(owner: LifecycleOwner) {
                job?.cancel()
                job = scope.launch { delay(CLOSE_MS); pass() }
            }
        })
    }

    /** The user pressed Install. Before Android 12, and when Android wants it, its own question follows. */
    fun install() {
        scope.launch {
            lock.withLock {
                val (app, apk) = waiting ?: return@withLock
                if (!apk.exists()) { drop(); return@withLock }
                if (busyElsewhere()) { _status.update { it.copy(ready = null, problem = NasUpdateProblem.IN_USE) }; return@withLock }
                _status.update { it.copy(problem = null) }
                handle(app, installer.install(apk, ask = true))
            }
        }
    }

    internal suspend fun pass() = lock.withLock {
        val config = store.config.value
        if (!_status.value.on || !config.ready || watch.watching.value.isNotEmpty()) return@withLock
        _status.update { it.copy(busy = true, problem = null) }
        try {
            exchange(config)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "NAS update failed: ${e.javaClass.simpleName}")
            _status.update {
                it.copy(problem = when (e) {
                    is NoSpace -> NasUpdateProblem.NO_SPACE
                    is WrongFile -> NasUpdateProblem.WRONG_FILE
                    is IOException -> NasUpdateProblem.UNREACHABLE
                    else -> NasUpdateProblem.FAILED
                })
            }
        } finally {
            _status.update { it.copy(busy = false) }
        }
    }

    /** Installing ends the app, so never under a film, a channel, a recording or a download. */
    private suspend fun busyElsewhere(): Boolean =
        watch.watching.value.isNotEmpty() || recordings.running().isNotEmpty() || downloads.pending().isNotEmpty()

    private suspend fun exchange(config: NasBackupConfig) {
        val nas = servers.byId(config.serverId)?.takeUnless { it.readOnly } ?: throw IOException("No server")
        suspend fun list() = server.entries(nas, config.folders).filterNot { it.folder }.mapNotNull { parseAppName(it.name, it.sizeBytes) }
        val there = list()
        val mine = BuildConfig.VERSION_CODE
        val newer = newerApp(there, abi, mine, GoBack.leftVersion(context))
        if (newer == null) {
            drop()
            val own = File(context.applicationInfo.sourceDir)
            if (!shareable(mine, BuildConfig.DEBUG) || context.applicationInfo.splitSourceDirs?.isNotEmpty() == true) return
            if (appMissing(there, abi, mine)) {
                val name = appName(abi, mine, BuildConfig.VERSION_NAME)
                files.put(nas, config.folders, name, own)
                // Seen on the server at its full size before the older ones go.
                val landed = list().firstOrNull { it.name == name } ?: throw IOException("App not found after upload")
                if (landed.bytes != null && landed.bytes != own.length()) {
                    runCatching { files.delete(nas, config.folders, name) }
                    throw IOException("App incomplete")
                }
            }
            olderApps(there, abi, mine).forEach { old -> runCatching { files.delete(nas, config.folders, old.name) } }
            _status.update { it.copy(shared = there.any { a -> a.abi == abi && a.code == mine } || appMissing(there, abi, mine)) }
            return
        }
        _status.update { it.copy(shared = false) }
        if (prefs.getInt(REFUSED, 0) == newer.code) {
            _status.update { it.copy(problem = NasUpdateProblem.REFUSED) }
            return
        }
        val apk = waiting?.takeIf { it.first == newer && it.second.exists() }?.second ?: fetch(newer) { to ->
            files.get(nas, config.folders, newer.name, to) { watch.watching.value.isEmpty() }
        } ?: return
        waiting = newer to apk
        // Without a question only off screen, where a question could not be shown either.
        if (busyElsewhere()) _status.update { it.copy(ready = null, problem = NasUpdateProblem.IN_USE) }
        else if (!onScreen && installer.canBeSilent && mustAsk != newer.code) handle(newer, installer.install(apk, ask = false))
        else _status.update { it.copy(ready = newer.version) }
    }

    /** Downloads and checks [app]; null when the user started watching something meanwhile. */
    private suspend fun fetch(app: NasApp, get: suspend (File) -> Boolean): File? = withContext(Dispatchers.IO) {
        val apk = File(folder, "${app.code}.apk")
        // Fetched before the app was last closed, and not installed yet.
        if (apk.exists() && (app.bytes == null || apk.length() == app.bytes) && runCatching { check(app, apk) }.isSuccess) return@withContext apk
        drop()
        folder.mkdirs()
        // Once as a file and once more in the installer.
        if (app.bytes != null && folder.usableSpace < app.bytes * 2) throw NoSpace()
        try {
            if (!get(apk)) { apk.delete(); return@withContext null }
            if (app.bytes != null && apk.length() != app.bytes) throw IOException("App incomplete")
            check(app, apk)
            apk
        } catch (e: Throwable) {
            apk.delete()
            throw e
        }
    }

    /** What the file says of itself counts, not its name. The installer checks the signature once more. */
    private fun check(app: NasApp, apk: File) {
        val pm = context.packageManager
        val info = pm.getPackageArchiveInfo(apk.path, signatureFlag) ?: throw WrongFile()
        if (info.packageName != context.packageName || codeOf(info) != app.code.toLong()) throw WrongFile()
        val theirs = signers(info)
        // Some Android versions do not read them from a file.
        if (theirs.isNotEmpty() && theirs != signers(pm.getPackageInfo(context.packageName, signatureFlag))) throw WrongFile()
    }

    private fun handle(app: NasApp, result: ApkInstaller.Result) {
        when (result) {
            // The app is closed by Android at this point; this runs only when it is slow to do so.
            ApkInstaller.Result.DONE -> drop()
            ApkInstaller.Result.NEEDS_USER -> { mustAsk = app.code; _status.update { it.copy(ready = app.version) } }
            ApkInstaller.Result.NO_SPACE -> _status.update { it.copy(problem = NasUpdateProblem.NO_SPACE) }
            ApkInstaller.Result.CANCELLED -> _status.update { it.copy(ready = app.version) }
            ApkInstaller.Result.REFUSED -> {
                prefs.edit().putInt(REFUSED, app.code).apply()
                drop()
                _status.update { it.copy(problem = NasUpdateProblem.REFUSED) }
            }
        }
    }

    private fun drop() {
        waiting = null
        folder.deleteRecursively()
        _status.update { it.copy(ready = null) }
    }

    private class NoSpace : IOException()
    private class WrongFile : IOException()

    companion object {
        private const val TAG = "NasUpdate"
        private const val ON = "on"
        private const val REFUSED = "refused"
        private const val OPEN_MS = 20_000L
        private const val CLOSE_MS = 10_000L
        private const val EVERY_MS = 30 * 60_000L

        @Suppress("DEPRECATION")
        private val signatureFlag = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

        @Suppress("DEPRECATION")
        private fun signers(info: PackageInfo): Set<String> =
            (if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures).orEmpty().mapTo(HashSet()) { it.toCharsString() }

        @Suppress("DEPRECATION")
        private fun codeOf(info: PackageInfo): Long = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()

        /** Also while the app is closed, so a box that is only switched on gets the new version. */
        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "nas-update-check",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<NasUpdateWorker>(4, TimeUnit.HOURS)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .build(),
            )
        }
    }
}

class NasUpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        // What goes wrong is in the status, and the next check tries again.
        GlobalContext.get().get<NasUpdate>().pass()
        return Result.success()
    }
}
