#!/usr/bin/env bash
# 0061 to 0063 photographed: his wordmark on Home in dark, light, Arabic and at a
# large font scale, the two tabs and the other look that must keep the app's own
# mark, and the frames the record's inset is measured on.
set -u
SHOTS_ONLY=mark
export SHOTS_ONLY
exec bash ci/ig_chain_shots.sh "$@"
