#!/usr/bin/env bash
# 0071 photographed on the page the Library tab actually opens: the phone's own
# music under the look, with the filter, the list/grid switch, the sort, the
# Artists covers and the playing track marked.
set -u
SHOTS_ONLY=library71
export SHOTS_ONLY
exec bash ci/ig_chain_shots.sh "$@"
