# Scripts

One folder for each part of the database. Every script explains itself in its first lines.

```
sources --raw/import.sh--> schema raw --public/refine.sh--> schema public --> app
```

| Script | What it does | Downloads | Deletes |
|---|---|---|---|
| **`db/`** | **the whole database** | | |
| `db/reset.sh` | new database, then downloads the raw data | yes | everything |
| `db/down.sh` | stops and deletes the database | no | everything |
| **`raw/`** | **what the sources delivered** | | |
| `raw/import.sh` | downloads the raw data, saves what is new | yes | nothing |
| `raw/reimport.sh` | downloads single data sets from scratch and refines them | yes | only these |
| **`public/`** | **the finished tables, made from `raw`** | | |
| `public/refine.sh` | fills the finished tables | no | nothing |
| `public/clear.sh` | empties them, the columns stay | no | finished data |
| `public/recreate.sh` | creates them again with the columns from the SQL files | no | finished data |
| `public/check-steps.sh` | tries out the refining steps, saves nothing | no | nothing |
| `public/quality.sh` | shows how complete the data is | no | nothing |

## What to run after a change

| Changed | Run |
|---|---|
| a refining rule or `data/amenity-corrections.csv` | `public/refine.sh` |
| `R__refined.sql` (places: `intake_` tables and views) | `public/refine.sh` |
| `V1__init.sql`, tables in `public` | `public/recreate.sh`, then `public/refine.sh` |
| `V1__init.sql`, tables in `raw` | `db/reset.sh`, then `public/refine.sh` |

`lib.sh` and `public/drop-tables.sql` are only used by the other scripts.

## Where the code is

Start in `app/…/app/pipelines/`: one file for each data set shows its whole way, e.g. `AreasPipeline.kt`. The steps have the same folder names in every layer. What all of them share is one level above.

| Folder | Fills | `domain/usecases/` | `adapters/sources/` and `adapters/database/` |
|---|---|---|---|
| `areas/` | `districts`, `municipalities` | `EnoughMunicipalities` | `Vg250AreaSource` → `Vg250Areas` → steps in `adapters/refining/areas/` → `JdbcAreaStore` |
| `population/` | `population` | `BuildPopulation` | `Vg250PopulationSource` → `JdbcPopulationStore` |
| `energy/` | `energy_projects`, `wind_turbines`, `solar_parks`, `battery_storages` | `BuildEnergyProjects` | `MastrRegister` → `JdbcEnergyProjectStore` |
| `places/` | `amenities`, `schools`, `doctors`, `hospitals`, `charging_stations` | `AssemblyLine`, `RefineAmenities` | `Osm…`, `ChargingStationSource`, `HospitalSource` → `JdbcIntake`, `JdbcRefinementStore` |
