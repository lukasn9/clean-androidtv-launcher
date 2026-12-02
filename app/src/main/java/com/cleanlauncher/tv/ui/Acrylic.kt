package com.cleanlauncher.tv.ui

import android.os.Build
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp

/**
 * The home content (background + grid), recorded every time it draws so glass panels can show a blurred
 * copy of whatever is behind them. Cross-window blur isn't available on many TVs (it isn't on the Xiaomi),
 * so the blur is done here instead.
 */
val LocalBackdrop = staticCompositionLocalOf<GraphicsLayer?> { null }

/** Put on the full-screen content Box (at the root origin) to feed [LocalBackdrop]. */
fun Modifier.recordInto(layer: GraphicsLayer): Modifier = drawWithContent {
    layer.record { this@drawWithContent.drawContent() }
    drawLayer(layer)
}

private val BlurSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/** Frosted-glass panel in the tvOS style: blurred backdrop, a light tint and sheen, and a hairline edge. */
@Composable
fun AcrylicSurface(shape: Shape, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val backdrop = LocalBackdrop.current
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier
            .onGloballyPositioned { origin = it.positionInRoot() }
            .clip(shape),
    ) {
        if (BlurSupported && backdrop != null) {
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        renderEffect = BlurEffect(40.dp.toPx(), 40.dp.toPx(), TileMode.Clamp)
                        clip = true
                    }
                    .drawBehind { translate(-origin.x, -origin.y) { drawLayer(backdrop) } },
            )
            Box(Modifier.matchParentSize().background(Color(0x5C1C1C22)))
        } else {
            Box(Modifier.matchParentSize().background(Color(0xE0161618)))
        }
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.14f),
                        0.5f to Color.White.copy(alpha = 0.07f),
                        1f to Color.White.copy(alpha = 0.05f),
                    ),
                )
                .border(1.dp, Color.White.copy(alpha = 0.16f), shape),
        )
        content()
    }
}
