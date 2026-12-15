package com.bocchi.player.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/**
 * The record the app already draws: the same ink and the same three grooves the
 * Home feed's post has, at whatever size it is given.
 *
 * It is a disc and nothing else - no cover, no label. A caller puts the artwork
 * in front of it and pushes it out to one side, which is what makes a crescent
 * of it show.
 */
@Composable
fun VinylDisc(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val radius = size.minDimension / 2f
        if (radius <= 0f) return@Canvas
        drawCircle(VinylInk, radius = radius, center = center)
        // The grooves, the same three the Home post draws and at the same
        // strengths: a hairline of white at six, eight and ten percent.
        VinylGrooves.forEach { (share, alpha) ->
            drawCircle(
                color = Color.White.copy(alpha = alpha),
                radius = radius * share,
                center = center,
                style = Stroke(width = 1.dp.toPx()),
            )
        }
        // The spindle hole, so a disc with no cover over it still reads as a
        // record rather than a black circle.
        drawCircle(Color.Black, radius = radius * 0.04f, center = Offset(center.x, center.y))
        // The rim, drawn last so it sits on the disc's own edge. The Home post's
        // record rests on a card, where its edge is the card's own contrast; the
        // mini player's bar is #131218, and #111111 on it reads as nothing at
        // all. A hairline of white at the edge is the rim a record has, and it
        // is what separates the two.
        drawCircle(
            color = Color.White.copy(alpha = VINYL_RIM),
            radius = radius - 0.5.dp.toPx(),
            center = center,
            style = Stroke(width = 1.dp.toPx()),
        )
    }
}

/**
 * The angle a record is turned to, and the turning itself.
 *
 * It turns only while [playing] and keeps the angle it had when it stops, so a
 * pause holds the record where it was instead of snapping it back to the top,
 * and it carries on from there when the track resumes. A new track does not
 * reset it either: the angle belongs to the record, not to the song, which is
 * what keeps the cover from jumping when the queue moves on.
 *
 * [reduceMotion] stops it without moving it, for the listeners who have asked
 * the app for less movement.
 *
 * Returned as an [Animatable] rather than a Float so a caller reads it inside a
 * `graphicsLayer` block: the turn then costs a draw, not a recomposition of the
 * row or the sleeve it sits in.
 */
@Composable
fun rememberVinylAngle(playing: Boolean, reduceMotion: Boolean): Animatable<Float, AnimationVector1D> {
    val angle = remember { Animatable(0f) }
    LaunchedEffect(playing, reduceMotion) {
        if (!playing || reduceMotion) return@LaunchedEffect
        while (true) {
            angle.animateTo(
                targetValue = angle.value + 360f,
                animationSpec = tween(durationMillis = VINYL_TURN_MS, easing = LinearEasing),
            )
            // Whole turns are invisible, so dropping them keeps the value small
            // without the disc moving.
            angle.snapTo(angle.value % 360f)
        }
    }
    return angle
}

/** The Home post's record ink, so both discs are the same record. */
internal val VinylInk = Color(0xFF111111)

/**
 * Radius share to hairline strength: the Home post's three grooves, which it
 * draws as 1dp borders inset 10, 34 and 58dp into its 300dp disc - radii of
 * 139.5, 115.5 and 91.5 of 150 - at six, eight and ten percent of white. The
 * stroke here is centred on those radii, so a disc at any size has them where
 * the post has them.
 */
private val VinylGrooves = listOf(0.93f to 0.06f, 0.77f to 0.08f, 0.61f to 0.10f)

/**
 * The disc's rim, as a strength of white: one hairline at the disc's edge, which
 * is what keeps the record visible on the mini player's near-black bar.
 */
private const val VINYL_RIM = 0.22f

// ---- The three numbers his eye decides, all of them here ----

/**
 * How far the player's record shows past the cover, in dp rather than as a share
 * of the cover: the cover breathes - the app shrinks it while the track is
 * paused - and a share of a size that moves is a crescent that moves with it.
 * A fixed width is the same crescent in every state, and the sleeve is sized
 * around it: see the player's `wantArt`.
 */
val VINYL_PEEK_DP = 56.dp

/**
 * The bar's record. Larger than the cover it hides behind, because at the
 * cover's own size there is too little of it to read; still small enough to sit
 * inside the bar without touching its rounded end.
 */
val VINYL_BAR_SIZE = 48.dp

/** How far the bar's record shows past the cover, at the widest point of the crescent. */
val VINYL_BAR_PEEK = 10.dp

/**
 * One turn, slow enough to read as a record rather than a spinner: a real 33
 * runs at about 1.8 seconds a turn, which on a screen is a blur.
 */
private const val VINYL_TURN_MS = 12000
