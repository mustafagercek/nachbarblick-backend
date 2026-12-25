#!/usr/bin/env bash
# Deletes the finished tables (schema public) and creates them again from V1__init.sql and R__refined.sql, empty.
# For trying out other columns: change the SQL file, run this, then scripts/public/refine.sh. The raw data stays, no download.
#
#   scripts/public/recreate.sh
#
# After a change in V1__init.sql the app and the other scripts do not start until this has run. After a change in R__refined.sql
# it is not needed, scripts/public/refine.sh is enough. Changes to tables in the schema raw need scripts/db/reset.sh.
set -euo pipefail
cd "$(dirname "$0")/../.."
source scripts/lib.sh

migrations=pipelines/src/main/resources/db/migration

# First, so that a mistake does not leave us without tables
echo "Checking the build ..."
./gradlew --quiet --console=plain :app:classes
start_db
echo "Trying out the SQL files ..."
{
    cat scripts/public/drop-tables.sql "$migrations/V1__init.sql" "$migrations/R__refined.sql"
    echo "ROLLBACK; BEGIN;" # psql ends with a commit, then of nothing
} | run_sql

echo "Creating the tables again ..."
run_sql < scripts/public/drop-tables.sql
./gradlew --quiet --console=plain :app:bootRun --args="migrate"
echo "The tables are new and empty, the raw data is still there. Next: scripts/public/refine.sh"
