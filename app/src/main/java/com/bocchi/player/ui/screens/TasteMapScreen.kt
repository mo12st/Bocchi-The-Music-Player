package com.bocchi.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bocchi.player.R
import com.bocchi.player.data.stats.ListeningStats
import com.bocchi.player.data.stats.ReplayPeriod
import com.bocchi.player.data.stats.ReplaySummary
import com.bocchi.player.ui.components.PAGE_GUTTER
import com.bocchi.player.ui.components.PillSegmentedControl
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * خريطة الذوق — the listener's taste as a map, from the same on-device
 * aggregates Replay reads ([ListeningStats]): genres as bubbles sized by
 * listening time, the hours of the day they listen in, how diverse the
 * library they actually play is, and how this month's genre mix is shifting
 * against all time. Nothing is invented: with no listening yet the page says
 * so, and a genre only appears once ArtistFacts knows it.
 */
@Composable
fun TasteMapScreen(contentPadding: PaddingValues) {
    var period by remember { mutableStateOf(ReplayPeriod.ALL_TIME) }
    var summary by remember { mutableStateOf<ReplaySummary?>(null) }
    var month by remember { mutableStateOf<ReplaySummary?>(null) }
    var allTime by remember { mutableStateOf<ReplaySummary?>(null) }

    LaunchedEffect(period) {
        summary = runCatching { ListeningStats.summary(period) }.getOrNull()
    }
    LaunchedEffect(Unit) {
        month = runCatching { ListeningStats.summary(ReplayPeriod.THIS_MONTH) }.getOrNull()
        allTime = runCatching { ListeningStats.summary(ReplayPeriod.ALL_TIME) }.getOrNull()
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
    ) {
        item {
            Column(Modifier.padding(horizontal = PAGE_GUTTER)) {
                Text(
                    stringResource(R.string.taste_map),
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.W800,
                )
                Text(
                    stringResource(R.string.taste_map_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                PillSegmentedControl(
                    options = listOf(
                        stringResource(R.string.taste_this_week),
                        stringResource(R.string.this_month),
                        stringResource(R.string.this_year),
                        stringResource(R.string.all_time),
                    ),
                    selectedIndex = period.ordinal,
                    onSelect = { period = ReplayPeriod.entries[it] },
                )
                Spacer(Modifier.height(20.dp))
            }
        }

        val data = summary
        when {
            data == null -> item {
                Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            data.isEmpty -> item {
                Text(
                    stringResource(R.string.taste_map_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = PAGE_GUTTER, vertical = 48.dp),
                )
            }
            else -> {
                item { TasteStatsRow(data) }
                if (data.genres.isNotEmpty()) {
                    item { SectionTitle(stringResource(R.string.taste_genres)) }
                    item { GenreBubbles(data) }
                }
                if (data.artists.isNotEmpty()) {
                    item { SectionTitle(stringResource(R.string.top_artists)) }
                    item { ArtistBars(data) }
                }
                item { SectionTitle(stringResource(R.string.taste_by_hour)) }
                item { HourBars(data) }
                val m = month
                val a = allTime
                if (m != null && a != null && m.genres.isNotEmpty() && a.genres.isNotEmpty()) {
                    item { SectionTitle(stringResource(R.string.taste_evolution)) }
                    item { EvolutionRows(m, a) }
                }
                item { Spacer(Modifier.height(32.dp)) }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.W700,
        modifier = Modifier.padding(horizontal = PAGE_GUTTER, vertical = 14.dp),
    )
}

@Composable
private fun TasteStatsRow(data: ReplaySummary) {
    val diversity = if (data.distinctSongs > 0) {
        (data.distinctArtists * 100f / data.distinctSongs).roundToInt().coerceIn(0, 100)
    } else {
        0
    }
    Row(
        Modifier.padding(horizontal = PAGE_GUTTER),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        StatCard("${data.minutes}", stringResource(R.string.minutes), Modifier.weight(1f))
        StatCard("${data.distinctArtists}", stringResource(R.string.artists), Modifier.weight(1f))
        StatCard("$diversity%", stringResource(R.string.taste_diversity), Modifier.weight(1f))
        StatCard(
            data.peakHour?.let { "%02d:00".format(it) } ?: "—",
            stringResource(R.string.taste_peak_hour),
            Modifier.weight(1f),
        )
    }
}

@Composable
private fun StatCard(value: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(vertical = 14.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.W800, maxLines = 1)
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private val BubbleColors = listOf(
    Color(0xFF1ED760), Color(0xFFFF3040), Color(0xFF833AB4), Color(0xFFF77737),
    Color(0xFF00B4D8), Color(0xFFFFC300), Color(0xFFEF476F), Color(0xFF06D6A0),
    Color(0xFF7C4DFF), Color(0xFFFF8FA3), Color(0xFF4CC9F0), Color(0xFFB8F135),
)

/** Fixed spots on the map, biggest genre first, so the map is stable between visits. */
private val BubbleSpots = listOf(
    0.50f to 0.46f, 0.20f to 0.24f, 0.80f to 0.22f, 0.24f to 0.74f,
    0.78f to 0.72f, 0.50f to 0.12f, 0.08f to 0.50f, 0.92f to 0.48f,
    0.38f to 0.88f, 0.64f to 0.88f, 0.36f to 0.30f, 0.66f to 0.34f,
)

@Composable
private fun GenreBubbles(data: ReplaySummary) {
    val genres = data.genres.take(12)
    val total = genres.sumOf { it.ms }.coerceAtLeast(1L)
    BoxWithConstraints(
        Modifier
            .padding(horizontal = PAGE_GUTTER)
            .fillMaxWidth()
            .height(320.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
    ) {
        val width = maxWidth
        val height = maxHeight
        genres.forEachIndexed { index, genre ->
            val share = genre.ms.toFloat() / total
            // Area carries the share, so the radius goes with its square root.
            val diameter = (56 + 150 * sqrt(share)).dp.coerceAtMost(190.dp)
            val (fx, fy) = BubbleSpots[index % BubbleSpots.size]
            val color = BubbleColors[index % BubbleColors.size]
            Box(
                Modifier
                    .offset(x = width * fx - diameter / 2, y = height * fy - diameter / 2)
                    .size(diameter)
                    .clip(CircleShape)
                    .background(color.copy(alpha = 0.82f))
                    .padding(8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        genre.title,
                        color = Color.White,
                        fontWeight = FontWeight.W700,
                        fontSize = if (diameter > 110.dp) 15.sp else 11.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${(share * 100).roundToInt()}%",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 11.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun ArtistBars(data: ReplaySummary) {
    val artists = data.artists.take(8)
    val max = artists.maxOfOrNull { it.ms }?.coerceAtLeast(1L) ?: 1L
    Column(
        Modifier.padding(horizontal = PAGE_GUTTER),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        artists.forEachIndexed { index, artist ->
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        artist.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.W600,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "${artist.ms / 60_000} ${stringResource(R.string.minutes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(artist.ms.toFloat() / max)
                            .height(8.dp)
                            .clip(RoundedCornerShape(50))
                            .background(BubbleColors[index % BubbleColors.size]),
                    )
                }
            }
        }
    }
}

@Composable
private fun HourBars(data: ReplaySummary) {
    val max = data.hourOfDay.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    Column(Modifier.padding(horizontal = PAGE_GUTTER)) {
        Row(
            Modifier.fillMaxWidth().height(110.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            data.hourOfDay.forEachIndexed { hour, ms ->
                val fraction = ms.toFloat() / max
                Box(
                    Modifier
                        .weight(1f)
                        .height((6 + 104 * fraction).dp)
                        .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                        .background(
                            if (hour == data.peakHour) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                            },
                        ),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("00", "06", "12", "18", "23").forEach {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun EvolutionRows(month: ReplaySummary, allTime: ReplaySummary) {
    val monthTotal = month.genres.sumOf { it.ms }.coerceAtLeast(1L)
    val allTotal = allTime.genres.sumOf { it.ms }.coerceAtLeast(1L)
    val allShare = allTime.genres.associate { it.title to it.ms.toFloat() / allTotal }
    Column(Modifier.padding(horizontal = PAGE_GUTTER)) {
        Text(
            stringResource(R.string.taste_month_vs_all),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        month.genres.take(6).forEach { genre ->
            val now = genre.ms.toFloat() / monthTotal
            val before = allShare[genre.title] ?: 0f
            val delta = ((now - before) * 100).roundToInt()
            Row(
                Modifier.fillMaxWidth().padding(vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    genre.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.W600,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "${(now * 100).roundToInt()}%",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    when {
                        delta > 0 -> "▲ $delta%"
                        delta < 0 -> "▼ ${-delta}%"
                        else -> "—"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.W700,
                    color = when {
                        delta > 0 -> Color(0xFF1ED760)
                        delta < 0 -> Color(0xFFFF3040)
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(start = 14.dp),
                )
            }
        }
    }
}
