#!/usr/bin/env python3
"""The centre of the highest node on screen carrying a given text.

The artist row sits above the shelves and the same artist name also appears in
the shelves below it, so "the first match" is not good enough: the circle is the
one nearest the top.

    python3 ci/top_match.py /tmp/ui.xml "Bocchi Fixtures"
"""
import re
import sys
import xml.etree.ElementTree as ET

path = sys.argv[1]
want = sys.argv[2].lower()

root = ET.parse(path).getroot()
best = None
for node in root.iter("node"):
    text = ((node.get("text") or "") + " " + (node.get("content-desc") or "")).strip()
    if want not in text.lower():
        continue
    bounds = [int(v) for v in re.findall(r"\d+", node.get("bounds") or "")]
    if len(bounds) != 4:
        continue
    x1, y1, x2, y2 = bounds
    centre = ((x1 + x2) // 2, (y1 + y2) // 2)
    if best is None or y1 < best[0]:
        best = (y1, centre)

if best is None:
    sys.exit(1)
print(best[1][0], best[1][1])
