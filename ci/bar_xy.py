#!/usr/bin/env python3
"""Centre of the Nth destination in the bottom bar.

The bar is drawn with no labels for the Instagram look, so a check cannot find
it by text. It can find it by geometry: the destinations are the nodes in the
bottom band of the screen, laid out along one row. Index is 1-based from the
leading edge, and `rtl` counts from the right instead.

    python3 ci/bar_xy.py /tmp/ui.xml 3 2400 [rtl]
"""
import re
import sys
import xml.etree.ElementTree as ET

path = sys.argv[1]
index = int(sys.argv[2])
height = int(sys.argv[3])
rtl = len(sys.argv) > 4 and sys.argv[4] == "rtl"

root = ET.parse(path).getroot()
band = height * 0.85
centres = []
for node in root.iter("node"):
    bounds = [int(v) for v in re.findall(r"\d+", node.get("bounds") or "")]
    if len(bounds) != 4:
        continue
    x1, y1, x2, y2 = bounds
    if y1 < band or y2 - y1 < 20:
        continue
    clickable = node.get("clickable") == "true"
    described = bool((node.get("content-desc") or "").strip())
    if not (clickable or described):
        continue
    centres.append(((x1 + x2) // 2, (y1 + y2) // 2))

# One destination can answer with more than one node (the item and its glyph);
# collapse the ones that share a column.
centres.sort()
merged = []
for cx, cy in centres:
    if merged and abs(merged[-1][0] - cx) < 40:
        merged[-1] = (merged[-1][0], merged[-1][1])
        continue
    merged.append((cx, cy))

if rtl:
    merged.reverse()
if index < 1 or index > len(merged):
    print(f"# {len(merged)} destinations found", file=sys.stderr)
    sys.exit(1)
print(merged[index - 1][0], merged[index - 1][1])
