package tv.own.owntv.features.shell.components

import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.PlayerConstants
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.YouTubePlayer
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.listeners.AbstractYouTubePlayerListener
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.options.IFramePlayerOptions
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.views.YouTubePlayerView
import kotlinx.coroutines.delay
import tv.own.owntv.core.metadata.TrailerKeys
import tv.own.owntv.ui.stage.backdropLeftWash
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.gradientWash

/*
 * The trailer behind a title's name in Cinematic Movies and Series, across the whole top of the screen. Nothing is made until the
 * highlight has rested on a title for a while, and everything is let go when it moves on, so browsing
 * costs nothing. It ends above the posters: a box composes video under other things frame by frame,
 * so only the title and the fade lie over it.
 */

/** How long the highlight rests on a title before its trailer starts. */
internal const val TRAILER_REST_MS = 3_000L

/**
 * The trailer keys to play now for title [id], or null. [stored] is what TMDB gave for it. It waits for
 * [TRAILER_REST_MS] with everything still allowed, and starts over when the title changes or [allowed]
 * goes off, or while another window (a menu, a dialog) is in front or the app is not.
 */
@Composable
internal fun rememberRestedTrailer(id: Long?, stored: String?, allowed: Boolean): String? {
    val resumed = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
    val may = allowed && resumed && LocalWindowInfo.current.isWindowFocused && !stored.isNullOrBlank()
    var rested by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(id, may) {
        rested = null
        if (id != null && may) { delay(TRAILER_REST_MS); rested = id }
    }
    return stored.takeIf { may && id != null && rested == id }
}

/**
 * Plays the first of [stored]'s videos that can play here, once, with its sound. It is as wide as [modifier] and cut
 * to its height. [onShowing] says when there is a picture.
 */
@Composable
internal fun VodTrailer(stored: String, onShowing: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val keys = remember(stored) { TrailerKeys.split(stored) }
    // A box without a usable WebView throws here: the still picture simply stays.
    val view = remember(stored) {
        runCatching {
            YouTubePlayerView(context).apply {
                enableAutomaticInitialization = false
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                isFocusable = false
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                // Black until the first frame; the still picture shows meanwhile.
                alpha = 0f
            }
        }.getOrNull()
    } ?: return
    var showing by remember(view) { mutableStateOf(false) }
    DisposableEffect(view) {
        fun show(on: Boolean) { view.alpha = if (on) 1f else 0f; showing = on; onShowing(on) }
        var at = 0
        val listener = object : AbstractYouTubePlayerListener() {
            override fun onReady(youTubePlayer: YouTubePlayer) {
                keys.firstOrNull()?.let { youTubePlayer.loadVideo(it, 0f) }
            }

            override fun onStateChange(youTubePlayer: YouTubePlayer, state: PlayerConstants.PlayerState) {
                when (state) {
                    PlayerConstants.PlayerState.PLAYING -> show(true)
                    PlayerConstants.PlayerState.ENDED -> show(false)
                    else -> Unit
                }
            }

            override fun onError(youTubePlayer: YouTubePlayer, error: PlayerConstants.PlayerError) {
                show(false)
                // An owner can block a video from other apps; the next one may play.
                if (++at < keys.size) youTubePlayer.loadVideo(keys[at], 0f)
            }
        }
        val options = IFramePlayerOptions.Builder(context).controls(0).fullscreen(0).rel(0).ivLoadPolicy(3).ccLoadPolicy(0).build()
        runCatching { view.initialize(listener, options) }
        onDispose { onShowing(false); runCatching { view.release() } }
    }
    // Other videos bring another view, which AndroidView only takes when it starts over.
    Box(modifier.clipToBounds()) {
        key(view) {
            // The whole picture is 16:9; the strip shows its part just above the middle, where faces mostly are.
            AndroidView(
                factory = { view },
                modifier = Modifier.fillMaxWidth().wrapContentHeight(BiasAlignment.Vertical(-0.3f), unbounded = true).aspectRatio(16f / 9f),
            )
        }
        if (showing) {
            // The picture fades into the page: to the left, so that the title stays readable, and down to the posters.
            val wash = StageColors.Wash
            Box(
                Modifier.fillMaxSize().backdropLeftWash(0f to 0.9f, 0.34f to 0.7f, 0.62f to 0.15f, 0.8f to 0f, 1f to 0f)
                    .gradientWash(true, 0f to wash.copy(alpha = 0f), 0.55f to wash.copy(alpha = 0f), 1f to wash),
            )
        }
    }
}
