#!/usr/bin/env bash
# Empties the finished tables (schema public), their columns stay. The raw data stays too, so nothing has to be downloaded again.
# Fill them again with scripts/public/refine.sh.
#
#   scripts/public/clear.sh                      all tables, also the log of past imports (import_runs)
#   scripts/public/clear.sh population           only this one
#   scripts/public/clear.sh intake_amenities     only the places. schools, doctors etc. are views on the intake_ tables
#
# Tables that refer to a cleared one are emptied too, they are listed as "truncate cascades to".
set -euo pipefail
cd "$(dirname "$0")/../.."
source scripts/lib.sh

for name in "$@"; do
    if ! [[ "$name" =~ ^[a-z_]+$ ]]; then
        echo "Not a table: $name" >&2
        exit 1
    fi
done

start_db
echo "Clearing ${*:-all tables} ..."
# spatial_ref_sys belongs to PostGIS, flyway_schema_history says which migrations ran
run_sql --set names="$*" <<'SQL'
SELECT set_config('clear.names', :'names', true) \g /dev/null
DO $$
DECLARE
    wanted text[] := string_to_array(nullif(current_setting('clear.names'), ''), ' ');
    known  text[] := ARRAY(SELECT tablename::text FROM pg_tables
        WHERE schemaname = 'public' AND tablename NOT IN ('spatial_ref_sys', 'flyway_schema_history') ORDER BY tablename);
    chosen text[] := coalesce(wanted, known);
BEGIN
    IF NOT chosen <@ known THEN
        RAISE EXCEPTION 'Unknown table in: %. There are: %', array_to_string(chosen, ', '), array_to_string(known, ', ');
    END IF;
    IF cardinality(chosen) > 0 THEN
        EXECUTE (SELECT 'TRUNCATE ' || string_agg(format('public.%I', name), ', ') || ' RESTART IDENTITY CASCADE' FROM unnest(chosen) name);
    END IF;
END $$;
SQL
echo "Cleared, the raw data is still there. Next: scripts/public/refine.sh"
