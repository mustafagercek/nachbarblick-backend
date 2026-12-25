#!/usr/bin/env bash
# Stops the development database and deletes it with all its data. scripts/raw/import.sh creates it again.
#
#   scripts/db/down.sh
set -euo pipefail
cd "$(dirname "$0")/../.."

docker compose down --volumes
echo "The database is gone. Next: scripts/raw/import.sh"
