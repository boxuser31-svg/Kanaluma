package tv.own.owntv.features.nasbackup

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.core.context.GlobalContext
import tv.own.owntv.core.backup.BackupManager
import tv.own.owntv.core.download.DownloadServer
import tv.own.owntv.core.download.DownloadServerProfile
import tv.own.owntv.core.download.DownloadServerProfileStore
import tv.own.owntv.core.live.WatchSession
import tv.own.owntv.core.settings.SettingsRepository

/** A backup file on the NAS. */
data class NasBackupFile(val name: String, val device: String, val at: Long, val bytes: Long?)

private const val PREFIX = "Kanaluma_"

/** The app's name in version 6.0.0; its backups are still listed, restored and tidied. */
private const val OLD_PREFIX = "OwnTV_"
private const val SUFFIX = ".own"
private const val STAMP = "yyyyMMdd-HHmmss"
private const val KEEP = 14
private const val DAY_MS = 24L * 3600 * 1000

internal fun backupName(device: String, at: Long): String = PREFIX + device + "_" + SimpleDateFormat(STAMP, Locale.ROOT).format(Date(at)) + SUFFIX

/** Null for any file this app did not name itself, so nothing else in the folder is ever listed or deleted. */
internal fun parseBackupName(name: String, bytes: Long? = null): NasBackupFile? {
    val prefix = listOf(PREFIX, OLD_PREFIX).firstOrNull(name::startsWith) ?: return null
    if (!name.endsWith(SUFFIX)) return null
    val body = name.removePrefix(prefix).removeSuffix(SUFFIX)
    val device = body.substringBeforeLast('_', "")
    val stamp = body.substringAfterLast('_')
    if (device.isEmpty() || stamp.length != STAMP.length) return null
    val at = runCatching { SimpleDateFormat(STAMP, Locale.ROOT).apply { isLenient = false }.parse(stamp)?.time }.getOrNull() ?: return null
    return NasBackupFile(name, device, at, bytes)
}

/** This device's backups beyond the newest [KEEP]; another device's are its own to tidy. */
internal fun outdated(files: List<NasBackupFile>, device: String, keep: Int = KEEP): List<NasBackupFile> =
    files.filter { it.device == device }.sortedByDescending { it.at }.drop(keep)

internal fun backupDue(config: NasBackupConfig, now: Long): Boolean =
    config.ready && config.daily && (now - config.lastAt >= DAY_MS || config.lastAt > now)

class NasBackup(
    private val context: Context,
    private val store: NasBackupStore,
    private val backup: BackupManager,
    private val settings: SettingsRepository,
    private val server: DownloadServer,
    private val servers: DownloadServerProfileStore,
    private val upload: NasUpload,
) {
    private val lock = Mutex()

    /** Writes a full, encrypted backup and puts it on the NAS. Throws when any step fails; older backups are only removed after. */
    suspend fun backUp() = lock.withLock {
        val dir = File(context.cacheDir, "nas-backup")
        try {
            val config = store.config.value
            val profile = servers.byId(config.serverId)?.takeUnless { it.readOnly } ?: throw IOException("No server")
            val password = store.password() ?: throw IOException("No password")
            val sections = BackupManager.Section.entries.toSet()
            val file = File(backup.export(dir, sections, password, config.profiles, recordAsBackup = false, storage = true).getOrThrow())
            LookBackup.addTo(file, sections, password)
            val now = System.currentTimeMillis()
            val name = backupName(store.device, now)
            upload.put(profile, config.folders, name, file)
            // Seen on the server at its full size before it counts.
            val listed = server.entries(profile, config.folders).firstOrNull { it.name == name } ?: throw IOException("Backup not found after upload")
            if (listed.sizeBytes != null && listed.sizeBytes != file.length()) throw IOException("Backup incomplete")
            store.succeeded(now)
            settings.recordBackup(now, file.length(), encrypted = true, path = (listOf(profile.title) + config.folders + name).joinToString("/"))
            runCatching { outdated(list(profile, config.folders), store.device).forEach { upload.delete(profile, config.folders, it.name) } }
        } catch (e: Exception) {
            if (e !is CancellationException) {
                Log.w(TAG, "NAS backup failed: ${e.javaClass.simpleName}")
                store.failed()
            }
            throw e
        } finally {
            withContext(Dispatchers.IO) { dir.deleteRecursively() }
        }
    }

    suspend fun list(profile: DownloadServerProfile, folders: List<String>): List<NasBackupFile> =
        server.entries(profile, folders).filterNot { it.folder }.mapNotNull { parseBackupName(it.name, it.sizeBytes) }.sortedByDescending { it.at }

    /** A copy on this device for the restore steps, which work on a file. */
    suspend fun download(profile: DownloadServerProfile, folders: List<String>, file: NasBackupFile): File {
        val bytes = server.read(profile, server.fileUrl(profile, folders, file.name), MAX_BYTES) ?: throw IOException("Backup too large")
        return withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "nas-restore")
            dir.deleteRecursively()
            dir.mkdirs()
            File(dir, file.name).apply { writeBytes(bytes) }
        }
    }

    companion object {
        private const val TAG = "NasBackup"
        private const val MAX_BYTES = 128L * 1024 * 1024

        /** Looks a few times a day whether the daily backup is due; one missed while the box was off is made up. */
        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "nas-backup-check",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<NasBackupWorker>(4, TimeUnit.HOURS)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .build(),
            )
        }
    }
}

class NasBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val koin = GlobalContext.get()
        if (!backupDue(koin.get<NasBackupStore>().config.value, System.currentTimeMillis())) return Result.success()
        // Not under a film or a channel: tried again a little later.
        if (koin.get<WatchSession>().watching.value.isNotEmpty()) return Result.retry()
        return try {
            koin.get<NasBackup>().backUp()
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The screen says so; the next check tries again.
            Result.success()
        }
    }
}
