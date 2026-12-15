package com.bocchi.player.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The same "pick one of these" that [PillSegmentedControl] answers, drawn as
 * loose chips: his row for the Search page, where the choices are whole
 * sources rather than segments of one control.
 *
 * The chosen chip is filled with the page's own ink and reads in the page's
 * colour; the rest sit a step above the page. That is his selected/unselected
 * pair in both modes, because both colours come from the scheme rather than
 * from a look's name.
 *
 * The row scrolls sideways instead of clipping. Four source names at a large
 * system font scale, or in Arabic, are wider than the phone; a choice that
 * cannot be reached would be a control that does nothing.
 */
@Composable
fun LookChipRow(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(CHIP_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(CHIP_CORNER))
                    .background(if (selected) scheme.onBackground else scheme.surfaceVariant)
                    .clickable(enabled = !selected, role = Role.Tab) { onSelect(index) }
                    .padding(horizontal = CHIP_SIDE, vertical = CHIP_VERTICAL),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) scheme.background else scheme.onBackground,
                    maxLines = 1,
                )
            }
        }
    }
}

/** His chip: 9dp over 16dp around a 13sp label, on a 20dp corner. */
private val CHIP_CORNER = 20.dp
private val CHIP_SIDE = 16.dp
private val CHIP_VERTICAL = 9.dp
private val CHIP_GAP = 8.dp
