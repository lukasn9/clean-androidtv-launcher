package com.cleanlauncher.tv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.layout
import com.cleanlauncher.tv.AppEntry
import com.cleanlauncher.tv.Artwork
import kotlinx.coroutines.launch

@Composable
fun AppTile(
    entry: AppEntry,
    art: Artwork?,
    focused: Boolean,
    moving: Boolean,
    focusRequester: FocusRequester,
    /** False while a panel (navbar, search, settings) is open, so focus can't wander back to the grid. */
    focusEnabled: Boolean,
    /** Show the app's name under the tile while it's focused (Settings > App Names). */
    showName: Boolean,
    onFocused: () -> Unit,
    onSelect: (IntRect) -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var bounds by remember { mutableStateOf(IntRect.Zero) }
    var longPressFired by remember { mutableStateOf(false) }

    val scale by animateFloatAsState(
        targetValue = when {
            // Focused grows well into the 18dp gaps, so it's obvious at a glance.
            moving -> 1.17f
            focused -> 1.13f
            else -> 1f
        },
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 650f),
        label = "tileScale",
    )
    val lift by animateFloatAsState(if (focused) 1f else 0f, tween(170), label = "tileLift")
    val wiggle = if (moving) {
        rememberInfiniteTransition(label = "wiggle")
            .animateFloat(-1.3f, 1.3f, infiniteRepeatable(tween(130), RepeatMode.Reverse), label = "wiggleAngle")
            .value
    } else 0f
    val shape = RoundedCornerShape(Dimens.TileCorner)
    // Tiles sit a bit dimmer than their art so they don't pull the eye; the focused one comes up nearly to full.
    val brightness = TileDim + (TileDimFocused - TileDim) * lift
    val dim = ColorFilter.lighting(multiply = Color(brightness, brightness, brightness), add = Color.Black)
    val tint = art?.tint ?: Palette.TileFallback

    Column(modifier.width(Dimens.TileWidth), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(Dimens.TileWidth, Dimens.TileHeight)
                .onGloballyPositioned { bounds = it.boundsInWindow().roundToIntRect() }
                .focusRequester(focusRequester)
                .focusProperties { canFocus = focusEnabled }
                .onFocusChanged { if (it.isFocused) onFocused() }
                .onKeyEvent { ev ->
                    if (!ev.isSelect()) return@onKeyEvent false
                    when (ev.type) {
                        KeyEventType.KeyDown -> {
                            val repeat = ev.nativeKeyEvent.repeatCount
                            if (repeat == 0) longPressFired = false
                            else if (!longPressFired) { longPressFired = true; onLongPress() }
                            true
                        }
                        KeyEventType.KeyUp -> {
                            if (!longPressFired) onSelect(bounds)
                            longPressFired = false
                            true
                        }
                        else -> false
                    }
                }
                .focusable()
                .pointerInput(entry.key) {
                    detectTapGestures(onTap = { onSelect(bounds) }, onLongPress = { onLongPress() })
                }
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    rotationZ = wiggle
                    shadowElevation = lift * 22.dp.toPx()
                    this.shape = shape
                    clip = true
                }
                .background(tint.copy(red = tint.red * brightness, green = tint.green * brightness, blue = tint.blue * brightness)),
        ) {
            when {
                art?.banner != null -> Image(
                    bitmap = art.banner,
                    contentDescription = entry.label,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.High,
                    colorFilter = dim,
                )
                art?.icon != null -> Image(
                    bitmap = art.icon,
                    contentDescription = entry.label,
                    modifier = Modifier.size(50.dp).align(Alignment.Center),
                    filterQuality = FilterQuality.High,
                    colorFilter = dim,
                )
            }
            // Glassy highlight across the focused tile, in place of tvOS's parallax sheen.
            if (lift > 0f) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = lift }
                        .background(
                            Brush.linearGradient(
                                0f to Color.White.copy(alpha = 0.24f),
                                0.45f to Color.White.copy(alpha = 0.04f),
                                1f to Color.Transparent,
                            ),
                        ),
                )
            }
        }
        if (showName) {
            Label(
                text = entry.label,
                size = 13.sp,
                modifier = Modifier
                    .padding(top = 13.dp)
                    .graphicsLayer { alpha = if (moving) 0f else lift },
            )
        }
    }
}

/** Brightness of a resting and a focused tile's art (1 = as the app made it). */
private const val TileDim = 0.8f
private const val TileDimFocused = 0.95f

private fun KeyEvent.isSelect() = key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter

/** Slides a tile to its new grid slot instead of jumping when the order changes (move mode, hiding). */
@Composable
fun Modifier.slideToPlace(): Modifier {
    val scope = rememberCoroutineScope()
    var target by remember { mutableStateOf<IntOffset?>(null) }
    val anim = remember { mutableStateOf<Animatable<IntOffset, *>?>(null) }
    return this
        .onPlaced { target = it.positionInParent().round() }
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            layout(placeable.width, placeable.height) {
                val t = target
                var a = anim.value
                if (t != null && a == null) {
                    a = Animatable(t, IntOffset.VectorConverter)
                    anim.value = a
                }
                if (t != null && a != null && a.targetValue != t) {
                    scope.launch { a.animateTo(t, spring(stiffness = Spring.StiffnessMedium)) }
                }
                val offset = if (t != null && a != null) a.value - t else IntOffset.Zero
                placeable.place(offset)
            }
        }
}

/** Tile art for [entry], loaded off the main thread and cached by [loader]. Null until loaded. */
@Composable
internal fun rememberArtwork(loader: com.cleanlauncher.tv.ArtworkLoader, entry: AppEntry): Artwork? {
    val art by androidx.compose.runtime.produceState(loader.peek(entry.key), entry.key) {
        if (value == null) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { loader.load(entry) }.getOrNull()
            }
        }
    }
    return art
}
