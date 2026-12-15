#!/usr/bin/env bash
# One diagnostic frame: does 0058's first-run circle row appear once the Library
# tab has been opened? The fallback reads the device's artists out of the Library
# page state, so this separates a broken row from a row that needs that state to
# have loaded. Nothing is played.
set -u
SHOTS_ONLY=localafterlib
export SHOTS_ONLY
exec bash ci/ig_chain_shots.sh "$@"
