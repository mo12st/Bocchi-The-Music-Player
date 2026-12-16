#!/usr/bin/env bash
# Settings and Appearance, Arabic, font 1.3, on three screen profiles.
set -u
SHOTS_ONLY=profiles
export SHOTS_ONLY
exec bash ci/ig_chain_shots.sh "$@"
