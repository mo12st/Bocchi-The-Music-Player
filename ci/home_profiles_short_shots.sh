#!/usr/bin/env bash
# Settings and Appearance, Arabic, font 1.3, on the short screen.
set -u
SHOTS_ONLY=profiles
PROFILE=short
export SHOTS_ONLY PROFILE
exec bash ci/ig_chain_shots.sh "$@"
