#!/usr/bin/env python3
"""Centre of the biggest clickable node carrying a given title.

A track card is a large clickable node that wraps its own title, and the title
is drawn again as a label inside it. Tapping the label taps nothing: the click
belongs to the card. This prints the card's centre so the caller can tap it.

    python3 ci/card_xy.py "Word Timing" [ui-dump-path]
"""
import re
import sys
import xml.etree.ElementTree as ET

want = sys.argv[1].lower()
path = sys.argv[2] if len(sys.argv) > 2 else "/tmp/ui.xml"
root = ET.parse(path).getroot()

clickable, any_node = [], []
for node in root.iter("node"):
    text = ((node.get("text") or "") + " " + (node.get("content-desc") or "")).strip()
    if want not in text.lower():
        continue
    bounds = [int(v) for v in re.findall(r"\d+", node.get("bounds") or "")]
    if len(bounds) != 4:
        continue
    x1, y1, x2, y2 = bounds
    area = (x2 - x1) * (y2 - y1)
    centre = ((x1 + x2) // 2, (y1 + y2) // 2)
    any_node.append((area, centre))
    if node.get("clickable") == "true":
        clickable.append((area, centre))

best = max(clickable or any_node, default=None)
if best is None:
    sys.exit(1)
print(best[1][0], best[1][1])
