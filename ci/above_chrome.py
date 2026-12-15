#!/usr/bin/env python3
"""Are these elements clear of the floating chrome?

The bar and the mini player float over Home's list, so a row behind either one is
composed, dumped and unseeable, and its tap lands on the chrome instead of on the
row. This measures named elements against whichever of the two is higher.

Each name is matched against a node's text or its content-desc. Prints every
element's bounds and the clearance, then exits 0 only when every one of them ends
above the chrome.

    python3 ci/above_chrome.py /tmp/ui.xml "Continue listening" "Open your Replay"
"""
import re
import sys
import xml.etree.ElementTree as ET

path = sys.argv[1]
wanted = [w.strip() for w in sys.argv[2:] if w.strip()]

root = ET.parse(path).getroot()
parent = {child: node for node in root.iter() for child in node}
DESTINATIONS = {"home", "search", "discover", "library", "profile"}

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

player_top = None
for node in root.iter("node"):
    if "Next" not in (node.get("content-desc") or ""):
        continue
    walker = node
    while walker in parent:
        walker = parent[walker]
        if texts_in(walker) and bounds(walker):
            top = bounds(walker)[1]
            if player_top is None or top < player_top:
                player_top = top
            break

ceiling = min(x for x in (bar_top, player_top) if x is not None) if (bar_top or player_top) else None
if ceiling is None:
    print("no bar and no mini player on screen: nothing to measure against")
    sys.exit(1)

print("bar top: %s" % ("none" if bar_top is None else "%d px" % bar_top))
print("mini player top: %s" % ("none" if player_top is None else "%d px" % player_top))
print("chrome ceiling: %d px" % ceiling)

ok = True
for want in wanted:
    lowest = None
    for node in root.iter("node"):
        text = (node.get("text") or "") + " " + (node.get("content-desc") or "")
        if want.lower() not in text.lower():
            continue
        box = bounds(node)
        if box and (lowest is None or box[3] > lowest[1]):
            lowest = (box[1], box[3])
    if lowest is None:
        print("MISSING %r: not on screen" % want)
        ok = False
        continue
    top, bottom = lowest
    clear = ceiling - bottom
    print("%r %d..%d: %s (%d px)" % (want, top, bottom, "clear" if clear >= 0 else "BEHIND the chrome", clear))
    if clear < 0:
        ok = False

sys.exit(0 if ok else 1)
