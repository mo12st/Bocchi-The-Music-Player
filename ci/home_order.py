#!/usr/bin/env python3
"""Is Home's first screen in his order?

The look that asks for the circles opens with the circles and the post, and the
two app entries that used to sit above them - the track in progress and the
seasonal Replay pill - follow the post. That is an order on the screen, so it is
measured as one: every top edge in pixels, compared.

Prints the measurements, then exits 0 when the circles are above the post and
the post is above both Continue listening and the Replay pill.

    python3 ci/home_order.py /tmp/ui.xml "Nova Lane,The Quiet Sea,Layla Rahman"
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

def first_top(predicate):
    top = None
    for node in root.iter("node"):
        if not predicate(node):
            continue
        box = bounds(node)
        if box and (top is None or box[1] < top):
            top = box[1]
    return top

post_top = first_top(lambda n: "More" in (n.get("content-desc") or ""))
continue_top = first_top(lambda n: "Continue listening" in (n.get("text") or ""))
replay_top = first_top(
    lambda n: "Replay" in (n.get("content-desc") or "") or "REPLAY" in (n.get("text") or "")
)

circles = []
for node in root.iter("node"):
    text = (node.get("text") or "").strip().lower()
    if text not in artists:
        continue
    box = bounds(node)
    if box and (post_top is None or box[3] <= post_top):
        circles.append((text, box[1], box[3]))

print("post byline top: %s" % ("none" if post_top is None else "%d px" % post_top))
print("continue listening top: %s" % ("none" if continue_top is None else "%d px" % continue_top))
print("replay pill top: %s" % ("none" if replay_top is None else "%d px" % replay_top))
for text, top, bottom in sorted(circles, key=lambda row: row[1]):
    print("  circle label above the post: %r %d..%d" % (text, top, bottom))

ok = True
if not circles:
    print("FAIL no circle label above the post")
    ok = False
if post_top is None:
    print("FAIL no post byline on screen")
    ok = False
if continue_top is None:
    print("FAIL no Continue listening on screen")
    ok = False
if replay_top is None:
    print("FAIL no Replay pill on screen")
    ok = False
if ok:
    if continue_top <= post_top:
        print("FAIL Continue listening is not below the post")
        ok = False
    if replay_top <= post_top:
        print("FAIL the Replay pill is not below the post")
        ok = False
    if ok:
        print("order: circles, then post, then Continue listening and the Replay pill")
sys.exit(0 if ok else 1)
