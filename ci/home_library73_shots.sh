#!/usr/bin/env bash
# 0073 photographed: only the Library frames the header defect withheld - the
# grid, the alphabet strip on the Songs shelf, the playing mark in both views and
# paused, the light look, and the page with the phone's music gone.
set -u
SHOTS_ONLY=library73
export SHOTS_ONLY
exec bash ci/ig_chain_shots.sh "$@"
