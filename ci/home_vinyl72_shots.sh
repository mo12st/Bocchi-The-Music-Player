#!/usr/bin/env bash
# 0072 photographed: the record behind the cover on the now-playing screen and in
# the mini player, playing and paused, after a track change, in dark, light,
# Arabic and at font scale 1.3, and on a track with no artwork.
set -u
SHOTS_ONLY=vinyl72
export SHOTS_ONLY
exec bash ci/ig_chain_shots.sh "$@"
