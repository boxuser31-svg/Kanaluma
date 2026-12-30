package tv.own.owntv.features.epg

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import tv.own.owntv.R
import tv.own.owntv.core.epg.EpgSource
import tv.own.owntv.core.sync.work.EpgSyncState
import tv.own.owntv.features.settings.EpgSourcesViewModel
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.OwnTVPopup
import tv.own.owntv.ui.components.onTouchTap
import tv.own.owntv.ui.components.trapAllFocusExit
import tv.own.owntv.ui.stage.StageButton
import tv.own.owntv.ui.stage.StageMenu
import tv.own.owntv.ui.stage.StageMenuHeader
import tv.own.owntv.ui.stage.StageMenuItem
import tv.own.owntv.ui.stage.StageTool
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText

/** The guide's own panel for its sources: their order, which is the order they are asked in, and Sync now. */
@Composable
internal fun GuideSourcesDialog(onAutoMatchAll: () -> Unit, onDismiss: () -> Unit) {
    val vm: EpgSourcesViewModel = koinViewModel()
    val fallback: GuideFallback = koinInject()
    val sources by vm.sources.collectAsStateWithLifecycle()
    val searchesOthers by fallback.on.collectAsStateWithLifecycle()
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
    BackHandler { onDismiss() }
    OwnTVPopup(onDismissRequest = onDismiss, stageLayout = true) {
        Box(Modifier.fillMaxSize().background(StageColors.Scrim).onTouchTap { onDismiss() }, contentAlignment = Alignment.Center) {
            StageMenu(Modifier.width(900.mpx).trapAllFocusExit().focusGroup()) {
                StageMenuHeader(title = stringResource(R.string.guide_sources_title), subtitle = stringResource(R.string.guide_sources_hint))
                StageMenuItem(
                    text = stringResource(R.string.guide_sources_fallback), icon = OwnTVIcon.SEARCH,
                    value = stringResource(if (searchesOthers) R.string.common_on else R.string.common_off), onClick = { fallback.turn(!searchesOthers) },
                )
                LazyColumn(Modifier.fillMaxWidth().padding(vertical = 8.mpx).heightIn(max = 460.mpx)) {
                    itemsIndexed(sources, key = { _, s -> s.id }) { i, source -> SourceRow(vm, source, i, sources.lastIndex) }
                }
                Row(Modifier.fillMaxWidth().padding(top = 14.mpx), horizontalArrangement = Arrangement.spacedBy(12.mpx, Alignment.End)) {
                    StageButton(stringResource(R.string.guide_sources_match_all), onClick = { onDismiss(); onAutoMatchAll() }, height = 56.mpx, textSize = 18)
                    StageButton(
                        stringResource(R.string.guide_sources_sync_all), onClick = { sources.forEach(vm::resync) }, icon = OwnTVIcon.REFRESH, height = 56.mpx, textSize = 18,
                        modifier = Modifier.focusRequester(first),
                    )
                    StageButton(stringResource(R.string.common_done), onClick = onDismiss, height = 56.mpx, textSize = 18, tinted = true)
                }
            }
        }
    }
}

@Composable
private fun SourceRow(vm: EpgSourcesViewModel, source: EpgSource, index: Int, last: Int) {
    val sync by remember(source.id) { vm.observeSync(source.id) }.collectAsStateWithLifecycle(EpgSyncState.Idle)
    val state = when (sync) {
        is EpgSyncState.Syncing -> stringResource(R.string.guide_sources_syncing)
        EpgSyncState.Waiting -> stringResource(R.string.guide_sources_waiting)
        EpgSyncState.Idle -> when {
            source.lastError != null -> stringResource(R.string.guide_sources_failed)
            source.lastSyncAt != null -> stringResource(
                R.string.guide_sources_synced,
                DateUtils.getRelativeTimeSpanString(source.lastSyncAt ?: 0L, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(),
            )
            else -> stringResource(R.string.guide_sources_never)
        }
    }
    val number = remember(index) { java.text.NumberFormat.getIntegerInstance().format(index + 1) }
    Row(
        Modifier.fillMaxWidth().padding(start = 14.mpx, top = 4.mpx, bottom = 4.mpx),
        horizontalArrangement = Arrangement.spacedBy(8.mpx), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(number, style = stageText(22, 800), color = StageColors.Dim, modifier = Modifier.width(36.mpx))
        Column(Modifier.weight(1f)) {
            Text(source.name, style = stageText(19, 700), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(state, style = stageText(15, 600), color = if (source.lastError != null && sync == EpgSyncState.Idle) StageColors.Warn else StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        StageTool(text = null, icon = OwnTVIcon.CHEVRON_UP, enabled = index > 0, onClick = { vm.move(source, up = true) }, modifier = Modifier.alpha(if (index > 0) 1f else 0.3f))
        StageTool(text = null, icon = OwnTVIcon.CHEVRON_DOWN, enabled = index < last, onClick = { vm.move(source, up = false) }, modifier = Modifier.alpha(if (index < last) 1f else 0.3f))
        StageTool(text = stringResource(R.string.guide_sources_sync), icon = OwnTVIcon.REFRESH, enabled = !sync.isActive, onClick = { vm.resync(source) })
    }
}
