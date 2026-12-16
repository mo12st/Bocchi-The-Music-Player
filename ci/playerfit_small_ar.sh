#!/usr/bin/env bash
# The player at 1.0 and 1.3 and a coverless file: small screen, ar.
set -u
SHOTS_ONLY=playerfit
PROFILE=small
APPLANG=ar
export SHOTS_ONLY PROFILE APPLANG
exec bash ci/ig_chain_shots.sh "$@"
