# SQL-Abfragen

**Stand:** 23.12.2026 · erzeugt aus dem Python-Code (`backend/src/nachbarblick/adapters/database/`)

- Platzhalter: `%s` und `%(name)s` sind Parameter → in Spring `:name`
- `{…}` = Baustein, der im Code eingesetzt wird
- `boundary_simplified` nur für die Anzeige, `boundary` für „liegt darin?“ und Abstände

## Gebiete lesen (`regions.py`)

### Kreise
Ein Kreis: statt `ORDER BY` → `WHERE key = %s`
```sql
SELECT key, name, state, district_type, status, population, area_km2::float8 AS area_km2, ST_Y(label_point) AS lat, ST_X(label_point) AS lon,
    ST_XMin(boundary) AS west, ST_YMin(boundary) AS south, ST_XMax(boundary) AS east, ST_YMax(boundary) AS north
    FROM districts LEFT JOIN LATERAL (
        SELECT CASE WHEN count(population) = count(*) THEN sum(population)::int END AS population
        FROM municipalities LEFT JOIN LATERAL (
        SELECT total AS population FROM population WHERE municipality_key = municipalities.key ORDER BY date DESC LIMIT 1
    ) AS latest ON true WHERE district_key = districts.key
    ) AS summed ON true
    ORDER BY name, key
```

### Gemeinden eines Kreises oder Landes
```sql
SELECT key, name, population, area_km2::float8 AS area_km2, data_date, ST_Y(label_point) AS lat, ST_X(label_point) AS lon,
    ST_XMin(boundary) AS west, ST_YMin(boundary) AS south, ST_XMax(boundary) AS east, ST_YMax(boundary) AS north FROM municipalities LEFT JOIN LATERAL (
        SELECT total AS population FROM population WHERE municipality_key = municipalities.key ORDER BY date DESC LIMIT 1
    ) AS latest ON true
    WHERE starts_with(key, %s) ORDER BY name, key
```

### Kartenkachel
Parameter: z, x, y
```sql
WITH tile AS (SELECT ST_TileEnvelope(%s, %s, %s) AS area),
    shapes AS (
        SELECT key, district_key, name,
            ST_AsMVTGeom(ST_Transform(boundary_simplified, 3857), tile.area, 4096, 64) AS shape
        FROM municipalities, tile
        WHERE boundary && ST_Transform(ST_Expand(tile.area, (ST_XMax(tile.area) - ST_XMin(tile.area)) * 64 / 4096), 4326)
    )
    SELECT ST_AsMVT(shapes, 'municipalities', 4096, 'shape') AS tile FROM shapes WHERE shape IS NOT NULL
```

### Gemeinde zu Punkten
Parameter: Liste der Längen, Liste der Breiten · `nr` = Position, ab 1
```sql
SELECT p.nr, key, name, population, area_km2::float8 AS area_km2, data_date, ST_Y(label_point) AS lat, ST_X(label_point) AS lon,
    ST_XMin(boundary) AS west, ST_YMin(boundary) AS south, ST_XMax(boundary) AS east, ST_YMax(boundary) AS north FROM municipalities LEFT JOIN LATERAL (
        SELECT total AS population FROM population WHERE municipality_key = municipalities.key ORDER BY date DESC LIMIT 1
    ) AS latest ON true
    JOIN unnest(%s::float8[], %s::float8[]) WITH ORDINALITY AS p(x, y, nr)
    ON ST_Covers(boundary, ST_SetSRID(ST_MakePoint(p.x, p.y), 4326))
```

### Suche nach Name (Gemeinden)
Parameter: Suchtext, Suchtext, Anzahl · Kreise genauso mit der Kreis-Abfrage
```sql
SELECT key, name, population, area_km2::float8 AS area_km2, data_date, ST_Y(label_point) AS lat, ST_X(label_point) AS lon,
    ST_XMin(boundary) AS west, ST_YMin(boundary) AS south, ST_XMax(boundary) AS east, ST_YMax(boundary) AS north FROM municipalities LEFT JOIN LATERAL (
        SELECT total AS population FROM population WHERE municipality_key = municipalities.key ORDER BY date DESC LIMIT 1
    ) AS latest ON true
WHERE position(' ' || replace(replace(replace(replace(translate(lower(%s::text), '-(/', '   '), 'ä', 'ae'), 'ö', 'oe'), 'ü', 'ue'), 'ß', 'ss') IN ' ' || replace(replace(replace(replace(translate(lower(name), '-(/', '   '), 'ä', 'ae'), 'ö', 'oe'), 'ü', 'ue'), 'ß', 'ss')) > 0
    ORDER BY starts_with(replace(replace(replace(replace(translate(lower(name), '-(/', '   '), 'ä', 'ae'), 'ö', 'oe'), 'ü', 'ue'), 'ß', 'ss'), replace(replace(replace(replace(translate(lower(%s::text), '-(/', '   '), 'ä', 'ae'), 'ö', 'oe'), 'ü', 'ue'), 'ß', 'ss')) DESC, population DESC NULLS LAST, name LIMIT %s
```

## Gebiete schreiben (`areas.py`)

### Kreis
```sql
INSERT INTO districts AS old (key, source_id, name, state, district_type, status, area_km2, label_point, boundary, boundary_simplified)
        VALUES (%(key)s, %(source_id)s, %(name)s, %(state)s, %(district_type)s, %(status)s, %(area_km2)s, ST_SetSRID(ST_MakePoint(%(lon)s, %(lat)s), 4326),
    ST_Multi(ST_SetSRID(ST_GeomFromGeoJSON(%(boundary)s), 4326)),
    ST_Multi(ST_SetSRID(ST_GeomFromGeoJSON(%(boundary_simplified)s), 4326)))
        ON CONFLICT (key) DO UPDATE SET source_id = excluded.source_id, name = excluded.name, state = excluded.state, district_type = excluded.district_type, area_km2 = excluded.area_km2, label_point = excluded.label_point, boundary = excluded.boundary, boundary_simplified = excluded.boundary_simplified
        WHERE (old.source_id, old.name, old.state, old.district_type, old.area_km2, old.label_point, old.boundary, old.boundary_simplified) IS DISTINCT FROM (excluded.source_id, excluded.name, excluded.state, excluded.district_type, excluded.area_km2, excluded.label_point, excluded.boundary, excluded.boundary_simplified)
        RETURNING xmax = 0 AS is_new
```

### Gemeinde
```sql
INSERT INTO municipalities AS old (key, source_id, name, district_key, area_km2, data_date, label_point, boundary, boundary_simplified)
        VALUES (%(key)s, %(source_id)s, %(name)s, %(district_key)s, %(area_km2)s, %(data_date)s, ST_SetSRID(ST_MakePoint(%(lon)s, %(lat)s), 4326),
    ST_Multi(ST_SetSRID(ST_GeomFromGeoJSON(%(boundary)s), 4326)),
    ST_Multi(ST_SetSRID(ST_GeomFromGeoJSON(%(boundary_simplified)s), 4326)))
        ON CONFLICT (key) DO UPDATE SET source_id = excluded.source_id, name = excluded.name, district_key = excluded.district_key, area_km2 = excluded.area_km2, data_date = excluded.data_date, label_point = excluded.label_point, boundary = excluded.boundary, boundary_simplified = excluded.boundary_simplified
        WHERE (old.source_id, old.name, old.district_key, old.area_km2, old.data_date, old.label_point, old.boundary, old.boundary_simplified) IS DISTINCT FROM (excluded.source_id, excluded.name, excluded.district_key, excluded.area_km2, excluded.data_date, excluded.label_point, excluded.boundary, excluded.boundary_simplified)
        RETURNING xmax = 0 AS is_new
```

## Einwohner schreiben (`population.py`)

### `municipality_keys`
```sql
SELECT key FROM municipalities
```

### `save`
```sql
CREATE TEMP TABLE fetched (municipality_key char(8), date date, total integer) ON COMMIT DROP
```

### `save`
```sql
ANALYZE fetched
```

### `save`
```sql
COPY fetched FROM STDIN
```

### `save`
```sql
WITH saved AS (
    INSERT INTO population AS p (municipality_key, date, total, source_id)
    SELECT municipality_key, date, total, %s FROM fetched
    ON CONFLICT (municipality_key, date) DO UPDATE SET total = excluded.total, source_id = excluded.source_id
    WHERE (p.total, p.source_id) IS DISTINCT FROM (excluded.total, excluded.source_id)
    RETURNING xmax = 0 AS is_new)
SELECT count(*) FILTER (WHERE is_new) AS new, count(*) FILTER (WHERE NOT is_new) AS changed FROM saved
```

### `save`
```sql
SELECT count(*) AS n FROM population p WHERE source_id = %s
AND NOT EXISTS (SELECT FROM fetched f WHERE f.municipality_key = p.municipality_key AND f.date = p.date)
```

## Verlauf lesen (`metric_history.py`)

### `history`
```sql
SELECT extract(year FROM v.date)::int AS year, v.{column}::float8 AS value, s.id, s.name, s.url, s.license, s.attribution
FROM {table} v JOIN sources s ON s.id = v.source_id
WHERE v.municipality_key = %s AND v.{column} IS NOT NULL ORDER BY v.date
```

## Energie-Vorhaben (`energy_projects.py`)

### Grundabfrage `PROJECT`
`VISIBLE` = `p.status <> 'decommissioned'` · `HERE` = `ST_SetSRID(ST_MakePoint(%(lon)s, %(lat)s), 4326)::geography`
```sql
SELECT p.id, p.external_id, p.type, p.name, p.municipality_key, p.status, p.expected_start, p.source_url,
        {distance} AS distance_km,
        coalesce(json_agg(json_build_object(
            'external_id', t.external_id, 'lat', ST_Y(t.location), 'lon', ST_X(t.location),
            'hub_height_m', t.hub_height_m, 'rotor_diameter_m', t.rotor_diameter_m, 'power_mw', t.power_mw
        ) ORDER BY t.external_id) FILTER (WHERE t.external_id IS NOT NULL), '[]') AS turbines
    FROM energy_projects p LEFT JOIN wind_turbines t ON t.energy_project_id = p.id AND t.missing_since IS NULL
    WHERE p.missing_since IS NULL AND {where}
    GROUP BY p.id ORDER BY {order}
```

### `near`
```sql
{VISIBLE} AND p.id IN (SELECT energy_project_id FROM wind_turbines
WHERE missing_since IS NULL AND ST_DWithin(location::geography, {HERE}, %(radius_m)s))
```

### `in_municipality`
```sql
{VISIBLE} AND (p.municipality_key = %(key)s OR p.id IN (
SELECT w.energy_project_id FROM wind_turbines w JOIN municipalities m ON ST_Covers(m.boundary, w.location)
WHERE m.key = %(key)s AND w.missing_since IS NULL))
```

### `without_location`
```sql
{VISIBLE} AND p.municipality_key = %(key)s AND NOT EXISTS (SELECT FROM wind_turbines w
WHERE w.energy_project_id = p.id AND w.missing_since IS NULL AND w.location IS NOT NULL)
```

### `coverage`
```sql
SELECT s.*, c.last_fetched FROM source_coverage c JOIN sources s ON s.id = c.source_id
WHERE c.municipality_key = %(key)s AND c.status = 'available' AND c.last_fetched IS NOT NULL
ORDER BY c.last_fetched LIMIT 1
```

### `start_run`
```sql
INSERT INTO import_runs (importer, source_id, district_key) VALUES ('energy_projects', %s, %s) RETURNING id
```

### `fail_run`
```sql
UPDATE import_runs SET finished = now(), result = 'failed', error = %s WHERE id = %s
```

### `save`
```sql
UPDATE energy_projects SET missing_since = now()
WHERE source_id = %s AND external_id = ANY(%s) AND missing_since IS NULL
```

### `save`
```sql
UPDATE energy_projects SET last_seen = now() WHERE source_id = %s AND external_id = ANY(%s)
```

### `save`
```sql
INSERT INTO source_coverage (source_id, municipality_key, status, last_checked, last_fetched)
SELECT %s, key, 'available', now(), now() FROM municipalities WHERE district_key = %s
ON CONFLICT (source_id, municipality_key) DO UPDATE
SET status = 'available', last_checked = now(), last_fetched = now()
```

### `save`
```sql
UPDATE import_runs SET finished = now(), result = 'ok', new = %s, changed = %s, missing = %s WHERE id = %s
```

### `save`
```sql
UPDATE wind_turbines SET missing_since = now()
WHERE energy_project_id = %s AND missing_since IS NULL AND external_id <> ALL(%s)
```

### `save`
```sql
INSERT INTO import_issues (run_id, external_id, reason) VALUES (%s, %s, %s)
```

### `save`
```sql
INSERT INTO wind_turbines (source_id, external_id, energy_project_id, location, hub_height_m, rotor_diameter_m, power_mw)
VALUES (%s, %s, %s, ST_SetSRID(ST_MakePoint(%s::float8, %s::float8), 4326), %s, %s, %s)
ON CONFLICT (external_id) DO UPDATE
SET source_id = excluded.source_id, energy_project_id = excluded.energy_project_id,
    location = excluded.location, hub_height_m = excluded.hub_height_m, rotor_diameter_m = excluded.rotor_diameter_m, power_mw = excluded.power_mw, missing_since = NULL
```

### `save`
```sql
INSERT INTO energy_projects (source_id, external_id, type, name, municipality_key, status, expected_start, source_url)
VALUES (%s, %s, %s, %s, %s, %s, %s, %s) ON CONFLICT (source_id, external_id) DO UPDATE
SET type = excluded.type, name = excluded.name, municipality_key = excluded.municipality_key,
    status = excluded.status, expected_start = excluded.expected_start,
    source_url = excluded.source_url, updated_at = now(), missing_since = NULL
RETURNING id
```

### `districts_near`
```sql
SELECT other.key FROM districts d JOIN districts other
ON ST_DWithin(d.boundary_simplified::geography, other.boundary_simplified::geography, %(m)s)
WHERE d.key = %(key)s ORDER BY other.key
```

### `distances_to_municipality_km`
```sql
SELECT ST_Distance(m.boundary::geography, ST_SetSRID(ST_MakePoint(p.x, p.y), 4326)::geography) / 1000 AS km
FROM unnest(%(keys)s::text[], %(x)s::float8[], %(y)s::float8[]) WITH ORDINALITY AS p(key, x, y, nr)
LEFT JOIN municipalities m ON m.key = p.key ORDER BY p.nr
```

### `distances_to_district_km`
```sql
SELECT ST_Distance(d.boundary::geography, ST_SetSRID(ST_MakePoint(p.x, p.y), 4326)::geography) / 1000 AS km
FROM unnest(%(x)s::float8[], %(y)s::float8[]) WITH ORDINALITY AS p(x, y, nr)
JOIN districts d ON d.key = %(key)s ORDER BY p.nr
```

## Protokoll der Importe (`import_runs.py`)

### `start`
```sql
INSERT INTO import_runs (importer, source_id) VALUES (%s, %s) RETURNING id
```

### `finish`
```sql
UPDATE import_runs SET finished = now(), result = 'ok', new = %s, changed = %s, missing = %s WHERE id = %s
```

### `fail`
```sql
UPDATE import_runs SET finished = now(), result = 'failed', error = %s WHERE id = %s
```

## Quellen (`sources.py`)

### `save_source`
```sql
INSERT INTO sources (id, name, url, license, attribution) VALUES (%s, %s, %s, %s, %s) ON CONFLICT (id) DO UPDATE
SET name = excluded.name, url = excluded.url, license = excluded.license, attribution = excluded.attribution
```
