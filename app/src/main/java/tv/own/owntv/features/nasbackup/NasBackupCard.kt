package tv.own.owntv.features.nasbackup

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import java.io.File
import kotlinx.coroutines.delay
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import tv.own.owntv.R
import tv.own.owntv.core.download.DownloadDestination
import tv.own.owntv.features.nasbackup.NasBackupViewModel.Step
import tv.own.owntv.features.settings.BackupTool
import tv.own.owntv.features.settings.BackupViewModel
import tv.own.owntv.features.settings.ProfilePickerDialog
import tv.own.owntv.features.settings.StageFieldRow
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.OwnTVSpinner
import tv.own.owntv.ui.format.formatBestDateTime
import tv.own.owntv.ui.stage.StageButton
import tv.own.owntv.ui.stage.StagePopup
import tv.own.owntv.ui.stage.StagePopupIcon
import tv.own.owntv.ui.stage.StagePopupOption
import tv.own.owntv.ui.stage.StageTile
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText

/** Backup & Restore's NAS card: where the backups go, how the last one went, and its own steps in popups. */
@Composable
internal fun NasBackupCard(backupVm: BackupViewModel, onRestoreFile: (File) -> Unit, modifier: Modifier = Modifier) {
    val vm: NasBackupViewModel = koinViewModel()
    val config by vm.config.collectAsStateWithLifecycle()
    val servers by vm.profiles.collectAsStateWithLifecycle()
    val step by vm.step.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val sync by vm.syncStatus.collectAsStateWithLifecycle()
    val update by vm.updateStatus.collectAsStateWithLifecycle()
    val server = servers.firstOrNull { it.id == config.serverId }
    val usable = server != null && !server.readOnly
    val first = remember { FocusRequester() }
    var focusedCard by remember { mutableStateOf(false) }

    // The server list is the app's own panel, shown by the shell; this one steps aside and comes back after it.
    val destination: DownloadDestination = koinInject()
    val panel by destination.step.collectAsStateWithLifecycle()
    var away by remember { mutableStateOf(false) }
    LaunchedEffect(panel == null, away) {
        if (!away || panel != null) return@LaunchedEffect
        delay(150) // the panel is opened just after [away] is set
        if (destination.step.value == null) { away = false; vm.showServers() }
    }
    var hadStep by remember { mutableStateOf(false) }
    LaunchedEffect(step == null, away) {
        if (step != null) { hadStep = true; return@LaunchedEffect }
        if (!hadStep || away) return@LaunchedEffect
        hadStep = false
        delay(80)
        runCatching { first.requestFocus() }
    }

    StageTile(modifier = modifier.fillMaxWidth().onFocusChanged { focusedCard = it.hasFocus }.focusGroup(), focusedLook = focusedCard) { focused ->
        val body = if (focused) StageColors.Text.copy(alpha = 0.8f) else StageColors.Muted
        Row(horizontalArrangement = Arrangement.spacedBy(14.mpx), verticalAlignment = Alignment.CenterVertically) {
            OwnTVIcon(OwnTVIcon.NETWORK, if (focused) StageColors.Text else StageColors.Muted, Modifier.size(28.mpx))
            Text(stringResource(R.string.nas_backup_title), style = stageText(24, 800), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (busy) OwnTVSpinner(sizeDp = 18)
        }
        val place = server?.let { (listOf(it.title) + config.folders).joinToString(" / ") }
        val problem = when {
            step == null && error != null -> stringResource(error ?: R.string.nas_backup_error)
            config.ready && !usable -> stringResource(R.string.nas_backup_no_server)
            config.ready && config.lastFailed -> stringResource(R.string.nas_backup_failed)
            else -> null
        }
        Text(
            if (!config.ready) stringResource(R.string.nas_backup_intro)
            else listOfNotNull(
                place,
                if (config.lastAt > 0L) stringResource(
                    R.string.nas_backup_last,
                    DateUtils.getRelativeTimeSpanString(config.lastAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(),
                ) else stringResource(R.string.nas_backup_never),
            ).joinToString(" · "),
            style = stageText(16, 500), color = body, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.mpx),
        )
        if (problem != null && !busy) Text(problem, style = stageText(16, 600), color = StageColors.Warn, modifier = Modifier.padding(top = 6.mpx))
        FlowRow(Modifier.padding(top = 14.mpx), horizontalArrangement = Arrangement.spacedBy(8.mpx), verticalArrangement = Arrangement.spacedBy(8.mpx)) {
            if (config.ready) {
                BackupTool(stringResource(R.string.nas_backup_now), OwnTVIcon.DOWNLOADS, Modifier.focusRequester(first), vm::backUpNow)
                BackupTool(stringResource(R.string.nas_backup_restore), OwnTVIcon.REFRESH, onClick = vm::restore)
                BackupTool(stringResource(if (config.daily) R.string.nas_backup_daily_on else R.string.nas_backup_daily_off), OwnTVIcon.CLOCK, onClick = vm::toggleDaily)
                BackupTool(stringResource(R.string.nas_backup_change), OwnTVIcon.FOLDER, onClick = vm::setUp)
                BackupTool(stringResource(if (sync.on) R.string.nas_sync_on else R.string.nas_sync_off), OwnTVIcon.SWAP, onClick = vm::toggleSync)
                if (sync.on) BackupTool(stringResource(if (sync.settings) R.string.nas_settings_on else R.string.nas_settings_off), OwnTVIcon.SETTINGS, onClick = vm::toggleSettings)
                if (sync.on) BackupTool(stringResource(R.string.nas_sync_now), OwnTVIcon.REFRESH, onClick = vm::syncNow)
                BackupTool(stringResource(if (update.on) R.string.nas_update_on else R.string.nas_update_off), OwnTVIcon.DOWNLOADS, onClick = vm::toggleUpdates)
                if (update.on) {
                    val ready = update.ready
                    if (ready != null) BackupTool(stringResource(R.string.nas_update_install, ready), OwnTVIcon.DOWNLOADS, onClick = vm::installUpdate)
                    else BackupTool(stringResource(R.string.nas_update_check), OwnTVIcon.REFRESH, onClick = vm::checkUpdates)
                }
            } else {
                BackupTool(stringResource(R.string.nas_backup_set_up), OwnTVIcon.ADD, Modifier.focusRequester(first), vm::setUp)
                BackupTool(stringResource(R.string.nas_backup_restore), OwnTVIcon.REFRESH, onClick = vm::restore)
            }
        }
        if (config.ready) {
            Text(syncLine(sync), style = stageText(16, 500), color = if (sync.problem != null && !sync.busy) StageColors.Warn else body, modifier = Modifier.padding(top = 12.mpx))
            Text(updateLine(update), style = stageText(16, 500), color = if (update.problem != null && !update.busy) StageColors.Warn else body, modifier = Modifier.padding(top = 6.mpx))
        }
    }

    when (val at = step) {
        null -> Unit
        Step.Servers -> StepPopup(stringResource(R.string.nas_backup_choose_server), vm::close, error) { focus ->
            // Restoring only reads, and setting up is refused by the write test, but a read-only server is never a place to back up to.
            val shown = servers.filterNot { it.readOnly }
            shown.forEachIndexed { i, s ->
                StagePopupOption(
                    s.title, { vm.open(s, if (s.id == config.serverId) config.folders else emptyList()) }, subtitle = s.root,
                    modifier = if (i == 0) Modifier.focusRequester(focus) else Modifier, leading = { StagePopupIcon(OwnTVIcon.NETWORK) },
                )
            }
            StagePopupOption(
                stringResource(R.string.nas_backup_find), vm::find, subtitle = stringResource(R.string.nas_backup_find_line),
                modifier = if (shown.isEmpty()) Modifier.focusRequester(focus) else Modifier, leading = { StagePopupIcon(OwnTVIcon.SEARCH) },
            )
            StagePopupOption(
                stringResource(R.string.nas_backup_servers), { away = true; vm.close(); destination.manage() },
                subtitle = stringResource(R.string.nas_backup_servers_line), leading = { StagePopupIcon(OwnTVIcon.ADD) },
            )
        }
        is Step.Find -> FindStep(vm, at)
        is Step.SignIn -> SignInStep(vm, at.nas, busy, error)
        is Step.Browse -> BrowseStep(vm, at, busy, error)
        Step.Profiles -> {
            val choices by backupVm.profileChoices.collectAsStateWithLifecycle()
            LaunchedEffect(Unit) { backupVm.loadProfiles() }
            choices?.let { ProfilePickerDialog(it.profiles, it.activeId, it.protectedIds, backupVm::verifyPin, onConfirm = vm::chooseProfiles, onDismiss = vm::close) }
        }
        Step.Password -> PasswordStep(vm, error)
        Step.ShareSettings -> StepPopup(stringResource(R.string.nas_settings_title), vm::close, error) { focus ->
            Text(stringResource(R.string.nas_settings_body), style = stageText(18, 500), color = StageColors.Muted, modifier = Modifier.padding(bottom = 16.mpx))
            StagePopupOption(
                stringResource(R.string.nas_settings_give), { vm.shareSettings(SettingsStart.GIVE) }, subtitle = stringResource(R.string.nas_settings_give_line),
                modifier = Modifier.focusRequester(focus), leading = { StagePopupIcon(OwnTVIcon.CHECK) },
            )
            StagePopupOption(
                stringResource(R.string.nas_settings_take), { vm.shareSettings(SettingsStart.TAKE) }, subtitle = stringResource(R.string.nas_settings_take_line),
                leading = { StagePopupIcon(OwnTVIcon.DOWNLOADS) },
            )
            if (busy) OwnTVSpinner(sizeDp = 18)
        }
        is Step.Files -> StepPopup(stringResource(R.string.nas_backup_choose_file), vm::close, error, scroll = false) { focus ->
            if (at.files.isEmpty()) Text(stringResource(R.string.nas_backup_none_here), style = stageText(18, 500), color = StageColors.Muted)
            val context = LocalContext.current
            LazyColumn(Modifier.heightIn(max = 520.mpx).fillMaxWidth()) {
                items(at.files, key = { it.name }) { f ->
                    StagePopupOption(
                        formatBestDateTime(context, "EEEdMMMyyyyHHmm", f.at), { vm.pick(f, onRestoreFile) },
                        subtitle = listOfNotNull(f.device.substringBeforeLast('-'), f.bytes?.let { Formatter.formatShortFileSize(context, it) }).joinToString(" · "),
                        modifier = if (f == at.files.first()) Modifier.focusRequester(focus) else Modifier, leading = { StagePopupIcon(OwnTVIcon.DOWNLOADS) },
                    )
                }
            }
            StageButton(stringResource(R.string.nas_backup_other_folder), onClick = vm::showServers, height = 56.mpx, textSize = 19, modifier = Modifier.padding(top = 18.mpx).then(if (at.files.isEmpty()) Modifier.focusRequester(focus) else Modifier))
        }
    }
}

@Composable
private fun syncLine(sync: NasSyncStatus): String = when {
    !sync.on -> stringResource(R.string.nas_sync_intro)
    sync.busy -> stringResource(R.string.nas_sync_busy)
    sync.problem == NasSyncProblem.PASSWORD -> stringResource(R.string.nas_sync_password)
    sync.problem == NasSyncProblem.UNREACHABLE -> stringResource(R.string.nas_sync_unreachable)
    sync.problem != null -> stringResource(R.string.nas_sync_failed)
    sync.otherNames -> stringResource(R.string.nas_sync_names)
    sync.devices == 0 -> stringResource(R.string.nas_sync_alone)
    else -> pluralStringResource(
        R.plurals.nas_sync_devices, sync.devices, java.text.NumberFormat.getIntegerInstance().format(sync.devices),
        DateUtils.getRelativeTimeSpanString(sync.lastAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(),
    )
}

@Composable
private fun updateLine(update: NasUpdateStatus): String {
    val ready = update.ready
    return stringResource(
        when {
            !update.on -> R.string.nas_update_intro
            update.busy -> R.string.nas_update_busy
            update.problem == NasUpdateProblem.UNREACHABLE -> R.string.nas_sync_unreachable
            update.problem == NasUpdateProblem.IN_USE -> R.string.nas_update_in_use
            update.problem == NasUpdateProblem.NO_SPACE -> R.string.nas_update_no_space
            update.problem == NasUpdateProblem.WRONG_FILE -> R.string.nas_update_wrong_file
            update.problem == NasUpdateProblem.REFUSED -> R.string.nas_update_refused
            update.problem != null -> R.string.nas_update_failed
            ready != null -> return stringResource(R.string.nas_update_ready, ready)
            update.shared -> return stringResource(R.string.nas_update_shared, tv.own.owntv.BuildConfig.VERSION_NAME)
            else -> R.string.nas_update_intro
        },
    )
}

@Composable
private fun FindStep(vm: NasBackupViewModel, at: Step.Find) {
    val top = remember { FocusRequester() }
    StepPopup(stringResource(R.string.nas_backup_find), vm::showServers, null, scroll = false) { focus ->
        // Once, when the first one shows: later ones must not pull the focus back.
        LaunchedEffect(at.found.isNotEmpty()) { if (at.found.isNotEmpty()) { delay(150); runCatching { top.requestFocus() } } }
        Row(Modifier.padding(bottom = 14.mpx), horizontalArrangement = Arrangement.spacedBy(12.mpx), verticalAlignment = Alignment.CenterVertically) {
            if (at.searching) OwnTVSpinner(sizeDp = 18)
            Text(
                stringResource(
                    when {
                        at.searching -> R.string.nas_backup_searching
                        at.found.isEmpty() -> R.string.nas_backup_none_found
                        else -> R.string.nas_backup_which_nas
                    },
                ),
                style = stageText(18, 500), color = StageColors.Muted,
            )
        }
        LazyColumn(Modifier.heightIn(max = 480.mpx).fillMaxWidth()) {
            items(at.found, key = { it.address }) { nas ->
                StagePopupOption(
                    nas.name ?: stringResource(R.string.nas_backup_unnamed), { vm.choose(nas) }, subtitle = nas.address,
                    modifier = if (nas == at.found.first()) Modifier.focusRequester(top) else Modifier, leading = { StagePopupIcon(OwnTVIcon.NETWORK) },
                )
            }
        }
        StageButton(
            stringResource(R.string.nas_backup_search_again), onClick = { if (!at.searching) vm.find() }, icon = OwnTVIcon.REFRESH, height = 56.mpx, textSize = 19,
            modifier = Modifier.padding(top = 18.mpx).focusRequester(focus),
        )
    }
}

@Composable
private fun SignInStep(vm: NasBackupViewModel, nas: FoundNas, busy: Boolean, error: Int?) {
    var share by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    StepPopup(nas.name ?: nas.address, vm::showFound, error) { focus ->
        Text(stringResource(R.string.nas_backup_sign_in_body), style = stageText(18, 500), color = StageColors.Muted, modifier = Modifier.padding(bottom = 16.mpx))
        StageFieldRow(OwnTVIcon.FOLDER, stringResource(R.string.nas_backup_share), share, { share = it }, modifier = Modifier.fillMaxWidth().focusRequester(focus))
        StageFieldRow(OwnTVIcon.PERSON, stringResource(R.string.setup_username), user, { user = it }, modifier = Modifier.fillMaxWidth())
        StageFieldRow(OwnTVIcon.LOCK, stringResource(R.string.setup_password), password, { password = it }, modifier = Modifier.fillMaxWidth(), password = true)
        Row(Modifier.padding(top = 18.mpx), horizontalArrangement = Arrangement.spacedBy(14.mpx), verticalAlignment = Alignment.CenterVertically) {
            StageButton(stringResource(R.string.nas_backup_connect), onClick = { if (!busy) vm.signIn(share, user, password) }, height = 56.mpx, textSize = 19, tinted = true)
            if (busy) OwnTVSpinner(sizeDp = 18)
        }
    }
}

@Composable
private fun BrowseStep(vm: NasBackupViewModel, at: Step.Browse, busy: Boolean, error: Int?) {
    var naming by remember(at) { mutableStateOf(false) }
    StepPopup(at.server.title, vm::up, error, scroll = false, key = at) { focus ->
        Text(
            (listOf(stringResource(R.string.nas_backup_folder), stringResource(R.string.download_server_top_folder)) + at.path).joinToString(" / "),
            style = stageText(16, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.StartEllipsis, modifier = Modifier.padding(bottom = 16.mpx),
        )
        StageButton(
            stringResource(R.string.setup_use_folder), onClick = { if (!busy) vm.useFolder() }, icon = OwnTVIcon.CHECK, height = 56.mpx, textSize = 19, tinted = true,
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.mpx).focusRequester(focus),
        )
        LazyColumn(Modifier.heightIn(max = 420.mpx).fillMaxWidth()) {
            items(at.folders) { folder ->
                StagePopupOption(folder, { if (!busy) vm.open(at.server, at.path + folder) }, leading = { StagePopupIcon(OwnTVIcon.FOLDER) })
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 18.mpx), horizontalArrangement = Arrangement.spacedBy(14.mpx, Alignment.End)) {
            StageButton(stringResource(R.string.setup_new_folder), onClick = { naming = true }, icon = OwnTVIcon.ADD, height = 56.mpx, textSize = 19)
            StageButton(stringResource(R.string.common_back), onClick = vm::up, height = 56.mpx, textSize = 19)
        }
    }
    if (naming) {
        var name by remember { mutableStateOf("Kanaluma") }
        StepPopup(stringResource(R.string.setup_new_folder), { naming = false }, null) { focus ->
            StageFieldRow(OwnTVIcon.PENCIL, stringResource(R.string.setup_folder_name), name, { name = it }, modifier = Modifier.fillMaxWidth().focusRequester(focus))
            StageButton(stringResource(R.string.common_create), onClick = { naming = false; vm.createFolder(name) }, height = 56.mpx, textSize = 19, tinted = true, modifier = Modifier.padding(top = 18.mpx))
        }
    }
}

@Composable
private fun PasswordStep(vm: NasBackupViewModel, error: Int?) {
    var password by remember { mutableStateOf("") }
    StepPopup(stringResource(R.string.settings_backup_password), vm::close, error) { focus ->
        Text(stringResource(R.string.nas_backup_password_body), style = stageText(18, 500), color = StageColors.Muted, modifier = Modifier.padding(bottom = 16.mpx))
        StageFieldRow(
            OwnTVIcon.LOCK, stringResource(R.string.settings_backup_password), password, { password = it },
            modifier = Modifier.fillMaxWidth().focusRequester(focus), password = true,
        )
        StageButton(stringResource(R.string.nas_backup_now), onClick = { vm.choosePassword(password) }, height = 56.mpx, textSize = 19, tinted = true, modifier = Modifier.padding(top = 18.mpx))
    }
}

/** One step: its title, its rows, the last error under them. [content] puts the requester on what gets focus first. */
@Composable
private fun StepPopup(title: String, onBack: () -> Unit, error: Int?, scroll: Boolean = true, key: Any = title, content: @Composable (FocusRequester) -> Unit) {
    val focus = remember(key) { FocusRequester() }
    LaunchedEffect(key) { delay(120); runCatching { focus.requestFocus() } }
    StagePopup(onDismiss = onBack, title = title, eyebrow = stringResource(R.string.nas_backup_title).uppercase(), scroll = scroll) {
        content(focus)
        if (error != null) Text(stringResource(error), style = stageText(17, 600), color = StageColors.Danger, modifier = Modifier.padding(top = 14.mpx))
    }
}
