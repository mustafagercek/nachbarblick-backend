#!/usr/bin/env bash
# Starts the database if needed, creates the tables and downloads the raw data. Refines nothing, for that run scripts/refine.sh.
# Can run again at any time: it then only saves what is new or has changed.
#
#   scripts/import-raw.sh                       all sources
#   scripts/import-raw.sh areas amenities       only some, areas must be there first
#
# There are: areas, population, wind_turbines, solar_parks, battery_storages, amenities, charging_stations, hospitals
set -euo pipefail
cd "$(dirname "$0")/.."

# clean removes files duplicated by iCloud
echo "Building ..."
./gradlew --quiet --console=plain clean :app:classes

echo "Starting the database ..."
docker compose up --detach
# During its first start PostgreSQL restarts once. Only afterwards it answers on the network
for attempt in {1..60}; do
    docker compose exec -T db pg_isready --quiet --host 127.0.0.1 && break
    if [ "$attempt" = 60 ]; then
        echo "The database did not start, see: docker compose logs db" >&2
        exit 1
    fi
    sleep 1
done

echo "Creating the tables and downloading the raw data ..."
only=""
if [ $# -gt 0 ]; then only="--only $(IFS=,; echo "$*")"; fi
./gradlew --quiet --console=plain :app:bootRun --args="import --raw-only $only"
