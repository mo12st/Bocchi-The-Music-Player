#!/usr/bin/env python3
"""Replace material-icons-extended with only the glyphs the app references.

The extended artifact is ~38 MB of every Material glyph Google ships and the
app draws a few dozen of them. The kept set is read out of the packaged
bytecode rather than grepped from source, so it is exactly what the app links
against: a glyph reached through a map, a `when` or a helper is still a class
reference in the constant pool.

Usage: prune_icons.py <app-image>/lib/app
Exits non-zero if a referenced glyph is not in the extended jar, because a
missing glyph draws nothing and a wrong icon is worse than a large file.
"""
import re
import sys
import zipfile
from pathlib import Path

ICON_REF = re.compile(
    rb"androidx/compose/material/icons/(?:automirrored/)?(?:filled|rounded|outlined|twotone|sharp)/"
    rb"([A-Za-z0-9_]+)"
)
KEEP = re.compile(
    r"^androidx/compose/material/icons/(?:automirrored/)?(?:filled|rounded|outlined|twotone|sharp)/"
    r"([A-Za-z0-9_]+?)(?:\$.*)?\.class$"
)


def main() -> int:
    # The jar sits in lib/app on Linux and in app on Windows, so the argument
    # may be the app image itself or either of those directories.
    root = Path(sys.argv[1] if len(sys.argv) > 1 else "lib/app")
    found = sorted(root.glob("material-icons-extended*.jar")) or \
        sorted(root.glob("*/material-icons-extended*.jar")) or \
        sorted(root.glob("**/material-icons-extended*.jar"))
    if not found:
        print(f"no material-icons-extended jar under {root}: nothing to prune")
        return 0
    extended = found[0]
    lib_app = extended.parent

    referenced = set()
    for jar in sorted(lib_app.glob("*.jar")):
        if jar == extended:
            continue
        with zipfile.ZipFile(jar) as zf:
            for name in zf.namelist():
                if not name.endswith(".class"):
                    continue
                data = zf.read(name)
                for m in ICON_REF.finditer(data):
                    referenced.add(m.group(1).decode())
    print(f"glyphs referenced by the app: {len(referenced)}")

    # material-icons-core already ships the common ones; the extended jar only
    # has to carry the rest.
    available = set()
    for jar in sorted(lib_app.glob("*.jar")):
        with zipfile.ZipFile(jar) as zf:
            for name in zf.namelist():
                m = KEEP.match(name)
                if m:
                    available.add(m.group(1))
    missing = sorted(referenced - available)
    if missing:
        print(f"MISSING from every icon jar: {missing}")
        return 1

    with zipfile.ZipFile(extended) as src:
        entries = src.namelist()
        kept_names = set()
        for name in entries:
            m = KEEP.match(name)
            if m and m.group(1) in referenced:
                kept_names.add(m.group(1))

    if not kept_names:
        print("no glyphs matched: leaving the extended jar alone")
        return 0

    before = extended.stat().st_size
    tmp = extended.with_suffix(".pruned")
    with zipfile.ZipFile(extended) as src, zipfile.ZipFile(tmp, "w", zipfile.ZIP_DEFLATED) as dst:
        for name in entries:
            m = KEEP.match(name)
            if m is None:
                if name.startswith("META-INF/"):
                    dst.writestr(name, src.read(name))
                continue
            if m.group(1) in referenced:
                dst.writestr(name, src.read(name))
    tmp.replace(extended)
    after = extended.stat().st_size
    print(f"{extended.name}: {before / 1048576:.1f} MB -> {after / 1048576:.1f} MB "
          f"({len(kept_names)} glyphs kept)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
