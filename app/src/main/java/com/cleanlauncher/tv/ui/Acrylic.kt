package com.cleanlauncher.tv.ui

import android.os.Build
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

/**
 * The glass behind the panels: a blurred, tinted copy of the home content (background + grid). Cross-window blur
 * isn't available on many TVs (it isn't on the Xiaomi), so the blur is done here instead.
 *
 * TV GPUs are slow at filling pixels, and the whole screen is redrawn every frame, so every full-panel layer costs
 * several ms per frame. So the glass is made ONCE, whenever the home content changes: drawn at 1/[Downscale]
 * size, tinted, and blurred. Each panel then just draws that small texture scaled back up (one pass).
 */
val LocalBackdrop = staticCompositionLocalOf<GraphicsLayer?> { null }

private val BlurSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
private const val Downscale = 4f
private val BlurRadius = 40.dp

/** Dark smoked glass (keeps text readable over bright photos) with a faint white lift. */
private val GlassTint = Color(0xBB202023)
private val SolidGlass = Color(0xF0161618) // no blur available
private val GlassEdge = Color.White.copy(alpha = 0.12f)

/**
 * Put on the full-screen content Box (at the root origin). Records its drawing into [content] and the glass into
 * [glass] (which is what goes into [LocalBackdrop]). While [dim] is above 0, the content is shown through [dimmed],
 * darkened by a colour filter: that layer is drawn once and then reused every frame, which is far cheaper than
 * redrawing the home screen plus a full-screen black overlay.
 */
fun Modifier.recordInto(content: GraphicsLayer, glass: GraphicsLayer, dimmed: GraphicsLayer, dim: () -> Float): Modifier =
    drawWithContent {
        content.record { this@drawWithContent.drawContent() }
        val d = dim()
        if (d > 0f) {
            dimmed.colorFilter = ColorFilter.tint(Color.Black.copy(alpha = d), BlendMode.SrcAtop)
            dimmed.record { drawLayer(content) }
            drawLayer(dimmed)
        } else {
            drawLayer(content)
        }
        if (BlurSupported) {
            val radius = BlurRadius.toPx() / Downscale
            glass.renderEffect = BlurEffect(radius, radius, TileMode.Clamp)
            val small = IntSize(ceil(size.width / Downscale).toInt(), ceil(size.height / Downscale).toInt())
            glass.record(small) {
                scale(1 / Downscale, pivot = Offset.Zero) { drawLayer(content) }
                drawRect(GlassTint) // uniform, so tinting before the blur looks the same as after
            }
        }
    }

/** Frosted-glass panel in the tvOS style: the blurred, tinted backdrop and a hairline edge. */
@Composable
fun AcrylicSurface(shape: Shape, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val backdrop = LocalBackdrop.current
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier
            .onGloballyPositioned { origin = it.positionInRoot() }
            .clip(shape)
            .drawBehind {
                if (BlurSupported && backdrop != null) {
                    translate(-origin.x, -origin.y) { scale(Downscale, pivot = Offset.Zero) { drawLayer(backdrop) } }
                } else {
                    drawRect(SolidGlass)
                }
            }
            .border(1.dp, GlassEdge, shape),
    ) {
        content()
    }
}

/**
 * Fades an [AnimatedVisibility]'s (or AnimatedContent's) content in and out by applying the alpha to each thing it draws
 * ([CompositingStrategy.ModulateAlpha]) instead of to an offscreen copy of the whole panel.
 */
@Composable
fun Modifier.fadeAlpha(scope: AnimatedVisibilityScope, inMillis: Int, outMillis: Int): Modifier {
    val alpha by scope.transition.animateFloat(
        transitionSpec = { if (targetState == EnterExitState.Visible) tween(inMillis) else tween(outMillis) },
        label = "fade",
    ) { if (it == EnterExitState.Visible) 1f else 0f }
    return graphicsLayer {
        this.alpha = alpha
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }
}
