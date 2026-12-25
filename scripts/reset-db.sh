#!/usr/bin/env bash
# Deletes the development database, creates it again and downloads the raw data: scripts/db-down.sh and scripts/import-raw.sh in one.
# Refines nothing, for that run scripts/refine.sh afterwards.
#
#   scripts/reset-db.sh                     all sources
#   scripts/reset-db.sh areas amenities     only some
set -euo pipefail
cd "$(dirname "$0")/.."

# First, so that a build error does not leave an empty database
echo "Checking the build ..."
./gradlew --quiet --console=plain clean :app:classes

scripts/db-down.sh
scripts/import-raw.sh "$@"
