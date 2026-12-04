#!/usr/bin/env python3
"""Lists user-visible strings that would show in English under Arabic.
Missing from values-ar, or identical to English and containing letters.
Usage: arabic_audit.py [--json]  (exit 1 if anything is left)"""
import re, sys, xml.etree.ElementTree as ET
MODS = ["app/src/main/res", "sharedUi/src/commonMain/composeResources", "wearos/src/main/res", "tv/src/main/res"]
KEEP = re.compile(r"^[^A-Za-z]*$")  # no latin letters: nothing to translate
BRAND = {"Bocchi", "YouTube", "YouTube Music", "Spotify", "Last.fm", "Discord", "MusicBrainz", "LRCLIB", "GitHub", "Wi-Fi", "USB", "DSD", "FLAC", "MP3", "OK", "Google", "Apple Music"}
# Identical on purpose: technical names, units, URL hints, the language's own name.
ALLOW_SAME = {"dolby_atmos","english","artist_signatures_url_hint","pipeline_dsp","quality_hourly","webdav","webdav_server_url_hint","smb",
  "version_alignment_status","bit_perfect_mode_usb_android","loudness_target_value","loudness_lufs","spotify_import_hint","wear_os_page_title",
  "hdmi_output","hdmi","eight_d_chip"}
def load(path):
    out = {}
    try: root = ET.parse(path).getroot()
    except Exception: return out
    for e in root:
        if e.tag in ("string",) and e.get("translatable") != "false":
            out[e.get("name")] = "".join(e.itertext()).strip()
        elif e.tag in ("plurals", "string-array") and e.get("translatable") != "false":
            out[e.get("name")] = "|".join("".join(i.itertext()).strip() for i in e)
    return out
left = []
for m in MODS:
    en = load(f"{m}/values/strings.xml"); ar = load(f"{m}/values-ar/strings.xml")
    for k, v in en.items():
        if KEEP.match(v) or v in BRAND or re.fullmatch(r"[%\d\s$@.,:/\-+()sdf]*", v): continue
        if k not in ar: left.append((m, k, v, "missing"))
        elif ar[k] == v and k not in ALLOW_SAME: left.append((m, k, v, "same-as-english"))
if "--json" in sys.argv:
    import json; print(json.dumps(left, ensure_ascii=False))
else:
    for m, k, v, why in left: print(f"{m.split('/')[0]}\t{k}\t{why}\t{v[:70]}")
    print(f"TOTAL {len(left)}")
sys.exit(1 if left else 0)
