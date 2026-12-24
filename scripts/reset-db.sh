#!/usr/bin/env bash
# Deletes the development database, creates it again, imports the data and refines the places.
#
#   scripts/reset-db.sh                            all importers
#   scripts/reset-db.sh --only areas,population    only some
set -euo pipefail
cd "$(dirname "$0")/.."

# First, so that a build error does not leave an empty database. clean removes files duplicated by iCloud
echo "Building ..."
./gradlew --quiet --console=plain clean :app:classes

echo "Deleting the development database ..."
docker compose down --volumes

echo "Starting an empty one ..."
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

echo "Creating the tables and importing ..."
./gradlew --quiet --console=plain :app:bootRun --args="import $*"
