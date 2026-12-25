#!/usr/bin/env bash
# Refines the imported places again: hides and merges duplicates, adds school types, applies data/amenity-corrections.csv.
# Checks the quality after each step and warns if it got worse.
# Downloads nothing. Runs by itself after each import of places, so it is only needed after changing a rule or a correction.
#
#   scripts/refine.sh                      everything
#   scripts/refine.sh schools              only schools, the rest keeps its findings. Much faster
#   scripts/refine.sh 08136065             only Schwäbisch Gmünd. 08136 would be the district, 08 the state
#   scripts/refine.sh schools 08136        both
set -euo pipefail
cd "$(dirname "$0")/.."

./gradlew --quiet --console=plain :app:bootRun --args="refine $*"
