package com.bocchi.player.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bocchi.player.R

/**
 * His script face, for the Home wordmark and nothing else. Grand Hotel, SIL Open
 * Font License 1.1. The notice travels with the app twice over: committed at
 * `docs/licenses/GrandHotel-OFL.txt` for readers of the repository, and bundled
 * at `assets/licenses/GrandHotel-OFL.txt`, which is the copy packaged into every
 * APK under that same path. Assets rather than `res/raw` because release builds
 * set `isShrinkResources = true`: an unreferenced raw resource is dropped, an
 * asset is packaged as it stands.
 */
private val GrandHotel = FontFamily(Font(R.font.grand_hotel))

/**
 * Home's wordmark: his name alone, in his script face, centred on the bar, with
 * no accent stop after it.
 *
 * Latin only. The face has no Arabic glyphs, and an Arabic app name set in it
 * would fall back glyph by glyph to something that is neither his wordmark nor
 * the app's own type - so an Arabic name keeps the app's family and simply
 * loses the script, which is the honest version of a difference rather than a
 * broken one.
 *
 * The room at each end is the account circle's, mirrored, so a long name or a
 * large system font scale ellipsises before the words can reach the avatar
 * instead of sliding under it.
 *
 * Centring is not the bar's centring on its own. The bar's accessory slot runs
 * from the page gutter (16dp) to where the actions begin, which is 8dp before a
 * 44dp control: 68dp in from the trailing gutter. Its own middle therefore sits
 * 26dp left of the bar's middle (and 26dp right of it in RTL). Padding the start
 * by the whole 52dp difference puts the words back on the bar's centre, and it
 * mirrors by itself because `start` follows the layout direction. The cost is
 * 52dp of name room, so a long name ellipsises that much sooner.
 */
@Composable
fun HomeWordmark(wordmark: String) {
    val latin = remember(wordmark) { wordmark.none { it.code in 0x0600..0x06FF } }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = BAR_CENTRE_COMPENSATION),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = wordmark,
            fontFamily = if (latin) GrandHotel else null,
            // His mockup sets the name at 34px on a line height of 1.
            fontSize = 34.sp,
            lineHeight = 34.sp,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = WORDMARK_ROOM),
        )
    }
}

/** The account circle's width plus its gutter: the room the bar reserves at its end. */
private val WORDMARK_ROOM = 52.dp

/**
 * What the bar's accessory slot is shorter at its start than at its end: the
 * gutter (16dp) against the accessory gap (8dp) plus the account circle (44dp).
 * Half of it is how far the slot's middle sits off the bar's middle.
 */
private val BAR_CENTRE_COMPENSATION = 52.dp
