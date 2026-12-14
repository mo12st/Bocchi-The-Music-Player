package com.bocchi.player.ui.theme

import androidx.compose.ui.unit.dp

/**
 * The one radius scale the pages share, in the module that draws them.
 *
 * Twenty-one RoundedCornerShape calls across Home and Search had been given
 * whatever value each one needed, which is what made two pages of one app look
 * like two apps. Four steps, and everything that rounds picks one.
 */
object ScreenRadii {
    val Artwork = 8.dp
    val Card = 12.dp
    val Tile = 16.dp
    val Sheet = 24.dp
}
