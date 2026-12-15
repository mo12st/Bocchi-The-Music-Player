#!/usr/bin/env bash
# One frame of the Library's playing row, with the dump that says what the row
# carries, on the same 1.0.28 build the Library acceptance used.
set -u
SHOTS_ONLY=playing_mark
export SHOTS_ONLY
exec bash ci/ig_chain_shots.sh "$@"
