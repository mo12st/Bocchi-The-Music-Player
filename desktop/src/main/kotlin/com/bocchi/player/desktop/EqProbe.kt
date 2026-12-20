package com.bocchi.player.desktop

import kotlin.math.abs

/**
 * Proves the equalizer moves the sound, in numbers.
 *
 * For each band it lifts that band alone by +9 dB, pushes a sine at the band's
 * centre through the chain, and prints the level it comes out at against the
 * level it went in. It also prints what the same setting does at the next
 * band's centre, which is what says the bands are separate rather than one
 * wide tone control. Run from the packaged app image:
 *
 *     java -cp "app/lib/app" + the jars inside it, com.bocchi.player.desktop.EqProbeKt
 */
fun main() {
    val rate = 44_100f
    val chain = DspChain(rate)
    chain.enabled = true

    println("band   centre      lift    measured   neighbour")
    var worst = 0.0
    for (i in chain.centres.indices) {
        chain.gainsDb = FloatArray(chain.centres.size)
        chain.gainsDb[i] = 9f
        val at = measureBandGainDb(chain, chain.centres[i], rate)
        val neighbourHz = chain.centres[(i + 1).coerceAtMost(chain.centres.lastIndex)]
        val near = if (neighbourHz == chain.centres[i]) at else measureBandGainDb(chain, neighbourHz, rate)
        println(
            "%2d  %8.0f Hz  +9.0 dB  %+7.2f dB  %+7.2f dB".format(
                i + 1, chain.centres[i], at, near,
            ),
        )
        if (abs(at) < abs(worst)) worst = at
    }
    // A flat setting must be transparent.
    chain.gainsDb = FloatArray(chain.centres.size)
    val flat = measureBandGainDb(chain, 1_000f, rate)
    println("flat at 1 kHz: %+.2f dB".format(flat))
}
