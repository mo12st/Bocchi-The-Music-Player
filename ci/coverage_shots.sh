#!/usr/bin/env bash
# The three states nothing has photographed: the playing mark, the player at 1.3,
# and a track whose file carries no artwork.
set -u
SHOTS_ONLY=coverage
export SHOTS_ONLY
exec bash ci/ig_chain_shots.sh "$@"
