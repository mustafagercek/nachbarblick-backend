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
| `public/refine.sh … --dry-run` | shows what would change and get better or worse, keeps nothing | no | nothing |
| `public/clear.sh` | empties them, the columns stay | no | finished data |
| `public/recreate.sh` | creates them again with the columns from the SQL files | no | finished data |
| `public/check-steps.sh` | tries out the refining steps of places, also for a single column, saves nothing | no | nothing |
| `public/quality.sh` | shows how complete the data is | no | nothing |

## What to run after a change

| Changed | Run |
|---|---|
| a pipeline step, a refining rule or `data/amenity-corrections.csv` | `public/refine.sh --dry-run`, then `public/refine.sh` |
| `R__places.sql` (finished places, one table for each type) or `R__refined.sql` (their intermediate results in the schema `intake`) | `public/refine.sh` |
| `V1__init.sql`, tables in `public` | `public/recreate.sh`, then `public/refine.sh` |
| `V1__init.sql`, tables in `raw` | `db/reset.sh`, then `public/refine.sh` |

`lib.sh` and `public/drop-tables.sql` are only used by the other scripts.

## Where the code is

| Module | What is in it |
|---|---|
| `domain/` | what the pipelines and the API share, e.g. area keys and kinds of places. Later also the logic of the API |
| `pipelines/` | everything from the sources to the finished tables, and the SQL files of the tables |
| `app/` | starts everything: the API and the commands behind these scripts |

`domain` does not know `pipelines`. In `pipelines/` each data set has one folder with everything in it. At its top is only the file that
ends in `Pipeline.kt`, it shows the whole way. Below it:

| Folder | What is in it |
|---|---|
| `sources/` | downloads into the schema `raw`, and what the raw rows mean |
| `steps/` | what the pipeline does with the data, and its checks. For places by kind: `cleaning/`, `enrichment/`, `resolution/` |
| `model/` | the data that goes from step to step |
| `database/` | saves the finished tables |
| `assembly/`, `measurement/` | only for places: how their assembly lines work, and how good each step is |

The data sets:

| Folder | Start with | Fills |
|---|---|---|
| `areas/` | `AreasPipeline` | `districts`, `municipalities` |
| `population/` | `PopulationPipeline` | `population` |
| `energy/` | `EnergyPipeline` | `energy_projects`, `wind_turbines`, `solar_parks`, `battery_storages` |
| `places/` | `PlacesPipeline` | one table for each type of place: `bakeries`, `doctors`, `hospitals`, `charging_stations` … |
| `schools/` | `SchoolPipeline` | `schools`. Uses the assembly line in `places/` |
| `quality/` | `MeasureQuality` | `data/quality-history.csv` |
| `shared/` | `TablePipeline` | what all of them use: raw tables, downloads |
