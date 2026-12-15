#!/usr/bin/env python3
"""Does the record actually show behind the sleeve? Counted, not described.

The player's record is drawn in near-black behind a square sleeve, so the whole
question is two numbers: how much near-black ink sits in the band beside the
sleeve's end edge, and how much sits inside the sleeve's own rectangle (none,
because the cover covers it). A frame that has the first without the second is a
record behind a cover; a frame with neither is the sleeve alone, which is what
made a finished patch look finished with no record in it.

    adb exec-out screencap > /tmp/p.raw
    python3 ci/vinyl_pixels.py /tmp/p.raw shots/ui_vinyl72_player_playing.xml

The sleeve's rectangle comes from the UI dump: it is the largest square view in
the upper half of the screen. Both sides are measured, because the Arabic layout
puts the record on the other edge and the frame should be able to say which.
"""
import argparse
import re
import struct
import sys
import xml.etree.ElementTree as ET

INK = 25  # near-black: #111111 is the record, so anything this dark is the record


def load_raw(path):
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


def sleeve_rect(dump):
    """The sleeve, which is the square that repeats.

    The record's own box is a square too, and once it shows it is the larger of
    the two - 628 against the sleeve's 540 - so taking the biggest square found
    the record and then failed the frame for having ink inside it. The sleeve is
    drawn as several nested views on the same rectangle (card, banner,
    thumbnail), so the sleeve is the square that appears more than once.
    """
    root = ET.parse(dump).getroot()
    seen = {}
    for n in root.iter("node"):
        v = [int(x) for x in re.findall(r"\d+", n.get("bounds") or "")]
        if len(v) != 4:
            continue
        w, h = v[2] - v[0], v[3] - v[1]
        if w >= 200 and abs(w - h) <= 2 and v[1] < 1300:
            seen[tuple(v)] = seen.get(tuple(v), 0) + 1
    if not seen:
        return None
    return max(seen, key=lambda r: (seen[r], -(r[2] - r[0])))


def ink(x, y):
    i = OFF + (y * W + x) * 4
    return BLOB[i] < INK and BLOB[i + 1] < INK and BLOB[i + 2] < INK


def band(x_from, x_to, y_from, y_to, edge):
    """Near-black in a rectangle: how many, the widest run, and how far it reaches.

    The widest single run is short wherever a groove crosses it, so the reach -
    the furthest ink from the sleeve's own edge - is the number that says how far
    the record is pushed out.
    """
    count = 0
    widest = 0
    widest_row = -1
    reach = 0
    step = 1 if x_to >= x_from else -1
    for y in range(y_from, y_to):
        run = 0
        best_run = 0
        for x in range(x_from, x_to, step):
            if ink(x, y):
                count += 1
                run += 1
                if run > best_run:
                    best_run = run
                if abs(x - edge) > reach:
                    reach = abs(x - edge)
            else:
                run = 0
        if best_run > widest:
            widest = best_run
            widest_row = y
    return count, widest, widest_row, reach


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("raw")
    ap.add_argument("dump")
    ap.add_argument("--peek-dp", type=float, default=56.0)
    ap.add_argument("--density", type=float, default=2.75)
    ap.add_argument("--min-width", type=float, default=20.0,
                    help="a crescent narrower than this many pixels is not a record")
    ap.add_argument("--no-art", action="store_true",
                    help="the cover must be a placeholder: no saturated artwork inside the sleeve")
    args = ap.parse_args()

    global W, H, BLOB, OFF
    W, H, BLOB, OFF = load_raw(args.raw)
    rect = sleeve_rect(args.dump)
    if rect is None:
        print("sleeve: none found in %s, so there is nothing to measure" % args.dump)
        return 2
    x1, y1, x2, y2 = rect
    band_px = int(round(args.peek_dp * args.density))
    print("sleeve: [%d,%d][%d,%d] = %dx%d" % (x1, y1, x2, y2, x2 - x1, y2 - y1))
    print("band: %dpx (%.0fdp at density %.2f) either side of the sleeve" % (band_px, args.peek_dp, args.density))

    inside, _, _, _ = band(x1 + 2, x2 - 2, y1 + 2, y2 - 2, x1)
    left = band(max(0, x1 - band_px), x1, y1, y2, x1)
    right = band(x2, min(W, x2 + band_px), y1, y2, x2)
    print("inside the sleeve: near-black %d (must be 0, the cover covers it)" % inside)
    print("left of the sleeve:  near-black %d, widest run %dpx at row %d, reaching %dpx (%.0fdp) past the edge"
          % (left[0], left[1], left[2], left[3], left[3] / args.density))
    print("right of the sleeve: near-black %d, widest run %dpx at row %d, reaching %dpx (%.0fdp) past the edge"
          % (right[0], right[1], right[2], right[3], right[3] / args.density))

    ok = True
    if args.no_art:
        saturated = 0
        for y in range(y1 + 2, y2 - 2, 2):
            for x in range(x1 + 2, x2 - 2, 2):
                i = OFF + (y * W + x) * 4
                r, g, b = BLOB[i], BLOB[i + 1], BLOB[i + 2]
                if max(r, g, b) - min(r, g, b) > 60 and max(r, g, b) > 120:
                    saturated += 1
        print("artwork inside the sleeve: %d saturated pixels (a coverless track shows none)" % saturated)
        if saturated > 200:
            print("FAIL: the sleeve is carrying artwork, so this is not a track without a cover")
            ok = False
    if inside:
        print("FAIL: %d near-black pixels inside the sleeve's own rectangle" % inside)
        ok = False
    best = max(left[1], right[1])
    side = "left" if left[1] >= right[1] else "right"
    if best < args.min_width:
        print("FAIL: no crescent - the widest near-black run beside the sleeve is %dpx" % best)
        ok = False
    else:
        print("crescent: %dpx on the %s, at row %d" % (best, side, left[2] if side == "left" else right[2]))
    print("verdict: %s" % ("the record shows behind the sleeve" if ok else "the frame fails a gate above"))
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
