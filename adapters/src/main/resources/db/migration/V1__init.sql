-- All tables. Can run again at any time, creates only what is missing (does not change existing tables)
CREATE EXTENSION IF NOT EXISTS postgis;

-- Every table we import into has a source_id that points here
CREATE TABLE IF NOT EXISTS sources (
    id           text PRIMARY KEY,
    name         text NOT NULL,
    url          text NOT NULL,
    license      text NOT NULL,  -- e.g. dl-de/by-2-0
    attribution  text NOT NULL   -- credit we have to show
);

CREATE TABLE IF NOT EXISTS districts (
    key                  char(5) PRIMARY KEY CHECK (key ~ '^[0-9]{5}$'),
    name                 text NOT NULL,
    state                text NOT NULL,
    district_type        text CHECK (district_type IN ('rural','urban')),
    status               text NOT NULL DEFAULT 'none' CHECK (status IN ('active','planned','none')),
    area_km2             numeric(10,2),
    label_point          geometry(Point, 4326),
    boundary             geometry(MultiPolygon, 4326),
    boundary_simplified  geometry(MultiPolygon, 4326),
    source_id            text NOT NULL REFERENCES sources(id)
);

CREATE TABLE IF NOT EXISTS municipalities (
    key                  char(8) PRIMARY KEY CHECK (key ~ '^[0-9]{8}$'),
    name                 text NOT NULL,
    municipality_type    text NOT NULL CHECK (municipality_type IN ('town','municipality','unincorporated')),  -- unincorporated: belongs to no municipality, mostly forest
    district_key         char(5) NOT NULL REFERENCES districts(key),
    area_km2             numeric(10,2),
    data_date            date,  -- of area and boundary
    label_point          geometry(Point, 4326),  -- always inside, but may be in a forest
    center_point         geometry(Point, 4326),  -- set by the source, in the main place
    boundary             geometry(MultiPolygon, 4326),
    boundary_simplified  geometry(MultiPolygon, 4326),
    source_id            text NOT NULL REFERENCES sources(id),
    CHECK (left(key, 5) = district_key)
);
CREATE INDEX IF NOT EXISTS municipalities_district_idx     ON municipalities (district_key);
CREATE INDEX IF NOT EXISTS municipalities_boundary_idx     ON municipalities USING gist (boundary);
CREATE INDEX IF NOT EXISTS municipalities_label_point_idx  ON municipalities USING gist (label_point);

-- Which source we have for which municipality: tells "no data" from "nothing planned"
CREATE TABLE IF NOT EXISTS source_coverage (
    source_id         text NOT NULL REFERENCES sources(id),
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key),
    status            text NOT NULL CHECK (status IN ('available','unavailable','blocked','unchecked')),
    endpoint_url      text,         -- only for local sources, e.g. the page of the official gazette
    last_checked      timestamptz,
    last_fetched      timestamptz,
    PRIMARY KEY (source_id, municipality_key)
);

CREATE TABLE IF NOT EXISTS import_runs (
    id            integer GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    importer      text NOT NULL,  -- e.g. population. One source can feed several importers
    source_id     text NOT NULL REFERENCES sources(id),
    district_key  char(5) REFERENCES districts(key),  -- empty = all of Germany
    started       timestamptz NOT NULL DEFAULT now(),
    finished      timestamptz,
    result        text NOT NULL DEFAULT 'running' CHECK (result IN ('running','ok','failed')),
    new           integer,
    changed       integer,
    missing       integer,
    error         text
);

-- For a person to look at, e.g. locations that cannot be right
CREATE TABLE IF NOT EXISTS import_issues (
    run_id       integer NOT NULL REFERENCES import_runs(id),
    external_id  text NOT NULL,
    reason       text NOT NULL
);

CREATE TABLE IF NOT EXISTS energy_projects (
    id                integer GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    external_id       text NOT NULL,
    type              text NOT NULL CHECK (type IN ('wind','solar','storage')),
    name              text NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key),  -- where most of it stands
    status            text NOT NULL CHECK (status IN ('planned','approved','operating','decommissioned')),
    expected_start    date,
    source_url        text,
    first_seen        timestamptz NOT NULL DEFAULT now(),
    last_seen         timestamptz NOT NULL DEFAULT now(),
    updated_at        timestamptz NOT NULL DEFAULT now(),  -- set by the import, only when a value really changed (turbines too)
    missing_since     timestamptz,       -- no longer in the source
    source_id         text NOT NULL REFERENCES sources(id),
    UNIQUE (source_id, external_id)
);
CREATE INDEX IF NOT EXISTS energy_projects_municipality_idx ON energy_projects (municipality_key);

CREATE TABLE IF NOT EXISTS wind_turbines (
    external_id       text PRIMARY KEY,
    energy_project_id integer NOT NULL REFERENCES energy_projects(id),
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key),  -- as registered. One wind park can be in several
    location          geometry(Point, 4326),  -- empty = unknown
    hub_height_m      float8,
    rotor_diameter_m  float8,
    power_mw          float8,
    missing_since     timestamptz,
    source_id         text NOT NULL REFERENCES sources(id)
);
CREATE INDEX IF NOT EXISTS wind_turbines_project_idx   ON wind_turbines (energy_project_id);
CREATE INDEX IF NOT EXISTS wind_turbines_municipality_idx ON wind_turbines (municipality_key);
CREATE INDEX IF NOT EXISTS wind_turbines_location_idx  ON wind_turbines USING gist ((location::geography));

-- Counted on a fixed day, usually 31 December. No row = no data, never 0
CREATE TABLE IF NOT EXISTS population (
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key),
    date              date NOT NULL,
    total             integer NOT NULL CHECK (total >= 0),
    average_age       float8,
    source_id         text NOT NULL REFERENCES sources(id),
    PRIMARY KEY (municipality_key, date)
);

-- Share of households in percent that can get it (not: that have it), for the whole municipality
CREATE TABLE IF NOT EXISTS broadband_coverage (
    municipality_key   char(8) NOT NULL REFERENCES municipalities(key),
    date               date NOT NULL,
    fiber_percent      float8 CHECK (fiber_percent BETWEEN 0 AND 100),
    gigabit_percent    float8 CHECK (gigabit_percent BETWEEN 0 AND 100),
    mbit_100_percent   float8 CHECK (mbit_100_percent BETWEEN 0 AND 100),
    mobile_5g_percent  float8 CHECK (mobile_5g_percent BETWEEN 0 AND 100),
    source_id          text NOT NULL REFERENCES sources(id),
    PRIMARY KEY (municipality_key, date)
);

CREATE TABLE IF NOT EXISTS solar_parks (
    external_id        text PRIMARY KEY,
    energy_project_id  integer NOT NULL REFERENCES energy_projects(id),
    municipality_key   char(8) NOT NULL REFERENCES municipalities(key),  -- as registered
    location           geometry(Point, 4326),  -- empty = unknown
    kind               text CHECK (kind IN ('open_land','roof')),
    power_mw           float8,
    area_ha            float8,
    missing_since      timestamptz,
    source_id          text NOT NULL REFERENCES sources(id)
);
CREATE INDEX IF NOT EXISTS solar_parks_project_idx   ON solar_parks (energy_project_id);
CREATE INDEX IF NOT EXISTS solar_parks_municipality_idx ON solar_parks (municipality_key);
CREATE INDEX IF NOT EXISTS solar_parks_location_idx  ON solar_parks USING gist ((location::geography));

CREATE TABLE IF NOT EXISTS battery_storages (
    external_id        text PRIMARY KEY,
    energy_project_id  integer NOT NULL REFERENCES energy_projects(id),
    municipality_key   char(8) NOT NULL REFERENCES municipalities(key),  -- as registered
    location           geometry(Point, 4326),  -- empty = unknown
    power_mw           float8,
    capacity_mwh       float8,
    missing_since      timestamptz,
    source_id          text NOT NULL REFERENCES sources(id)
);
CREATE INDEX IF NOT EXISTS battery_storages_project_idx   ON battery_storages (energy_project_id);
CREATE INDEX IF NOT EXISTS battery_storages_municipality_idx ON battery_storages (municipality_key);
CREATE INDEX IF NOT EXISTS battery_storages_location_idx  ON battery_storages USING gist ((location::geography));

-- German: Bebauungsplan. Only the current status, no history
CREATE TABLE IF NOT EXISTS development_plans (
    id                integer GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    external_id       text NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key),
    name              text NOT NULL,
    status            text NOT NULL CHECK (status IN ('started','public_display','adopted')),
    use               text CHECK (use IN ('housing','commercial','mixed','solar','other')),
    objections_until  date,
    adopted_on        date,
    area_ha           float8,
    location          geometry(Point, 4326),         -- may be approximate
    boundary          geometry(MultiPolygon, 4326),  -- often empty
    source_url        text,
    first_seen        timestamptz NOT NULL DEFAULT now(),
    last_seen         timestamptz NOT NULL DEFAULT now(),
    updated_at        timestamptz NOT NULL DEFAULT now(),  -- set by the import, only when a value really changed
    missing_since     timestamptz,
    source_id         text NOT NULL REFERENCES sources(id),
    UNIQUE (source_id, external_id)
);
CREATE INDEX IF NOT EXISTS development_plans_municipality_idx  ON development_plans (municipality_key);
CREATE INDEX IF NOT EXISTS development_plans_location_idx      ON development_plans USING gist ((location::geography));
CREATE INDEX IF NOT EXISTS development_plans_boundary_idx      ON development_plans USING gist ((boundary::geography));

-- Places near a home, as the source delivers them. For the app and for queries use the view amenities.
-- A new kind of place is a new value in kind, not a new table
CREATE TABLE IF NOT EXISTS raw_amenities (
    id                integer GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    external_id       text NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key),
    kind              text NOT NULL,  -- which ones there are is only in the code, so that a new one needs no change here
    name              text,
    address           text,  -- street and house number, often empty
    website           text,  -- often empty
    location          geometry(Point, 4326) NOT NULL,
    area              geometry(Geometry, 4326),  -- outline, empty if the source only has a point
    last_edited       date,  -- in the source. Old does not mean wrong
    first_seen        timestamptz NOT NULL DEFAULT now(),
    last_seen         timestamptz NOT NULL DEFAULT now(),
    missing_since     timestamptz,
    source_id         text NOT NULL REFERENCES sources(id),
    UNIQUE (source_id, external_id, kind),  -- one place can be a bakery and a cafe
    CONSTRAINT raw_amenities_no_personal_names CHECK (kind NOT IN ('doctor','dentist','physiotherapist','veterinarian') OR (name IS NULL AND website IS NULL))
);
CREATE INDEX IF NOT EXISTS raw_amenities_municipality_idx  ON raw_amenities (municipality_key, kind);
CREATE INDEX IF NOT EXISTS raw_amenities_location_idx      ON raw_amenities USING gist ((location::geography));

-- Details only charging stations have. Name, address and location are in amenities
CREATE TABLE IF NOT EXISTS raw_charging_stations (
    amenity_id        integer PRIMARY KEY REFERENCES raw_amenities(id) ON DELETE CASCADE,
    max_power_kw      float8 NOT NULL,  -- strongest single plug
    charging_points   integer NOT NULL CHECK (charging_points > 0),  -- cars that can charge at the same time
    fast_charging     boolean NOT NULL GENERATED ALWAYS AS (max_power_kw > 22) STORED,
    plug_types        text[] NOT NULL,  -- e.g. {type_2,ccs}
    operating_since   date  -- the oldest unit
);

CREATE TABLE IF NOT EXISTS raw_schools (
    amenity_id        integer PRIMARY KEY REFERENCES raw_amenities(id) ON DELETE CASCADE,
    school_types      text[] NOT NULL,  -- e.g. {primary,hauptschule}, {} = unknown
    is_private        boolean  -- empty = unknown
);

CREATE TABLE IF NOT EXISTS raw_doctors (
    amenity_id        integer PRIMARY KEY REFERENCES raw_amenities(id) ON DELETE CASCADE,
    specialties       text[] NOT NULL  -- e.g. {general,internal}, {} = unknown
);

CREATE TABLE IF NOT EXISTS raw_hospitals (
    amenity_id        integer PRIMARY KEY REFERENCES raw_amenities(id) ON DELETE CASCADE,
    beds              integer,
    emergency_level   integer CHECK (emergency_level BETWEEN 0 AND 3),  -- 0 = none, 1 = basic, 2 = extended, 3 = comprehensive
    children_emergency_level integer CHECK (children_emergency_level BETWEEN 0 AND 3),
    departments       text[] NOT NULL  -- German names
);

-- What the refining steps found out about places: rules, corrections by hand, later also models and web searches.
-- Created again with each run. If several steps say something about the same field, the last step wins
CREATE TABLE IF NOT EXISTS amenity_refinements (
    amenity_id        integer NOT NULL REFERENCES raw_amenities(id) ON DELETE CASCADE,
    field             text NOT NULL,  -- hidden, duplicate_of, or the name of a column
    step_order        integer NOT NULL,
    stage             text NOT NULL CHECK (stage IN ('cleaning', 'enrichment', 'resolution', 'correction')),
    step              text NOT NULL,
    value             text,  -- empty = explicitly nothing, e.g. no duplicate
    reason            text NOT NULL,
    confidence        float8 CHECK (confidence BETWEEN 0 AND 1),  -- empty = fixed rule, no guess
    evidence          text,  -- e.g. a web address
    PRIMARY KEY (amenity_id, field, step_order)
);

-- Tables with raw_ hold what the source delivered. The view with the plain name is for the app and for queries.
-- What the app shows: without duplicates, hidden places and those gone from the source
CREATE VIEW amenities AS
SELECT a.id, a.kind,
    coalesce((SELECT value FROM amenity_refinements r WHERE r.amenity_id = a.id AND field = 'name' ORDER BY step_order DESC LIMIT 1), a.name) AS name,
    coalesce((SELECT value FROM amenity_refinements r WHERE r.amenity_id = a.id AND field = 'address' ORDER BY step_order DESC LIMIT 1), a.address) AS address,
    coalesce((SELECT value FROM amenity_refinements r WHERE r.amenity_id = a.id AND field = 'website' ORDER BY step_order DESC LIMIT 1), a.website) AS website,
    a.location, a.municipality_key, a.last_edited, a.source_id, a.external_id
FROM raw_amenities a
WHERE a.missing_since IS NULL
    AND coalesce((SELECT value FROM amenity_refinements r WHERE r.amenity_id = a.id AND field = 'hidden' ORDER BY step_order DESC LIMIT 1), 'false') = 'false'
    AND (SELECT value FROM amenity_refinements r WHERE r.amenity_id = a.id AND field = 'duplicate_of' ORDER BY step_order DESC LIMIT 1) IS NULL;

CREATE VIEW schools AS
SELECT a.*,
    coalesce((SELECT value FROM amenity_refinements r WHERE r.amenity_id = a.id AND field = 'school_types' ORDER BY step_order DESC LIMIT 1)::text[], s.school_types) AS school_types,
    coalesce((SELECT value FROM amenity_refinements r WHERE r.amenity_id = a.id AND field = 'is_private' ORDER BY step_order DESC LIMIT 1)::boolean, s.is_private) AS is_private
FROM amenities a JOIN raw_schools s ON s.amenity_id = a.id;

CREATE VIEW doctors AS
SELECT a.*,
    coalesce((SELECT value FROM amenity_refinements r WHERE r.amenity_id = a.id AND field = 'specialties' ORDER BY step_order DESC LIMIT 1)::text[], d.specialties) AS specialties
FROM amenities a JOIN raw_doctors d ON d.amenity_id = a.id;

CREATE VIEW hospitals AS
SELECT a.*,
    coalesce((SELECT value FROM amenity_refinements r WHERE r.amenity_id = a.id AND field = 'beds' ORDER BY step_order DESC LIMIT 1)::integer, h.beds) AS beds,
    coalesce((SELECT value FROM amenity_refinements r WHERE r.amenity_id = a.id AND field = 'emergency_level' ORDER BY step_order DESC LIMIT 1)::integer, h.emergency_level) AS emergency_level,
    coalesce((SELECT value FROM amenity_refinements r WHERE r.amenity_id = a.id AND field = 'children_emergency_level' ORDER BY step_order DESC LIMIT 1)::integer, h.children_emergency_level) AS children_emergency_level,
    h.departments
FROM amenities a JOIN raw_hospitals h ON h.amenity_id = a.id;

-- No step refines these details yet
CREATE VIEW charging_stations AS
SELECT a.*, c.max_power_kw, c.charging_points, c.fast_charging, c.plug_types, c.operating_since
FROM amenities a JOIN raw_charging_stations c ON c.amenity_id = a.id;

CREATE TABLE IF NOT EXISTS public_transport_stations (
    id                integer GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    external_id       text NOT NULL,  -- id of the stop in the timetable
    municipality_key  char(8) REFERENCES municipalities(key),  -- empty = outside our area, only the end of a line
    name              text NOT NULL,
    location          geometry(Point, 4326) NOT NULL,
    modes             text[] NOT NULL CHECK (cardinality(modes) > 0 AND modes <@ ARRAY['bus','tram','train']),
    first_seen        timestamptz NOT NULL DEFAULT now(),
    last_seen         timestamptz NOT NULL DEFAULT now(),
    missing_since     timestamptz,
    source_id         text NOT NULL REFERENCES sources(id),
    UNIQUE (source_id, external_id)
);
CREATE INDEX IF NOT EXISTS public_transport_stations_municipality_idx  ON public_transport_stations (municipality_key);
CREATE INDEX IF NOT EXISTS public_transport_stations_location_idx      ON public_transport_stations USING gist ((location::geography));

-- From one stop to the next stop on a line, one row per direction
CREATE TABLE IF NOT EXISTS public_transport_connections (
    from_station_id         integer NOT NULL REFERENCES public_transport_stations(id),
    to_station_id           integer NOT NULL REFERENCES public_transport_stations(id),
    mode                    text NOT NULL CHECK (mode IN ('bus','tram','train')),
    line                    text NOT NULL,
    departures_per_weekday  integer NOT NULL CHECK (departures_per_weekday >= 0),
    source_id               text NOT NULL REFERENCES sources(id),
    PRIMARY KEY (from_station_id, to_station_id, mode, line),
    CHECK (from_station_id <> to_station_id)
);
CREATE INDEX IF NOT EXISTS public_transport_connections_to_idx ON public_transport_connections (to_station_id);
