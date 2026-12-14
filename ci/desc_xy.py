#!/usr/bin/env python3
"""Centre of the bottom-bar destination whose own label is this one.

The bar is drawn with no labels, so a check cannot find a destination by text,
and finding it by position does not work: the bottom band also holds the mini
player's buttons and the avatar, so the Nth clickable node there is not the Nth
destination. Every destination still carries its own content-desc in both
languages, so match on that and take the lowest match, which is the bar.

    python3 ci/desc_xy.py /tmp/ui.xml Discover
"""
import re
import sys
import xml.etree.ElementTree as ET

path = sys.argv[1]
label = sys.argv[2]

root = ET.parse(path).getroot()
matches = []
for node in root.iter("node"):
    desc = (node.get("content-desc") or "").strip()
    if not desc or label not in desc:
        continue
    bounds = [int(v) for v in re.findall(r"\d+", node.get("bounds") or "")]
    if len(bounds) != 4:
        continue
    x1, y1, x2, y2 = bounds
    matches.append(((x1 + x2) // 2, (y1 + y2) // 2))

if not matches:
    print(f"# no node carries '{label}'", file=sys.stderr)
    sys.exit(1)

# The bar sits at the bottom of the screen; the lowest match is the destination.
matches.sort(key=lambda m: m[1])
print(*matches[-1])
