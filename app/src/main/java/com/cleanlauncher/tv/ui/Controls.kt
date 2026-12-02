package com.cleanlauncher.tv.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import com.cleanlauncher.tv.AppEntry
import com.cleanlauncher.tv.ArtworkLoader
import com.cleanlauncher.tv.R
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * OK/Enter (or a tap) runs [action] on key-up, but only for a press that started on this control.
 * A long-press or the key that opened a panel ends with a stray key-up on whatever gets focus next;
 * without this guard that release would trigger it.
 */
@Composable
fun Modifier.onSelect(action: () -> Unit): Modifier {
    var armed by remember { mutableStateOf(false) }
    val current by rememberUpdatedState(action)
    return this
        .onKeyEvent { ev ->
            val select = ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter
            if (!select) return@onKeyEvent false
            when (ev.type) {
                KeyEventType.KeyDown -> { if (ev.nativeKeyEvent.repeatCount == 0) armed = true; true }
                KeyEventType.KeyUp -> { if (armed) current(); armed = false; true }
                else -> false
            }
        }
        .pointerInput(Unit) { detectTapGestures { current() } }
}

/** Focus pill used in the navbar, menus and settings: white with dark content when focused. */
@Composable
fun PillRow(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    leading: (@Composable (focused: Boolean) -> Unit)? = null,
    trailingText: String? = null,
    @DrawableRes trailingIcon: Int? = null,
    trailing: (@Composable (focused: Boolean) -> Unit)? = null,
    /** Disabled rows are dimmed and skipped by focus. */
    enabled: Boolean = true,
) {
    var focused by remember { mutableStateOf(false) }
    val content = if (focused) Color.Black else Palette.TextPrimary
    Row(
        modifier
            .fillMaxWidth()
            .height(44.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.38f }
            .focusProperties { canFocus = enabled }
            .onFocusChanged { focused = it.isFocused }
            .onSelect(onClick)
            .focusable()
            .clip(RoundedCornerShape(14.dp))
            .background(if (focused) Color.White else Color.Transparent)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            leading != null -> { leading(focused); Spacer(Modifier.width(12.dp)) }
            icon != null -> {
                Image(painterResource(icon), null, Modifier.size(20.dp), colorFilter = ColorFilter.tint(content))
                Spacer(Modifier.width(14.dp))
            }
        }
        Label(text, 16.sp, Modifier.weight(1f), color = content, weight = FontWeight.Medium)
        trailingText?.let {
            Label(it, 14.sp, Modifier.padding(start = 8.dp), color = if (focused) Color.Black.copy(alpha = 0.55f) else Palette.TextSecondary)
        }
        trailingIcon?.let {
            Image(
                painterResource(it), null,
                Modifier.padding(start = 6.dp).size(16.dp),
                colorFilter = ColorFilter.tint(if (focused) Color.Black.copy(alpha = 0.55f) else Palette.TextSecondary),
            )
        }
        trailing?.let { Spacer(Modifier.width(10.dp)); it(focused) }
    }
}

/** iOS-style switch drawn inside a [PillRow]; the row handles the press. */
@Composable
fun ToggleSwitch(on: Boolean, focused: Boolean) {
    val knob by animateDpAsState(if (on) 18.dp else 2.dp, tween(160), label = "toggleKnob")
    Box(
        Modifier
            .size(38.dp, 22.dp)
            .clip(CircleShape)
            .background(
                when {
                    on -> Color(0xFF34C759)
                    focused -> Color.Black.copy(alpha = 0.18f)
                    else -> Color.White.copy(alpha = 0.22f)
                },
            ),
    ) {
        Box(Modifier.padding(start = knob, top = 2.dp).size(18.dp).clip(CircleShape).background(Color.White))
    }
}

/** Small banner (or icon) of an app, for list rows. */
@Composable
fun AppThumb(app: AppEntry, artwork: ArtworkLoader) {
    val art = rememberArtwork(artwork, app)
    Box(
        Modifier
            .size(40.dp, 23.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(art?.tint ?: Palette.TileFallback),
        contentAlignment = Alignment.Center,
    ) {
        when {
            art?.banner != null -> Image(art.banner, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, filterQuality = FilterQuality.High)
            art?.icon != null -> Image(art.icon, null, Modifier.size(17.dp), filterQuality = FilterQuality.High)
        }
    }
}

/** Round delete button that asks first: the first press turns it red, a second press deletes. */
@Composable
fun DeleteButton(onDelete: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }
    Row(
        modifier
            .height(40.dp)
            .onFocusChanged { focused = it.isFocused; if (!it.isFocused) confirming = false }
            .onSelect { if (confirming) onDelete() else confirming = true }
            .focusable()
            .clip(RoundedCornerShape(20.dp))
            .background(
                when {
                    confirming -> Color(0xFFFF453A)
                    focused -> Color.White
                    else -> Color.White.copy(alpha = 0.12f)
                },
            )
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val c = if (focused && !confirming) Color.Black else Color.White
        Image(painterResource(R.drawable.ic_trash), "Delete", Modifier.size(20.dp), colorFilter = ColorFilter.tint(c))
        if (confirming) Label("Delete?", 14.sp, color = c, weight = FontWeight.Medium)
    }
}

/** Round icon-only button (settings back button). */
@Composable
fun CircleIconButton(@DrawableRes icon: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier
            .size(40.dp)
            .onFocusChanged { focused = it.isFocused }
            .onSelect(onClick)
            .focusable()
            .clip(CircleShape)
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painterResource(icon), null, Modifier.size(20.dp),
            colorFilter = ColorFilter.tint(if (focused) Color.Black else Color.White),
        )
    }
}

/** Compact capsule button with an icon and text (settings "Android Settings"). */
@Composable
fun CapsuleButton(text: String, @DrawableRes icon: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier
            .height(40.dp)
            .onFocusChanged { focused = it.isFocused }
            .onSelect(onClick)
            .focusable()
            .clip(RoundedCornerShape(20.dp))
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.12f))
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val c = if (focused) Color.Black else Color.White
        Label(text, 14.sp, color = c, weight = FontWeight.Medium)
        Image(painterResource(icon), null, Modifier.size(16.dp), colorFilter = ColorFilter.tint(c))
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Label(
        text.uppercase(),
        11.sp,
        modifier.padding(horizontal = 14.dp),
        color = Palette.TextSecondary,
        weight = FontWeight.SemiBold,
    )
}

@Composable
fun Hairline(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(horizontal = 10.dp).height(1.dp).background(Color.White.copy(alpha = 0.12f)))
}
