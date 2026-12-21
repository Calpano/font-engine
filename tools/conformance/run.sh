#!/bin/sh
# Compiles, and compares with HarfBuzz over all fonts of cloudeurope.eu: run.sh <cloudeurope.eu> <work folder>
set -e
cd "$(dirname "$0")/../.."
mvn -o -q test-compile -pl font-engine
exec uv run -q --no-project --with uharfbuzz python tools/conformance/compare.py "$1/data/fonts.json" "$2" "$1/.cache/google-fonts" "$1/.cache/upstream"
