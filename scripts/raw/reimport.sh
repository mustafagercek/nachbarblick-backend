#!/usr/bin/env bash
# Deletes the data of single importers and imports it again. If the import fails, the old data stays.
# For newer data this is not needed, a normal import is enough.
#
#   scripts/raw/reimport.sh wind_turbines
#   scripts/raw/reimport.sh population wind_turbines
#
# Importers: areas, population, wind_turbines, solar_parks, battery_storages, amenities, charging_stations, hospitals, official_schools
# Areas are only downloaded again, the finished ones are updated, because all other data refers to them.
set -euo pipefail
cd "$(dirname "$0")/../.."

if [ $# = 0 ]; then
    echo "Which data? For example: scripts/raw/reimport.sh wind_turbines" >&2
    echo "There are: areas, population, wind_turbines, solar_parks, battery_storages, amenities, charging_stations, hospitals, official_schools" >&2
    exit 1
fi

names=$(IFS=,; echo "$*")
./gradlew --quiet --console=plain :app:bootRun --args="import --fresh --only $names"
