#!/usr/bin/env bash
# Starts the database if needed, creates the tables and downloads the raw data. Refines nothing, for that run scripts/public/refine.sh.
# Can run again at any time: it then only saves what is new or has changed.
#
#   scripts/raw/import.sh                       all sources
#   scripts/raw/import.sh areas amenities       only some
#
# There are: areas, population, municipality_changes (who belongs to whom today, for population and energy), wind_turbines, solar_parks, battery_storages, amenities, charging_stations, hospitals,
# official_schools (knows the types of schools)
set -euo pipefail
cd "$(dirname "$0")/../.."
source scripts/lib.sh

# clean removes files duplicated by iCloud
echo "Building ..."
./gradlew --quiet --console=plain clean :app:classes

start_db

echo "Creating the tables and downloading the raw data ..."
only=""
if [ $# -gt 0 ]; then only="--only $(IFS=,; echo "$*")"; fi
./gradlew --quiet --console=plain :app:bootRun --args="import --raw-only $only"
