#!/usr/bin/env python3
"""Are the artist circles on screen, above the post?

The stories row is one circle per top artist from this device's Replay summary,
so the only honest proof that the row is drawn is an artist's name above the
post: the same names appear again in the shelves below it, and a dump that
merely contains them proves nothing. The post's own byline carries the ⋯ whose
content-desc is "More", and that is the line the circles must sit above.

Prints the measurement, then exits 0 when at least one artist label is above the
post, 1 when there is none.

    python3 ci/stories_above_post.py /tmp/ui.xml "Nova Lane,The Quiet Sea,Layla Rahman"
"""
import re
import sys
import xml.etree.ElementTree as ET

path = sys.argv[1]
artists = [a.strip().lower() for a in sys.argv[2].split(",") if a.strip()]

root = ET.parse(path).getroot()

def bounds(node):
    values = [int(v) for v in re.findall(r"\d+", node.get("bounds") or "")]
    return values if len(values) == 4 and values[2] > values[0] and values[3] > values[1] else None

post_top = None
for node in root.iter("node"):
    if "More" in (node.get("content-desc") or ""):
        box = bounds(node)
        if box and (post_top is None or box[1] < post_top):
            post_top = box[1]

if post_top is None:
    print("no post byline on screen: nothing to measure the circles against")
    sys.exit(1)

found = []
for node in root.iter("node"):
    text = (node.get("text") or "").strip()
    if not text or text.lower() not in artists:
        continue
    box = bounds(node)
    if not box:
        continue
    if box[3] <= post_top:
        found.append((text, box[1], box[3]))

found.sort(key=lambda row: row[1])
print("post byline top: %d px" % post_top)
for text, top, bottom in found:
    print("  artist above the post: %r %d..%d" % (text, top, bottom))
print("circles above the post: %d" % len(found))
sys.exit(0 if found else 1)
