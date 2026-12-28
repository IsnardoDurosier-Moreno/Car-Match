# CarMatch Architecture

## Overview

CarMatch ranks vehicles against a user's requirements and preferences.

```
UserPreferences
      │
      ▼
CarRepository ──► CarFilter ──────────► RecommendationScorer ──► sort + rank ──► List<CarRecommendation>
(InMemory | JDBC)  (hard requirements)   (weighted 0–100 score)
```

`RecommendationEngine` orchestrates this pipeline. It loads all cars, filters, scores, sorts
descending by score, and assigns ranks.

The full scoring method (formulas, constants, worked examples, limitations) is in [SCORING.md](SCORING.md).

## Packages (`com.dealership`)

| Package | Responsibility | Depends on Spring? |
|---|---|---|
| `model` | `Car` (immutable catalogue entry), enums, `CarRecommendation` | No |
| `preference` | `UserPreferences` (Builder pattern), `Criterion`, `VehicleUseCase` | No |
| `policy` | `DealershipPolicy`: rules for every user (no Tesla) | No |
| `filter` | `CarFilter`: pass/fail requirements | No |
| `scoring` | `RecommendationScorer`, `ScoringWeights`, `ScoreBreakdown`, `CriterionScore` | No |
| `explanation` | `RecommendationExplainer`, `Explanation`: strengths and drawbacks | No |
| `usecase` | `UseCaseScorer`: per-use-case suitability rules | No |
| `service` | `RecommendationEngine`: pipeline orchestration | No |
| `repository` | `CarRepository` interface; `InMemoryCarRepository`, `JdbcCarRepository`, `CarRowMapper`, `ExcludedMakesCarRepository` (policy decorator), `CarSeedData` (reads `cars.csv`) | No |
| `config` | `DatabaseConfig` (plain Java), `AppConfig` (Spring wiring) | `AppConfig` only |
| `api` | REST controller, DTOs, exception handler | Yes |
| `etl` | Stage 5 importer: `NhtsaClient`, `CuratedCatalogueReader`, `CatalogueLoader`, `NhtsaImporter`, `ImportReport`, `AssessmentPublisher`; commands `ImportMain`, `PublishAssessmentMain` | No |

Entry points: `Main` (console demo, no Spring), `CarDealershipApplication` (Spring Boot), and the import commands
`ImportMain` and `PublishAssessmentMain` (run by hand, never during a user request).

## Design decisions

1. **Plain-Java core, framework at the edge.** The engine has no Spring dependency, so it can be
   learned and tested with plain JUnit. Spring only wires objects together and exposes HTTP.
2. **Repository interface.** `CarRepository` hides where cars come from. The engine works the same
   with in-memory seed data or PostgreSQL; `REPOSITORY_TYPE` selects the implementation.
3. **Filter before score.** Cars that fail a requirement are removed before scoring, so they can
   never rank highly because of unrelated strengths.
4. **Immutable domain objects.** `Car` and `UserPreferences` have `final` fields and defensive set
   copies, so they cannot change during a recommendation run.
5. **Normalized schema.** makes → models → model_years → trims, with `car_specs` and `pricing` 1:1
   on trims. See [Database](#database-postgresql) below and the migrations in `src/main/resources/db/migration/`.
6. **Each criterion has exactly one job: requirement or preference.** Requirements are pass/fail in
   `CarFilter`; preferences only affect ranking in `RecommendationScorer`. Where both make sense
   (budget min, drivetrain, transmission, min MPG, min/max horsepower) there are separate
   `required*` and `preferred*` fields; a user can set either or both. The full classification is
   documented on `UserPreferences`.
7. **One price rule.** `Car.getEffectivePrice(currentYear)` is the only place price is decided
   (MSRP if new, used value otherwise). Filter and scorer both call it.
8. **User-weighted scoring.** Each `Criterion` gets a 0–100 sub-score. Users rate criteria 0–10;
   `ScoringWeights` normalizes ratings into weights that sum to 1 (weight = rating / total), so the
   final score stays 0–100 and only relative importance matters. Unrated criteria use defaults
   equal to the original fixed weights. A criterion counts only if it can tell cars apart for this
   user (e.g. drivetrain needs a drivetrain preference); otherwise it gets weight 0 and the rest are
   rescaled. Each attribute should be counted once (reliability only via RELIABILITY).
   The per-criterion detail is kept in a `ScoreBreakdown` (sub-score, weight, contribution per
   applicable criterion) and attached to each `CarRecommendation`; only the total is rounded.
9. **Dealership policy is separate from user preferences.** `DealershipPolicy` (e.g. no Tesla) applies
   to everyone through the `ExcludedMakesCarRepository` decorator, so every route to a car obeys it.
10. **Calculation is separate from presentation.** `RecommendationExplainer` reads a `ScoreBreakdown` and writes
    plain-language strengths and drawbacks; it never changes a score. Wording can change without touching scoring.
11. **`Car` is a catalogue entry, not an inventory listing.** One trim of one model year (2024 Honda Civic Sport),
    identified by make + model + year + trim like the database's unique keys. MSRP and used value are typical prices
    for that entry; "new" means the model year is still sold new. No VIN, mileage, color, or individual asking price.
    Real inventory, if ever needed, would be a `listings` table referencing `trims`.
12. **One source of seed data.** `src/main/resources/db/cars.csv` (one flat row per car). `CarSeedData` reads it for
    the in-memory repository; `load_seed.sql` copies it into a staging table and `seed_cars.sql` normalizes it into
    the six tables. `SeedConsistencyTest` checks both paths produce the same cars.
13. **Business rules are validated in the core, not only at the edge.** `UserPreferences.build()` checks every rule
    and throws one `InvalidPreferencesException` listing all problems, so `Main`, the API, and future saved profiles
    all get the same rules. The API's request object only checks shape (present, right type). See "Validation rules".
14. **Reliability and aftermarket scores are published copies of approved assessments.** `car_specs` holds the one
    score the app reads; `assessments` holds the evidence and history. `AssessmentPublisher` copies an approved
    assessment's final score into `car_specs` for the trims it covers, in one transaction, and marks the older
    approved assessment it replaces as superseded. The app, the scorer, and the SQL filter keep reading one column.
15. **A missing score is NULL, and NULL means "not assessed".** `Car` holds `Integer` scores; `CarRowMapper` reads
    them with `getObject(..., Integer.class)` (`getInt` would turn NULL into 0). The scorer keeps the user's weights
    for every car: an unassessed criterion adds no demonstrated points and is reported with its best case
    (`CriterionScore.Assessment`, `ScoreBreakdown.potential()` and `coverage()`), so a missing score can never
    raise a car's rank. See SCORING.md section 6.1.
16. **Applicability belongs to the preferences.** `UserPreferences.applicableCriteria()` decides which criteria
    count, from the preferences alone. The scorer uses it for weighting, and `build()` uses it to reject a user who
    explicitly rated every criterion that counts as 0 (an explicit 0 is never replaced by a default).

## Database (PostgreSQL)

### Tables and relationships

```
makes ──1:N──► models ──1:N──► model_years ──1:N──► trims ──┬──1:1──► car_specs
                                                            └──1:1──► pricing

makes        (id PK, name UQ, discontinued, discontinued_year)
models       (id PK, make_id FK→makes, name)                    UQ(make_id, name)
model_years  (id PK, model_id FK→models, year)                  UQ(model_id, year)
trims        (id PK, model_year_id FK→model_years, public_id UQ, trim_name, body_style)
                                                                UQ(model_year_id, trim_name)
car_specs    (trim_id PK+FK→trims, horsepower, mpg_city, mpg_highway, reliability_score, drivetrain,
              engine_cylinders, transmission, aftermarket_support, seating_capacity, cargo_capacity_lbs)
pricing      (trim_id PK+FK→trims, msrp, used_market_value)
```

Each arrow is a foreign key, and each is **one-to-many** except the last two: one make has many models, one model has
many model years, one model year has many trims. `car_specs` and `pricing` are **one-to-one** with `trims` because
their primary key *is* the foreign key (`trim_id`). They are separate tables so specs and prices can be loaded or
updated independently (e.g. by the Stage 5 importer).

| Table | One row per | Natural key (UNIQUE) | Notes |
|---|---|---|---|
| `makes` | manufacturer | `name` | `discontinued` + `discontinued_year` (NULL if active) |
| `models` | model of a make | `(make_id, name)` | "Civic" exists once per make |
| `model_years` | model in one year | `(model_id, year)` | |
| `trims` | **catalogue entry** (one `Car`) | `(model_year_id, trim_name)`, `public_id` | `public_id` ("c001") is the `Car` id in both modes |
| `car_specs` | trim | `trim_id` (PK) | specs used by filtering and scoring |
| `pricing` | trim | `trim_id` (PK) | typical MSRP and used value |

Surrogate keys (`SERIAL id`) are what foreign keys point at; natural keys (the UNIQUE columns) are what stop
duplicates and what the seed loader matches on (`ON CONFLICT`).

**Internal vs public ids.** `trims.id` is internal: it exists for joins and changes every time the database is
rebuilt. `trims.public_id` (from `cars.csv`'s `id` column, e.g. "c001") is the car's identity outside the
database: `Car.getId()`, API URLs (`/api/cars/c001`), and the same value in the in-memory repository. It never
changes on reload, so links and saved references stay valid.

### Constraints

| Kind | Where | Effect |
|---|---|---|
| `NOT NULL` | almost every column | no missing values (exceptions: `makes.discontinued_year`) |
| `PRIMARY KEY` / `FOREIGN KEY` | every table | a trim can't point at a model year that doesn't exist; a make with models can't be deleted (default `NO ACTION`) |
| `UNIQUE` | the natural keys above | re-seeding can't duplicate rows |
| `CHECK` (range) | `reliability_score`, `aftermarket_support` 0–100; `year` 1990 to next year | the year bound grows with the calendar, so existing rows stay valid |
| `CHECK` (allowed values) | `body_style`, `drivetrain`, `transmission` | values match the Java enums exactly, so `CarRowMapper`'s `valueOf` can't fail on stored data |
| `DEFAULT` | `trim_name` 'Base', `discontinued` FALSE, `cargo_capacity_lbs` 0 | |

`SchemaTest` checks the UNIQUE, CHECK, and year rules by SQLSTATE against a real server.

**Not enforced yet** (candidates for Stage 9): positive prices, MPG, horsepower, and seats; `discontinued` agreeing
with `discontinued_year`; `used_market_value <= msrp`.

### Indexes

- Every join column is indexed: primary keys get an index automatically, and each UNIQUE constraint's index starts
  with its foreign key column (`make_id`, `model_id`, `model_year_id`), which serves the joins too.
- Five extra indexes (`model_years.year`, `trims.body_style`, `car_specs.drivetrain`, `pricing.msrp`,
  `pricing.used_market_value`) prepare for filtering in SQL. With 44 rows PostgreSQL scans the whole table anyway;
  they start to matter when Stage 3 moves `CarFilter`'s rules into `WHERE` clauses and the catalogue grows (Stage 5).

### Files and loading

| File (`src/main/resources/db/`) | Purpose |
|---|---|
| `migration/V1__stage5_baseline.sql` | the schema as it stood when migrations were introduced (the former `schema.sql`, moved unchanged) |
| `migration/V<n>__*.sql` | every later schema change, one numbered file each (see Migrations) |
| `cars.csv` | **the** seed catalogue: one flat row per car (also read by `CarSeedData`) |
| `seed_staging.sql` | TEMP staging table with the CSV's columns |
| `seed_cars.sql` | normalizes staging into the six tables with set-based upserts, parents first |
| `load_seed.sql` | psql entry point: staging, `\copy` the CSV, normalize, all in one transaction |

```
cars.csv ──\copy──► car_seed (TEMP, flat) ──INSERT…SELECT DISTINCT…JOIN──► makes → models → model_years → trims → car_specs, pricing
```

Reading back is the reverse: `JdbcCarRepository` joins the six tables into one row per trim, and `CarRowMapper` turns
it into a `Car` (see the JDBC walkthrough below). Practice queries on this schema, each checked by `JoinPracticeTest`, are in
[sql/join_practice.sql](sql/join_practice.sql).

### Stage 5 tables

| Table | One row is | Notes |
|---|---|---|
| `nhtsa_counts` | one count of recalls or complaints for a make, NHTSA model name, and year | written only from an HTTP 200 response; a failed request leaves the old row (or none) |
| `assessments` | one human-reviewed reliability or aftermarket assessment of a configuration | status DRAFT, PROPOSED, APPROVED, REJECTED, SUPERSEDED; a CHECK requires final score, confidence and review date when APPROVED |
| `assessment_trims` | one trim an assessment covers | many-to-many: one assessment can cover several trims |
| `assessment_sources` | one source behind an assessment | link, title, kind, evidence kind, date accessed, our one-line finding |

`trims` gained `nhtsa_recalls_model`, `nhtsa_complaints_model`, `curation_sources`, `curated_as_of`; `car_specs`
gained `towing_capacity_lbs`, and its two scores became nullable (`CHECK 1-100`).

### Import flow (ETL)

```
data/curated/cars.csv ──CuratedCatalogueReader──► valid rows ──CatalogueLoader (one transaction, upserts)──► catalogue tables
                                             └──► rejected rows, with every problem ──────────────┐
NHTSA API ──NhtsaClient──► Ok(count) ──NhtsaImporter──► nhtsa_counts                            ├──► ImportReport
                      └──► Failed(reason): nothing stored ───────────────────────────────────────┘
              (successful raw responses saved under data/raw/nhtsa, git-ignored)

sql/record_assessment.sql ──► assessments (+ trims, sources) ──PublishAssessmentMain──► car_specs scores
```

- **Extract:** `NhtsaClient` accepts only HTTP 200 with a readable results list whose stated count matches the
  records. Anything else (4xx, 5xx, timeout, bad JSON, partial response) is a `Failed` with a reason. Tests use saved
  responses in `src/test/resources/nhtsa/` through a fake transport, so they never touch the network.
- **Transform:** `CuratedCatalogueReader` checks the header, then every row, and reports all of a row's problems.
- **Load:** `CatalogueLoader` upserts parents first in one transaction and never touches the two scores. Importing
  the same file twice changes nothing.

### Migrations (Flyway)

Human-reviewed assessments can't be reloaded from a file, so schema changes are versioned before any are entered.
This was planned for Stage 7 and was brought forward to Stage 5 by the owner's decision (M1).

- **Every schema change is a numbered file** in `src/main/resources/db/migration`, applied once and in order, each
  in its own transaction. An applied file is never edited; a change is a new version.
- **V1 is the baseline:** the former `schema.sql`, moved with `git mv` and not edited (git records it as an
  unchanged rename). Its header comment still describes the old rerunnable workflow, which no longer applies.
- **No database is baselined.** Every database is built from V1 by migrations, so its history
  (`flyway_schema_history`) always starts at V1. A database that has tables but no history is refused.
- **Settings** (`DatabaseMigrations`): `baselineOnMigrate = false`, `cleanDisabled = true`, `outOfOrder = false`,
  `validateOnMigrate = true`. Flyway 10.22.0 with its PostgreSQL module, set explicitly in `pom.xml`: the Spring
  Boot BOM's Flyway 9.22.3 does not support PostgreSQL 16.
- **Only `DatabaseMain migrate` changes a schema** (and the tests, on their own `_test` databases). `Main`,
  `ImportMain`, `PublishAssessmentMain`, and the Spring app check the schema at startup with `requireUpToDate()` and
  refuse an empty database, one with tables but no history, one with migrations not applied yet, or one whose
  applied migration no longer matches its file. Spring's own Flyway startup migration is disabled
  (`spring.flyway.enabled=false`); the check sits in `AppConfig`, a narrow Stage 5 exception to "Spring waits for
  Stage 6".
- **Rebuilding a local database** means dropping it, creating it empty, migrating, and reloading the seed data (README).
  There is no drop-all script any more.

## JDBC walkthrough

JDBC is Java's standard API for SQL databases; the PostgreSQL driver (`org.postgresql`) implements it.
`JdbcCarRepository` uses it in four layers:

| Layer | Where | What it does |
|---|---|---|
| `DataSource` | `DatabaseConfig` (plain Java) / `AppConfig` (Spring) | A **connection pool** (HikariCP, up to 10 connections). Opening a database connection takes a network handshake and a login; the pool keeps connections open and lends them out. |
| `Connection` | `dataSource.getConnection()` | One session with PostgreSQL, borrowed for one method call. |
| `PreparedStatement` | `conn.prepareStatement(SQL)` | The SQL text with `?` placeholders. Values are attached with `setString(1, id)` and sent **separately** from the SQL, so input can never change the query (no SQL injection). |
| `ResultSet` + `CarRowMapper` | `stmt.executeQuery()`, `rs.next()`, `rs.getString("make_name")` | A cursor over the result rows. `next()` moves to the next row (false after the last); `CarRowMapper` reads one row's columns by name into a `Car`. |

```java
try (Connection conn = dataSource.getConnection();           // borrow from the pool
     PreparedStatement stmt = conn.prepareStatement(FIND_BY_ID_SQL)) {
    stmt.setString(1, id);                                    // first ? = the id, sent as data
    try (ResultSet rs = stmt.executeQuery()) {
        return rs.next() ? Optional.of(rowMapper.mapRow(rs)) : Optional.empty();
    }
} catch (SQLException e) {
    throw new RepositoryException("Failed to find car by id: " + id, e);
}
```

- **try-with-resources** closes the `ResultSet`, `PreparedStatement`, and `Connection` in reverse order, also when an
  exception is thrown. Closing a pooled connection returns it to the pool; forgetting to close one would leak it until
  the pool runs dry and every request hangs.
- **Errors:** a `SQLException` is wrapped in `RepositoryException` (unchecked), so callers don't depend on JDBC types.
  The API answers it with 503 (see "Errors and status codes").
- **Bad input is not an error:** `findById` with an unknown, blank, or malformed id returns `Optional.empty()` (HTTP
  404 in the API). Before Stage 3 it parsed the id as a number, so `findById("c001")` threw and the API answered 500.
- **One query, two uses:** `SELECT_CARS` (the six-table join) is shared by `findAll` (`ORDER BY t.public_id COLLATE "C"`)
  and `findById` (`WHERE t.public_id = ?`). `COLLATE "C"` sorts by character codes like Java's `String.compareTo`, so
  both repositories return cars in the same order.
- **Filtering in SQL:** `findMatching(prefs, currentYear)` adds one `WHERE` condition per requirement the user set
  and nothing for the rest, so only matching rows leave the database. Values travel only as parameters: numbers with
  `setInt`/`setBigDecimal`, a set of enum names as one array (`= ANY(?)`, created with `createArrayOf("text", ...)`).
  The SQL text depends only on *which* requirements are set, never on their values, so the database can reuse one
  plan. The budget uses `CASE WHEN my.year >= ? THEN p.msrp ELSE p.used_market_value END`, the same rule as
  `Car.getEffectivePrice`, with the year passed in. `SqlFilterParityTest` requires the result to equal `CarFilter`'s
  exactly; the engine still runs `CarFilter` afterwards as a safety net.
- **Same behavior as in-memory:** the `CarRepository` contract (ordered by id, empty for bad ids) is checked by
  `JdbcCarRepositoryTest`, and `RepositoryParityTest` runs the whole engine on both repositories and requires
  identical rankings, percentages, and tie order.

## Validation rules

Checked by `UserPreferences.build()`; every broken rule is reported at once, in field order, as
`InvalidPreferencesException.violations()` (field + message). The guiding rule: **reject contradictions and
meaningless values; accept requests that make sense but match nothing.** "Min 400 hp, max 200 hp" can never match and
is almost certainly a typo, so it is rejected. "At least 20 seats" is a fair question whose honest answer is "no
cars", so it is valid and returns an empty list.

| Field | Rule | Message example |
|---|---|---|
| `budgetMax` | required, greater than 0 | `budgetMax must be greater than 0` |
| `requiredBudgetMin`, `preferredBudgetMin` | 0 or more; at most `budgetMax` (issue #14) | `preferredBudgetMin must be at most budgetMax (30000)` |
| `minPassengers` | at least 1 | `minPassengers must be at least 1` |
| `condition`, `primaryUseCase` | required | `primaryUseCase is required` |
| `requiredMinMpg`, `preferredMinMpg` | greater than 0 when set | `requiredMinMpg must be greater than 0` |
| horsepower (required and preferred min/max) | greater than 0 when set; min at most max | `requiredMinHorsepower must be at most requiredMaxHorsepower (200)` |
| every set (body types, drivetrains, transmissions, secondary use cases) | no null elements (e.g. JSON `[null]`) | `requiredDrivetrains must not contain empty values` |
| `importance` | each rating 0-10 | `importance.PERFORMANCE must be 0-10, was 11` |

Not an error, but cleaned up: a primary use case also listed as a secondary is removed from the secondaries, so it is
not counted twice. A null criterion passed to `importance()` is a programming error and fails immediately.

## Errors and status codes

`api/GlobalExceptionHandler` turns every exception into a response with one body format, `ApiError`:

```json
{"status": 400, "error": "Invalid preferences", "message": "The request has 1 problem.",
 "violations": [{"field": "budgetMin", "message": "must be at most budgetMax (30000)"}]}
```

| Situation | Exception | Status | Body |
|---|---|---|---|
| required request field missing (shape) | `MethodArgumentNotValidException` (`@Valid`) | 400 | "Invalid request" + violations |
| business rule broken (see "Validation rules") | `InvalidPreferencesException` | 400 | "Invalid preferences" + violations, with API field names |
| unknown enum value, wrong type | `HttpMessageNotReadableException` (Jackson cause) | 400 | "Unreadable request" + the field, and the allowed values for an enum |
| body is not JSON | `HttpMessageNotReadableException` | 400 | "The request body is not valid JSON." |
| unknown car id | (none; `findById` is empty) | 404 | empty body for now (the controller is reworked in Stage 6) |
| wrong method, content type, unknown path | Spring's own `ErrorResponse` exceptions | 405 / 415 / 404 | Spring's short reason |
| database unreachable or failing | `RepositoryException` | 503 | fixed message: try again later |
| anything else | any other exception | 500 | fixed message: "Something went wrong on our side." |

- **Whose fault:** 4xx means the request is wrong and can be explained in detail; 5xx means ours. 503 (not 500) for
  the database because it is not a bug and retrying later may work.
- **Nothing internal leaks:** 5xx bodies are fixed sentences. The exception, its cause (e.g. the `SQLException`), and
  the stack trace are logged with SLF4J instead. `ApiErrorHandlingTest` asserts that a fake "connection refused:
  db-host:5432" is in the log and not in the response.
- **API field names:** the core reports `UserPreferences` names; `ApiFieldNames` translates the four that differ in
  the request (`preferredBudgetMin` -> `budgetMin`, `requiredMinHorsepower` -> `minHorsepower`,
  `requiredMaxHorsepower` -> `maxHorsepower`, `requiredMinMpg` -> `minMpg`), in the field and inside messages.
- **The catch-all keeps Spring's statuses:** a plain `@ExceptionHandler(Exception.class)` would also catch Spring's
  405/415/404 exceptions and wrongly answer 500. They implement `ErrorResponse`, which carries their status, so the
  handler uses it.

## Assumptions

- **New vs used follows the model year.** For a catalogue entry, "new" means the model year is still sold
  new: `currentYear - modelYear < 1`. The current year is passed in (not read inside the rule) so tests
  can pin it.

## Open questions

- How should electric vehicles' MPGe be compared with gasoline MPG? (Issue #12; Stage 5 item 8, waits for EPA data)
- Where vehicle data comes from, and the trim-to-EPA-row mapping: see [DATA_SOURCES.md](DATA_SOURCES.md).
- ~~Should hard filters move into SQL `WHERE` clauses for scalability?~~ Done in Stage 3 (`findMatching`).
