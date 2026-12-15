#!/usr/bin/env bash
# One scroll below the post, for the two entries 0059 moved under it: are
# Continue listening and the Replay pill clear of the floating chrome there, and
# do their own controls still work from where they now sit.
set -u
SHOTS_ONLY=scroll
export SHOTS_ONLY
exec bash ci/ig_chain_shots.sh "$@"
