#!/usr/bin/env python3
"""Three fixture tracks for the lyric-theme check, with the lyrics in the file.

The emulator check needs words whose timings it can trust, and the only timing
the app will use on a device it has not downloaded to is the one inside the
file. So each fixture is an MP3 with a hand-built ID3v2.3 tag: title, artist,
a cover with more than one colour in it (Aurora reads its accent from the
cover, and a flat cover falls back to the theme colour), and the lyrics in a
`TXXX` frame described LYRICS — the field `EmbeddedLyrics` reads on MP3, and the
one ffmpeg writes when it is handed `-metadata lyrics=`.

  word.mp3    every line word-timed, so the wipe has somewhere to cross
  arabic.mp3  one Arabic line, marked `<R>` so the wipe runs right to left
  line.mp3    lines timed, no word timings, so the bar is the only progress

The tag is written by hand rather than through ffmpeg's metadata pass because
the exact frame matters: a reader that only knows `USLT` calls a `TXXX` file
empty, and this check would then photograph "No lyrics for this track" and call
it a rendering failure.

    python3 ci/make_lyric_fixtures.py [output-dir]
"""

import os
import shutil
import subprocess
import sys
import tempfile

WORD_LYRICS = "\n".join(
    [
        # Ten words a second apart: the long line the wipe frames are taken in.
        # Two, five and eight seconds after the line starts are a fifth, a half
        # and four fifths of the way across it.
        "[00:00.00]<00:00.00>The <00:01.00>city <00:02.00>hums <00:03.00>beneath "
        "<00:04.00>my <00:05.00>feet <00:06.00>and <00:07.00>the <00:08.00>night "
        "<00:09.00>falls<00:10.00>",
        "[00:12.00]<00:12.00>Every <00:13.00>street <00:14.00>remembers "
        "<00:15.00>me<00:16.00>",
        "[00:18.00]<00:18.00>The <00:19.00>city <00:20.00>hums <00:21.00>again<00:22.00>",
    ]
)

# `<R>` is the marker toEnhancedLrc writes for an end-aligned (right to left)
# line; LrcLib strips it and sets the alignment from it.
ARABIC_LYRICS = (
    # One long line, a word a second, marked `<R>` for right to left. A frame at
    # four seconds is inside it, so the direction of the wipe is in the picture.
    "[00:00.00]<R><00:00.00>الشارع <00:01.00>بينده <00:02.00>اسمك "
    "<00:03.00>وانا <00:04.00>سامع <00:05.00>الليل <00:06.00>بينده "
    "<00:07.00>تاني <00:08.00>وانا <00:09.00>سامع<00:10.00>\n"
    "[00:12.00]<R><00:12.00>و <00:13.00>الصبح <00:14.00>بيبان<00:15.00>"
)

LINE_LYRICS = "\n".join(
    [
        "[00:00.00]The city hums beneath my feet",
        "[00:08.00]I keep the headlights in my eyes",
        "[00:16.00]Every street remembers me",
        "[00:24.00]And every window holds the night",
        "[00:32.00]And the words go by the line",
    ]
)

TRACKS = [
    ("word.mp3", "Word Timing", WORD_LYRICS),
    ("arabic.mp3", "Arabic Line", ARABIC_LYRICS),
    ("line.mp3", "Line Timing", LINE_LYRICS),
]


def syncsafe(value):
    return bytes(
        [(value >> 21) & 0x7F, (value >> 14) & 0x7F, (value >> 7) & 0x7F, value & 0x7F]
    )


def frame(frame_id, body):
    return frame_id.encode("ascii") + len(body).to_bytes(4, "big") + b"\x00\x00" + body


def text_frame(frame_id, text):
    """UTF-16 with a BOM: the one encoding every ID3 reader, ours included, agrees on."""
    return frame(frame_id, b"\x01" + b"\xff\xfe" + text.encode("utf-16-le"))


def lyrics_frame(text):
    """`TXXX` described LYRICS, UTF-8. The description is the discriminator."""
    return frame("TXXX", b"\x03" + b"LYRICS\x00" + text.encode("utf-8"))


def cover_frame(jpeg):
    return frame("APIC", b"\x00" + b"image/jpeg\x00" + b"\x03" + b"\x00" + jpeg)


def tag(title, lyrics, jpeg):
    frames = (
        text_frame("TIT2", title)
        + text_frame("TPE1", "Bocchi Fixtures")
        + text_frame("TALB", "Lyric Themes")
        + cover_frame(jpeg)
        + lyrics_frame(lyrics)
    )
    # 1k of padding, the way a real tagger leaves room; some readers use it.
    return b"ID3\x03\x00\x00" + syncsafe(len(frames) + 1024) + frames + bytes(1024)


def read_back(data, want_lyrics):
    """Parse what was just written, the way the app does, and fail loudly if it differs."""
    assert data[:3] == b"ID3", "not an ID3 tag"
    assert data[3] == 3, "expected ID3v2.3"
    size = 0
    for byte in data[6:10]:
        size = (size << 7) | (byte & 0x7F)
    body = data[10 : 10 + size]
    at = 0
    found = {}
    while at + 10 <= len(body):
        if body[at] == 0:
            break
        frame_id = body[at : at + 4].decode("ascii")
        length = int.from_bytes(body[at + 4 : at + 8], "big")
        value = body[at + 10 : at + 10 + length]
        if frame_id == "TXXX":
            assert value[0] == 3, "lyrics frame is not UTF-8"
            desc, _, text = value[1:].partition(b"\x00")
            assert desc == b"LYRICS", f"lyrics description is {desc!r}"
            found["lyrics"] = text.decode("utf-8")
        at += 10 + length
    assert found.get("lyrics") == want_lyrics, "the lyrics did not survive the tag"
    return found["lyrics"]


def build(ffmpeg, out_dir, work, jpeg, index):
    audio = os.path.join(work, f"{index}.mp3")
    subprocess.run(
        [
            ffmpeg, "-y", "-loglevel", "error",
            "-f", "lavfi", "-i", f"sine=frequency={220 + index * 60}:duration=40",
            "-ac", "1", "-ar", "44100", "-c:a", "libmp3lame", "-b:a", "64k",
            audio,
        ],
        check=True,
    )
    with open(audio, "rb") as handle:
        return handle.read()


def main():
    out_dir = sys.argv[1] if len(sys.argv) > 1 else "music"
    ffmpeg = shutil.which("ffmpeg")
    if not ffmpeg:
        sys.exit("ffmpeg is needed to make the fixture audio")
    os.makedirs(out_dir, exist_ok=True)
    work = tempfile.mkdtemp(prefix="lyric-fixtures-")

    # A cover with several colours in it: one flat shade is the case Aurora
    # falls back from, and a fallback is not what this check is looking at.
    cover = os.path.join(work, "cover.jpg")
    subprocess.run(
        [
            ffmpeg, "-y", "-loglevel", "error",
            "-f", "lavfi", "-i", "color=c=0x1B1440:s=500x500:d=1",
            "-vf",
            "drawbox=x=40:y=40:w=180:h=180:color=0x4DF3FF@1:t=fill,"
            "drawbox=x=280:y=90:w=160:h=160:color=0xFFB259@1:t=fill,"
            "drawbox=x=120:y=300:w=260:h=140:color=0xE0409A@1:t=fill",
            "-frames:v", "1",
            cover,
        ],
        check=True,
    )
    with open(cover, "rb") as handle:
        jpeg = handle.read()

    for index, (name, title, lyrics) in enumerate(TRACKS):
        audio = build(ffmpeg, out_dir, work, jpeg, index)
        data = tag(title, lyrics, jpeg) + audio
        path = os.path.join(out_dir, name)
        with open(path, "wb") as handle:
            handle.write(data)
        got = read_back(data, lyrics)
        print(f"{path}  {len(data)} bytes  lyrics {len(got)} chars  title {title!r}")

    shutil.rmtree(work, ignore_errors=True)


if __name__ == "__main__":
    main()
