#!/usr/bin/env python3
"""Automix's two model assets, checked against the app's own constants.

The app downloads both weights from the latest release and keeps a copy only if
its size and SHA-256 match what is compiled in (AutomixModels.kt). A release that
forgets them is silent on the phone: the download 404s, the trackers find no
model, and Automix quietly falls back to plain crossfades. Every release before
v1.0.24 was in that state.

So this reads the constants out of the source rather than repeating them, then
asks GitHub what the release actually carries, downloads it and hashes it. One
command, one verdict:

    python3 ci/automix_audit.py            # the latest release
    python3 ci/automix_audit.py v1.0.24    # a named one

Needs GITHUB_TOKEN in the environment for the API calls (the repository is
public, but the unauthenticated rate limit is not worth living with). Exits 0
only when both assets are present and match exactly.
"""

from __future__ import annotations

import hashlib
import json
import os
import re
import sys
import urllib.request

REPO = "mo12st/Bocchi-The-Music-Player"
MODELS_KT = "app/src/main/java/com/bocchi/player/playback/smart/AutomixModels.kt"

# Model(NAME, bytes, "sha256") — the three arguments are written one per line in
# the source, so a small reader beats a regex that has to survive reformatting.
MODEL_BLOCK = re.compile(r"Model\(\s*([^,]+),\s*([\d_]+),\s*\"([0-9a-f]{64})\",?\s*\)", re.S)
ASSET_NAME = re.compile(r"MODEL_ASSET\s*=\s*\"([^\"]+)\"")
# The file names live in the trackers, and AutomixModels refers to them as
# BeatTracker.MODEL_ASSET, so both halves are needed to know what to look for.
TRACKER_FILES = (
    "shared/src/jvmSharedMain/kotlin/com/bocchi/player/playback/smart/BeatTracker.kt",
    "shared/src/jvmSharedMain/kotlin/com/bocchi/player/playback/smart/VocalTracker.kt",
)


def api(url: str) -> dict:
    request = urllib.request.Request(url, headers={"Accept": "application/vnd.github+json"})
    token = os.environ.get("GITHUB_TOKEN")
    if token:
        request.add_header("Authorization", f"Bearer {token}")
    with urllib.request.urlopen(request, timeout=30) as response:
        return json.load(response)


def download(url: str) -> tuple[int, str]:
    request = urllib.request.Request(url)
    token = os.environ.get("GITHUB_TOKEN")
    if token:
        request.add_header("Authorization", f"Bearer {token}")
    digest = hashlib.sha256()
    size = 0
    with urllib.request.urlopen(request, timeout=120) as response:
        while True:
            chunk = response.read(65536)
            if not chunk:
                break
            digest.update(chunk)
            size += len(chunk)
    return size, digest.hexdigest()


def asset_names() -> dict[str, str]:
    """File name per tracker, read from the tracker sources themselves."""
    names: dict[str, str] = {}
    for path in TRACKER_FILES:
        try:
            found = ASSET_NAME.search(open(path, encoding="utf-8").read())
        except OSError:
            continue
        if found:
            names[path.rsplit("/", 1)[-1].removesuffix(".kt")] = found.group(1)
    return names


def expected_models(source: str) -> list[tuple[str, int, str]]:
    """The two models, with their file names resolved through the trackers."""
    known = asset_names()
    found = []
    for reference, size, sha in MODEL_BLOCK.findall(source):
        owner = reference.strip().split(".")[0]
        name = known.get(owner)
        if name is None:
            print(f"FAIL: no model name known for {reference.strip()}")
            continue
        found.append((name, int(size.replace("_", "")), sha))
    return found


def main(argv: list[str]) -> int:
    source = open(MODELS_KT, encoding="utf-8").read()
    models = expected_models(source)
    if len(models) != 2:
        print(f"FAIL: expected two models in {MODELS_KT}, found {len(models)}")
        return 1

    tag = argv[1] if len(argv) > 1 else "latest"
    endpoint = (
        f"https://api.github.com/repos/{REPO}/releases/latest"
        if tag == "latest"
        else f"https://api.github.com/repos/{REPO}/releases/tags/{tag}"
    )
    try:
        release = api(endpoint)
    except Exception as error:  # noqa: BLE001 - a missing release is a verdict, not a crash
        print(f"FAIL: cannot read release {tag}: {type(error).__name__}")
        return 1

    assets = {asset["name"]: asset for asset in release.get("assets", [])}
    print(f"release {release.get('tag_name')} ({len(assets)} assets)")
    ok = True
    for name, size, sha in models:
        asset = assets.get(f"model_{name}")
        if asset is None:
            print(f"  MISSING  model_{name}")
            ok = False
            continue
        if asset["size"] != size:
            print(f"  SIZE     model_{name}: release has {asset['size']}, app expects {size}")
            ok = False
            continue
        got_size, got_sha = download(asset["browser_download_url"])
        if got_size != size or got_sha != sha:
            print(f"  HASH     model_{name}: {got_size} bytes {got_sha}")
            print(f"           app expects {size} bytes {sha}")
            ok = False
            continue
        print(f"  OK       model_{name}  {size} bytes  {sha}")

    print("PASS" if ok else "FAIL")
    return 0 if ok else 1


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
