#!/usr/bin/env bash
# Profile, the Settings entry from it, Settings end and Appearance: small screen, en, look INSTAGRAM, 1.3.
set -u
SHOTS_ONLY=profileset
PROFILE=small
APPLANG=en
LOOK=INSTAGRAM
export SHOTS_ONLY PROFILE APPLANG LOOK
exec bash ci/ig_chain_shots.sh "$@"
