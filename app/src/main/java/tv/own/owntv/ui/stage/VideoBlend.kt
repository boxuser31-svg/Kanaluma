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
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt
import tv.own.owntv.ui.theme.LocalBackground
import tv.own.owntv.ui.theme.LocalStagePalette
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
    !LocalStagePalette.current.isLight && !LocalBackground.current.showsPicture && !StagePage.bounds.isEmpty

/**
 * Fades the edges of a small video into the page. A video surface cannot be made see-through, so the page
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
                drawRect(Brush.horizontalGradient(*edge(0f to 1f, 0.12f to 0.55f, 0.28f to 0f, 0.92f to 0f, 1f to 1f)))
                drawRect(Brush.verticalGradient(*edge(0f to 1f, 0.12f to 0f, 0.72f to 0f, 0.9f to 0.6f, 1f to 1f)))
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
