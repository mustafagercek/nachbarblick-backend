#!/usr/bin/env bash
# Deletes the data of single importers and imports it again. If the import fails, the old data stays.
# For newer data this is not needed, a normal import is enough.
#
#   scripts/reimport.sh wind_turbines
#   scripts/reimport.sh population wind_turbines
#
# Importers: population, wind_turbines, solar_parks, battery_storages, amenities, charging_stations, hospitals
# Not possible for areas, because all other data refers to them: scripts/reset-db.sh
set -euo pipefail
cd "$(dirname "$0")/.."

if [ $# = 0 ]; then
    echo "Which data? For example: scripts/reimport.sh wind_turbines" >&2
    echo "There are: population, wind_turbines, solar_parks, battery_storages, amenities, charging_stations, hospitals" >&2
    exit 1
fi

names=$(IFS=,; echo "$*")
./gradlew --quiet --console=plain :app:bootRun --args="import --fresh --only $names"
