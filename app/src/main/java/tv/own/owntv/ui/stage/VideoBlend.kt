package tv.own.owntv.ui.stage

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import tv.own.owntv.features.shell.components.TopMenuReserve
import tv.own.owntv.ui.theme.LocalBackground
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.LookOptions
import tv.own.owntv.ui.theme.stageAccent

/** Where the shell draws its page background, so [VideoBlend] can draw the matching piece of it. */
object StagePage {
    var bounds by mutableStateOf(Rect.Zero)
        private set

    fun Modifier.stagePageBounds(): Modifier = onGloballyPositioned { bounds = it.boundsInRoot() }
}

/** Not over the user's picture, which is drawn elsewhere, nor on the light page, where the video's white text would be lost. */
@Composable
fun videoBlends(): Boolean =
    LookOptions.look?.guide == null && !LocalStagePalette.current.isLight && !LocalBackground.current.showsPicture && !StagePage.bounds.isEmpty &&
        LocalLayoutDirection.current == LayoutDirection.Ltr

/** How far the page's own content starts below the top of the screen: the menu along the top. */
val pageTopReserve: Dp get() = if (LookOptions.topMenu) TopMenuReserve else 0.dp

/**
 * A 16:9 video in the top right corner of the screen: [right] and [up] past the edges of the place it is
 * laid out in, which it takes up only for the rest.
 */
fun Modifier.toPageCorner(right: Dp, up: Dp): Modifier = layout { measurable, constraints ->
    val width = constraints.maxWidth + right.roundToPx()
    val height = width * 9 / 16
    val lift = up.roundToPx()
    val placeable = measurable.measure(Constraints.fixed(width, height))
    layout(constraints.maxWidth, (height - lift).coerceAtLeast(0)) { placeable.place(0, -lift) }
}

/**
 * Fades the left and lower edges of the video in the corner into the page, and shades its top for the clock. A video surface cannot be made see-through, so the page
 * itself is drawn over it, solid at the edges and clear inside. It is still: a new video frame does not
 * redraw it, which is what keeps the video smooth.
 */
@Composable
fun BoxScope.VideoBlend() {
    var at by remember { mutableStateOf(Offset.Zero) }
    val page = StagePage.bounds
    Box(
        Modifier
            .matchParentSize()
            .onGloballyPositioned { at = it.positionInRoot() }
            .clipToBounds()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                fun edge(vararg stops: Pair<Float, Float>) = stops.map { (place, alpha) -> place to Color.Black.copy(alpha = alpha) }.toTypedArray()
                drawRect(Brush.verticalGradient(*edge(0f to 0.45f, 0.3f to 0f, 0.6f to 0f, 0.85f to 0.6f, 1f to 1f)))
                drawRect(Brush.horizontalGradient(*edge(0f to 1f, 0.15f to 0.65f, 0.42f to 0f)))
                drawIntoCanvas { canvas ->
                    canvas.saveLayer(Rect(Offset.Zero, size), Paint().apply { blendMode = BlendMode.SrcIn })
                    drawContent()
                    canvas.restore()
                }
            },
    ) {
        Box(
            Modifier
                .layout { measurable, constraints ->
                    val whole = measurable.measure(Constraints.fixed(page.width.roundToInt(), page.height.roundToInt()))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        whole.place((page.left - at.x).roundToInt(), (page.top - at.y).roundToInt())
                    }
                }
                .stageBackground(stageAccent.accent),
        )
    }
}
