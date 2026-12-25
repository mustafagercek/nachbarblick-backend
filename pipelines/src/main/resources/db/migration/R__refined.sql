-- Intermediate results of the places, between the schema raw and the finished tables in R__places.sql. Flyway runs this file again whenever
-- it has changed, so no reset and no download is needed. It deletes the findings, scripts/public/refine.sh creates them again in about a minute.
-- Never put anything here that cannot be made again from the raw data.
DROP SCHEMA IF EXISTS intake CASCADE;

-- Only for refining, the app never reads it: how the sources deliver the places, what the steps found, and views that put both together.
-- The finished tables are in R__places.sql
CREATE SCHEMA intake;

-- The first station: the places of all sources in one form, made from the raw tables by the parser of each source.
-- A new kind of place is a new value in kind, not a new table
CREATE TABLE intake.amenities (
    id                integer GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    external_id       text NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    kind              text NOT NULL,  -- which ones there are is only in the code
    name              text,
    address           text,  -- street and house number, often empty
    website           text,  -- often empty
    location          geometry(Point, 4326) NOT NULL,
    area              geometry(Geometry, 4326),  -- outline, empty if the source only has a point
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    UNIQUE (source_id, external_id, kind),  -- one place can be a bakery and a cafe
    CONSTRAINT amenities_no_personal_names CHECK (kind NOT IN ('doctor','dentist','physiotherapist','veterinarian') OR (name IS NULL AND website IS NULL))
);
CREATE INDEX amenities_municipality_idx  ON intake.amenities (municipality_key, kind);
CREATE INDEX amenities_location_idx      ON intake.amenities USING gist ((location::geography));

-- Details only some kinds have. Name, address and location are in intake.amenities
CREATE TABLE intake.charging_stations (
    amenity_id        integer PRIMARY KEY REFERENCES intake.amenities(id) ON DELETE CASCADE,
    max_power_kw      float8 NOT NULL,  -- strongest single plug
    charging_points   integer NOT NULL CHECK (charging_points > 0),  -- cars that can charge at the same time
    fast_charging     boolean NOT NULL GENERATED ALWAYS AS (max_power_kw > 22) STORED,
    plug_types        text[] NOT NULL,  -- e.g. {type_2,ccs}
    operating_since   date  -- the oldest unit
);

CREATE TABLE intake.schools (
    amenity_id        integer PRIMARY KEY REFERENCES intake.amenities(id) ON DELETE CASCADE,
    school_types      text[] NOT NULL,  -- e.g. {primary,hauptschule}, {} = unknown
    is_private        boolean  -- empty = unknown
);

CREATE TABLE intake.doctors (
    amenity_id        integer PRIMARY KEY REFERENCES intake.amenities(id) ON DELETE CASCADE,
    specialties       text[] NOT NULL  -- e.g. {general,internal}, {} = unknown
);

CREATE TABLE intake.hospitals (
    amenity_id        integer PRIMARY KEY REFERENCES intake.amenities(id) ON DELETE CASCADE,
    beds              integer,
    emergency_level   integer CHECK (emergency_level BETWEEN 0 AND 3),  -- 0 = none, 1 = basic, 2 = extended, 3 = comprehensive
    children_emergency_level integer CHECK (children_emergency_level BETWEEN 0 AND 3),
    departments       text[] NOT NULL  -- German names
);

-- What the refining steps found out about places: rules, corrections by hand, later also models and web searches.
-- Created again with each run. If several steps say something about the same field, the last step wins
CREATE TABLE intake.amenity_refinements (
    amenity_id        integer NOT NULL REFERENCES intake.amenities(id) ON DELETE CASCADE,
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

-- Both together, always up to date. Each step reads what the steps before it found out here, and at the end it is saved in the finished tables.
-- Without duplicates, hidden places and those gone from the source
CREATE VIEW intake.refined_amenities AS
SELECT a.id, a.kind,
    coalesce((SELECT value FROM intake.amenity_refinements r WHERE r.amenity_id = a.id AND field = 'name' ORDER BY step_order DESC LIMIT 1), a.name) AS name,
    coalesce((SELECT value FROM intake.amenity_refinements r WHERE r.amenity_id = a.id AND field = 'address' ORDER BY step_order DESC LIMIT 1), a.address) AS address,
    coalesce((SELECT value FROM intake.amenity_refinements r WHERE r.amenity_id = a.id AND field = 'website' ORDER BY step_order DESC LIMIT 1), a.website) AS website,
    a.location, a.municipality_key, a.last_edited, a.source_id, a.external_id
FROM intake.amenities a
    -- Only the last finding counts, a correction can bring a place back. Written with NOT EXISTS, because then PostgreSQL knows that nearly
    -- all places stay. With a subquery that returns the value it expects a handful and compares everything with everything, for minutes
WHERE NOT EXISTS (
        SELECT FROM intake.amenity_refinements r
        WHERE r.amenity_id = a.id AND (r.field = 'hidden' AND r.value = 'true' OR r.field = 'duplicate_of' AND r.value IS NOT NULL)
            AND NOT EXISTS (SELECT FROM intake.amenity_refinements later WHERE later.amenity_id = r.amenity_id AND later.field = r.field AND later.step_order > r.step_order));

CREATE VIEW intake.refined_schools AS
SELECT a.*,
    coalesce((SELECT value FROM intake.amenity_refinements r WHERE r.amenity_id = a.id AND field = 'school_types' ORDER BY step_order DESC LIMIT 1)::text[], s.school_types) AS school_types,
    coalesce((SELECT value FROM intake.amenity_refinements r WHERE r.amenity_id = a.id AND field = 'is_private' ORDER BY step_order DESC LIMIT 1)::boolean, s.is_private) AS is_private
FROM intake.refined_amenities a JOIN intake.schools s ON s.amenity_id = a.id;

CREATE VIEW intake.refined_doctors AS
SELECT a.*,
    coalesce((SELECT value FROM intake.amenity_refinements r WHERE r.amenity_id = a.id AND field = 'specialties' ORDER BY step_order DESC LIMIT 1)::text[], d.specialties) AS specialties
FROM intake.refined_amenities a JOIN intake.doctors d ON d.amenity_id = a.id;

CREATE VIEW intake.refined_hospitals AS
SELECT a.*,
    coalesce((SELECT value FROM intake.amenity_refinements r WHERE r.amenity_id = a.id AND field = 'beds' ORDER BY step_order DESC LIMIT 1)::integer, h.beds) AS beds,
    coalesce((SELECT value FROM intake.amenity_refinements r WHERE r.amenity_id = a.id AND field = 'emergency_level' ORDER BY step_order DESC LIMIT 1)::integer, h.emergency_level) AS emergency_level,
    coalesce((SELECT value FROM intake.amenity_refinements r WHERE r.amenity_id = a.id AND field = 'children_emergency_level' ORDER BY step_order DESC LIMIT 1)::integer, h.children_emergency_level) AS children_emergency_level,
    h.departments
FROM intake.refined_amenities a JOIN intake.hospitals h ON h.amenity_id = a.id;

-- No step refines these details yet
CREATE VIEW intake.refined_charging_stations AS
SELECT a.*, c.max_power_kw, c.charging_points, c.fast_charging, c.plug_types, c.operating_since
FROM intake.refined_amenities a JOIN intake.charging_stations c ON c.amenity_id = a.id;
