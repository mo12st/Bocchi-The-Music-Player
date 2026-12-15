#!/usr/bin/env bash
# The first-run circles: Home on Local, with tagged fixtures on the device and
# nothing played, in Instagram dark, Instagram light and Cyberpunk, plus one
# frame of where a circle goes.
#
# No playback happens in this run on purpose: the fallback source is the device's
# own tagged artists, and playing something first would photograph the other
# source instead.
set -u
SHOTS_ONLY=local
export SHOTS_ONLY
exec bash ci/ig_chain_shots.sh "$@"
