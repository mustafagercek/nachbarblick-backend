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
    source_id            text NOT NULL REFERENCES sources(id),
    name                 text NOT NULL,
    state                text NOT NULL,
    district_type        text CHECK (district_type IN ('rural','urban')),
    status               text NOT NULL DEFAULT 'none' CHECK (status IN ('active','planned','none')),
    area_km2             numeric(10,2),
    label_point          geometry(Point, 4326),
    boundary             geometry(MultiPolygon, 4326),
    boundary_simplified  geometry(MultiPolygon, 4326)
);

CREATE TABLE IF NOT EXISTS municipalities (
    key                  char(8) PRIMARY KEY CHECK (key ~ '^[0-9]{8}$'),
    source_id            text NOT NULL REFERENCES sources(id),
    name                 text NOT NULL,
    district_key         char(5) NOT NULL REFERENCES districts(key),
    area_km2             numeric(10,2),
    data_date            date,  -- of area and boundary
    label_point          geometry(Point, 4326),
    boundary             geometry(MultiPolygon, 4326),
    boundary_simplified  geometry(MultiPolygon, 4326),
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
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL,
    type              text NOT NULL CHECK (type IN ('wind','solar','storage')),
    name              text NOT NULL,
    municipality_key  char(8) NOT NULL,  -- no reference: may be in a neighbouring state we do not have
    status            text NOT NULL CHECK (status IN ('planned','approved','operating','decommissioned')),
    expected_start    date,
    source_url        text,
    first_seen        timestamptz NOT NULL DEFAULT now(),
    last_seen         timestamptz NOT NULL DEFAULT now(),
    updated_at        timestamptz NOT NULL DEFAULT now(),  -- set by the import, only when a value really changed (turbines too)
    missing_since     timestamptz,       -- no longer in the source
    UNIQUE (source_id, external_id)
);
CREATE INDEX IF NOT EXISTS energy_projects_municipality_idx ON energy_projects (municipality_key);

CREATE TABLE IF NOT EXISTS wind_turbines (
    external_id       text PRIMARY KEY,
    source_id         text NOT NULL REFERENCES sources(id),
    energy_project_id integer NOT NULL REFERENCES energy_projects(id),
    location          geometry(Point, 4326),  -- empty = unknown
    hub_height_m      float8,
    rotor_diameter_m  float8,
    power_mw          float8,
    missing_since     timestamptz
);
CREATE INDEX IF NOT EXISTS wind_turbines_project_idx   ON wind_turbines (energy_project_id);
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
    source_id          text NOT NULL REFERENCES sources(id),
    energy_project_id  integer NOT NULL REFERENCES energy_projects(id),
    location           geometry(Point, 4326),  -- empty = unknown
    kind               text CHECK (kind IN ('open_land','roof')),
    power_mw           float8,
    area_ha            float8,
    missing_since      timestamptz
);
CREATE INDEX IF NOT EXISTS solar_parks_project_idx   ON solar_parks (energy_project_id);
CREATE INDEX IF NOT EXISTS solar_parks_location_idx  ON solar_parks USING gist ((location::geography));

CREATE TABLE IF NOT EXISTS battery_storages (
    external_id        text PRIMARY KEY,
    source_id          text NOT NULL REFERENCES sources(id),
    energy_project_id  integer NOT NULL REFERENCES energy_projects(id),
    location           geometry(Point, 4326),  -- empty = unknown
    power_mw           float8,
    capacity_mwh       float8,
    missing_since      timestamptz
);
CREATE INDEX IF NOT EXISTS battery_storages_project_idx   ON battery_storages (energy_project_id);
CREATE INDEX IF NOT EXISTS battery_storages_location_idx  ON battery_storages USING gist ((location::geography));

-- German: Bebauungsplan. Only the current status, no history
CREATE TABLE IF NOT EXISTS development_plans (
    id                integer GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    source_id         text NOT NULL REFERENCES sources(id),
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
    UNIQUE (source_id, external_id)
);
CREATE INDEX IF NOT EXISTS development_plans_municipality_idx  ON development_plans (municipality_key);
CREATE INDEX IF NOT EXISTS development_plans_location_idx      ON development_plans USING gist ((location::geography));
CREATE INDEX IF NOT EXISTS development_plans_boundary_idx      ON development_plans USING gist ((boundary::geography));

-- Places near a home. A new kind of place is a new value in kind, not a new table
CREATE TABLE IF NOT EXISTS amenities (
    id                integer GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key),
    kind              text NOT NULL CHECK (kind IN (
                          'supermarket','bakery','butcher','drugstore',
                          'childcare','primary_school','secondary_school',
                          'doctor','dentist','pharmacy','hospital',
                          'playground','swimming_pool')),
    name              text,
    location          geometry(Point, 4326) NOT NULL,
    first_seen        timestamptz NOT NULL DEFAULT now(),
    last_seen         timestamptz NOT NULL DEFAULT now(),
    missing_since     timestamptz,
    UNIQUE (source_id, external_id, kind),  -- one school can be primary and secondary
    CONSTRAINT amenities_no_personal_names CHECK (kind NOT IN ('doctor','dentist') OR name IS NULL)
);
CREATE INDEX IF NOT EXISTS amenities_municipality_idx  ON amenities (municipality_key, kind);
CREATE INDEX IF NOT EXISTS amenities_location_idx      ON amenities USING gist ((location::geography));

CREATE TABLE IF NOT EXISTS public_transport_stations (
    id                integer GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL,  -- id of the stop in the timetable
    municipality_key  char(8) REFERENCES municipalities(key),  -- empty = outside our area, only the end of a line
    name              text NOT NULL,
    location          geometry(Point, 4326) NOT NULL,
    modes             text[] NOT NULL CHECK (cardinality(modes) > 0 AND modes <@ ARRAY['bus','tram','train']),
    first_seen        timestamptz NOT NULL DEFAULT now(),
    last_seen         timestamptz NOT NULL DEFAULT now(),
    missing_since     timestamptz,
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
