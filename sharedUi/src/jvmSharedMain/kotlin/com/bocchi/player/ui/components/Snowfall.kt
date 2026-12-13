package com.bocchi.player.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Snow falling behind a screen.
 *
 * A drift, not a particle system: every flake is a fixed number picked once —
 * where across the screen it starts, how fast it falls, how far it wanders —
 * and one clock moves them all. That is what keeps it cheap enough to leave
 * running. The clock is read in the draw phase ([drawSnowfall]), so a moving
 * flake invalidates the drawing of the node it is on and nothing above it: no
 * recomposition, no layout, no new objects per frame.
 *
 * It is drawn *behind* the screen's content by [androidx.compose.ui.draw.drawBehind],
 * so no word and no control ever sits under a flake, and it adds no pointer
 * input of its own, so touches go through it to whatever is beneath.
 *
 * Its own file rather than part of the Christmas theme because the two are
 * separable: [com.bocchi.player.data.settings.AppSettings.snowfallEnabled] turns
 * the flakes off while the colours stay, which is the case a permanent
 * decoration eventually needs.
 */
class Snowfall internal constructor(
    internal val flakes: List<Flake>,
    internal val phase: State<Float>,
) {
    /** One flake's fixed numbers; only its position changes with the clock. */
    internal class Flake(
        /** Where it sits across the width, 0..1. */
        val x: Float,
        /** Its radius in dp, small enough to read as snow and not as dots. */
        val size: Float,
        /** How much of the fall it covers per cycle — lower is slower. */
        val speed: Float,
        /** Where in its fall it starts, so they do not fall in ranks. */
        val offset: Float,
        /** How far it wanders sideways, in dp. */
        val sway: Float,
        /** Where in that wander it starts. */
        val swayPhase: Float,
    )
}

/**
 * A drift of [count] flakes and the clock that moves it. Stable across
 * recomposition, so scrolling the list under it does not restart the snow.
 */
@Composable
fun rememberSnowfall(count: Int = 36): Snowfall {
    val transition = rememberInfiniteTransition(label = "snowfall")
    val phase = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = SNOWFALL_CYCLE_MS, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "snowfallPhase",
    )
    val flakes = remember(count) {
        // Seeded, so the drift looks the same every launch: weather that
        // rearranges itself each time reads as a glitch rather than as snow.
        val random = Random(SNOWFALL_SEED)
        List(count) {
            Snowfall.Flake(
                x = random.nextFloat(),
                size = 0.9f + random.nextFloat() * 1.7f,
                speed = 0.55f + random.nextFloat() * 0.75f,
                offset = random.nextFloat(),
                sway = 6f + random.nextFloat() * 20f,
                swayPhase = random.nextFloat() * 6.2832f,
            )
        }
    }
    return remember(flakes) { Snowfall(flakes, phase) }
}

/**
 * Draws [snow] across the whole of this draw scope. Call it from a draw lambda
 * (see [androidx.compose.ui.draw.drawBehind]) so the clock is read in the draw
 * phase and a flake moving costs a redraw and nothing more.
 */
fun DrawScope.drawSnowfall(snow: Snowfall?, tint: Color = Color.White) {
    val drift = snow ?: return
    val now = drift.phase.value
    val width = size.width
    val height = size.height
    // One lap of the clock is one full fall; the flake starts above the top
    // edge and leaves below the bottom one, so neither end pops into view.
    val travel = height + SNOWFALL_MARGIN_PX
    for (flake in drift.flakes) {
        val fall = (now * flake.speed + flake.offset) % 1f
        val y = fall * travel - SNOWFALL_MARGIN_PX / 2f
        val wander = sin((now * 6.2832f + flake.swayPhase).toDouble()).toFloat() * flake.sway.dp.toPx()
        drawCircle(
            color = tint.copy(alpha = 0.09f + 0.05f * flake.size),
            radius = flake.size.dp.toPx(),
            center = Offset(flake.x * width + wander, y),
        )
    }
}

/** One full fall, in milliseconds: slow enough to be weather, not a screensaver. */
private const val SNOWFALL_CYCLE_MS = 26_000

/** How far past the screen's edges a flake is carried before it is recycled, in px. */
private const val SNOWFALL_MARGIN_PX = 120f

/** The drift's seed. Fixed, so the same snow falls on every launch. */
private const val SNOWFALL_SEED = 20251225
