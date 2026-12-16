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
strategy = int(sys.argv[5]) if len(sys.argv) > 5 else 0

TABS = {"Home", "Search", "Discover", "Library", "Profile",
        "الرئيسية", "بحث", "اكتشف", "المكتبة", "الملف الشخصي"}

root = ET.parse(path).getroot()
nodes = []
for n in root.iter("node"):
    b = [int(v) for v in re.findall(r"\d+", n.get("bounds") or "")]
    if len(b) == 4:
        nodes.append(((n.get("text") or "").strip(),
                      (n.get("content-desc") or "").strip(), tuple(b)))

tab_top = None
for t, d, b in nodes:
    if d in TABS and b[1] > height * 0.75:
        tab_top = b[1] if tab_top is None else min(tab_top, b[1])
if tab_top is None:
    print("# no tab bar on the page", file=sys.stderr)
    sys.exit(1)

# Only the band above the tab bar can hold the mini bar. The title is matched
# inside that band alone: on the short and small profiles the same title is on
# the Library page higher up, and tapping that row just selects it again.
lo, hi = tab_top - 280, tab_top + 10
band = [b for t, d, b in nodes if b[1] >= lo and b[3] <= hi]

def emit(x, y):
    print(x, y)
    sys.exit(0)

# Strategy 0 and 1: the bar's own title, then the widest row in the band. On the
# short English profile the title row was found but the tap at its centre did
# nothing, so strategy 2 is the middle of the band above the tab bar and 3 is
# 90px above the tab bar's top edge, which is inside the bar whatever it says.
if song and strategy < 2:
    for t, d, b in nodes:
        if t == song and b[1] >= lo and b[3] <= hi:
            emit((b[0] + b[2]) // 2, (b[1] + b[3]) // 2)

if strategy < 2:
    wide = [b for b in band if (b[2] - b[0]) > width // 2]
    if wide:
        b = min(wide, key=lambda v: v[1])
        emit(width // 2, (b[1] + b[3]) // 2)

if strategy == 2 and band:
    top = min(b[1] for b in band)
    bottom = max(b[3] for b in band)
    emit(width // 2, (top + bottom) // 2)

emit(width // 2, tab_top - 90)
