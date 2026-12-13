#!/usr/bin/env python3
"""Every text and content description on the last dump, one per line.

For a check that could not find the control it wanted: the record then says what
was on the screen instead of only what was missing.

    python3 ci/ui_texts.py [/tmp/ui.xml]
"""
import re
import sys
import xml.etree.ElementTree as ET

path = sys.argv[1] if len(sys.argv) > 1 else "/tmp/ui.xml"
root = ET.parse(path).getroot()
seen = []
for node in root.iter("node"):
    for attr in ("text", "content-desc"):
        value = (node.get(attr) or "").strip()
        if value and value not in seen:
            seen.append(value)
print(" | ".join(seen))
