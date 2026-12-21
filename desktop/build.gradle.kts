import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.io.File

plugins {
    kotlin("jvm")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

/*
 * The desktop app. It draws the same player the phone does, from :sharedUi,
 * and answers the parts the player asks its host for in DesktopHost.kt.
 *
 * The JVM audio stack is chosen for what it can decode without a native
 * dependency: mp3spi (JLayer) for MP3, vorbisspi for Ogg Vorbis, jflac for
 * FLAC, and javax.sound for WAV/AIFF. jaudiotagger reads the tags and the
 * embedded cover art for all of them. AAC/M4A has no pure-JVM decoder here and
 * is deliberately not claimed.
 */
kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(project(":sharedUi"))

    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")

    // Decoding and tags.
    implementation("com.googlecode.soundlibs:mp3spi:1.9.5.4")
    implementation("com.googlecode.soundlibs:jlayer:1.0.1.4")
    implementation("com.googlecode.soundlibs:vorbisspi:1.0.3.3")
    implementation("org.jflac:jflac-codec:1.5.2")
    implementation("net.jthink:jaudiotagger:3.0.1")
}

compose.desktop {
    application {
        mainClass = "com.bocchi.player.desktop.MainKt"

        nativeDistributions {
            // Formats are per-OS: jpackage refuses a target it cannot build on
            // the machine it is running on, so each build asks for its own.
            if (System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) {
                targetFormats(TargetFormat.Msi)
            } else {
                targetFormats(TargetFormat.Deb, TargetFormat.AppImage)
            }
            /*
             * Only the JDK modules this app reaches for. `suggestRuntimeModules`
             * in CI reported these three on top of Compose's own set, so the
             * runtime is jlinked to them rather than carrying the whole JDK.
             */
            modules("java.instrument", "java.prefs", "jdk.unsupported")

            packageName = "Bocchi"
            packageVersion = "1.0.1"
            description = "Bocchi music player"
            vendor = "Mostafa Helal"

            /*
             * The first Windows build installed the app and then left the
             * listener with no way to find it: jpackage makes no Start-menu
             * entry and no shortcut unless it is asked. Both are asked for
             * here, per-user so the installer never needs an administrator
             * prompt, and the upgrade UUID keeps a later build replacing this
             * one instead of sitting beside it.
             */
            windows {
                shortcut = true
                menu = true
                menuGroup = "Bocchi"
                dirChooser = true
                perUserInstall = true
                upgradeUuid = "7f2b1e94-3c58-4a0b-9a51-2d6c0f4e8b13"
            }

            linux {
                // The .desktop entry the launcher reads, and a shortcut so the
                // app appears in the menu rather than only in /opt.
                menuGroup = "AudioVideo;Audio;Player;"
                appCategory = "AudioVideo"
                shortcut = true
            }
        }
    }
}

/*
 * The desktop's words are the app's words.
 *
 * The phone keeps its strings in app/src/main/res, the shared player keeps its
 * own in sharedUi/src/commonMain/composeResources. This task reads both and
 * writes a Kotlin table holding only the keys this window shows, so every label
 * here is his string in his own two languages and never one typed into this
 * module. Shared player strings win where both define a key, because the
 * screens this window draws are the player's.
 *
 * A key that is missing from either language fails the build: a row that says
 * nothing, or says the same thing in both languages, is worse than a missing
 * row.
 */
val desktopStringKeys = listOf(
    "app_name",
    "home",
    "search",
    "library",
    "settings",
    "now_playing",
    "up_next",
    "albums",
    "songs",
    "home_local_played",
    "card_songs_format",
    "search_library_hint",
    "search_library_empty",
    "local_music_folder",
    "sort_music",
    "sort_default",
    "sort_compact_title_asc",
    "sort_compact_title_desc",
    "change",
    "playback",
    "equalizer",
    "eight_d_title",
    "eight_d_subtitle",
    "eq_preset_flat",
    "eq_preset_bass_boost",
    "eq_preset_vocal",
    "eq_preset_rock",
    "eq_preset_jazz",
    "eq_preset_classical",
    "eq_preset_treble_boost",
)

val desktopStringsDir = layout.buildDirectory.dir("generated/desktopStrings")

val syncDesktopStrings = tasks.register("syncDesktopStrings") {
    val sources = listOf(
        rootProject.layout.projectDirectory.file("app/src/main/res/values/strings.xml"),
        rootProject.layout.projectDirectory.file("sharedUi/src/commonMain/composeResources/values/strings.xml"),
        rootProject.layout.projectDirectory.file("app/src/main/res/values-ar/strings.xml"),
        rootProject.layout.projectDirectory.file("sharedUi/src/commonMain/composeResources/values-ar/strings.xml"),
    )
    inputs.files(sources)
    outputs.dir(desktopStringsDir)

    doLast {
        fun readStrings(file: File): Map<String, String> {
            if (!file.isFile) return emptyMap()
            val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance()
            val document = factory.newDocumentBuilder().parse(file)
            val nodes = document.getElementsByTagName("string")
            val out = LinkedHashMap<String, String>()
            for (i in 0 until nodes.length) {
                val element = nodes.item(i) as org.w3c.dom.Element
                out[element.getAttribute("name")] = element.textContent
            }
            return out
        }

        fun literal(value: String): String {
            val text = StringBuilder("\"")
            for (c in value) {
                when (c) {
                    '\\' -> text.append('\\').append('\\')
                    '"' -> text.append('\\').append('"')
                    '$' -> text.append('\\').append('$')
                    '\n' -> text.append('\\').append('n')
                    '\r', '\t' -> {}
                    else -> text.append(c)
                }
            }
            return text.append('"').toString()
        }

        val english = readStrings(sources[0].asFile) + readStrings(sources[1].asFile)
        val arabic = readStrings(sources[2].asFile) + readStrings(sources[3].asFile)
        val missing = desktopStringKeys.filter { english[it].isNullOrEmpty() || arabic[it].isNullOrEmpty() }
        if (missing.isNotEmpty()) {
            throw GradleException("the desktop shows keys the app has no string for: $missing")
        }

        val body = StringBuilder()
        body.appendLine("// Generated by :desktop:syncDesktopStrings from the app's own string resources.")
        body.appendLine("// Do not edit: add the string to app/src/main/res or sharedUi's composeResources.")
        body.appendLine("package com.bocchi.player.desktop")
        body.appendLine()
        body.appendLine("internal object DesktopStrings {")
        body.appendLine("    private val english: Map<String, String> = mapOf(")
        desktopStringKeys.forEach { body.appendLine("        " + literal(it) + " to " + literal(english.getValue(it)) + ",") }
        body.appendLine("    )")
        body.appendLine("    private val arabic: Map<String, String> = mapOf(")
        desktopStringKeys.forEach { body.appendLine("        " + literal(it) + " to " + literal(arabic.getValue(it)) + ",") }
        body.appendLine("    )")
        body.appendLine()
        body.appendLine("    /** The app's language, which is the machine's here: Arabic, or English for the rest. */")
        body.appendLine("    private fun pick(key: String): String {")
        body.appendLine("        val wanted = if (java.util.Locale.getDefault().language == \"ar\") arabic else english")
        body.appendLine("        return wanted[key] ?: english[key] ?: key")
        body.appendLine("    }")
        body.appendLine()
        body.appendLine("    operator fun get(key: String): String = pick(key)")
        desktopStringKeys.forEach { body.appendLine("    val " + it + ": String get() = pick(\"" + it + "\")") }
        body.appendLine("}")

        val out = File(desktopStringsDir.get().asFile, "DesktopStrings.kt")
        out.parentFile.mkdirs()
        out.writeText(body.toString())
    }
}

kotlin {
    sourceSets.getByName("main").kotlin.srcDir(desktopStringsDir)
}

tasks.named("compileKotlin") {
    dependsOn(syncDesktopStrings)
}
