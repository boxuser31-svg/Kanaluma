package tv.own.owntv.features.shell.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import tv.own.owntv.R
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.core.settings.SettingsRepository.LiveLayout
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.stage.StagePopup
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.theme.Look
import tv.own.owntv.ui.theme.LookOptions
import tv.own.owntv.ui.theme.LookSwitcher
import tv.own.owntv.ui.theme.Looks
import tv.own.owntv.ui.theme.PageColour
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StagePalette
import tv.own.owntv.ui.theme.lookCorner
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/** The Looks button of the menu opens it; the shell shows it. */
object LooksPopupState {
    var open by mutableStateOf(false)
}

private const val COLUMNS = 5

/** The user's own look first, then every look in [Looks.all]. OK puts one on and closes; Back changes nothing. */
@Composable
fun LooksPopup(onDismiss: () -> Unit) {
    val settings: SettingsRepository = koinInject()
    val switcher = remember(settings) { LookSwitcher(settings) }
    val scope = rememberCoroutineScope()
    val current = LookOptions.look
    val focus = remember { FocusRequester() }
    var busy by remember { mutableStateOf(false) }
    fun choose(look: Look?) {
        if (busy) return
        busy = true
        scope.launch {
            if (look == null) switcher.restoreOwn() else switcher.apply(look)
            onDismiss()
        }
    }
    StagePopup(onDismiss = onDismiss, title = stringResource(R.string.looks_title), body = stringResource(R.string.looks_body), eyebrow = null, width = 1780.mpx) {
        // Here, not outside: the pop-up is its own window, and its cards exist only once it is up.
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        Column(verticalArrangement = Arrangement.spacedBy(22.mpx)) {
            (listOf<Look?>(null) + Looks.all).chunked(COLUMNS).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.mpx)) {
                    row.forEach { look ->
                        LookCard(
                            look = look, on = look == current, onClick = { choose(look) },
                            modifier = Modifier.weight(1f).then(if (look == current) Modifier.focusRequester(focus) else Modifier),
                        )
                    }
                    repeat(COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun LookCard(look: Look?, on: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val a = stageAccent
    val corner = RoundedCornerShape(20.mpx.lookCorner)
    StageSurface(onClick = onClick, radius = 20.mpx, modifier = modifier, idle = Modifier.background(StageColors.ControlFill, corner)) { focused ->
        Column(Modifier.fillMaxWidth().padding(12.mpx)) {
            val picture = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(11.mpx.lookCorner))
            if (look == null) {
                Box(picture.background(StageColors.ControlFill), contentAlignment = Alignment.Center) {
                    OwnTVIcon(OwnTVIcon.PALETTE, if (focused) a.onAccent else StageColors.Text, Modifier.size(70.mpx))
                }
            } else Box(picture.drawBehind { drawLook(look) })
            Row(Modifier.padding(top = 12.mpx), horizontalArrangement = Arrangement.spacedBy(10.mpx), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(look?.nameRes ?: R.string.looks_own), style = stageText(23, 800), color = if (focused) a.onAccent else StageColors.Text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                if (on) OwnTVIcon(OwnTVIcon.CHECK, if (focused) a.onAccent else a.accent, Modifier.size(22.mpx))
            }
            Text(
                stringResource(look?.lineRes ?: R.string.looks_own_line), style = stageText(16, 500),
                color = if (focused) a.onAccent.copy(alpha = 0.8f) else StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** A look in small, from its own colours and layout: nothing to load, and a new look needs no picture. */
private fun DrawScope.drawLook(look: Look) {
    val palette = look.palette ?: StagePalette.dark(PageColour.ROYAL_BLUE)
    val u = size.width / 160f
    val accent = Color(0xFF000000 or look.accent)
    val soft = palette.ink.copy(alpha = 0.12f)
    fun box(x: Float, y: Float, w: Float, h: Float, colour: Color, round: Float = 2f) =
        drawRoundRect(colour, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(round * look.corners * u))
    fun picture(x: Float, y: Float, w: Float, h: Float) {
        box(x, y, w, h, Color(0xFF1D3550))
        box(x, y, w, h * 0.6f, Color(0xFFC76B4A))
    }
    fun text(x: Float, y: Float) {
        box(x, y, 22f, 2f, accent, 1f)
        box(x, y + 5f, 38f, 5f, palette.text, 1f)
        box(x, y + 13f, 46f, 2f, palette.dim, 1f)
    }

    drawRect(if (look.pageLights) palette.pageTop else palette.pagePlain)
    if (look.pageLights) drawRect(palette.pageBottom, Offset(0f, size.height * 0.5f), Size(size.width, size.height * 0.5f))
    val left = if (look.topMenu) 6f else 14f
    if (look.topMenu) {
        box(6f, 3f, 12f, 4f, accent)
        repeat(4) { box(21f + it * 11f, 4f, 8f, 2f, palette.muted, 1f) }
    } else {
        box(0f, 0f, 9f, 90f, soft, 0f)
        repeat(5) { box(3f, 26f + it * 8f, 3f, 3f, if (it == 1) accent else palette.muted) }
    }
    val wide = 154f - left
    val guide = look.guide
    when {
        look.homeTiles -> {
            listOf(0xFFB8431C to 0f, 0xFF1F6F8B to 57f, 0xFF6A3FB5 to 98f).forEach { (colour, at) -> box(left + at, 10f, if (at == 0f) 53f else 37f, 32f, Color(colour), 4f) }
            repeat(4) { box(left + it * 34.5f, 46f, 31.5f, 9f, soft) }
            repeat(9) { box(left + it * wide / 9f, 62f, wide / 9f - 3f, 22f, soft) }
        }
        look.live == LiveLayout.SEPARATE -> {
            box(left, 8f, 26f, 76f, soft)
            repeat(8) { box(left + 3f, 12f + it * 8f, 18f, 2f, if (it == 1) accent else palette.muted, 1f) }
            repeat(9) { box(left + 29f, 8f + it * 8.4f, 52f, 7f, if (it == 0) accent else soft) }
            picture(left + 84f, 8f, wide - 84f, 34f)
            text(left + 84f, 47f)
        }
        look.id == Looks.Daylight.id -> {
            repeat(8) { box(left, 9f + it * 9.4f, 66f, 8f, if (it == 0) accent else palette.glassTint) }
            picture(left + 70f, 9f, wide - 70f, 40f)
            text(left + 70f, 54f)
        }
        guide != null -> {
            if (guide.videoLeft) { picture(left, 6f, 44f, 26f); text(left + 49f, 10f) } else { text(left, 13f); picture(110f, 11f, 44f, 24f) }
            val groups = if (guide.groups) 24f else 0f
            if (guide.groups) repeat(6) { box(left, 41f + it * 8f, 18f, 2f, if (it == 1) accent else palette.muted, 1f) }
            val x0 = left + groups
            repeat(7) { r ->
                val y = 38f + r * 7.4f
                box(x0, y + 2f, 18f, 2f, if (r == 0) accent else palette.text, 1f)
                val split = listOf(34f, 52f, 26f, 60f, 44f, 30f, 56f)[r]
                val end = 154f - x0 - 22f
                val first = if (r == 0) guide.focus else guide.now
                if (guide.cell.alpha > 0f || r == 0) box(x0 + 22f, y, split, 6.4f, first) else box(x0 + 24f, y + 2f, split * 0.6f, 2f, guide.nowInk ?: palette.text, 1f)
                if (guide.cell.alpha > 0f) box(x0 + 23f + split, y, end - split - 1f, 6.4f, guide.cell)
                else box(x0 + 26f + split, y + 2f, 20f, 2f, guide.laterInk ?: palette.text, 1f)
            }
        }
        else -> {
            text(left, 13f)
            repeat(2) { r -> repeat(9) { box(left + it * wide / 9f, 38f + r * 26f, wide / 9f - 3f, 22f, if (r == 0 && it == 0) accent else soft) } }
        }
    }
}
