import org.jetbrains.compose.desktop.application.dsl.TargetFormat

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
