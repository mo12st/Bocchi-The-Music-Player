#!/usr/bin/env bash
# The same build on both looks: the bar, Home, Library and Settings on CLASSIC,
# then the same four on INSTAGRAM.
set -u
SHOTS_ONLY=lookgate
export SHOTS_ONLY
exec bash ci/ig_chain_shots.sh "$@"
