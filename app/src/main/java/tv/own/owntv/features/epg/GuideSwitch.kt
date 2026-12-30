package tv.own.owntv.features.epg

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import tv.own.owntv.R
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.live.ProviderTags
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.OwnTVPopup
import tv.own.owntv.ui.components.OwnTVSpinner
import tv.own.owntv.ui.components.onTouchTap
import tv.own.owntv.ui.components.trapAllFocusExit
import tv.own.owntv.ui.stage.StageButton
import tv.own.owntv.ui.stage.StageGroupLabel
import tv.own.owntv.ui.stage.StageMenu
import tv.own.owntv.ui.stage.StageMenuHeader
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.stage.StageSearchField
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/** A guide a channel can use, and the guide source it is in. */
data class GuideChoice(val epgChannelId: String, val name: String, val feed: String?, val inUse: Boolean = false)

/** The best [each] of every source, kept together, the source with the best one first; [ranked] is best first. */
internal fun perSource(ranked: List<GuideChoice>, each: Int): List<GuideChoice> =
    ranked.groupBy { it.feed }.values.flatMap { it.take(each) }

/**
 * Switch guide: every guide that could belong to [channel], by source, with what it has on now, so the
 * right one is recognised by comparing it with the picture. A pick is used at once and the list stays open,
 * so the next one is one press away when it was wrong too.
 */
@Composable
internal fun GuideSwitchDialog(vm: EpgViewModel, channel: ChannelEntity, onSources: () -> Unit, onDismiss: () -> Unit) {
    val automatic = channel.epgChannelId?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
    var manual by remember(channel.id) { mutableStateOf(vm.currentEpgMatch(channel)) }
    val inUse = manual ?: automatic
    val openedOn = remember(channel.id) { inUse }
    var query by remember { mutableStateOf("") }
    var choices by remember { mutableStateOf<List<GuideChoice>?>(null) }
    var onNow by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(query) {
        if (choices != null) delay(400)
        loading = true
        val list = runCatching { vm.guideChoices(channel, query, openedOn) }.getOrDefault(emptyList())
        choices = list
        val ids = list.map { it.epgChannelId }
        onNow = onNow + vm.onNow(ids)
        // The rest is read from the last downloads, which takes a while: the list is already there to use.
        val missing = ids.filterNot(onNow::containsKey).toSet()
        runCatching { vm.loadGuides(missing) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
        onNow = onNow + vm.onNow(ids)
        loading = false
    }
    val first = remember { FocusRequester() }
    val search = remember { FocusRequester() }
    var placed by remember { mutableStateOf(false) }
    LaunchedEffect(choices != null) {
        if (placed || choices == null) return@LaunchedEffect
        placed = true
        delay(60)
        runCatching { (if (choices.isNullOrEmpty()) search else first).requestFocus() }
    }
    BackHandler { onDismiss() }
    OwnTVPopup(onDismissRequest = onDismiss, stageLayout = true) {
        Box(
            Modifier.fillMaxSize().background(StageColors.Scrim).onTouchTap { onDismiss() },
            contentAlignment = Alignment.Center,
        ) {
            StageMenu(Modifier.width(860.mpx).trapAllFocusExit().focusGroup()) {
                StageMenuHeader(
                    title = stringResource(R.string.guide_switch_title, ProviderTags.parse(channel.name).name),
                    subtitle = stringResource(R.string.guide_switch_hint),
                )
                StageSearchField(
                    query = query, onQueryChange = { query = it },
                    placeholder = stringResource(R.string.content_search_guide_channels).trimEnd('…'),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.mpx, vertical = 6.mpx),
                    fieldModifier = Modifier.focusRequester(search),
                )
                val list = choices
                when {
                    list == null -> Box(Modifier.fillMaxWidth().height(160.mpx), contentAlignment = Alignment.Center) { OwnTVSpinner(sizeDp = 24) }
                    list.isEmpty() -> Text(
                        if (query.isBlank()) stringResource(R.string.content_no_epg_data) else stringResource(R.string.content_no_guide_channels, query),
                        style = stageText(18, 500), color = StageColors.Muted, modifier = Modifier.padding(horizontal = 14.mpx, vertical = 18.mpx),
                    )
                    else -> LazyColumn(Modifier.fillMaxWidth().padding(top = 8.mpx).heightIn(max = 520.mpx)) {
                        itemsIndexed(list, key = { _, c -> c.epgChannelId }) { i, choice ->
                            Column {
                                val before = list.getOrNull(i - 1)
                                if (before == null || before.inUse || before.feed != choice.feed) {
                                    StageGroupLabel(if (choice.inUse) stringResource(R.string.guide_switch_in_use) else choice.feed ?: stringResource(R.string.guide_switch_other))
                                }
                                GuideChoiceRow(
                                    choice, nowTitle = onNow[choice.epgChannelId], loading = loading,
                                    used = choice.epgChannelId.equals(inUse, ignoreCase = true),
                                    onClick = { manual = choice.epgChannelId; vm.setEpgMatch(channel, choice.epgChannelId) },
                                    modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                                )
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 14.mpx), horizontalArrangement = Arrangement.spacedBy(12.mpx, Alignment.End)) {
                    StageButton(stringResource(R.string.guide_sources_title), onClick = { onDismiss(); onSources() }, icon = OwnTVIcon.LIST, height = 56.mpx, textSize = 18)
                    if (manual != null) {
                        StageButton(stringResource(R.string.guide_switch_automatic), onClick = { manual = null; vm.setEpgMatch(channel, null) }, height = 56.mpx, textSize = 18)
                    }
                    StageButton(stringResource(R.string.common_done), onClick = onDismiss, height = 56.mpx, textSize = 18, tinted = true)
                }
            }
        }
    }
}

@Composable
private fun GuideChoiceRow(choice: GuideChoice, nowTitle: String?, loading: Boolean, used: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val a = stageAccent
    StageSurface(onClick = onClick, radius = StageRadii.MenuItem, modifier = modifier.fillMaxWidth().height(70.mpx)) { focused ->
        val on = if (focused) a.onAccent else null
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.mpx),
            horizontalArrangement = Arrangement.spacedBy(14.mpx), verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    nowTitle?.let { stringResource(R.string.guide_switch_now, it) } ?: stringResource(if (loading) R.string.guide_switch_loading else R.string.guide_switch_nothing),
                    style = stageText(19, 700), color = on ?: if (nowTitle == null) StageColors.Dim else StageColors.Text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (choice.inUse && choice.feed != null) choice.name + " · " + choice.feed else choice.name,
                    style = stageText(15, 600), color = on ?: StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (used) OwnTVIcon(OwnTVIcon.CHECK, on ?: a.accent, Modifier.size(24.mpx))
        }
    }
}
