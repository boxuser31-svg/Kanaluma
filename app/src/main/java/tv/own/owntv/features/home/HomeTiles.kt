package tv.own.owntv.features.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.tv.material3.Text
import tv.own.owntv.R
import tv.own.owntv.core.nav.MainSection
import tv.own.owntv.features.shell.components.LooksPopupState
import tv.own.owntv.features.shell.components.stageIcon
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.stage.StageFocus
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.lookCorner
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

private val TileColours = mapOf(
    MainSection.LIVE_TV to Color(0xFFB8431C),
    MainSection.MOVIES to Color(0xFF1F6F8B),
    MainSection.SERIES to Color(0xFF6A3FB5),
)

/** What the Big Tiles look puts on Home, of the sections the user has on. */
fun homeTileSections(visible: Set<MainSection>): List<MainSection> =
    (TileColours.keys + MainSection.EPG).filter { it in visible } + MainSection.SEARCH + MainSection.MORE

/** The top of Home in the Big Tiles look: Live TV, Movies and Series large, the other [sections] and Looks below them. */
@Composable
fun HomeTiles(
    sections: List<MainSection>,
    start: Dp,
    first: FocusRequester,
    track: (FocusRequester) -> Unit,
    onOpen: (MainSection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val (large, small) = sections.partition { it in TileColours }
    Column(modifier.fillMaxWidth().padding(start = start, end = 64.mpx), verticalArrangement = Arrangement.spacedBy(24.mpx)) {
        if (large.isNotEmpty()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(28.mpx)) {
            large.forEachIndexed { i, section ->
                StageSurface(
                    // The tile keeps its colour while focused: the ring is what moves.
                    onClick = { onOpen(section) }, radius = 28.mpx, focusStyle = StageFocus.POSTER, contentAlignment = Alignment.TopStart,
                    modifier = Modifier.weight(if (i == 0) 1.45f else 1f).then(if (i == 0) Modifier.focusRequester(first).tracked(first, track) else Modifier.tracked(track = track)),
                ) {
                    Column(
                        Modifier.fillMaxWidth().height(290.mpx)
                            .background(TileColours.getValue(section), RoundedCornerShape(28.mpx.lookCorner)).padding(34.mpx),
                    ) {
                        OwnTVIcon(section.stageIcon, Color.White, Modifier.size(88.mpx))
                        Spacer(Modifier.weight(1f))
                        Text(stringResource(section.labelRes), style = stageText(44, 800), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.mpx)) {
            small.forEachIndexed { i, section ->
                SmallTile(section.stageIcon, stringResource(section.labelRes), { onOpen(section) }, Modifier.weight(1f).then(if (large.isEmpty() && i == 0) Modifier.focusRequester(first).tracked(first, track) else Modifier.tracked(track = track)))
            }
            SmallTile(OwnTVIcon.PALETTE, stringResource(R.string.looks_title), { LooksPopupState.open = true }, Modifier.weight(1f).tracked(track = track))
        }
    }
}

@Composable
private fun SmallTile(icon: OwnTVIcon, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val a = stageAccent
    StageSurface(onClick = onClick, radius = 20.mpx, modifier = modifier.heightIn(min = 88.mpx), idle = Modifier.background(StageColors.ControlFill, RoundedCornerShape(20.mpx.lookCorner))) { focused ->
        val ink = if (focused) a.onAccent else StageColors.Text
        Row(Modifier.padding(horizontal = 26.mpx), horizontalArrangement = Arrangement.spacedBy(18.mpx), verticalAlignment = Alignment.CenterVertically) {
            OwnTVIcon(icon, ink, Modifier.size(32.mpx))
            Text(label, style = stageText(24, 700), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
