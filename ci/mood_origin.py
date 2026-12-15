#!/usr/bin/env python3
"""Which page is on screen, read off the page's own content.

The nav bar draws its selection as a pill and dumps every destination as
selected="false", so the tab cannot be read from a dump. What can be read is the
page: Search carries its field and the four source chips, Discover carries
Explore with the Radio card, and a mood page carries a stack of playlist rows.
A frame is only written when the page that is on screen is the page that was
asked for, so "back returned to Search" is a fact about pixels and texts rather
than a caption.

    mood_origin.py <dump> <search|discover|mood|notmood>
"""
import sys
import xml.etree.ElementTree as ET

SEARCH_CHIPS = ("YouTube", "Your device")
DISCOVER_LINE = "Stations and mixes made for you"
GRID_LABELS = ("Gaming", "Focus", "Sleep", "Workout", "Party", "Christmas", "Commute", "Energize")


def read(path):
    root = ET.parse(path).getroot()
    texts, has_field = [], False
    for node in root.iter("node"):
        text = (node.get("text") or "").strip()
        if text:
            texts.append(text)
        if "EditText" in (node.get("class") or ""):
            has_field = True
    return texts, has_field


def main():
    dump, want = sys.argv[1], sys.argv[2]
    texts, has_field = read(dump)
    joined = " | ".join(texts)

    playlist_rows = [t for t in texts if "playlist" in t.lower() and ("youtube music" in t.lower() or "\u2022" in t)]
    chips = [c for c in SEARCH_CHIPS if c in texts]
    discover = DISCOVER_LINE in texts or ("Explore" in texts and "Radio" in texts)
    grid = [t for t in GRID_LABELS if t in texts]

    if len(playlist_rows) >= 3:
        page = "mood"
    elif chips and not discover:
        page = "search"
    elif discover and not chips:
        page = "discover"
    else:
        page = "other"

    print("  page: %s" % page)
    print("  playlist rows: %d" % len(playlist_rows))
    print("  search field: %s" % has_field)
    print("  source chips: %s" % (chips or "none"))
    print("  discover wording: %s" % discover)
    print("  grid labels: %s" % (grid or "none"))
    print("  texts: %s" % joined[:320])

    if want == "notmood":
        # Anything that is no longer the mood page: a playlist's own page, or the
        # player if the row played instead of opening. The texts say which.
        ok = page != "mood"
    else:
        ok = page == want
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()
