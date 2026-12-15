#!/usr/bin/env bash
# Three frames of Home, for a rebuild that only needs Home looked at.
# The full chain script is the default; this one sets SHOTS_ONLY so that script
# shoots the three Home frames and stops, which turns a 70-minute run into a
# 15-minute one.
set -u
SHOTS_ONLY=home
export SHOTS_ONLY
exec bash ci/ig_chain_shots.sh "$@"
