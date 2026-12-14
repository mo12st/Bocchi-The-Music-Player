#!/usr/bin/env python3
"""Texts and content descriptions on a uiautomator dump, kept apart.

The difference matters here: a glyph in the bottom bar carries a content
description for accessibility and that is not a label drawn under it. A check
that greps both together cannot tell a label from a description, and "any label
under a glyph is a hold" needs the two separated.

    python3 ci/ui_split.py /tmp/ui.xml
"""

import re
import sys
import xml.etree.ElementTree as ET

path = sys.argv[1] if len(sys.argv) > 1 else "/tmp/ui.xml"
root = ET.parse(path).getroot()

texts, descs = [], []
for node in root.iter("node"):
    text = (node.get("text") or "").strip()
    desc = (node.get("content-desc") or "").strip()
    if text and text not in texts:
        texts.append(text)
    if desc and desc not in descs:
        descs.append(desc)

print("texts: " + (" | ".join(texts) if texts else "(none)"))
print("descs: " + (" | ".join(descs) if descs else "(none)"))
