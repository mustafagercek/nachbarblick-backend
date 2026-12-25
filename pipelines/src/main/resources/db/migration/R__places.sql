-- The finished places, for the app and for queries: one table for each type, with everything about it. Filled by scripts/public/refine.sh.
-- To give a type its own columns: add them to its table here, to its table and view in R__refined.sql, and to DetailsTable in the code.
-- Flyway runs this file again whenever it has changed. The tables are empty then, until scripts/public/refine.sh has run.
DROP TABLE IF EXISTS
    supermarkets, bakeries, butchers, drugstores, diy_stores,
    childcare_centres, schools, playgrounds,
    doctors, dentists, pharmacies, hospitals, physiotherapists, veterinarians, senior_homes,
    restaurants, cafes, parks, gyms, libraries, swimming_pools, sports_facilities,
    petrol_stations, charging_stations, banks, atms, post_offices, parcel_lockers, recycling_centres;

-- Shopping
CREATE TABLE supermarkets (
    id                integer PRIMARY KEY,
    name              text,
    address           text,  -- street and house number, often empty
    website           text,
    location          geometry(Point, 4326) NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL  -- in the source
);
CREATE INDEX supermarkets_municipality_idx ON supermarkets (municipality_key);
CREATE INDEX supermarkets_location_idx ON supermarkets USING gist ((location::geography));

CREATE TABLE bakeries (
    id                integer PRIMARY KEY,
    name              text,
    address           text,  -- street and house number, often empty
    website           text,
    location          geometry(Point, 4326) NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL  -- in the source
);
CREATE INDEX bakeries_municipality_idx ON bakeries (municipality_key);
CREATE INDEX bakeries_location_idx ON bakeries USING gist ((location::geography));

CREATE TABLE butchers (
    id                integer PRIMARY KEY,
    name              text,
    address           text,  -- street and house number, often empty
    website           text,
    location          geometry(Point, 4326) NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL  -- in the source
);
CREATE INDEX butchers_municipality_idx ON butchers (municipality_key);
CREATE INDEX butchers_location_idx ON butchers USING gist ((location::geography));

CREATE TABLE drugstores (
    id                integer PRIMARY KEY,
    name              text,
    address           text,  -- street and house number, often empty
    website           text,
    location          geometry(Point, 4326) NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL  -- in the source
);
CREATE INDEX drugstores_municipality_idx ON drugstores (municipality_key);
CREATE INDEX drugstores_location_idx ON drugstores USING gist ((location::geography));

CREATE TABLE diy_stores (
    id                integer PRIMARY KEY,
    name              text,
    address           text,  -- street and house number, often empty
    website           text,
    location          geometry(Point, 4326) NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL  -- in the source
);
CREATE INDEX diy_stores_municipality_idx ON diy_stores (municipality_key);
CREATE INDEX diy_stores_location_idx ON diy_stores USING gist ((location::geography));


-- Children
CREATE TABLE childcare_centres (
    id                integer PRIMARY KEY,
    name              text,
    address           text,  -- street and house number, often empty
    website           text,
    location          geometry(Point, 4326) NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL  -- in the source
);
CREATE INDEX childcare_centres_municipality_idx ON childcare_centres (municipality_key);
CREATE INDEX childcare_centres_location_idx ON childcare_centres USING gist ((location::geography));

CREATE TABLE schools (
    id                integer PRIMARY KEY,
    name              text,
    school_types      text[] NOT NULL,  -- e.g. {primary,hauptschule}, {} = unknown
    is_private        boolean,  -- empty = unknown
    address           text,  -- street and house number, often empty
    website           text,
    location          geometry(Point, 4326) NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL  -- in the source
);
CREATE INDEX schools_municipality_idx ON schools (municipality_key);
CREATE INDEX schools_location_idx ON schools USING gist ((location::geography));

CREATE TABLE playgrounds (
    id                integer PRIMARY KEY,
    name              text,
    address           text,  -- street and house number, often empty
    website           text,
    location          geometry(Point, 4326) NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL  -- in the source
);
CREATE INDEX playgrounds_municipality_idx ON playgrounds (municipality_key);
CREATE INDEX playgrounds_location_idx ON playgrounds USING gist ((location::geography));


-- Health
-- Without name and website: they usually contain the name of a person
CREATE TABLE doctors (
    id                integer PRIMARY KEY,
    specialties       text[] NOT NULL,  -- e.g. {general,internal}, {} = unknown
    address           text,  -- street and house number, often empty
    location          geometry(Point, 4326) NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL  -- in the source
);
CREATE INDEX doctors_municipality_idx ON doctors (municipality_key);
CREATE INDEX doctors_location_idx ON doctors USING gist ((location::geography));

-- Without name and website: they usually contain the name of a person
CREATE TABLE dentists (
    id                integer PRIMARY KEY,
    address           text,  -- street and house number, often empty
    location          geometry(Point, 4326) NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL  -- in the source
);
CREATE INDEX dentists_municipality_idx ON dentists (municipality_key);
CREATE INDEX dentists_location_idx ON dentists USING gist ((location::geography));

CREATE TABLE pharmacies (
    id                integer PRIMARY KEY,
    name              text,
    address           text,  -- street and house number, often empty
    website           text,
    location          geometry(Point, 4326) NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL  -- in the source
);
CREATE INDEX pharmacies_municipality_idx ON pharmacies (municipality_key);
CREATE INDEX pharmacies_location_idx ON pharmacies USING gist ((location::geography));

CREATE TABLE hospitals (
    id                integer PRIMARY KEY,
    name              text,
    beds              integer,
    emergency_level   integer CHECK (emergency_level BETWEEN 0 AND 3),  -- 0 = none, 1 = basic, 2 = extended, 3 = comprehensive
    children_emergency_level integer CHECK (children_emergency_level BETWEEN 0 AND 3),
    departments       text[] NOT NULL,  -- German names
    address           text,  -- street and house number, often empty
    website           text,
    location          geometry(Point, 4326) NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL  -- in the source
);
CREATE INDEX hospitals_municipality_idx ON hospitals (municipality_key);
CREATE INDEX hospitals_location_idx ON hospitals USING gist ((location::geography));

-- Without name and website: they usually contain the name of a person
CREATE TABLE physiotherapists (
    id                integer PRIMARY KEY,
    address           text,  -- street and house number, often empty
    location          geometry(Point, 4326) NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL  -- in the source
);
CREATE INDEX physiotherapists_municipality_idx ON physiotherapists (municipality_key);
CREATE INDEX physiotherapists_location_idx ON physiotherapists USING gist ((location::geography));

-- Without name and website: they usually contain the name of a person
CREATE TABLE veterinarians (
    id                integer PRIMARY KEY,
    address           text,  -- street and house number, often empty
    location          geometry(Point, 4326) NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL  -- in the source
);
CREATE INDEX veterinarians_municipality_idx ON veterinarians (municipality_key);
CREATE INDEX veterinarians_location_idx ON veterinarians USING gist ((location::geography));

CREATE TABLE senior_homes (
    id                integer PRIMARY KEY,
    name              text,
    address           text,  -- street and house number, often empty
    website           text,
    location          geometry(Point, 4326) NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL  -- in the source
);
CREATE INDEX senior_homes_municipality_idx ON senior_homes (municipality_key);
CREATE INDEX senior_homes_location_idx ON senior_homes USING gist ((location::geography));


-- Leisure
CREATE TABLE restaurants (
    id                integer PRIMARY KEY,
    name              text,
    address           text,  -- street and house number, often empty
    website           text,
    location          geometry(Point, 4326) NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL  -- in the source
);
CREATE INDEX restaurants_municipality_idx ON restaurants (municipality_key);
CREATE INDEX restaurants_location_idx ON restaurants USING gist ((location::geography));

CREATE TABLE cafes (
    id                integer PRIMARY KEY,
    name              text,
    address           text,  -- street and house number, often empty
    website           text,
    location          geometry(Point, 4326) NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL  -- in the source
);
CREATE INDEX cafes_municipality_idx ON cafes (municipality_key);
CREATE INDEX cafes_location_idx ON cafes USING gist ((location::geography));

CREATE TABLE parks (
    id                integer PRIMARY KEY,
    name              text,
    address           text,  -- street and house number, often empty
    website           text,
    location          geometry(Point, 4326) NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL  -- in the source
);
CREATE INDEX parks_municipality_idx ON parks (municipality_key);
CREATE INDEX parks_location_idx ON parks USING gist ((location::geography));

CREATE TABLE gyms (
    id                integer PRIMARY KEY,
    name              text,
    address           text,  -- street and house number, often empty
    website           text,
    location          geometry(Point, 4326) NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL  -- in the source
);
CREATE INDEX gyms_municipality_idx ON gyms (municipality_key);
CREATE INDEX gyms_location_idx ON gyms USING gist ((location::geography));

CREATE TABLE libraries (
    id                integer PRIMARY KEY,
    name              text,
    address           text,  -- street and house number, often empty
    website           text,
    location          geometry(Point, 4326) NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL  -- in the source
);
CREATE INDEX libraries_municipality_idx ON libraries (municipality_key);
CREATE INDEX libraries_location_idx ON libraries USING gist ((location::geography));

CREATE TABLE swimming_pools (
    id                integer PRIMARY KEY,
    name              text,
    address           text,  -- street and house number, often empty
    website           text,
    location          geometry(Point, 4326) NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL  -- in the source
);
CREATE INDEX swimming_pools_municipality_idx ON swimming_pools (municipality_key);
CREATE INDEX swimming_pools_location_idx ON swimming_pools USING gist ((location::geography));

CREATE TABLE sports_facilities (
    id                integer PRIMARY KEY,
    name              text,
    address           text,  -- street and house number, often empty
    website           text,
    location          geometry(Point, 4326) NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL  -- in the source
);
CREATE INDEX sports_facilities_municipality_idx ON sports_facilities (municipality_key);
CREATE INDEX sports_facilities_location_idx ON sports_facilities USING gist ((location::geography));


-- Everyday
CREATE TABLE petrol_stations (
    id                integer PRIMARY KEY,
    name              text,
    address           text,  -- street and house number, often empty
    website           text,
    location          geometry(Point, 4326) NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL  -- in the source
);
CREATE INDEX petrol_stations_municipality_idx ON petrol_stations (municipality_key);
CREATE INDEX petrol_stations_location_idx ON petrol_stations USING gist ((location::geography));

CREATE TABLE charging_stations (
    id                integer PRIMARY KEY,
    name              text,
    max_power_kw      float8 NOT NULL,  -- strongest single plug
    charging_points   integer NOT NULL CHECK (charging_points > 0),  -- cars that can charge at the same time
    fast_charging     boolean NOT NULL,  -- more than 22 kW
    plug_types        text[] NOT NULL,  -- e.g. {type_2,ccs}
    operating_since   date,  -- the oldest unit
    address           text,  -- street and house number, often empty
    website           text,
    location          geometry(Point, 4326) NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL  -- in the source
);
CREATE INDEX charging_stations_municipality_idx ON charging_stations (municipality_key);
CREATE INDEX charging_stations_location_idx ON charging_stations USING gist ((location::geography));

CREATE TABLE banks (
    id                integer PRIMARY KEY,
    name              text,
    address           text,  -- street and house number, often empty
    website           text,
    location          geometry(Point, 4326) NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL  -- in the source
);
CREATE INDEX banks_municipality_idx ON banks (municipality_key);
CREATE INDEX banks_location_idx ON banks USING gist ((location::geography));

CREATE TABLE atms (
    id                integer PRIMARY KEY,
    name              text,
    address           text,  -- street and house number, often empty
    website           text,
    location          geometry(Point, 4326) NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL  -- in the source
);
CREATE INDEX atms_municipality_idx ON atms (municipality_key);
CREATE INDEX atms_location_idx ON atms USING gist ((location::geography));

CREATE TABLE post_offices (
    id                integer PRIMARY KEY,
    name              text,
    address           text,  -- street and house number, often empty
    website           text,
    location          geometry(Point, 4326) NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL  -- in the source
);
CREATE INDEX post_offices_municipality_idx ON post_offices (municipality_key);
CREATE INDEX post_offices_location_idx ON post_offices USING gist ((location::geography));

CREATE TABLE parcel_lockers (
    id                integer PRIMARY KEY,
    name              text,
    address           text,  -- street and house number, often empty
    website           text,
    location          geometry(Point, 4326) NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL  -- in the source
);
CREATE INDEX parcel_lockers_municipality_idx ON parcel_lockers (municipality_key);
CREATE INDEX parcel_lockers_location_idx ON parcel_lockers USING gist ((location::geography));

CREATE TABLE recycling_centres (
    id                integer PRIMARY KEY,
    name              text,
    address           text,  -- street and house number, often empty
    website           text,
    location          geometry(Point, 4326) NOT NULL,
    municipality_key  char(8) NOT NULL REFERENCES municipalities(key) ON DELETE CASCADE,
    last_edited       date,  -- in the source. Old does not mean wrong
    source_id         text NOT NULL REFERENCES sources(id),
    external_id       text NOT NULL  -- in the source
);
CREATE INDEX recycling_centres_municipality_idx ON recycling_centres (municipality_key);
CREATE INDEX recycling_centres_location_idx ON recycling_centres USING gist ((location::geography));
