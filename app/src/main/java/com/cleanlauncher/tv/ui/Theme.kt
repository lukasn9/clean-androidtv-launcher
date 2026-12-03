package com.cleanlauncher.tv.ui

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp

/** Layout in dp for a 960×540dp TV screen (1080p at xhdpi, 4K at xxxhdpi). */
object Dimens {
    val TileWidth = 158.dp
    val TileHeight = 88.dp
    val ColumnGap = 18.dp
    /** Grid margin: the 5 columns centred on the screen. */
    val ScreenMargin = (960.dp - TileWidth * Columns - ColumnGap * (Columns - 1)) / 2
    /** Single-row mode starts closer to the edge, so more of the row shows. */
    val RowMargin = 28.dp
    /** Space under each tile for its name, when names are shown (Settings > App Names). */
    val LabelArea = 34.dp
    val RowGap = 18.dp
    fun rowPitch(names: Boolean) = TileHeight + (if (names) LabelArea else 0.dp) + RowGap
    /** Height of the top shelf above the first row of apps: the first row sits low, the second peeks in below. */
    val ShelfHeight = 400.dp
    /** Where the focused row sits once the shelf has scrolled away. */
    val ScrolledRowTop = 150.dp
    val TileCorner = 12.dp
}

const val Columns = 5

object Palette {
    val Background = Color.Black
    val Panel = Color(0xF01C1C1E)
    val TileFallback = Color(0xFF2C2C2E)
    val TextPrimary = Color.White
    val TextSecondary = Color(0xFF98989F)
}

@Composable
fun Label(
    text: String,
    size: TextUnit,
    modifier: Modifier = Modifier,
    color: Color = Palette.TextPrimary,
    weight: FontWeight = FontWeight.Normal,
    shadow: Boolean = false,
) {
    BasicText(
        text = text,
        modifier = modifier,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = TextStyle(
            color = color,
            fontSize = size,
            fontWeight = weight,
            shadow = if (shadow) Shadow(Color.Black.copy(alpha = 0.55f), Offset(0f, 2f), blurRadius = 16f) else null,
        ),
    )
}
