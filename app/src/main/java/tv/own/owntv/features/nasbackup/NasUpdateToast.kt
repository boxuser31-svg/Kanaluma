package tv.own.owntv.features.nasbackup

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import org.koin.compose.koinInject
import tv.own.owntv.R
import tv.own.owntv.ui.stage.StageButton
import tv.own.owntv.ui.stage.stageGlass
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText

/** A version from the NAS that waits for a press, in the look of the update card. Later hides it until the app opens again. */
@Composable
internal fun NasUpdateToast() {
    val updates: NasUpdate = koinInject()
    val status by updates.status.collectAsStateWithLifecycle()
    var later by rememberSaveable { mutableStateOf<String?>(null) }
    val ready = status.ready?.takeIf { it != later } ?: return
    val focus = remember { FocusRequester() }
    LaunchedEffect(ready) { runCatching { focus.requestFocus() } }
    BackHandler { later = ready }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
        Column(
            Modifier.padding(top = 40.mpx, end = 40.mpx).widthIn(min = 460.mpx, max = 680.mpx)
                .stageGlass(26.mpx, overContent = true).padding(horizontal = 26.mpx, vertical = 20.mpx).focusGroup(),
        ) {
            Text(stringResource(R.string.update_available), style = stageText(21, 800), color = StageColors.Text)
            Text(stringResource(R.string.nas_update_ready, ready), style = stageText(17, 500), color = StageColors.Muted, modifier = Modifier.padding(top = 6.mpx))
            Text(stringResource(R.string.nas_update_closes), style = stageText(17, 500), color = StageColors.Muted, modifier = Modifier.padding(top = 6.mpx))
            Row(Modifier.padding(top = 18.mpx), horizontalArrangement = Arrangement.spacedBy(14.mpx)) {
                StageButton(stringResource(R.string.nas_update_install, ready), onClick = updates::install, height = 52.mpx, textSize = 18, tinted = true, modifier = Modifier.focusRequester(focus))
                StageButton(stringResource(R.string.update_later), onClick = { later = ready }, height = 52.mpx, textSize = 18)
            }
        }
    }
}
