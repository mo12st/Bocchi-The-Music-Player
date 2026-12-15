#!/usr/bin/env python3
"""The mean luma of a raw screencap, as one integer.

`adb exec-out screencap` without -p writes the frame as a small header and then
raw pixels; reading it needs nothing but the standard library, which is why the
light-look gate measures this rather than a PNG. The mean is taken over the
content band, below the status bar and above the navigation bar, so a white
system bar on a dark page cannot pass itself off as a light page.

    adb exec-out screencap > /tmp/f.raw && python3 ci/screencap_stats.py /tmp/f.raw
"""
import struct
import sys


def load(path):
    with open(path, "rb") as fh:
        blob = fh.read()
    if len(blob) < 12:
        raise SystemExit("screencap: %s is too short to be a raw frame" % path)
    w, h, fmt = struct.unpack("<III", blob[:12])
    off = 12
    if len(blob) < off + w * h * 4:  # newer builds carry a colour-space field
        off = 16
    if len(blob) < off + w * h * 4:
        raise SystemExit("screencap: %s says %dx%d but holds %d bytes" % (path, w, h, len(blob)))
    return w, h, fmt, blob, off


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: screencap_stats.py <raw screencap>")
    w, h, fmt, blob, off = load(sys.argv[1])
    top, bottom = h // 10, h - h // 10
    total = 0
    count = 0
    # Every fourth pixel in each direction: 16x fewer reads, same mean.
    for y in range(top, bottom, 4):
        row = off + y * w * 4
        for x in range(0, w, 4):
            i = row + x * 4
            r, g, b = blob[i], blob[i + 1], blob[i + 2]
            total += (r * 299 + g * 587 + b * 114) // 1000
            count += 1
    print(total // count if count else 0)


if __name__ == "__main__":
    main()
