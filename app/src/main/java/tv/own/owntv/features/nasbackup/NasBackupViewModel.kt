package tv.own.owntv.features.nasbackup

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import tv.own.owntv.R
import tv.own.owntv.core.download.DownloadDestination
import tv.own.owntv.core.download.DownloadServer
import tv.own.owntv.core.download.DownloadServerProfile
import tv.own.owntv.core.download.DownloadServerProfileStore
import tv.own.owntv.core.model.DownloadReason

class NasBackupViewModel(
    private val store: NasBackupStore,
    private val nas: NasBackup,
    private val server: DownloadServer,
    private val servers: DownloadServerProfileStore,
    private val finder: NasFinder,
    private val destination: DownloadDestination,
    private val sync: NasSync,
    private val update: NasUpdate,
) : ViewModel() {
    sealed interface Step {
        data object Servers : Step
        data class Find(val found: List<FoundNas>, val searching: Boolean) : Step
        data class SignIn(val nas: FoundNas) : Step
        data class Browse(val server: DownloadServerProfile, val path: List<String>, val folders: List<String>) : Step
        data object Profiles : Step
        data object Password : Step
        data object ShareSettings : Step
        data class Files(val server: DownloadServerProfile, val folders: List<String>, val files: List<NasBackupFile>) : Step
    }

    val config = store.config
    val syncStatus = sync.status
    /** A backup comes first, so what is here now can always be put back. */
    fun toggleSync() = if (sync.status.value.on) sync.turn(false) else run { nas.backUp(); sync.turn(true) }
    fun syncNow() = sync.syncNow()
    val updateStatus = update.status
    fun toggleUpdates() = update.turn(!update.status.value.on)
    fun checkUpdates() = update.checkNow()
    fun installUpdate() = update.install()
    val profiles = servers.profiles
    private val _step = MutableStateFlow<Step?>(null)
    val step = _step.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()
    private val _error = MutableStateFlow<Int?>(null)
    /** A line to show, or null. */
    val error = _error.asStateFlow()
    private var restoring = false
    private var work: Job? = null
    private var found: List<FoundNas> = emptyList()

    fun setUp() { restoring = false; go(Step.Servers) }

    /** The backups in the folder in use, or on a new device the folder first. */
    fun restore() {
        restoring = true
        val at = servers.byId(config.value.serverId)
        if (at == null) go(Step.Servers) else run { showFiles(at, config.value.folders) }
    }

    fun showServers() = go(Step.Servers)

    /** Searches the network. What is found shows at once; closing or choosing stops the search. */
    fun find() {
        go(Step.Find(emptyList(), searching = true))
        work = viewModelScope.launch {
            finder.find().collect { found = it; _step.value = Step.Find(it, searching = true) }
            _step.value = Step.Find(found, searching = false)
        }
    }

    fun choose(nas: FoundNas) = go(Step.SignIn(nas))

    /** Back from the sign-in to what the search had found. */
    fun showFound() = go(Step.Find(found, searching = false))

    /** Checks and saves the NAS like the server form does, then opens its folders. */
    fun signIn(share: String, username: String, password: String) {
        val nas = (_step.value as? Step.SignIn)?.nas ?: return
        val root = shareAddress(nas.address, share)
        if (root == null || username.isBlank()) { _error.value = R.string.nas_backup_sign_in_missing; return }
        run {
            val problem = destination.submit(nas.name.orEmpty(), root, username, password, readOnly = false, save = true)
            if (problem != null) { _error.value = problem.text; return@run }
            val saved = servers.profiles.value.firstOrNull { it.root == root && it.username == username.trim() }
            _step.value = if (saved == null) Step.Servers else Step.Browse(saved, emptyList(), server.folders(saved, emptyList()))
        }
    }

    fun close() = go(null)

    private fun go(step: Step?) {
        work?.cancel()
        _busy.value = false
        _error.value = null
        _step.value = step
    }

    fun open(profile: DownloadServerProfile, path: List<String>) = run {
        _step.value = Step.Browse(profile, path, server.folders(profile, path))
    }

    /** Up one folder, and from the top back to the servers. */
    fun up() {
        val at = _step.value as? Step.Browse ?: return close()
        if (at.path.isEmpty()) go(Step.Servers) else open(at.server, at.path.dropLast(1))
    }

    fun createFolder(name: String) {
        val at = _step.value as? Step.Browse ?: return
        val folder = name.trim()
        if (folder.isEmpty() || folder == "." || folder == ".." || folder.any { it in "/\\" || it.code < 32 }) return
        run {
            server.createFolder(at.server, at.path, folder)
            _step.value = Step.Browse(at.server, at.path + folder, server.folders(at.server, at.path + folder))
        }
    }

    fun useFolder() {
        val at = _step.value as? Step.Browse ?: return
        run {
            if (restoring) {
                showFiles(at.server, at.path)
            } else {
                server.test(at.server, servers.password(at.server), at.path) // may this account write here?
                store.setFolder(at.server.id, at.path)
                _step.value = Step.Profiles
            }
        }
    }

    fun chooseProfiles(ids: Set<Long>) { store.setProfiles(ids); go(Step.Password) }

    fun choosePassword(password: String) {
        if (password.length < MIN_PASSWORD) { _error.value = R.string.nas_backup_password_short; return }
        run {
            store.setPassword(password)
            _step.value = null
            nas.backUp()
        }
    }

    fun backUpNow() = run { nas.backUp() }
    fun toggleDaily() = store.setDaily(!config.value.daily)

    fun toggleSettings() { if (sync.status.value.settings) run { sync.shareSettings(null) } else go(Step.ShareSettings) }
    /** A backup first here too: settings taken from another device can then be put back. */
    fun shareSettings(how: SettingsStart) = run {
        nas.backUp()
        sync.shareSettings(how)
        _step.value = null
    }

    private suspend fun showFiles(profile: DownloadServerProfile, folders: List<String>) {
        _step.value = Step.Files(profile, folders, nas.list(profile, folders))
    }

    fun pick(file: NasBackupFile, onReady: (File) -> Unit) {
        val at = _step.value as? Step.Files ?: return
        run {
            val copy = nas.download(at.server, at.folders, file)
            _step.value = null
            onReady(copy)
        }
    }

    /** One thing at a time; what goes wrong becomes [error]. */
    private fun run(block: suspend CoroutineScope.() -> Unit) {
        if (_busy.value) return
        _busy.value = true
        _error.value = null
        work = viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = messageOf(e)
            }
            _busy.value = false
        }
    }

    companion object {
        const val MIN_PASSWORD = 6

        @StringRes
        internal fun messageOf(e: Exception): Int = when {
            e is DownloadServer.Failure -> when {
                e.status == 426 -> R.string.server_protection_failed
                e.status == 401 -> R.string.download_server_auth_failed
                e.status == 403 -> R.string.download_server_no_permission
                e.reason == DownloadReason.NO_SPACE -> R.string.download_server_full
                e.reason == DownloadReason.CONNECTION_LOST -> R.string.sync_error_unreachable
                else -> R.string.download_server_no_folder
            }
            e is java.net.SocketException || e is java.net.SocketTimeoutException || e is java.net.UnknownHostException -> R.string.sync_error_unreachable
            e is IOException -> R.string.nas_backup_error
            else -> R.string.nas_backup_error
        }
    }
}
