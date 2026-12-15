#!/usr/bin/env bash
# Two frames of Home that need a device with listening history on it: the artist
# circles the mockup opens with, dark and light, plus one frame at the end of
# Home's list to measure whether the last row clears the floating bar.
#
# The three-frame Home run could not show the circles because the Replay summary
# it draws from was empty on a fresh emulator. This mode plays real tracks
# through the app's own player first, then shoots.
set -u
SHOTS_ONLY=history
export SHOTS_ONLY
exec bash ci/ig_chain_shots.sh "$@"
