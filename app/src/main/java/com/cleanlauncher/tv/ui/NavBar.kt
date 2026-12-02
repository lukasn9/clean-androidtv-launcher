package com.cleanlauncher.tv.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cleanlauncher.tv.AppEntry
import com.cleanlauncher.tv.ArtworkLoader
import com.cleanlauncher.tv.R

/** Left-side glass navbar: Search, Home, pinned apps, Settings. */
@Composable
fun NavBar(
    pinned: List<AppEntry>,
    artwork: ArtworkLoader,
    onSearch: () -> Unit,
    onHome: () -> Unit,
    onSettings: () -> Unit,
    onLaunch: (AppEntry) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val homeFocus = remember { FocusRequester() }
    AcrylicSurface(
        shape = RoundedCornerShape(28.dp),
        modifier = modifier
            .width(250.dp)
            .fillMaxHeight()
            .onPreviewKeyEvent {
                // Nothing lives to the right of the navbar: Right means "back to the apps".
                if (it.key == Key.DirectionRight && it.type == KeyEventType.KeyDown) { onClose(); true } else false
            },
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 18.dp)) {
            PillRow("Search", onSearch, icon = R.drawable.ic_search)
            PillRow("Home", onHome, Modifier.focusRequester(homeFocus), icon = R.drawable.ic_home)

            Spacer(Modifier.height(12.dp))
            Hairline()
            Spacer(Modifier.height(16.dp))
            SectionLabel("Pinned")
            Spacer(Modifier.height(6.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                if (pinned.isEmpty()) {
                    Label(
                        "Hold OK on an app to pin it",
                        13.sp,
                        Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        color = Palette.TextSecondary,
                    )
                }
                pinned.forEach { app ->
                    key(app.key) {
                        PillRow(app.label, { onLaunch(app) }, leading = { AppThumb(app, artwork) })
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Hairline()
            Spacer(Modifier.height(10.dp))
            PillRow("Settings", onSettings, icon = R.drawable.ic_settings)
        }
    }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { homeFocus.requestFocus() }
    }
}
