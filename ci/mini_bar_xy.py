#!/usr/bin/env python3
"""Centre of the mini player's bar, the strip that sits just above the tab bar.

    python3 ci/mini_bar_xy.py /tmp/ui.xml 1080 1920 [song title]

The bar's own copy of the track title is the surest mark. When the title is
missing or re-cased, the bar is taken as the widest row whose bottom edge sits
within 220px above the tab bar's top edge, and failing that the point 80px above
the tab bar. The playerfit runs used to tap a flat 80% of the screen height
here, which lands in empty space on all three profiles, so the player sometimes
never came up and the frames were absent with no MISMATCH line saying why.
"""
import re
import sys
import xml.etree.ElementTree as ET

path = sys.argv[1]
width = int(sys.argv[2])
height = int(sys.argv[3])
song = sys.argv[4] if len(sys.argv) > 4 else ""

TABS = {"Home", "Search", "Discover", "Library", "Profile",
        "الرئيسية", "بحث", "اكتشف", "المكتبة", "الملف الشخصي"}

root = ET.parse(path).getroot()
nodes = []
for n in root.iter("node"):
    b = [int(v) for v in re.findall(r"\d+", n.get("bounds") or "")]
    if len(b) == 4:
        nodes.append(((n.get("text") or "").strip(),
                      (n.get("content-desc") or "").strip(), tuple(b)))

if song:
    for t, d, b in nodes:
        if t == song and b[1] > height * 0.70:
            print((b[0] + b[2]) // 2, (b[1] + b[3]) // 2)
            sys.exit(0)

tab_top = None
for t, d, b in nodes:
    if d in TABS and b[1] > height * 0.75:
        tab_top = b[1] if tab_top is None else min(tab_top, b[1])
if tab_top is None:
    print("# no tab bar and no bar title on the page", file=sys.stderr)
    sys.exit(1)

band = [b for t, d, b in nodes
        if b[3] <= tab_top and b[3] > tab_top - 220 and (b[2] - b[0]) > width // 3]
if band:
    b = min(band, key=lambda v: v[1])
    print(width // 2, (b[1] + b[3]) // 2)
    sys.exit(0)

print(width // 2, tab_top - 80)
