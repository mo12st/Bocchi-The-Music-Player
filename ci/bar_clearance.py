#!/usr/bin/env python3
"""Does the end of a list clear the floating bar?

The bar floats over the content, so a row behind it is composed, dumped and
unseeable. This measures instead of guessing: the bar's own nodes carry their
destinations' content-desc, so the highest of them is the bar's top edge, and
the lowest text node that is not inside the bar is the last thing the list is
showing. If that row ends above the bar's top edge, the list clears the bar.

Prints both numbers, then exits 0 when the last row clears the bar and 1 when it
does not.

    python3 ci/bar_clearance.py /tmp/ui.xml
"""
import re
import sys
import xml.etree.ElementTree as ET

path = sys.argv[1]
DESTINATIONS = {"home", "search", "discover", "library", "profile"}

root = ET.parse(path).getroot()

def bounds(node):
    values = [int(v) for v in re.findall(r"\d+", node.get("bounds") or "")]
    return values if len(values) == 4 and values[2] > values[0] and values[3] > values[1] else None

bar_top = None
for node in root.iter("node"):
    desc = (node.get("content-desc") or "").strip().lower()
    if desc in DESTINATIONS:
        box = bounds(node)
        if box and (bar_top is None or box[1] < bar_top):
            bar_top = box[1]

if bar_top is None:
    print("no bar on screen: nothing to measure the list against")
    sys.exit(1)

lowest = None
for node in root.iter("node"):
    text = (node.get("text") or "").strip()
    if not text:
        continue
    box = bounds(node)
    if not box or box[1] < 100:  # the status bar is not the list
        continue
    if box[1] >= bar_top:  # this node is the bar's own content
        continue
    if lowest is None or box[3] > lowest[2]:
        lowest = (text, box[1], box[3])

print("bar top: %d px" % bar_top)
if lowest is None:
    print("no list row above the bar at all")
    sys.exit(1)
text, top, bottom = lowest
print("lowest row above the bar: %r %d..%d" % (text, top, bottom))
print("clearance: %d px above the bar" % (bar_top - bottom))
sys.exit(0 if bottom <= bar_top else 1)
