#!/usr/bin/env bash
# Makes the finished tables from the raw data, downloads nothing. First areas, population and energy, then the places:
# hides and merges duplicates, adds school types, applies data/amenity-corrections.csv. Warns if a step made the data worse.
# Needed after scripts/raw/import.sh and after changing a rule or a correction.
#
#   scripts/public/refine.sh                      everything
#   scripts/public/refine.sh schools              only schools, the rest stays as it is. Much faster
#   scripts/public/refine.sh 08136065             only the places in Schwäbisch Gmünd. 08136 would be the district, 08 the state
#   scripts/public/refine.sh schools 08136        both
#   scripts/public/refine.sh population           only this table. Also: areas, wind_turbines, solar_parks, battery_storages
#
# To try out a change first, add --dry-run to any of these. It does the same, shows what would become better or worse with examples,
# and then takes everything back:
#
#   scripts/public/refine.sh schools 08136 --dry-run
set -euo pipefail
cd "$(dirname "$0")/../.."

./gradlew --quiet --console=plain :app:bootRun --args="refine $*"
