package tv.own.owntv.features.customize

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import org.koin.androidx.compose.koinViewModel
import tv.own.owntv.R
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.features.settings.lock.SettingsPinGate
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.OwnTVPopup
import tv.own.owntv.ui.components.OwnTVSpinner
import tv.own.owntv.ui.components.onTouchTap
import tv.own.owntv.ui.components.trapAllFocusExit
import tv.own.owntv.ui.stage.StageButton
import tv.own.owntv.ui.stage.StageMenu
import tv.own.owntv.ui.stage.StageMenuHeader
import tv.own.owntv.ui.stage.StageMenuItem
import tv.own.owntv.ui.stage.StageSearchField
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.stage.StageSwitch
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/** The groups whose name, or whose playlist's name, has [query] in it. */
internal fun groupsMatching(groups: List<CustomizeCatRow>, query: String): List<CustomizeCatRow> {
    val q = query.trim()
    if (q.isEmpty()) return groups
    return groups.filter { it.displayName.contains(q, ignoreCase = true) || it.providerName?.contains(q, ignoreCase = true) == true }
}

/**
 * Every group of [type] with a switch, all on, all off, and a search that narrows both to what it found.
 * The same hidden categories as Settings › Customize, so either place shows what the other did. It asks for
 * the Settings PIN when there is one, as that page does.
 */
@Composable
fun GroupsDialog(type: MediaType, onDismiss: () -> Unit) {
    OwnTVPopup(onDismissRequest = onDismiss, stageLayout = true) {
        Box(Modifier.fillMaxSize().background(StageColors.Scrim)) {
            SettingsPinGate(onDismiss) { Groups(type, onDismiss) }
        }
    }
}

@Composable
private fun Groups(type: MediaType, onDismiss: () -> Unit) {
    val vm: CustomizeViewModel = koinViewModel()
    val groups by remember(type) { vm.groups(type) }.collectAsStateWithLifecycle(null)
    val hideNew by vm.hideNewCategories.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    val all = groups.orEmpty()
    val shown = remember(all, query) { groupsMatching(all, query) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { first.requestFocus() }
    }
    BackHandler { onDismiss() }
    Box(Modifier.fillMaxSize().onTouchTap { onDismiss() }, contentAlignment = Alignment.Center) {
        StageMenu(Modifier.width(860.mpx).trapAllFocusExit().focusGroup()) {
            StageMenuHeader(
                title = stringResource(R.string.groups_choose),
                subtitle = stringResource(R.string.groups_hint, all.count { !it.hidden }, all.size),
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.mpx), horizontalArrangement = Arrangement.spacedBy(12.mpx)) {
                val searching = query.isNotBlank()
                StageButton(
                    stringResource(if (searching) R.string.groups_found_on else R.string.groups_all_on),
                    onClick = { vm.setGroupsHidden(type, shown.map { it.key }, hidden = false) },
                    height = 56.mpx, textSize = 18, modifier = Modifier.focusRequester(first),
                )
                StageButton(
                    stringResource(if (searching) R.string.groups_found_off else R.string.groups_all_off),
                    onClick = { vm.setGroupsHidden(type, shown.map { it.key }, hidden = true) },
                    height = 56.mpx, textSize = 18,
                )
                StageButton(stringResource(R.string.common_done), onClick = onDismiss, height = 56.mpx, textSize = 18, tinted = true)
            }
            StageSearchField(
                query = query, onQueryChange = { query = it },
                placeholder = stringResource(R.string.content_search_categories).trimEnd('…'),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.mpx, vertical = 12.mpx),
            )
            when {
                groups == null -> Box(Modifier.fillMaxWidth().height(160.mpx), contentAlignment = Alignment.Center) { OwnTVSpinner(sizeDp = 24) }
                all.isEmpty() -> Text(
                    stringResource(R.string.settings_customize_empty), style = stageText(18, 500), color = StageColors.Muted,
                    modifier = Modifier.padding(horizontal = 14.mpx, vertical = 18.mpx),
                )
                else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.mpx)) {
                    items(shown, key = { it.key }) { group ->
                        GroupRow(group) { vm.setGroupsHidden(type, listOf(group.key), hidden = !group.hidden) }
                    }
                }
            }
            StageMenuItem(
                text = stringResource(R.string.groups_new), icon = OwnTVIcon.ADD,
                value = stringResource(if (hideNew) R.string.common_off else R.string.common_on),
                onClick = { vm.setHideNewCategories(!hideNew) },
            )
        }
    }
}

@Composable
private fun GroupRow(group: CustomizeCatRow, onClick: () -> Unit) {
    val a = stageAccent
    StageSurface(onClick = onClick, radius = StageRadii.MenuItem, modifier = Modifier.fillMaxWidth().height(56.mpx)) { focused ->
        val on = if (focused) a.onAccent else null
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.mpx),
            horizontalArrangement = Arrangement.spacedBy(14.mpx), verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                group.displayName, style = stageText(19, 600), color = on ?: if (group.hidden) StageColors.Dim else StageColors.Text,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            group.providerName?.let { Text(it, style = stageText(15, 600), color = on ?: StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            // On the accent of a focused row the switch would vanish, so that one says it in words.
            if (focused) Text(stringResource(if (group.hidden) R.string.common_off else R.string.common_on), style = stageText(18, 800), color = a.onAccent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            else StageSwitch(!group.hidden)
        }
    }
}
