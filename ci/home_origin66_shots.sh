#!/usr/bin/env bash
# 0066 photographed: a mood page opened from a tile on Search comes back to
# Search, a card opened on Discover comes back to Discover, and a playlist opened
# from inside the mood comes back to the mood before it comes back to the tab the
# session started on. Cold Search and the Device results are smoke-tested on the
# same build.
set -u
SHOTS_ONLY=origin66
export SHOTS_ONLY
exec bash ci/ig_chain_shots.sh "$@"
