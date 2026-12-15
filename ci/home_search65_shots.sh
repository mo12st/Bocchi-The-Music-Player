#!/usr/bin/env bash
# 0065 photographed: Search cold with no keyboard and the chips clear of the bar's
# band, in Arabic first, dark and light; one labelled tile tapped from the cold
# page with its destination checked for content rather than a title; the back path
# to the grid; a deliberate tap on the field and a Device query; and Cyberpunk's
# own Search.
set -u
SHOTS_ONLY=search65
export SHOTS_ONLY
exec bash ci/ig_chain_shots.sh "$@"
