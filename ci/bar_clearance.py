#!/usr/bin/env python3
"""Does the end of a list clear the chrome that floats over it?

The bar and the mini player both float over Home's list, so a row behind either
one is composed, dumped and unseeable. This measures instead of guessing, and it
measures against the higher of the two, which is the mini player when one is
playing: a row that clears the player also clears the bar below it.

The bar's own nodes carry their destinations' content-desc. The mini player is
found by its next-track control and walked up to the ancestor that also holds a
title, so its top edge is the player's top edge and not a button's.

Prints the bar top, the player top when there is one, and the lowest list row
above them, then exits 0 when that row clears the chrome and 1 when it does not.

    python3 ci/bar_clearance.py /tmp/ui.xml
"""
import re
import sys
import xml.etree.ElementTree as ET

path = sys.argv[1]
DESTINATIONS = {"home", "search", "discover", "library", "profile"}

root = ET.parse(path).getroot()
parent = {child: node for node in root.iter() for child in node}

def bounds(node):
    values = [int(v) for v in re.findall(r"\d+", node.get("bounds") or "")]
    return values if len(values) == 4 and values[2] > values[0] and values[3] > values[1] else None

def texts_in(node):
    return [n for n in node.iter() if (n.get("text") or "").strip() and bounds(n)]

bar_top = None
for node in root.iter("node"):
    if (node.get("content-desc") or "").strip().lower() in DESTINATIONS:
        box = bounds(node)
        if box and (bar_top is None or box[1] < bar_top):
            bar_top = box[1]

if bar_top is None:
    print("no bar on screen: nothing to measure the list against")
    sys.exit(1)

# The mini player: its next control, walked up to the ancestor that also carries
# the track's own title. That ancestor is the player's box.
player_top = None
for node in root.iter("node"):
    if "Next" not in (node.get("content-desc") or ""):
        continue
    box = bounds(node)
    if not box:
        continue
    walker, candidate = node, None
    while walker in parent:
        walker = parent[walker]
        if texts_in(walker) and bounds(walker):
            candidate = walker
            break
    if candidate is None:
        continue
    top = bounds(candidate)[1]
    if player_top is None or top < player_top:
        player_top = top

ceiling = bar_top if player_top is None else min(bar_top, player_top)

lowest = None
for node in root.iter("node"):
    text = (node.get("text") or "").strip()
    if not text:
        continue
    box = bounds(node)
    if not box or box[1] < 100:  # the status bar is not the list
        continue
    if box[1] >= ceiling:  # this node belongs to the chrome, not the list
        continue
    if lowest is None or box[3] > lowest[2]:
        lowest = (text, box[1], box[3])

print("bar top: %d px" % bar_top)
print("mini player top: %s" % ("none on screen" if player_top is None else "%d px" % player_top))
if lowest is None:
    print("no list row above the chrome at all")
    sys.exit(1)
text, top, bottom = lowest
print("lowest list row: %r %d..%d" % (text, top, bottom))
print("clearance: %d px above the chrome" % (ceiling - bottom))
sys.exit(0 if bottom <= ceiling else 1)
