#!/usr/bin/env python3
"""Did a swipe actually move the list?

A swipe shorter than the touch slop scrolls nothing, and the frame that follows
looks exactly like a page at rest, which is how a "short scroll" frame came back
as a rest frame and told us nothing. This compares the top edge of one node
between two dumps and fails unless it moved up by at least the given pixels.

    python3 ci/moved.py before.xml after.xml "Continue listening" 40
"""
import re
import sys
import xml.etree.ElementTree as ET


def top_of(path, needle):
    root = ET.parse(path).getroot()
    for node in root.iter("node"):
        text = (node.get("text") or "") + " " + (node.get("content-desc") or "")
        if needle not in text:
            continue
        bounds = [int(v) for v in re.findall(r"\d+", node.get("bounds") or "")]
        if len(bounds) == 4:
            return bounds[1]
    return None


before, after, needle, min_px = sys.argv[1], sys.argv[2], sys.argv[3], int(sys.argv[4])
y1 = top_of(before, needle)
y2 = top_of(after, needle)
if y1 is None or y2 is None:
    print(f"# '{needle}' not found in both dumps ({y1}, {y2})", file=sys.stderr)
    sys.exit(1)
if y1 - y2 < min_px:
    print(f"# moved {y1 - y2}px, wanted {min_px}", file=sys.stderr)
    sys.exit(1)
print(f"moved {y1 - y2}px")
