-- Used by scripts/public/recreate.sh. Deletes our tables and views in the schema public, also the history of Flyway, so that it
-- creates everything again. Not DROP SCHEMA public CASCADE: PostGIS is in there, and all locations in the schema raw would go with it.
SET LOCAL client_min_messages = warning;
DROP SCHEMA IF EXISTS intake CASCADE; -- the intermediate results of the places
DO $$
DECLARE
    item record;
BEGIN
    FOR item IN
        SELECT c.relname, CASE c.relkind WHEN 'v' THEN 'VIEW' WHEN 'm' THEN 'MATERIALIZED VIEW' ELSE 'TABLE' END AS type
        FROM pg_class c
        WHERE c.relnamespace = 'public'::regnamespace AND c.relkind IN ('r', 'p', 'v', 'm')
            AND NOT EXISTS (SELECT FROM pg_depend d WHERE d.classid = 'pg_class'::regclass AND d.objid = c.oid AND d.deptype = 'e')
    LOOP
        -- Can be gone already, with one it belonged to
        IF to_regclass(format('public.%I', item.relname)) IS NOT NULL THEN
            EXECUTE format('DROP %s public.%I CASCADE', item.type, item.relname);
        END IF;
    END LOOP;
END $$;
