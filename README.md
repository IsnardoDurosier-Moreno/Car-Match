# Car Dealership Recommendation System

A Java-based car recommendation engine that ranks vehicles against user preferences using weighted scoring. It is being built stage by stage (see [ROADMAP.md](ROADMAP.md)): the engine, a PostgreSQL catalogue with JDBC access, an import pipeline for vehicle data, and a Spring Boot REST API.

## Requirements

- Java 17+
- Maven 3.8+
- PostgreSQL 16+ (for JDBC mode)

## Quick Start

### Run tests

```bash
mvn -q -B clean test
```

Always include `clean`: an IDE build can leave old compiled classes in `target/` that make tests pass or fail for the wrong reason.

The database tests (`JdbcCarRepositoryTest`, `RepositoryParityTest`, `SchemaTest`, `SeedConsistencyTest`, `JoinPracticeTest`, `CatalogueUpgradeTest`, `CatalogueKindTest`, `DatabaseMigrationsTest`, and the `etl` loader, importer, and publisher tests) run against a local PostgreSQL server, using `DB_URL`, `DB_USER`, and `DB_PASSWORD` (same defaults as the app). They create and drop their own databases (every name ends in `_test`), build them with the real migrations, and never touch your data. Without a reachable server they are skipped, not failed. Docker is not needed.

### Databases: real, demo, test

Each kind of data has its own database, and each database records its kind once, in `catalogue_info` (see [ARCHITECTURE.md](ARCHITECTURE.md#catalogue-kinds-real-demo-test)):

| Database | Kind | Holds | Used by default by |
|---|---|---|---|
| `car_dealership` | REAL | the real catalogue; starts empty | `ImportMain`, `PublishAssessmentMain`, `DatabaseMain` |
| `car_dealership_demo` | DEMO | the made-up fixtures in `src/main/resources/db/cars.csv`, and development-only fuel-economy sources | `Main`, the Spring app (with `REPOSITORY_TYPE=jdbc`), `FuelEconomyImportMain` |
| `*_test` | TEST | throwaway test data | the tests |

`DB_URL`, when set, overrides the default for every program. Whatever the database, the writers check its kind first: the fixtures are refused in a REAL catalogue, curated imports and assessment publishing are refused in the DEMO one, and every program refuses a database whose kind is not set.

### Database schema (migrations)

The schema is built and changed only by versioned migrations in `src/main/resources/db/migration` (Flyway; see [ARCHITECTURE.md](ARCHITECTURE.md#migrations-flyway)). `DatabaseMain` works on `car_dealership` (or `DB_URL`); add `--demo` for `car_dealership_demo`:

```bash
mvn -q compile exec:java -Dexec.mainClass=com.dealership.config.DatabaseMain -Dexec.args="migrate"    # apply pending migrations
mvn -q compile exec:java -Dexec.mainClass=com.dealership.config.DatabaseMain -Dexec.args="info"       # list migrations, and the catalogue kind
mvn -q compile exec:java -Dexec.mainClass=com.dealership.config.DatabaseMain -Dexec.args="validate"   # check only
mvn -q compile exec:java -Dexec.mainClass=com.dealership.config.DatabaseMain -Dexec.args="init REAL"  # set the kind, once (REAL, DEMO or TEST)
mvn -q compile exec:java -Dexec.mainClass=com.dealership.config.DatabaseMain -Dexec.args="recreate-demo"
```

`recreate-demo` drops and rebuilds `car_dealership_demo` from the fixtures (create, migrate, `init DEMO`, load). It refuses to drop a database that isn't already a DEMO catalogue, and, unless you add `--force` (`-Dexec.args="recreate-demo --force"`), one that holds fuel-economy mappings: proposals and decisions are human work that re-importing can't recreate. Imported fuel-economy sources are lost too; re-import them afterwards. The app and the import commands never migrate; they refuse to start until the schema is up to date and the kind is set.

Setting up both databases on a new machine:

```bash
psql -U postgres -h localhost -d postgres -c "CREATE DATABASE car_dealership"
mvn -q compile exec:java -Dexec.mainClass=com.dealership.config.DatabaseMain -Dexec.args="migrate"
mvn -q compile exec:java -Dexec.mainClass=com.dealership.config.DatabaseMain -Dexec.args="init REAL"
mvn -q compile exec:java -Dexec.mainClass=com.dealership.config.DatabaseMain -Dexec.args="recreate-demo"
```

Never drop `car_dealership` to rebuild it: from Stage 5 on it holds human-reviewed records. Back it up with `pg_dump -Fc` before any change.

### Before any import: back up

Imports run only when you start them by command; the app and the API never import. Every import checks the target database's kind first, and loading the same input twice changes nothing (see [ARCHITECTURE.md](ARCHITECTURE.md#import-flow-etl)). Even so, back up the target database before an import or any schema change, and check that the backup restores:

```bash
pg_dump -U postgres -h localhost -Fc -f backups/car_dealership-YYYY-MM-DD-before-<what>.dump car_dealership
psql -U postgres -h localhost -d postgres -c "CREATE DATABASE restore_check_test"
pg_restore -U postgres -h localhost -d restore_check_test backups/car_dealership-YYYY-MM-DD-before-<what>.dump
```

Compare row counts between the two databases, then drop `restore_check_test`. Use the same commands with `car_dealership_demo` for the demo database. `backups/` is git-ignored.

### Importing real vehicle data (Stage 5)

The real catalogue is entered by hand in `data/curated/cars.csv` (see [data/curated/README.md](data/curated/README.md)) and loaded into `car_dealership` with:

```bash
mvn -q compile exec:java -Dexec.mainClass=com.dealership.etl.ImportMain -Dexec.args="data/curated/cars.csv"
```

Options: `--skip-nhtsa` loads the curated file only; `--refresh` ignores saved NHTSA responses. It prints a report: cars loaded (new or updated), rejected rows with reasons, NHTSA counts written, NHTSA requests that failed (nothing is stored for those), and missing data such as cars not yet assessed.

Reliability and aftermarket scores come only from approved, human-reviewed assessments ([CURATION.md](CURATION.md)). Record one with a copy of [sql/record_assessment.sql](sql/record_assessment.sql), then publish it:

```bash
mvn -q compile exec:java -Dexec.mainClass=com.dealership.etl.PublishAssessmentMain -Dexec.args="publish <assessment id> '<owner name>'"
mvn -q compile exec:java -Dexec.mainClass=com.dealership.etl.PublishAssessmentMain -Dexec.args="withdraw <assessment id> '<owner name>' '<reason>'"
mvn -q compile exec:java -Dexec.mainClass=com.dealership.etl.PublishAssessmentMain -Dexec.args="check"
```

`check` prints **problems** (a published score that is wrong or has no assessment; exit 1) and, separately, assessments **waiting to publish** (approved, not yet shown; listed, exit 0).

### Importing fuel economy (Stage 5, development only)

Fuel economy comes from saved EPA files, never from a live request. Until licensing and redistribution are resolved, the files are **development-only**: V5 allows them only in DEMO and TEST catalogues, so the importer works on `car_dealership_demo` (or `DB_URL`) and the real catalogue's MPG stays not assessed. Each accepted file has an entry in [data/sources/fuel-economy-sources.json](data/sources/fuel-economy-sources.json): its URLs, snapshot and retrieval times, expected size and SHA-256 (of the zip and of the CSV inside), the source's own date, and each model year's status as the source states it. The importer refuses any file that doesn't match its entry. The files themselves are never committed (`data/raw/` is git-ignored). Background: [FUEL_ECONOMY_DATA_SOURCES.md](FUEL_ECONOMY_DATA_SOURCES.md).

1. **Download** the approved archived snapshot once, in a browser (the Wayback Machine refuses automated downloads), and save it as `data/raw/fueleconomy/vehicles.csv.zip`:
   https://web.archive.org/web/20261129155802id_/https://www.fueleconomy.gov/feg/epadata/vehicles.csv.zip
2. **Import** the model years you need; without `--years` it loads every model year in the target catalogue. It runs in one transaction, and importing again skips the years already loaded:

   ```bash
   mvn -q compile exec:java -Dexec.mainClass=com.dealership.etl.FuelEconomyImportMain -Dexec.args="import fueleconomy-gov-vehicles-2026-11-29"
   mvn -q compile exec:java -Dexec.mainClass=com.dealership.etl.FuelEconomyImportMain -Dexec.args="import fueleconomy-gov-vehicles-2026-11-29 --years 2023,2024"
   ```

   The report lists the records per model year and powertrain class, the unclassified rows (by `atvType` and fuel types), mild hybrids, and where drivetrain, transmission or cylinders stayed NULL with the source's own text.
3. **Research** a configuration: `candidates` lists the records of its model year whose stated facts don't conflict with it (`--all` shows the conflicts too) and marks NULL facts that need a written resolution. `--search` filters by make or model text; names are only a search aid, never the reason for a mapping. The gear count is shown from the source's transmission text:

   ```bash
   mvn -q compile exec:java -Dexec.mainClass=com.dealership.etl.FuelEconomyImportMain -Dexec.args="candidates c001 --search civic"
   ```

4. **Propose** a mapping, as the OWNER or a RESEARCHER, with the trim-coverage and engine notes (and a resolution for each NULL fact). Nothing is ever proposed automatically:

   ```bash
   mvn -q compile exec:java -Dexec.mainClass=com.dealership.etl.FuelEconomyImportMain -Dexec.args="propose c001 <record id> RESEARCHER '<name>' --trim-coverage '<note>' --engine '<note>'"
   ```

5. **Approve and publish** (OWNER only, in psql, in one transaction). Approval is refused unless the configuration has an evidenced powertrain claim and every fact agrees; publishing copies the record's city and highway MPG exactly (BEV and PHEV: none):

   ```sql
   BEGIN;
   SELECT assessment_act_as('OWNER', '<owner name>', '<note>');
   SELECT approve_fuel_economy_mapping(<mapping id>, '<why>');   -- or reject_fuel_economy_mapping
   SELECT select_fuel_economy_mapping(<mapping id>);
   COMMIT;
   ```

The demo fixtures live in one place, `src/main/resources/db/cars.csv`: the in-memory repository reads it, and `recreate-demo` (or `load_seed.sql` in psql) loads it into `car_dealership_demo`. `SeedConsistencyTest` checks both give the same cars.

Practice queries on the schema (JOINs, GROUP BY, window functions, and more) are in [sql/join_practice.sql](sql/join_practice.sql). The database design is described in [ARCHITECTURE.md](ARCHITECTURE.md#database-postgresql).

See also [ROADMAP.md](ROADMAP.md), [PROGRESS.md](PROGRESS.md), [ARCHITECTURE.md](ARCHITECTURE.md), [SCORING.md](SCORING.md) (how match percentages are calculated), [DATA_SOURCES.md](DATA_SOURCES.md) (where vehicle data comes from), and [CURATION.md](CURATION.md) (how reliability and aftermarket scores are reviewed).

### CLI demo

```bash
mvn exec:java -Dexec.mainClass="com.dealership.Main"
```

To run the same demo on PostgreSQL (`car_dealership_demo`; see JDBC Mode below), set `REPOSITORY_TYPE=jdbc` first.
In PowerShell: `$env:REPOSITORY_TYPE = "jdbc"`. The recommendations are identical in both modes.

### REST API

```bash
mvn spring-boot:run
```

The API starts on `http://localhost:8080` using in-memory seed data by default.

### POST /api/recommendations

```json
{
  "budgetMin": 20000,
  "budgetMax": 40000,
  "vehicleTypes": ["SEDAN", "SUV"],
  "minMpg": 25,
  "minPassengers": 4,
  "condition": "EITHER",
  "preferredDrivetrains": ["FWD", "AWD"],
  "primaryUseCase": "DAILY_DRIVING"
}
```

Response (abridged). The car is demo fixture `c001`: its MPG is fixture data, so it has an average but no official
combined value. `matchPercentage` and the exclusion are illustrative: the demo fixtures produce no exclusions, since
the only fixture without MPG (the Tesla) is hidden by dealership policy.

```json
{
  "recommendations": [
    {
      "rank": 1,
      "matchPercentage": 81.2,
      "car": {
        "id": "c001", "make": "Honda", "model": "Civic", "year": 2024, "bodyStyle": "SEDAN",
        "msrp": 24500, "usedMarketValue": 22000, "horsepower": 158,
        "mpgAverage": 37,
        "mpgCombined": null,
        "mpgSource": "FIXTURE",
        "powertrain": null,
        "fuelEconomySource": null,
        "reliabilityScore": 88, "drivetrain": "FWD", "engineCylinders": 4, "transmission": "CVT",
        "aftermarketSupport": 72
      }
    }
  ],
  "exclusions": [
    {
      "carId": "c099", "make": "Example", "model": "Unverified", "year": 2024, "trim": "Base",
      "requirement": "minMpg", "reason": "FUEL_ECONOMY_NOT_VERIFIED",
      "message": "Excluded: You require at least 25 MPG, but this vehicle's verified gasoline MPG is unavailable."
    }
  ]
}
```

A car whose fuel economy comes from a selected, owner-approved EPA source record (V5) instead shows, for example:

```json
"mpgAverage": 34,
"mpgCombined": 33,
"mpgSource": "SOURCE_RECORD",
"powertrain": "GASOLINE",
"fuelEconomySource": {
  "sourceKind": "FUELECONOMY_GOV_LIVE", "valueKind": "AS_PUBLISHED", "yearStatus": "PRELIMINARY",
  "sourceStatedDate": null, "retrievedAt": "2026-12-28T12:00:00Z", "snapshotAt": null
}
```

Here city 30 and highway 38 average to 34, while EPA's official combined figure is 33: the two are different
numbers and are never interchangeable.

| Field | Meaning |
|---|---|
| `mpgAverage` | The calculated average of the city and highway MPG ratings, `(city + highway) / 2` in whole numbers. This is what scoring and `minMpg` use, and what explanations call "N mpg (average of city and highway ratings)". `null` when gasoline MPG is not assessed (never 0). |
| `mpgCombined` | EPA's **official combined MPG**, from the selected source record. **Nullable, and not the calculated average.** `null` for a car without approved source provenance, which includes **every demo fixture car**, and always `null` for a BEV or PHEV (a PHEV's gasoline-mode combined figure is a separate measurement, never this field). Shown only, never used for scoring. |
| `mpgSource` | `SOURCE_RECORD` (copied from an approved record), `FIXTURE` (made-up demo or test data), or `null` (no MPG). |
| `powertrain` | `GASOLINE`, `CONVENTIONAL_HYBRID`, `BEV` or `PHEV` from the selected source record; `null` = not verified. |
| `fuelEconomySource` | Where the figures come from: source kind, value kind (`AS_PUBLISHED`, or `ORIGINAL_STICKER` for EPA Trends), the model year's status (`FINAL`, `PRELIMINARY`, `NOT_STATED`), the source's stated date, retrieval time and archive snapshot time. `null` without a source record. |
| `exclusions` | Cars left out for a stated reason, today only `FUEL_ECONOMY_NOT_VERIFIED`: `minMpg` is set and the car meets every other requirement, but its verified gasoline MPG is unavailable. Cars hidden by dealership policy are never listed. |

> **Breaking change (V5, PR A).** `mpgCombined` used to be a whole number holding the calculated city/highway
> average. That value is now `mpgAverage`. `mpgCombined` now means EPA's official combined MPG and may be `null`;
> for the demo fixtures it is always `null`. A client that read `mpgCombined` as the average must switch to
> `mpgAverage`, and must handle `null` in both fields.

### GET /api/cars/{id}

Returns details for a single car by ID: the `car` object above, with the same fuel-economy fields.

## JDBC Mode

1. From the project root, build the demo database from the fixtures (`cars.csv`):
   ```bash
   mvn -q compile exec:java -Dexec.mainClass=com.dealership.config.DatabaseMain -Dexec.args="recreate-demo"
   ```
2. Set environment variables and start (the app reads `car_dealership_demo` unless `DB_URL` names another database):

```bash
set REPOSITORY_TYPE=jdbc
set DB_USER=postgres
set DB_PASSWORD=postgres
mvn spring-boot:run
```

## Architecture

```
UserPreferences → CarFilter (hard filters) → RecommendationScorer (weighted scoring) → Ranked results
```

Scoring weights (configurable via `ScoringWeights`):

| Criterion | Weight |
|---|---|
| Budget fit | 20% |
| Fuel economy | 15% |
| Performance | 15% |
| Drivetrain/transmission | 10% |
| Use case suitability | 25% |
| Reliability | 10% |
| Aftermarket support | 5% |

These are the default weights. A user's importance ratings (0-10) change them. Reliability and aftermarket support are 1-100 scores from human-reviewed assessments, where 100 is best. A criterion with no score is not assessed: it adds no points and never counts as a 0 (see [SCORING.md](SCORING.md)).

## Project Structure

```
src/main/java/com/dealership/
├── model/          # Car, enums, CarRecommendation
├── preference/     # UserPreferences, VehicleUseCase
├── policy/         # DealershipPolicy (rules for every user)
├── filter/         # CarFilter (hard constraints)
├── scoring/        # RecommendationScorer, ScoringWeights
├── explanation/    # RecommendationExplainer (strengths and drawbacks)
├── usecase/        # UseCaseScorer (per use-case rules)
├── repository/     # CarRepository, InMemory, JDBC
├── service/        # RecommendationEngine
├── config/         # DatabaseConfig, DatabaseMain (migrations), AppConfig
├── etl/            # importers and publishing commands (ImportMain, FuelEconomyImportMain, PublishAssessmentMain)
├── api/            # REST controller and DTOs
└── Main.java       # CLI demo

src/main/resources/db/migration/   # Flyway migrations (V1, V2, ...)
data/curated/                      # hand-curated real catalogue (cars.csv)
data/sources/                      # committed source manifests (fuel-economy-sources.json)
data/raw/                          # downloaded and fetched files, git-ignored
sql/                               # psql scripts: assessments, practice queries
```

## Stages

The project follows ten stages, listed in [ROADMAP.md](ROADMAP.md): setup, recommendation engine, SQL and database design, JDBC, backend architecture, vehicle data import, REST API, users and saved data, frontend, and refinement. [PROGRESS.md](PROGRESS.md) holds each stage's checklist, the decisions made along the way, and a log.
