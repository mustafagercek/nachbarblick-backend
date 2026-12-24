#!/usr/bin/env bash
# Refines the imported places again: hides and merges duplicates, adds school types, applies data/amenity-corrections.csv.
# Checks the quality after each step and warns if it got worse.
# Downloads nothing. Runs by itself after each import of places, so it is only needed after changing a rule or a correction.
#
#   scripts/refine.sh                      everything
#   scripts/refine.sh 08136065             only Schwäbisch Gmünd, the rest keeps its findings
#   scripts/refine.sh 08136 08111          only these districts. 08 would be a whole state
set -euo pipefail
cd "$(dirname "$0")/.."

areas=$(IFS=,; echo "$*")
./gradlew --quiet --console=plain :app:bootRun --args="refine${areas:+ --area $areas}"
