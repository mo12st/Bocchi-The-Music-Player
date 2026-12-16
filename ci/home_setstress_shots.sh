#!/usr/bin/env bash
# The Settings page in the three states most likely to break it: large text,
# Arabic, and a section page opened from the list.
set -u
SHOTS_ONLY=setstress
export SHOTS_ONLY
exec bash ci/ig_chain_shots.sh "$@"
