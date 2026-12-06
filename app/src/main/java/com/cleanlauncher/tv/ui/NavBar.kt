package com.cleanlauncher.tv.ui

import android.text.format.DateFormat
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cleanlauncher.tv.AppEntry
import com.cleanlauncher.tv.ArtworkLoader
import com.cleanlauncher.tv.R
import com.cleanlauncher.tv.store.StoreManager
import java.util.Date

/**
 * Left-side glass navbar, tvOS-style: a small Settings (gear) button top-left with the time opposite it, then
 * Search, Home, Inputs and the pinned apps (shown as small banners, the same shape as the home-screen tiles).
 */
@Composable
fun NavBar(
    pinned: List<AppEntry>,
    artwork: ArtworkLoader,
    onSearch: () -> Unit,
    onHome: () -> Unit,
    onInputs: () -> Unit,
    onStore: () -> Unit,
    onSettings: () -> Unit,
    onLaunch: (AppEntry) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val homeFocus = remember { FocusRequester() }
    AcrylicSurface(
        shape = RoundedCornerShape(26.dp),
        modifier = modifier
            .width(212.dp)
            .fillMaxHeight()
            .onPreviewKeyEvent {
                // Nothing lives to the right of the navbar: Right means "back to the apps".
                if (it.key == Key.DirectionRight && it.type == KeyEventType.KeyDown) { onClose(); true } else false
            },
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 12.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                GearButton(onSettings)
                Spacer(Modifier.weight(1f))
                NavTime()
            }
            Spacer(Modifier.height(22.dp))
            NavRow("Search", onSearch, large = true) { focused -> NavIcon(R.drawable.ic_search, focused) }
            NavRow("Home", onHome, Modifier.focusRequester(homeFocus), large = true) { focused -> NavIcon(R.drawable.ic_home, focused) }
            NavRow("Inputs", onInputs, large = true) { focused -> NavIcon(R.drawable.ic_input, focused) }
            NavRow("App Store", onStore, large = true, badge = StoreManager.updateCount) { focused -> NavIcon(R.drawable.ic_store, focused) }

            Spacer(Modifier.height(18.dp))
            Label("Pinned", 12.sp, Modifier.padding(start = 10.dp), color = Palette.TextSecondary, weight = FontWeight.Medium)
            Spacer(Modifier.height(6.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                if (pinned.isEmpty()) {
                    Label(
                        "Hold OK on an app to pin it",
                        12.sp,
                        Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        color = Palette.TextSecondary,
                    )
                }
                pinned.forEach { app ->
                    key(app.key) {
                        NavRow(app.label, { onLaunch(app) }) { AppThumb(app, artwork) }
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { homeFocus.requestFocus() }
    }
}

/** One navbar row: icon circle and label; a white pill with dark content when focused. */
@Composable
private fun NavRow(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** Search and Home: a bigger icon and text than the pinned apps. */
    large: Boolean = false,
    /** A count on the right (App Store updates); 0 shows none. */
    badge: Int = 0,
    leading: @Composable (focused: Boolean) -> Unit,
) {
    // Fixed-width slot so labels line up whether the row has a round icon or an app banner. Icons start at the
    // same 10dp as the "Pinned" label.
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier
            .fillMaxWidth()
            .height(if (large) 44.dp else 38.dp)
            .onFocusChanged { focused = it.isFocused }
            .onSelect(onClick)
            .focusable()
            .clip(RoundedCornerShape(11.dp))
            .background(if (focused) Color.White else Color.Transparent)
            .padding(start = 10.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(40.dp), contentAlignment = Alignment.CenterStart) { leading(focused) }
        Spacer(Modifier.width(10.dp))
        Label(text, if (large) 15.sp else 13.sp, Modifier.weight(1f), color = if (focused) Color.Black else Palette.TextPrimary, weight = FontWeight.Medium)
        if (badge > 0) {
            Box(
                Modifier.padding(end = 4.dp).height(20.dp).clip(RoundedCornerShape(10.dp))
                    .background(if (focused) Color.Black else Color.White.copy(alpha = 0.9f)).padding(horizontal = 7.dp),
                contentAlignment = Alignment.Center,
            ) { Label(badge.toString(), 12.sp, color = if (focused) Color.White else Color.Black, weight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun NavIcon(@DrawableRes icon: Int, focused: Boolean) {
    Box(
        Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(if (focused) Color.Black.copy(alpha = 0.1f) else Color.White.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painterResource(icon), null, Modifier.size(17.dp),
            colorFilter = ColorFilter.tint(if (focused) Color.Black else Color.White),
        )
    }
}

/** Small round Settings button in the top-left corner. */
@Composable
private fun GearButton(onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier
            .size(28.dp)
            .onFocusChanged { focused = it.isFocused }
            .onSelect(onClick)
            .focusable()
            .clip(CircleShape)
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painterResource(R.drawable.ic_settings), "Settings", Modifier.size(16.dp),
            colorFilter = ColorFilter.tint(if (focused) Color.Black else Color.White),
        )
    }
}

/** The time, small, in the top-right corner. Follows the system 12/24h setting. */
@Composable
private fun NavTime() {
    val context = LocalContext.current
    val now = rememberMinuteClock()
    val format = remember(context) { DateFormat.getTimeFormat(context) }
    Label(format.format(Date(now)), 13.sp, color = Palette.TextSecondary, weight = FontWeight.Medium)
}
