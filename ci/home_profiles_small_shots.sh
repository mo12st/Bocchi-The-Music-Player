#!/usr/bin/env bash
# Settings and Appearance, Arabic, font 1.3, on the small screen.
set -u
SHOTS_ONLY=profiles
PROFILE=small
export SHOTS_ONLY PROFILE
exec bash ci/ig_chain_shots.sh "$@"
