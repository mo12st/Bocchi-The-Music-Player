#!/usr/bin/env python3
"""What moved between two raw screencaps, as numbers rather than an adjective.

Two frames of the same screen are compared pixel by pixel: the count of pixels
that changed by more than a hair, and the rectangle they changed in. A paused
player that reports "still moving" without saying where is a frame nobody can
judge, and a pair where only one capture was kept cannot be judged at all.

    adb exec-out screencap > /tmp/a.raw; sleep 2
    adb exec-out screencap > /tmp/b.raw
    python3 ci/screencap_diff.py /tmp/a.raw /tmp/b.raw

Exit 0 when the pair is identical, 1 when anything moved.
"""
import struct
import sys

HAIR = 8  # a channel delta this small is the encoder breathing, not a pixel moving


def load(path):
    with open(path, "rb") as fh:
        blob = fh.read()
    if len(blob) < 12:
        raise SystemExit("screencap: %s is too short to be a raw frame" % path)
    w, h, fmt = struct.unpack("<III", blob[:12])
    off = 12
    if len(blob) < off + w * h * 4:
        off = 16
    if len(blob) < off + w * h * 4:
        raise SystemExit("screencap: %s says %dx%d but holds %d bytes" % (path, w, h, len(blob)))
    return w, h, blob, off


def main():
    if len(sys.argv) != 3:
        raise SystemExit("usage: screencap_diff.py <raw a> <raw b>")
    wa, ha, a, oa = load(sys.argv[1])
    wb, hb, b, ob = load(sys.argv[2])
    if (wa, ha) != (wb, hb):
        print("different screens: %dx%d against %dx%d" % (wa, ha, wb, hb))
        return 1
    moved = 0
    x1, y1, x2, y2 = wa, ha, -1, -1
    for y in range(ha):
        ra = oa + y * wa * 4
        rb = ob + y * wb * 4
        for x in range(wa):
            i, j = ra + x * 4, rb + x * 4
            if (abs(a[i] - b[j]) > HAIR or abs(a[i + 1] - b[j + 1]) > HAIR
                    or abs(a[i + 2] - b[j + 2]) > HAIR):
                moved += 1
                if x < x1:
                    x1 = x
                if x > x2:
                    x2 = x
                if y < y1:
                    y1 = y
                if y > y2:
                    y2 = y
    if not moved:
        print("identical: 0 pixels differ by more than %d" % HAIR)
        return 0
    print("moved: %d pixels differ by more than %d, all of them inside x %d..%d, y %d..%d"
          % (moved, HAIR, x1, x2, y1, y2))
    return 1


if __name__ == "__main__":
    sys.exit(main())
