package com.bocchi.player.desktop

import kotlin.math.abs
import kotlin.system.exitProcess

/**
 * The equalizer's own ruler for the standard it was asked for: the preset a
 * person picks has to still be there after the app is closed and opened again.
 *
 * Run twice, as two processes, from CI: `write` sets a preset, its bands and
 * the 8D switch through the same [DesktopPrefs] the window writes, then `read`
 * starts fresh, reads them back, and pushes the restored numbers through the
 * same [DspChain] the player builds its sound with. The read also measures one
 * band, so the printed table says the restored gains are what the audio is
 * shaped by and not just what a preferences file remembers.
 *
 *     java -cp "the app image's jars" com.bocchi.player.desktop.PrefsProbeKt write
 *     java -cp "the app image's jars" com.bocchi.player.desktop.PrefsProbeKt read
 */
fun main(args: Array<String>) {
    val mode = args.firstOrNull() ?: "read"
    val preset = EqPreset.JAZZ
    val written = EqPreset.eqPresetFor(preset)

    if (mode == "write") {
        DesktopPrefs.setEqPreset(preset)
        DesktopPrefs.setEqGains(written)
        DesktopPrefs.setEqEnabled(true)
        DesktopPrefs.setEightD(true)
        println("wrote preset=${preset.name} enabled=true 8D=true")
        println("wrote bands=${written.joinToString(",")}")
        return
    }

    val restoredPreset = DesktopPrefs.eqPreset()
    val restoredGains = DesktopPrefs.eqGains()
    val enabled = DesktopPrefs.eqEnabled()
    val eightD = DesktopPrefs.eightD()
    println("read  preset=${restoredPreset.name}")
    println("read  enabled=$enabled 8D=$eightD")
    println("read  bands=${restoredGains.joinToString(",")}")

    val rate = 44_100f
    val chain = DspChain(rate)
    chain.enabled = enabled
    chain.gainsDb = restoredGains
    // The same chain built from the bands that were written, as the reference:
    // a band's own centre also carries some of its neighbours, so the number to
    // match is what the written bands measure, not the band's gain on its own.
    val reference = DspChain(rate)
    reference.enabled = true
    reference.gainsDb = written
    val loudest = chain.centres.indices.maxByOrNull { abs(restoredGains.getOrElse(it) { 0f }) } ?: 0
    val centre = chain.centres[loudest]
    val measured = measureBandGainDb(chain, centre, rate)
    val expected = measureBandGainDb(reference, centre, rate)
    println(
        "read  %5.0f Hz measures %+.2f dB through the restored chain, %+.2f dB through the written bands"
            .format(centre, measured, expected),
    )

    val sameBands = restoredGains.size == written.size &&
        written.indices.all { abs(restoredGains[it] - written[it]) < 0.01f }
    val problems = buildList {
        if (restoredPreset != preset) add("preset came back as ${restoredPreset.name}")
        if (!sameBands) add("bands came back changed")
        if (!enabled) add("the equalizer came back switched off")
        if (!eightD) add("the 8D switch came back off")
        if (abs(measured - expected) > 0.01f) add("the restored chain measures differently from the written bands")
    }
    if (problems.isEmpty()) {
        println("RESTART: the preset survived a restart and shapes the sound")
    } else {
        problems.forEach { println("RESTART: $it") }
        exitProcess(1)
    }
}
