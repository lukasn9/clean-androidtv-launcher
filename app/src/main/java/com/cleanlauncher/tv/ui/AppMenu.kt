package com.cleanlauncher.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cleanlauncher.tv.AppEntry

/** Long-press menu for a tile. */
@Composable
fun AppMenu(
    entry: AppEntry,
    hiddenCount: Int,
    isPinned: Boolean,
    onDismiss: () -> Unit,
    onTogglePin: () -> Unit,
    onMove: () -> Unit,
    onHide: () -> Unit,
    onInfo: () -> Unit,
    onShowHidden: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val first = remember { FocusRequester() }
        Column(
            Modifier
                .width(300.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(Palette.Panel)
                .padding(vertical = 12.dp),
        ) {
            Label(
                text = entry.label,
                size = 13.sp,
                color = Palette.TextSecondary,
                weight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            MenuItem(if (isPinned) "Unpin from Navbar" else "Pin to Navbar", onTogglePin, Modifier.focusRequester(first))
            MenuItem("Move", onMove)
            MenuItem("Hide from Home", onHide)
            MenuItem("App Info", onInfo)
            if (hiddenCount > 0) MenuItem("Show Hidden Apps ($hiddenCount)", onShowHidden)
        }
        LaunchedEffect(Unit) { first.requestFocus() }
    }
}

@Composable
private fun MenuItem(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    // The long-press that opened this menu ends with a key-up that lands here. Only act on a
    // key-up whose key-down we also saw, or that release would immediately pick the first item.
    var armed by remember { mutableStateOf(false) }
    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 2.dp)
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { ev ->
                val select = ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter
                if (!select) return@onKeyEvent false
                when (ev.type) {
                    KeyEventType.KeyDown -> { if (ev.nativeKeyEvent.repeatCount == 0) armed = true; true }
                    KeyEventType.KeyUp -> { if (armed) onClick(); armed = false; true }
                    else -> false
                }
            }
            .focusable()
            .clip(RoundedCornerShape(12.dp))
            .background(if (focused) Color.White else Color.Transparent)
            .padding(horizontal = 14.dp, vertical = 11.dp),
    ) {
        Label(text, 17.sp, color = if (focused) Color.Black else Palette.TextPrimary, weight = FontWeight.Medium)
    }
}
