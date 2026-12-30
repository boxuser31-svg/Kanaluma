package tv.own.owntv.ui.components

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.view.Window
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.abs

/**
 * Phones and tablets. The app is drawn for a TV and a remote; taps work on every device, and what is here
 * is the rest of what a phone or tablet needs: the TV page fitted to its screen, and no system bars.
 */
object TouchScreen {
    /** True on a phone or tablet: a touchscreen, and not a TV or a TV box. */
    var present = false
        private set

    fun detect(context: Context) {
        val features = context.packageManager
        val tv = features.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
            context.getSystemService(UiModeManager::class.java)?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
        present = !tv && features.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
    }

    /**
     * The display density at which the TV page fits [screen] at the default UI Zoom of 90%: its whole width
     * of 960 dp, and at least 480 of its 540 dp of height, so text on a long phone is not smaller than it
     * has to be. UI Zoom then applies as on a TV. A 1920 × 1080 TV comes out at its own density, 2.
     */
    fun density(screen: Size, native: Float): Float =
        if (!present || screen.width <= 0f || screen.height <= 0f) native else minOf(screen.width / 960f, screen.height / 480f)

    /** Full screen; a swipe from the edge brings the system bars back for a moment. */
    fun hideSystemBars(window: Window) {
        if (!present) return
        WindowCompat.getInsetsController(window, window.decorView).run {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }
}

/** True when the page is narrower than the design allows for: a tablet's squarer screen, or a large UI Zoom. */
@Composable
fun narrowPage(): Boolean {
    val width = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width
    return width > 0 && with(androidx.compose.ui.platform.LocalDensity.current) { width.toDp() } < 900.dp
}

/**
 * A remote always has a title highlighted, whose picture and details fill the top of the page. A finger
 * highlights none, so there the page shows its [first] title, and that of a [list] opened later.
 */
@Composable
fun <T : Any> TouchShowsFirst(list: Any, first: T?, idOf: (T) -> Long, shown: Long?, show: (T) -> Unit) {
    if (!TouchScreen.present) return
    val openedOn = remember { list }
    var doneFor by remember { mutableStateOf(openedOn) }
    // The title put there by this, not by a finger: it gives way when the list's titles arrive.
    var own by remember { mutableStateOf<Long?>(null) }
    val id = first?.let(idOf)
    LaunchedEffect(list, id, shown == null) {
        if (first == null || id == shown) return@LaunchedEffect
        if (shown != null && doneFor == list && shown != own) return@LaunchedEffect
        doneFor = list
        own = id
        show(first)
    }
}

/** A tap, and optionally a long press, on something a remote reaches another way. Children come first. */
@Composable
fun Modifier.onTouchTap(onLongPress: ((Offset) -> Unit)? = null, onTap: (Offset) -> Unit): Modifier {
    val tap by rememberUpdatedState(onTap)
    val hold by rememberUpdatedState(onLongPress)
    return this.pointerInput(onLongPress != null) {
        detectTapGestures(onLongPress = if (onLongPress != null) ({ hold?.invoke(it) }) else null, onTap = { tap(it) })
    }
}

/** A seek bar under a finger: [onDrag] gets the place along the bar (0..1) while it moves and null after, [onDone] the last one. */
@Composable
fun Modifier.touchScrub(onDrag: (Float?) -> Unit, onDone: (Float) -> Unit): Modifier {
    val moved by rememberUpdatedState(onDrag)
    val done by rememberUpdatedState(onDone)
    return this.pointerInput(Unit) {
        fun place(x: Float) = (x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            var at = place(down.position.x)
            moved(at)
            val finished = drag(down.id) {
                at = place(it.position.x)
                moved(at)
                it.consume()
            }
            if (finished) done(at)
            moved(null)
        }
    }
}

enum class Swipe { UP, DOWN, LEFT, RIGHT }

/**
 * Touch on the full-screen player. [onTouch] runs for every touch, on a button too, and about once a second
 * while a finger moves; [onTap] and [onSwipe] only for touches no button took.
 */
@Composable
fun Modifier.playerTouch(onTouch: () -> Unit, onTap: () -> Unit, onSwipe: (Swipe) -> Unit): Modifier {
    val touched by rememberUpdatedState(onTouch)
    val tap by rememberUpdatedState(onTap)
    val swipe by rememberUpdatedState(onSwipe)
    return this
        .pointerInput(Unit) {
            awaitPointerEventScope {
                var last = 0L
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull() ?: continue
                    if (change.changedToDown() || change.uptimeMillis - last > 1_000L) {
                        last = change.uptimeMillis
                        touched()
                    }
                }
            }
        }
        .pointerInput(Unit) {
            val far = 48.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown()
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (change.isConsumed) break
                    if (!change.changedToUp()) continue
                    val d = change.position - down.position
                    when {
                        d.getDistance() < viewConfiguration.touchSlop -> tap()
                        abs(d.y) >= far && abs(d.y) > abs(d.x) -> swipe(if (d.y < 0) Swipe.UP else Swipe.DOWN)
                        abs(d.x) >= far -> swipe(if (d.x < 0) Swipe.LEFT else Swipe.RIGHT)
                    }
                    break
                }
            }
        }
}
