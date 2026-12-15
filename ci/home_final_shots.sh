#!/usr/bin/env bash
# The whole Home check on one build, in the order the questions have to be asked:
# a cold Local launch with tagged tracks and nothing played, the destination of a
# tapped circle, and a populated Home whose circles and post sit above Continue
# listening and the Replay pill.
set -u
SHOTS_ONLY=final
export SHOTS_ONLY
exec bash ci/ig_chain_shots.sh "$@"
