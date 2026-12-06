package com.cleanlauncher.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cleanlauncher.tv.R
import com.cleanlauncher.tv.system.TvInputs
import com.cleanlauncher.tv.system.TvSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Last list shown, so reopening the panel doesn't flash empty while the inputs are read again. */
private var lastSources: List<TvSource>? = null

/**
 * The TV's inputs, read off the main thread; null until the first read. Re-read whenever the TV reports a change
 * (a device switched on or off, plugged in, renamed), so open panels update live.
 */
@Composable
fun rememberTvSources(): List<TvSource>? {
    val context = LocalContext.current
    var changes by remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        val manager = context.getSystemService(TvInputManager::class.java)
        val callback = object : TvInputManager.TvInputCallback() {
            override fun onInputStateChanged(inputId: String, state: Int) { changes++ }
            override fun onInputAdded(inputId: String) { changes++ }
            override fun onInputRemoved(inputId: String) { changes++ }
            override fun onInputUpdated(inputId: String) { changes++ }
            override fun onTvInputInfoUpdated(inputInfo: TvInputInfo) { changes++ }
        }
        runCatching { manager?.registerCallback(callback, Handler(Looper.getMainLooper())) }
        onDispose { runCatching { manager?.unregisterCallback(callback) } }
    }
    val sources by produceState(lastSources, changes) {
        value = withContext(Dispatchers.IO) { TvInputs.list(context) }
        lastSources = value
    }
    return sources
}

/**
 * Source switcher: a glass card with a tile per input (HDMI ports, the TV tuner), in the home screen's tile style.
 * Opens from the navbar, the remote's Input key, or Settings > Inputs.
 */
@Composable
fun InputsPanel(
    lastInput: String?,
    onSwitch: (TvSource) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sources = rememberTvSources()
    val requesters = remember { HashMap<String, FocusRequester>() }
    fun requesterFor(id: String) = requesters.getOrPut(id) { FocusRequester() }
    val back = remember { FocusRequester() }

    AcrylicSurface(RoundedCornerShape(28.dp), modifier.widthIn(min = 420.dp, max = 900.dp)) {
        // As wide as the tiles need (the header fills that width, not the screen's).
        Column(Modifier.width(IntrinsicSize.Max).padding(20.dp)) {
            Box(Modifier.fillMaxWidth().height(40.dp)) {
                CircleIconButton(R.drawable.ic_back, onClose, Modifier.align(Alignment.CenterStart).focusRequester(back))
                Label("Inputs", 20.sp, Modifier.align(Alignment.Center), weight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(22.dp))
            val list = sources
            when {
                list == null -> Spacer(Modifier.height(InputTileHeight + 40.dp))
                list.isEmpty() -> Label(
                    "This TV doesn't list any inputs.",
                    15.sp,
                    Modifier.padding(horizontal = 14.dp, vertical = 30.dp),
                    color = Palette.TextSecondary,
                )
                // Up to 5 tiles per row; more inputs wrap into balanced rows (6 = 3 + 3, 7 = 4 + 3…).
                else -> Column(
                    Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val rows = (list.size + MaxPerRow - 1) / MaxPerRow
                    val perRow = (list.size + rows - 1) / rows
                    list.chunked(perRow).forEachIndexed { r, row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            row.forEachIndexed { i, source ->
                                key(source.id) {
                                    InputTile(
                                        source,
                                        isLast = source.id == lastInput,
                                        onClick = { onSwitch(source) },
                                        modifier = Modifier
                                            .focusProperties {
                                                if (r == 0) up = back
                                                // Left/Right stay in the row instead of wrapping to another one.
                                                if (i == 0) left = FocusRequester.Cancel
                                                if (i == row.lastIndex) right = FocusRequester.Cancel
                                            }
                                            .focusRequester(requesterFor(source.id)),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }

    val loaded = sources
    LaunchedEffect(loaded != null) {
        if (loaded == null) return@LaunchedEffect
        withFrameNanos { }
        val target = loaded.firstOrNull { it.id == lastInput }
            ?: loaded.firstOrNull { it.kind == TvSource.Kind.Hdmi && it.state == TvSource.State.Connected }
            ?: loaded.firstOrNull()
        runCatching { (target?.let { requesterFor(it.id) } ?: back).requestFocus() }
    }
}

private const val MaxPerRow = 5
private val InputTileWidth = 150.dp
private val InputTileHeight = 84.dp

@Composable
private fun InputTile(source: TvSource, isLast: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.1f else 1f, tween(120, easing = Decelerate), label = "inputScale")
    val connected = source.state != TvSource.State.Disconnected
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier
                .size(InputTileWidth, InputTileHeight)
                .onFocusChanged { focused = it.isFocused }
                .onSelect(onClick)
                .focusable()
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(Dimens.TileCorner))
                .background(if (focused) Color.White else Color.White.copy(alpha = if (connected) 0.13f else 0.07f))
                .padding(12.dp),
        ) {
            val content = when {
                focused -> Color.Black
                connected -> Color.White
                else -> Color.White.copy(alpha = 0.5f)
            }
            Image(
                painterResource(if (source.kind == TvSource.Kind.Tuner) R.drawable.ic_tv else R.drawable.ic_hdmi),
                null,
                Modifier.size(22.dp).align(Alignment.TopStart),
                colorFilter = ColorFilter.tint(content),
            )
            // Green dot: something is plugged in and on.
            if (source.state == TvSource.State.Connected && source.kind != TvSource.Kind.Tuner) {
                Box(Modifier.align(Alignment.TopEnd).size(8.dp).clip(CircleShape).background(Color(0xFF34C759)))
            }
            Label(source.name, 16.sp, Modifier.align(Alignment.BottomStart), color = content, weight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(12.dp))
        val sub = listOfNotNull(
            source.port,
            if (source.kind == TvSource.Kind.Tuner) "Antenna & cable" else TvInputs.stateLabel(source.state),
        ).joinToString(" · ")
        Label(
            if (isLast) "$sub · Last used" else sub,
            12.sp,
            Modifier.widthIn(max = InputTileWidth),
            color = Palette.TextSecondary,
        )
    }
}
