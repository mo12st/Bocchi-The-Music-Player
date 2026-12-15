#!/usr/bin/env bash
# 0064 photographed: Home's post byline at the default size and at 1.3, then
# Search in Arabic, dark and light, a real mood tile tap, a typed query, a source
# switch with the logcat watched, Cyberpunk's own Search, and Search with the
# network taken away.
set -u
SHOTS_ONLY=search
export SHOTS_ONLY
exec bash ci/ig_chain_shots.sh "$@"
