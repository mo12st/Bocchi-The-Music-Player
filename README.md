<p align="center">
  <img src="docs/branding/bocchi-banner.png" alt="Bocchi — All your music, moving around you" width="100%">
</p>

<p align="center">
  <a href="https://github.com/mo12st/Bocchi-The-Music-Player/releases/latest"><img src="https://img.shields.io/github/v/release/mo12st/Bocchi-The-Music-Player?style=for-the-badge&color=E8375B&label=Latest%20release" alt="Latest release"></a>
  <a href="https://github.com/mo12st/Bocchi-The-Music-Player/releases"><img src="https://img.shields.io/github/downloads/mo12st/Bocchi-The-Music-Player/total?style=for-the-badge&color=171522&label=Downloads" alt="Downloads"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Android 8.0+">
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPL--3.0-blue?style=for-the-badge" alt="GPL-3.0"></a>
</p>

<p align="center">
  <a href="https://github.com/mo12st/Bocchi-The-Music-Player/releases/latest">
    <img src="https://img.shields.io/badge/%E2%AC%87%EF%B8%8F%20Download%20Bocchi-Get%20the%20APK-E8375B?style=for-the-badge" alt="Download Bocchi" height="48">
  </a>
</p>

<p align="center">
  <strong>All your music, moving around you.</strong><br>
  Local files, Spotify and YouTube in one player — with real 8D audio,<br>
  lyrics adapted into Egyptian Arabic, and an interface that speaks your language.
</p>

---

## ✨ Highlights

- 🎧 **Real 8D audio** — three modes (Outside, Around, Surround) that place the music
  around your head like a concert, or knocking at your own door. Clean, no distortion.
- 🌍 **Lyrics in every language** — translate synced lyrics into any language, line
  by line, in time with the song.
- 🇪🇬 **Egyptian lyrics** — foreign songs adapted like an Egyptian song: dialect,
  proverbs, rhyme and meter — not a literal translation, and never fusha in disguise.
- 🔁 **A-B loop** — repeat any part of a song: tap once for A, again for B.
- 📂 **Every playlist, editable** — add and remove songs in Local, Spotify and
  YouTube playlists from one picker. Delete local songs from the device, too.
- ⚡ **Fast start** — Spotify and YouTube songs start quickly, with the next track
  prepared ahead of time.
- 🔄 **In-app updates** — Bocchi checks GitHub Releases and updates itself.
- 🌙 **Looks and themes** — four looks (Classic, Paper, Deep Glass, Poster) and
  twelve colour themes, mixed freely.
- 🗣️ **Arabic first** — full Egyptian Arabic interface, right-to-left throughout.
  Switch the language and every screen flips.

## 📱 Screenshots

<table align="center">
  <tr>
    <td align="center" width="50%">
      <img src="docs/screenshots/light-home.png" alt="Home" width="260"><br>
      <sub><strong>Home</strong> — your music, on your phone</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/screenshots/spotify-home.png" alt="Spotify home" width="260"><br>
      <sub><strong>Spotify</strong> — jump back in</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="50%">
      <img src="docs/screenshots/player.png" alt="Player with 8D" width="260"><br>
      <sub><strong>Player</strong> — real 8D audio</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/screenshots/lyrics.png" alt="Lyrics" width="260"><br>
      <sub><strong>Lyrics</strong> — synced, word by word</sub>
    </td>
  </tr>
</table>


## ⬇️ Install

1. Open the [**latest release**](https://github.com/mo12st/Bocchi-The-Music-Player/releases/latest).
2. Download the APK for your phone:
   - `app-prod-arm64-v8a-release.apk` — most modern phones
   - `app-prod-armeabi-v7a-release.apk` — older 32-bit phones
   - `app-prod-universal-release.apk` — works everywhere, larger
   - `app-prod-x86_64-release.apk` — emulators and x86 devices
3. Install it over any older Bocchi. Your library and settings stay.

> Android 8.0 or newer. Free and open source, GPL-3.0-or-later. No ads, no tracking.

## 🎵 What it is

Package `com.bocchi.player`.

**Local first.** Home is your library: recently added, Continue Listening, moods,
your music. Nothing asks you to sign in. Airplane mode changes nothing.

**One source switch.** Local, Spotify and YouTube Music each get their own Home.
Spotify is browse and import; YouTube Music sign-in is optional.

**Your files stay yours.** Downloads land in `Music/Bocchi` and appear in Local at
once. Missing artist and title are filled from the file name and can be enriched
from MusicBrainz and the Cover Art Archive. Tag edits are kept as overrides — your
files are never renamed or moved.

**A real sound sheet.** 8D audio, presets (Radio, Concert, Water, Cathedral, Bass
boost, Vocal, Night, Karaoke) and a seven-band equalizer, one sheet from the player.

## 🛠️ Build

You need JDK 17 and the Android SDK.

```bash
touch local.properties
./gradlew :app:assembleProdDebug
```

The APK lands in `app/build/outputs/apk/prod/debug/`.

## 🗂️ Layout

| Path | What |
|---|---|
| `app/` | The Android app |
| `shared/`, `sharedUi/` | Shared logic and screens |
| `wearos/`, `tv/` | Companion apps |
| `backend/`, `web/` | Services and site |
| `docs/` | Branding and screenshots |

## 📄 Licence

[GPL-3.0-or-later](LICENSE)
