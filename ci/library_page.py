#!/usr/bin/env python3
"""What the Library page is showing, read off its own texts and descriptions.

Used as a frame gate: a frame is written only when the dump shows the thing the
frame is captioned with. Also picks a row title and a narrowing query from the
rows the page actually has, so the filter check never invents a query that the
shelf cannot answer.

    library_page.py <dump> [--list] [--grid] [--filter] [--no-matches]
                            [--chips N] [--chip LABEL] [--text LABEL]
    library_page.py <dump> --pick-row
    library_page.py <dump> --pick-query
"""
import re
import sys
import xml.etree.ElementTree as ET

CONTROLS = {
    "Library", "المكتبة", "بحث", "مسح", "قائمة جديدة", "دوّر في القائمة دي",
    "Play", "Shuffle", "تشغيل", "خلط", "Search", "Clear", "New playlist", "Search this list",
    "Switch to grid view", "Switch to list view", "Show all", "Home", "Discover",
    "Profile", "Bocchi", ".", "Replay", "See all",
}
CHIPS = {
    "Playlists", "Albums", "Artists", "On device", "Liked Music", "Songs",
    "Downloads", "Local Music", "Subscriptions", "Podcasts",
    # the same shelves in Arabic, so the page's own labels are never mistaken for
    # a row's title
    "القوائم", "الألبومات", "الفنانين", "الأغاني", "المحلي", "على الجهاز",
}
TOGGLES = ("Switch to grid view", "Switch to list view")
NO_MATCHES = "Nothing here matches"


def read(path):
    root = ET.parse(path).getroot()
    texts, descs, has_field = [], [], False
    for node in root.iter("node"):
        text = (node.get("text") or "").strip()
        desc = (node.get("content-desc") or "").strip()
        if text:
            texts.append(text)
        if desc:
            descs.append(desc)
        if "EditText" in (node.get("class") or ""):
            has_field = True
    return texts, descs, has_field


COUNT = re.compile(r"^\d+\s+(songs?|tracks?|albums?|playlists?|artists?)$", re.I)
SORT = re.compile(r"^[A-Za-z] ?- ?[A-Za-z]$")


def rows(texts):
    """Texts that can be a row's own title: not a control, not a chip, not the
    page's count tile and not its sort control."""
    out = []
    for t in texts:
        if t in CONTROLS or t in CHIPS:
            continue
        if len(t) < 4 or COUNT.match(t) or SORT.match(t):
            continue
        out.append(t)
    return out


def main():
    dump = sys.argv[1]
    args = sys.argv[2:]
    texts, descs, has_field = read(dump)
    candidates = rows(texts)

    if "--pick-song" in args:
        # A track row: the first candidate after a bare track number, which is how
        # an album page numbers its rows.
        seen_number = False
        for t in texts:
            if re.fullmatch(r"\d+", t):
                seen_number = True
                continue
            if seen_number and t not in CONTROLS and t not in CHIPS and len(t) >= 4:
                print(t)
                return
        sys.exit(1)
    if "--pick-row" in args:
        if not candidates:
            sys.exit(1)
        print(candidates[0])
        return
    if "--pick-query" in args:
        # A word from a row that is further down the list: it keeps at least one
        # row on screen and drops the rest, which is what "narrows" means here.
        for text in reversed(candidates):
            for word in text.split():
                word = "".join(ch for ch in word if ch.isalnum())
                if len(word) >= 4:
                    print(word)
                    return
        sys.exit(1)

    toggle = next((d for d in descs if d in TOGGLES), None)
    view = "grid" if toggle == "Switch to list view" else ("list" if toggle else "none")
    chips = [c for c in CHIPS if c in texts]
    no_matches = [t for t in texts if t.startswith(NO_MATCHES)]
    filtering = has_field or "Search this list" in texts

    print("  view: %s (toggle says %r)" % (view, toggle))
    print("  chips: %s" % (chips or "none"))
    print("  filter field: %s" % filtering)
    print("  no-matches wording: %s" % (no_matches[0] if no_matches else "none"))
    print("  rows: %d, texts: %d" % (len(candidates), len(texts)))
    print("  first rows: %s" % " | ".join(candidates[:6])[:240])

    ok = True
    i = 0
    while i < len(args):
        flag = args[i]
        if flag == "--list":
            ok = ok and view == "list"
        elif flag == "--grid":
            ok = ok and view == "grid"
        elif flag == "--filter":
            ok = ok and filtering
        elif flag == "--no-matches":
            ok = ok and bool(no_matches)
        elif flag == "--chips":
            ok = ok and len(chips) >= int(args[i + 1])
            i += 1
        elif flag == "--chip":
            ok = ok and args[i + 1] in texts
            i += 1
        elif flag == "--text":
            ok = ok and args[i + 1] in texts
            i += 1
        else:
            raise SystemExit("unknown flag %r" % flag)
        i += 1
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()
