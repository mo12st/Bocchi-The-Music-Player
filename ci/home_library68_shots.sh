#!/usr/bin/env bash
# 0068 photographed: the Library page's filter over its own rows, the list/grid
# switch on the same items, and portrait covers on the Artists shelf, in dark,
# light, Arabic and at font scale 1.3, with a row's tap, its long press and the
# Back that follows.
set -u
SHOTS_ONLY=library68
export SHOTS_ONLY
exec bash ci/ig_chain_shots.sh "$@"
