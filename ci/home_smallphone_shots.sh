#!/usr/bin/env bash
# The Settings page on a short screen at font scale 1.3 in Arabic.
set -u
SHOTS_ONLY=smallphone
export SHOTS_ONLY
exec bash ci/ig_chain_shots.sh "$@"
