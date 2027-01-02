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

The data reaches PostgreSQL by a separate path, run by hand. A recommendation request only reads the database. It
never fetches from an outside source and never writes:

```
 offline, by command (etl)                                    per request (read only)
 ─────────────────────────                                    ───────────────────────
 data/curated/cars.csv ─┐                                          ┌──► JdbcCarRepository ──► RecommendationEngine
 NHTSA API ─────────────┼──► extract ──► transform ──► load ──► PostgreSQL
 data/raw/fueleconomy/ ─┘      │            │          │       (REAL, DEMO or TEST catalogue)
                            raw files    rejects    report
                            kept         with reasons
```

The import steps are described under [Import flow (ETL)](#import-flow-etl), and README explains how to run them.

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
| `repository` | `CarRepository` interface; `InMemoryCarRepository`, `JdbcCarRepository`, `CarRowMapper`, `ExcludedMakesCarRepository` (policy decorator), `CarSeedData` (reads `cars.csv`); user data: `Transactions`, `UserRepository`, `ProfileRepository`, `SavedVehicleRepository` and their records and refusals | No |
| `config` | `DatabaseConfig` (plain Java), `AppConfig` (Spring wiring) | `AppConfig` only |
| `api` | REST controller, DTOs, exception handler | Yes |
| `etl` | Stage 5 importer: `NhtsaClient`, `CuratedCatalogueReader`, `CatalogueLoader`, `NhtsaImporter`, `ImportReport`, `AssessmentPublisher`; fuel economy: `FuelEconomySourceManifest`, `FuelEconomySourceFile`, `FuelEconomyGovVehicles`, `FuelEconomyImporter`, `FuelEconomyImportReport`, `FuelEconomyMappingResearch`; commands `ImportMain`, `PublishAssessmentMain`, `FuelEconomyImportMain` | No |

Entry points: `Main` (console demo, no Spring), `CarDealershipApplication` (Spring Boot), and the import commands
`ImportMain`, `PublishAssessmentMain` and `FuelEconomyImportMain` (run by hand, never during a user request).

## Design decisions

1. **Plain-Java core, framework at the edge.** The engine has no Spring dependency, so it can be
   learned and tested with plain JUnit. Spring only wires objects together and exposes HTTP.
2. **Repository interface.** `CarRepository` hides where cars come from. The engine works the same
   with in-memory seed data or PostgreSQL; `REPOSITORY_TYPE` selects the implementation.
3. **Filter before score.** Cars that fail a requirement are removed before scoring, so they can
   never rank highly because of unrelated strengths.
4. **Immutable domain objects.** `Car` and `UserPreferences` have `final` fields and defensive set
   copies, so they cannot change during a recommendation run.
5. **Normalized schema.** makes → models → model_years → trims → configurations, with `car_specs` and
   `pricing` 1:1 on configurations and shared `engines`. See [Database](#database-postgresql) below and the migrations in `src/main/resources/db/migration/`.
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
17. **Missing MPG is NULL, and NULL means "not assessed" (V5).** Like a missing score (decision 15), MPG is an
    `Integer` from the database to the API, never 0 and never estimated. A car without verified gasoline MPG has
    FUEL_ECONOMY not assessed; a required minimum MPG excludes it, with the reason `FUEL_ECONOMY_NOT_VERIFIED`
    (SCORING.md sections 2 and 4.2).

## Database (PostgreSQL)

### Tables and relationships

```
makes ──1:N──► models ──1:N──► model_years ──1:N──► trims ──1:N──► configurations ──┬──1:1──► car_specs
                                                                        ▲           └──1:1──► pricing
                                                   engines ──1:N────────┘ (engine_id, NULL = unknown)

makes          (id PK, name UQ, discontinued, discontinued_year)
models         (id PK, make_id FK→makes, name)                    UQ(make_id, name)
model_years    (id PK, model_id FK→models, year)                  UQ(model_id, year)
trims          (id PK, model_year_id FK→model_years, trim_name, body_style)
                                                                  UQ(model_year_id, trim_name)
engines        (id PK, builder, engine_code, aliases[])           UQ(builder, engine_code)
configurations (id PK, trim_id FK→trims, public_id UQ, engine_id FK→engines NULL, transmission,
                transmission_code NULL, drivetrain, nhtsa_recalls_model, nhtsa_complaints_model,
                curation_sources, curated_as_of)
                UQ NULLS NOT DISTINCT(trim_id, engine_id, transmission, transmission_code, drivetrain)
car_specs      (configuration_id PK+FK→configurations, horsepower, mpg_city, mpg_highway, reliability_score,
                engine_cylinders, aftermarket_support, seating_capacity, cargo_capacity_lbs, towing_capacity_lbs)
pricing        (configuration_id PK+FK→configurations, msrp, used_market_value)
```

Each arrow is a foreign key, and each is **one-to-many** except the last two: one make has many models, one model has
many model years, one model year has many trims, one trim has many configurations, and one engine is used by many
configurations. `car_specs` and `pricing` are **one-to-one** with `configurations` because their primary key *is* the
foreign key (`configuration_id`). They are separate tables so specs and prices can be loaded or updated independently.

**Trim, engine, configuration (decision D2, migration V2).** A trim is what is on the window sticker; one trim can come
with several powertrains (a 1.5T with a CVT, a 2.0 with a manual). A **configuration** is one of them: the trim plus an
engine, a transmission and a drivetrain. It is the catalogue entry, one `Car`. An **engine** is identified by who built
it and their code for it, `(builder, engine_code)`, e.g. (Honda, L15B7), so the same engine in several models is one
row. An engine that isn't known is `NULL` in `configurations`, never a guessed or shared placeholder row. The
transmission stays a type plus an optional maker's code; it has no table of its own yet. `engine_cylinders` stays in
`car_specs`, because the car has a cylinder count even when its engine is unknown.

| Table | One row per | Natural key (UNIQUE) | Notes |
|---|---|---|---|
| `makes` | manufacturer | `name` | `discontinued` + `discontinued_year` (NULL if active) |
| `models` | model of a make | `(make_id, name)` | "Civic" exists once per make |
| `model_years` | model in one year | `(model_id, year)` | |
| `trims` | trim of a model year | `(model_year_id, trim_name)` | body style |
| `engines` | physical engine | `(builder, engine_code)` | `aliases`: other names, edited in SQL only for now |
| `configurations` | **catalogue entry** (one `Car`) | `public_id`; the powertrain per trim | `public_id` ("c001") is the `Car` id in both modes |
| `car_specs` | configuration | `configuration_id` (PK) | specs used by filtering and scoring |
| `pricing` | configuration | `configuration_id` (PK) | typical MSRP and used value |

The powertrain key uses `NULLS NOT DISTINCT` (PostgreSQL 15+): normally two NULLs never count as equal, so two rows of
one trim with an unknown engine and otherwise the same powertrain would both be allowed. They can't be told apart, so
they count as duplicates.

Surrogate keys (`SERIAL id`) are what foreign keys point at; natural keys (the UNIQUE columns) are what stop
duplicates and what the loaders match on (`ON CONFLICT`).

**Internal vs public ids.** `configurations.id` is internal: it exists for joins and changes every time the database is
rebuilt. `configurations.public_id` (from the CSV's `id` column, e.g. "c001") is the car's identity outside the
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
| `CHECK` (not blank) | `engines.builder`, `engines.engine_code`, `configurations.transmission_code` | a code is a real value or NULL, never empty |
| `DEFAULT` | `trim_name` 'Base', `discontinued` FALSE, `cargo_capacity_lbs` 0 | |

`SchemaTest` checks the UNIQUE, CHECK, and year rules by SQLSTATE against a real server.

**Not enforced yet** (candidates for Stage 9): positive prices, MPG, horsepower, and seats; `discontinued` agreeing
with `discontinued_year`; `used_market_value <= msrp`.

### Indexes

- Every join column is indexed: primary keys get an index automatically, and each UNIQUE constraint's index starts
  with its foreign key column (`make_id`, `model_id`, `model_year_id`), which serves the joins too.
- Extra indexes (`model_years.year`, `trims.body_style`, `configurations.drivetrain`, `configurations.trim_id`,
  `configurations.engine_id`, `pricing.msrp`, `pricing.used_market_value`) prepare for filtering in SQL. With 44 rows PostgreSQL scans the whole table anyway;
  they start to matter when Stage 3 moves `CarFilter`'s rules into `WHERE` clauses and the catalogue grows (Stage 5).

### Files and loading

| File (`src/main/resources/db/`) | Purpose |
|---|---|
| `migration/V1__stage5_baseline.sql` | the schema as it stood when migrations were introduced (the former `schema.sql`, moved unchanged) |
| `migration/V<n>__*.sql` | every later schema change, one numbered file each (see Migrations) |
| `cars.csv` | **the** demo fixtures: one flat row per car, made-up values (also read by `CarSeedData`) |
| `seed_staging.sql` | TEMP staging table with the CSV's columns |
| `seed_cars.sql` | refuses unless the database is DEMO or TEST, then normalizes staging into the catalogue tables with set-based upserts, parents first (one configuration per car, engine unknown) |
| `load_seed.sql` | psql entry point: staging, `\copy` the CSV, normalize, all in one transaction |

```
cars.csv ──\copy or COPY──► car_seed (TEMP, flat) ──INSERT…SELECT DISTINCT…JOIN──► makes → models → model_years → trims → configurations → car_specs, pricing
```

`DemoCatalogue.loadFixtures` does the same over JDBC (the driver's COPY API), for `recreate-demo` and the tests.

Reading back is the reverse: `JdbcCarRepository` joins the seven tables into one row per configuration, and `CarRowMapper` turns
it into a `Car` (see the JDBC walkthrough below). Practice queries on this schema, each checked by `JoinPracticeTest`, are in
[sql/join_practice.sql](sql/join_practice.sql).

### Stage 5 tables

| Table | One row is | Notes |
|---|---|---|
| `nhtsa_counts` | one count of recalls or complaints for a make, NHTSA model name, and year | written only from an HTTP 200 response; a failed request leaves the old row (or none) |
| `assessments` | one human-reviewed reliability or aftermarket assessment (V3) | years (V6: one model year for reliability; one generation, with `generation_note`, for aftermarket) and scope per facet (engine, transmission, drivetrain: SPECIFIED with a value, ANY with a justification, UNKNOWN); status; proposed and final score (V6: calculated, `NUMERIC`); `band`; rubric version `'1'`; revision |
| `assessment_configurations` | one configuration an assessment covers | many-to-many, listed explicitly (was `assessment_trims` before V2); PR 3b checks it against the scope |
| `research_areas` | one researched area of one assessment | area must belong to the dimension (V6: 7 reliability areas, 8 aftermarket categories); status SUPPORTED / LIMITED / NOT_ASSESSED / INCONCLUSIVE; a conclusion exactly when assessed; proposed and final area score (whole numbers 1-100), optional one-line `shopper_note` |
| `assessment_notes` | one "worth knowing" note of a reliability assessment (V6) | topic BODY / RUST / PAINT, one line; not scored |
| `findings` | one finding in an area | our own words, never copied text |
| `sources` | one source (link, title, kind, date accessed) | shared between assessments; frozen once submitted research uses it |
| `finding_evidence` | one finding + source + configuration | DIRECT / RELATED, SUPPORTS / CONTRADICTS, evidence kind, basis REPORTED / SEARCHED |
| `confidence_factors` | one of the six confidence factors of an assessment | SUPPORTS / LIMITS / UNKNOWN with a note |
| `assessment_events` | one creation or status change | actor role (OWNER or RESEARCHER) and name, note, time; append-only, written only by triggers |
| `fuel_economy_sources` | one fuel-economy file (V5) | kind, URLs, retrieval and snapshot time, SHA-256, `approved_use` DEVELOPMENT_ONLY, limitations; permanent |
| `fuel_economy_source_years` | one model year of a source | the source's own status FINAL / PRELIMINARY / NOT_STATED, with its evidence |
| `fuel_economy_records` | one vehicle row of a source | powertrain (4 classes or NULL = unclassified) with its source fields, normalised drivetrain, transmission and cylinders, `value_kind`, raw row |
| `fuel_economy_values` | one measure and cycle of a record | exact NUMERIC, source field and unit |
| `fuel_economy_mappings` | one configuration-to-record link | PROPOSED / APPROVED / REJECTED / WITHDRAWN; proposer, decision and withdrawal with notes |
| `fuel_economy_suspensions` | one source, record or mapping taken out of publication | reason kind and reason; lifted once, never deleted |
| `fuel_economy_events` | one mapping, suspension, claim or selection event | append-only, written only by triggers; the application role can only read it |

`configurations` holds `nhtsa_recalls_model`, `nhtsa_complaints_model`, `curation_sources`, `curated_as_of` (on
`trims` before V2); `car_specs` gained `towing_capacity_lbs`, and its two scores became nullable (`CHECK 1-100`;
`NUMERIC` since V6, so a calculated score keeps its decimals).
Since V4, `car_specs` also keeps `reliability_assessment_id` and `aftermarket_assessment_id`: the APPROVED assessment
each published score came from. Since V5, `mpg_city` and `mpg_highway` are nullable (both or neither; NULL = not
assessed), `fuel_economy_mapping_id` names the approved mapping they were copied from, and `configurations` holds the
powertrain claim.

### Assessment records (V3)

The rules for human-reviewed records live in PostgreSQL itself (triggers and functions in
`V3__assessment_records.sql`), so they hold for every writer: Java, psql, or a mistake.

- **Actor.** There is no login. `assessment_act_as(role, name, note)` names who is acting (role OWNER or RESEARCHER)
  for the rest of the transaction only (`set_config(..., true)`); creating or changing the status of an assessment
  without one is refused. This is a recorded claim, not proof of identity.
- **Lifecycle.** DRAFT -> PROPOSED (OWNER or RESEARCHER) -> APPROVED / REJECTED / RETURNED (OWNER);
  APPROVED -> SUPERSEDED / WITHDRAWN (OWNER). Any other change is refused (`assessment_transition_role`). A status
  change can't edit content; only approval sets the final score and confidence.
- **Frozen content.** An assessment and everything under it (coverage, areas, findings, evidence, factors) can change
  only while DRAFT. The trigger checks both the old and the new parent row, so nothing can be moved in or out, and
  locks the assessment row `FOR SHARE`, so a submission made at the same moment waits for the edit to finish. A source
  is frozen once submitted research uses it.
- **History.** Creation and every status change write an `assessment_events` row in the same transaction. Events
  can't be inserted by hand (`pg_trigger_depth()`), updated, deleted or truncated; assessments are never deleted.
- **Revision by copy.** `revise_assessment(id)` copies a RETURNED assessment's whole tree into a new DRAFT
  (`revision_of`, `revision` + 1), sharing its sources. The original stays as it was; each is revised once.
- **Catalogue kind.** Assessments are refused outside a REAL or TEST catalogue.
- **Limits.** A superuser can disable triggers; the guards stop mistakes, not a determined administrator.

### Validation and publishing (V4)

`V4__assessment_publishing.sql` adds the rules of CURATION.md that need the whole record, and publishing as SQL
functions; Java (`AssessmentPublisher`, `PublishAssessmentMain`) only names the owner and calls them.

- **Validation** (as V4 wrote it; V6 replaces the scope and area rules, see "Rubric version 1" below).
  `assessment_problems(id)` returns every problem at once: no coverage; an UNKNOWN facet; reliability
  without a SPECIFIED engine and transmission; a transmission type without a code and without a justification (or
  several variants without one); a covered configuration outside the scope (a NULL engine or code never matches);
  missing research areas or confidence factors; no confidence label; DIRECT evidence about an uncovered
  configuration; a SUPPORTED or LIMITED area without enough DIRECT supporting evidence for every configuration; a
  POSITIVE conclusion from searches only. An AFTER UPDATE trigger runs it when an assessment becomes PROPOSED or
  APPROVED (after the row changes, so it sees the owner's label) and undoes the statement if anything is found.
- **Published scores.** A trigger on `car_specs` refuses a score that doesn't match its assessment (APPROVED, same
  dimension, same final score, covering the configuration) and a score with no assessment, except while the fixture
  loader runs in a DEMO or TEST catalogue (`allow_fixture_scores()`, transaction-local). An assessment can't become
  SUPERSEDED or WITHDRAWN while a score points at it.
- **`publish_assessment(id)`** (OWNER): re-validates, refuses a partial overlap with an earlier approved assessment,
  copies score and id, supersedes what it fully covers. **`withdraw_assessment(id, reason)`** (OWNER): clears the scores,
  then WITHDRAWN. Each is one transaction, so a half-published assessment can't exist.
- **`published_score_problems()`**: the consistency check (stale or mismatched scores, scores without an assessment
  outside the demo). Since V7 (below) it returns only these problems; approved assessments not yet published are
  listed separately by `assessments_waiting_to_publish()`.
- **Overall confidence** stays a hand-assigned LOW / MEDIUM / HIGH with written reasoning (a CHECK); changing it on
  approval needs a note.

### Rubric version 1 (V6)

`V6__rubric_version_1.sql` makes the database enforce the owner's rubric version 1 (CURATION.md, "Rubrics, version
1"). It rewrites `assessment_problems`, the update and content triggers, `revise_assessment` and
`publish_assessment`; the V3 and V4 files stay as they were applied.

- **Scope.** Reliability covers one model year (`year_from = year_to`), with engine, transmission and drivetrain all
  SPECIFIED and the transmission code given (an `engines` row always has its code). Aftermarket covers one
  generation, justified in `generation_note`. The rubric version is `'1'`.
- **Areas and scores.** Reliability has seven areas (ENGINE, TRANSMISSION, COOLING_SYSTEM, ELECTRICAL_ARCHITECTURE,
  CHASSIS_AND_SUSPENSION, BRAKES, MAINTENANCE_DEMANDS); aftermarket keeps its eight categories. Before submission
  every area is SUPPORTED or LIMITED, with a conclusion other than INCONCLUSIVE and a proposed score (a whole number
  1-100: `NUMERIC` with a whole-number CHECK, because an `INTEGER` column would silently round a typed 70.5).
- **Calculated, never typed.** `assessment_rubric_score(id, decided)` gives the score from the proposed or final
  area scores: reliability, the harmonic mean, computed as `n*P / sum(P/a)` (P the product of the scores, so the one
  division is the only inexact step); aftermarket, `least(average, replacement parts + 25)`. `trim_scale` drops
  trailing zeros (82, not 82.00000000000000000000); nothing is rounded. The update trigger sets the proposed score at
  submission and the final score at approval, and refuses either one typed by hand.
- **Approving** is `approve_assessment(id, area_scores, confidence, band)` (OWNER): each area's final score is the
  owner's (a JSON object such as `'{"ENGINE": 60}'`) or else its proposed score; then the status changes and the final
  score is calculated, all in one call. It marks the transaction (`carmatch.approving`), and only then do the
  triggers accept the status change and the final area scores. A plain `UPDATE ... SET status = 'APPROVED'` is
  refused, and a returned or rejected assessment can never hold final area scores.
- **Band and cap.** The reviewer records the band the score falls into (`band`: its lowest score); the owner may
  change it on approval. A score of 90 or more, or the 90-100 band, needs the HIGH label: submission and approval are
  refused otherwise.
- **Evidence.** For reliability, evidence about any configuration with the same engine and transmission codes counts
  as DIRECT for every covered configuration (`assessment_evidence_applies`). The V4 rule stays: POSITIVE needs
  REPORTED evidence. `assessment_research_flags(id)` lists, without failing, the areas with no REPORTED evidence for a
  covered configuration, for the reviewer to research further.
- **Shopper notes.** One line per flagged area (`shopper_note`) and per body, rust or paint concern
  (`assessment_notes`); frozen with the rest of the record and copied by `revise_assessment`.
- **Java.** `Car`, the repository and the API carry the two scores as `BigDecimal`; ranking uses them unrounded.
  Explanation text shows a whole score as it is and any other to one decimal place (`ScoreText`).
- **Not enforced:** repair-cost tiers are reviewer guidance only (owner, 2026-12-31).

### Fuel-economy provenance (V5)

`V5__powertrain_fuel_economy.sql` makes MPG nullable (NULL = not assessed, never 0) and records where every published
figure comes from. As in V3 and V4, the rules are triggers and functions in PostgreSQL, so they hold for every writer.
V5 itself imports nothing; `FuelEconomyImportMain` writes the source tables (see "Fuel-economy import" below).

```
fuel_economy_sources ──1:N──► fuel_economy_source_years (the source's own FINAL / PRELIMINARY / NOT_STATED per year)
          │                              │
          └──1:N──► fuel_economy_records (FK source + year) ──1:N──► fuel_economy_values (measure, cycle)
                              │
configurations ──1:N──► fuel_economy_mappings (PROPOSED → APPROVED / REJECTED; APPROVED → WITHDRAWN)
       │                      ▲
       └──1:1──► car_specs.fuel_economy_mapping_id (the selection; FK (mapping, configuration))
fuel_economy_suspensions (one of: source, record, mapping)       fuel_economy_events (append-only history)
```

- **Source data is permanent.** Sources, source years, records and values can't be updated, deleted or truncated.
  A correction is a new source; a problem is a suspension. Sources are `DEVELOPMENT_ONLY` (a CHECK: no other value
  exists yet) and can be recorded only in DEMO and TEST catalogues, so a REAL catalogue holds no fuel-economy source
  and its MPG stays NULL until a later migration adds production authorization.
- **Values** are `NUMERIC` without precision, so a value is stored exactly as the source gave it. Label MPG and MPGe
  must be whole numbers (a CHECK refuses 30.5; nothing is rounded); kWh/100 mi keeps its decimals. Each powertrain
  holds only its measures (a gasoline record has no MPGe; a BEV has no gasoline MPG), and an unclassified record
  (`powertrain` NULL) holds none. EPA Trends records must come from a FINAL model year and are `ORIGINAL_STICKER`;
  fueleconomy.gov records are `AS_PUBLISHED`.
- **Powertrain claim** (`configurations.powertrain_claim` + document, field and quoted value, applicability; all or
  none; OWNER only). Curated evidence, never published or scored. Cylinder count is never a powertrain indicator.
- **Mappings.** A RESEARCHER or the OWNER proposes one, with trim-coverage and engine notes (evidence, not approval);
  only the OWNER approves, rejects or withdraws, each with a note. Approval is checked against the configuration's
  facts: model year, drivetrain and transmission (a NULL on the record needs a written resolution; a stated value must
  match), cylinders (identity only), and the record's powertrain against the claim.
- **One definition.** `fuel_economy_problems(configuration)` returns everything wrong with one configuration's fuel
  economy: an approved mapping that no longer fits, REAL MPG without a selection, a selected mapping that isn't
  eligible (`fuel_economy_mapping_ineligibility`: not APPROVED, suspended, facts, missing city or highway MPG, a
  development-only source in REAL), published MPG different from the record's, MPG on a BEV or PHEV, or a Trends
  selection while an eligible fueleconomy.gov mapping exists. Deferred constraint triggers call it at COMMIT for every
  configuration a change can reach; `select_fuel_economy_mapping` calls it before returning; `JdbcCarRepository` reads
  it per row and `CarRowMapper` refuses a car it reports.
- **Selection** (OWNER): `select_fuel_economy_mapping(mapping)` copies the record's city and highway MPG exactly (BEV
  and PHEV: NULL). `clear_fuel_economy_selection` and `withdraw_fuel_economy_mapping` leave the configuration not
  assessed; nothing is chosen in its place.
- **Official combined MPG** is a `fuel_economy_values` row (measure `GASOLINE_MPG`, cycle `COMBINED`) of the selected
  record. It is not copied into `car_specs`: `JdbcCarRepository` reads it from the record (`mpg_combined_official`),
  and the API shows it as `mpgCombined` (nullable). Scoring and the minimum-MPG filter use only `mpgAverage`, the
  average of city and highway, so the two are never confused (SCORING.md section 2).
- **BEVs and PHEVs (option A).** Their `car_specs` MPG is always NULL, so the fuel-efficiency criterion is not
  assessed: no demonstrated points, never a 0, lower coverage (SCORING.md sections 4.2 and 6.1). Their electric
  measures (MPGe, kWh/100 mi, ranges) are stored in `fuel_economy_values` as separate measures, never compared with
  MPG and not scored. A PHEV's gasoline-mode MPG is never published as its MPG. A separate electric-efficiency
  criterion (option B) would be future work; annual energy cost (option C) is not approved.
- **Suspensions** (OWNER, with a reason kind and a reason): `suspend_fuel_economy('SOURCE' | 'RECORD' | 'MAPPING', id,
  ...)` clears every selection it reaches and returns their public ids; there is no automatic fallback.
  `lift_fuel_economy_suspension` republishes nothing; lifting one while a Trends fallback is selected must switch
  back in the same transaction.
- **Differences** between researched sources are kept and shown by the view `fuel_economy_differences`.
- **Actors.** Every rule re-checks the actor itself (`fuel_economy_actor`): a recognized role among those allowed and
  a non-blank name, so a value set directly with `set_config` is no way around it. As in V3, the actor is a recorded
  claim, not proof.
- **History and the application role.** `fuel_economy_events` is written by SECURITY DEFINER trigger functions only.
  The application runs as `carmatch_app` (NOLOGIN; each pooled connection runs `SET ROLE carmatch_app`, see
  `DatabaseConfig` and `AppConfig`), which has no INSERT, UPDATE, DELETE or TRUNCATE on `fuel_economy_events`,
  `flyway_schema_history` or `catalogue_info`; `pg_trigger_depth()` is a second guard. Schema changes (`DatabaseMain`)
  keep the owner login. Limit: `SET ROLE` can be undone by a session that runs `RESET ROLE`, so this stops mistakes in
  the application, not a hostile one; a separate login role is a later step.

### Import flow (ETL)

Rules shared by every importer:

- **By command only.** `ImportMain` and `FuelEconomyImportMain` are run by hand (README, "Importing"). The app never
  imports. A user request never triggers a fetch, so a slow or failing source can't slow down or break a
  recommendation.
- **Extract, transform, load are separate steps.** Extract reads a file or an HTTP response and nothing else. Transform
  is pure Java (no database, no network), so it is tested on saved samples. Load is the only step that writes. It
  checks the catalogue kind before writing (`CatalogueInfo.require`): `CatalogueLoader` accepts only REAL or TEST,
  `FuelEconomyImporter` only DEMO or TEST. In `ImportMain` the NHTSA step runs only after the catalogue load has
  passed that check.
- **Raw input is kept.** Successful NHTSA responses go under `data/raw/nhtsa/`, and the fuel-economy file sits in
  `data/raw/fueleconomy/` (both git-ignored). The fuel-economy file is also pinned by its committed manifest. An
  import can be re-checked against exactly what was read.
- **Re-runs change nothing.** Loads are upserts keyed on natural identities (public id, `(builder, engine_code)`, a
  file's SHA-256, a model year). Importing the same input twice leaves the same data. The curated catalogue and each
  fuel-economy import each run in one transaction, so a failure leaves the database as it was. NHTSA counts are
  stored one at a time: a failed request stores nothing and keeps any earlier count for that make, model and year,
  and a re-run refreshes `fetched_at`.
- **Nothing is guessed.** A failed request is a failure, never a zero. An unknown value stays NULL. A row that can't
  be understood is rejected with its reasons, or, for the fuel-economy file, refuses the whole file. In the REAL
  catalogue, scores and MPG reach `car_specs` only through a human-approved assessment or mapping. The DEMO
  fixtures carry made-up values.
- **Every run prints a report:** what was loaded, what was rejected and why, what is missing.

```
data/curated/cars.csv ──CuratedCatalogueReader──► valid rows ──CatalogueLoader (one transaction, upserts)──► catalogue tables
                                             └──► rejected rows, with every problem ──────────────┐
NHTSA API ──NhtsaClient──► Ok(count) ──NhtsaImporter──► nhtsa_counts                            ├──► ImportReport
                      └──► Failed(reason): nothing stored ───────────────────────────────────────┘
              (successful raw responses saved under data/raw/nhtsa, git-ignored)

sql/record_assessment.sql ──► DRAFT ─submit─► PROPOSED ──sql/decide_assessment.sql (approve_assessment)──► APPROVED ──PublishAssessmentMain publish──► car_specs scores + assessment ids
```

- **Extract:** `NhtsaClient` accepts only HTTP 200 with a readable results list whose stated count matches the
  records. Anything else (4xx, 5xx, timeout, bad JSON, partial response) is a `Failed` with a reason. Tests use saved
  responses in `src/test/resources/nhtsa/` through a fake transport, so they never touch the network.
- **Transform:** `CuratedCatalogueReader` checks the header, then every row, and reports all of a row's problems.
  Each row is one configuration; rows may share a trim when their powertrains differ, must agree on its body style,
  and give an engine as builder and code together or not at all.
- **Load:** `CatalogueLoader` checks the catalogue kind (REAL or TEST), then upserts parents first in one transaction
  and never touches the two scores. A known engine becomes (or reuses) one `engines` row. Importing the same file
  twice changes nothing.

#### Fuel-economy import

```
data/sources/fuel-economy-sources.json (committed: URLs, snapshot, retrieval, size + SHA-256, year statuses)
        │
data/raw/fueleconomy/vehicles.csv.zip ──FuelEconomySourceFile (zip and entry size + SHA-256)──► lines
        ──FuelEconomyGovVehicles (classify, normalise, exact values; any surprise refuses the file)──► vehicles
        ──FuelEconomyImporter (DEMO or TEST; one transaction; years already loaded are skipped)──► fuel_economy_*
        └──► FuelEconomyImportReport

FuelEconomyMappingResearch: candidates (search aid) ─► propose (OWNER or RESEARCHER) ─► PROPOSED mapping
        ──OWNER in psql: approve_fuel_economy_mapping, select_fuel_economy_mapping──► car_specs MPG + mapping id
```

- **Provenance lives in git.** `FuelEconomySourceManifest` reads the committed manifest; nothing about a source is
  typed on the command line. The file is downloaded once by hand (README) into the git-ignored `data/raw/`; the
  importer never touches the network and refuses a file whose size or SHA-256 (zip or CSV entry) differs.
- **Only `vehicles.csv`, only what it says.** EPA Trends is deferred (owner, 2026-12-30). The header must be exactly
  the 84 known columns; a row of the wrong width, a duplicate id, a fractional or non-numeric label figure or an
  unknown date refuses the whole file, because the file would not be understood.
- **Powertrain** comes from `atvType`, `fuelType1` and `fuelType2` only (the source's own classification), never from
  names: GASOLINE (no `atvType`, a gasoline `fuelType1`, no `fuelType2`), CONVENTIONAL_HYBRID (`Hybrid`, gasoline),
  BEV (`EV`, Electricity), PHEV (`Plug-in Hybrid`, gasoline + Electricity). Everything else (FFV, diesel, CNG,
  bi-fuel, fuel cell, inconsistent combinations) is unclassified: raw row kept, no values. Mild hybrids follow EPA's
  `atvType = Hybrid`; `eng_dscr` is in the evidence and the report counts them.
- **Normalisation, never guessed.** Drive: Front/Rear/All-Wheel Drive, 4-Wheel Drive and Part-time 4-Wheel Drive map;
  '4-Wheel or All-Wheel Drive', '2-Wheel Drive' and blank stay NULL. Transmission: MANUAL ('Manual N-spd'),
  AUTOMATIC ('Automatic N-spd', '(SN)', '(A2)'), CVT ('(AV-SN)', '(variable gear ratios)'); single-speed '(A1)',
  automated manuals '(AM…)', '(L…)', blank and unseen shapes stay NULL. Nothing becomes DCT. A NULL fact needs a
  written resolution in the mapping. The gear count is not stored; `candidates` shows it from the raw text.
- **Values** are the source's exact text as `NUMERIC` (BEV kWh/100 mi, for instance, is unrounded: 39.6698), with the
  source field and unit. Per class: gasoline and hybrid `city08`/`highway08`/`comb08` as GASOLINE_MPG; BEV MPGe
  (`city08`…), kWh/100 mi (`cityE`…) and range (`range`); PHEV gasoline-mode MPG (`city08`…), electric MPGe
  (`cityA08`…), composite MPGe (`phevCity`…) and electric range (`rangeA`). A 0 or a blank is "not given": no row.
  Fields the research did not define (PHEV `range` and `cityE`…, `rangeCity`/`rangeHwy`) are not stored; they stay in
  `raw_row`.
- **Year status** is the manifest's, as the source states it: MY2027 PRELIMINARY (the download page's label), every
  other year NOT_STATED. Nothing is inferred as FINAL.
- **Re-runs.** One file is one source row, found again by SHA-256; a model year is loaded whole or not at all, so
  importing again changes nothing and more years can be added later. A recorded file whose manifest provenance
  changed is refused.
- **Mappings are proposed by hand.** `candidates` lists the configuration's model year and marks conflicting facts
  (hidden unless `--all`) and NULL facts that need a resolution; its text filter is a parameterised, literal search
  of make and model, a search aid only. The authority at approval is `fuel_economy_mapping_fact_problems` in
  PostgreSQL. `propose` sets the actor (`assessment_act_as`) and calls `propose_fuel_economy_mapping` in one
  transaction. Approval and publishing stay with the OWNER in psql.
- **Demo rebuilds.** `recreate-demo` refuses while the demo holds fuel-economy mappings, unless `--force`; imported
  sources can be re-imported, human proposals and decisions can't.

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
- **V2, catalogue configurations, is data-preserving.** It runs as one transaction on a database that already has
  cars: every trim becomes exactly one configuration with the same public id, transmission and drivetrain, and an
  unknown engine; specs, pricing and assessment links move to it; nothing is guessed. It refuses to run (changing
  nothing) if a trim lacks specs or pricing. `CatalogueUpgradeTest` builds a database at V1, loads the 44 fixtures the
  V1 way (`src/test/resources/db/v1/seed_cars_v1.sql`, a frozen copy of the V1 loader), migrates, and checks every
  stored value and every `Car` field.
- **Rebuilding** applies to the demo only: `DatabaseMain recreate-demo`. The real catalogue is never dropped.
  There is no drop-all script.
- **V5, fuel-economy provenance, keeps every existing value.** It refuses to run (changing nothing) on a REAL
  catalogue that has MPG, because that MPG would need a source record. `FuelEconomyUpgradeTest` migrates a V4 demo
  with the 44 fixtures and compares every pre-V5 column, and checks that a failure part way through leaves the
  database at V4. The Tesla fixture's correction (132 was MPGe) reaches an existing demo database only when it is
  rebuilt with `recreate-demo`.
- **V6, rubric version 1, keeps every existing value.** It refuses to run (changing nothing) if any assessment
  exists, because records under the old draft rubric can't be converted without inventing area scores (none existed
  when it was written). The two `car_specs` scores become `NUMERIC`: `RubricVersion1UpgradeTest` migrates a V5 demo
  with the 44 fixtures and checks every score is unchanged (88 stays 88), and that an old assessment stops V6.

- **V7, the check split, changes no table.** `published_score_problems()` keeps its name and columns and drops
  V4's "approved but not published here" rows; `assessments_waiting_to_publish()` lists them instead (public id,
  dimension, assessment id, reason), adding "it can't be published as it stands: ..." with the validation problems
  when the catalogue changed after the approval. `PublishAssessmentMain check` prints both sections and exits 1 only
  for problems (owner, 2026-12-30 and 2026-12-31).

- **V8, user data (Stage 7), adds eight tables and changes none.** See "User data (V8)" below.
  `UserDataUpgradeTest` migrates a V7 database holding the 44 fixtures and an assessment, and checks every table that
  existed is unchanged row for row (count and an MD5 of every row) and the eight new ones are empty. From V8 on, a
  database can hold data nothing else can recreate: back up before every migration (below), also of the demo if
  anyone saved something there. `recreate-demo` drops the demo database, user rows included.

**Backup and recovery.** Flyway Community has no undo migration. Before migrating a database that holds anything:

1. Back up: `pg_dump -Fc -d <database> -f backups/<database>-<date>-before-v<N>.dump` (`backups/` is git-ignored).
2. Verify the backup: restore it into a copy whose name ends in `_test` (`createdb <copy>_test`, then
   `pg_restore -d <copy>_test <dump>`), and compare the row counts of every table and every car row with the
   original.
3. Rehearse: run `DatabaseMain migrate` with `DB_URL` naming the copy, then check it (the program, the counts, and the
   cars). Drop the copy.
4. Migrate the database itself only after the PR is merged.

A migration that fails rolls back on its own (one transaction) and leaves the database as it was. To undo one that
succeeded, drop the database and restore the backup (`createdb <database>`, `pg_restore -d <database> <dump>`); for
`car_dealership` this is the only way, since it is never rebuilt. Anything written after the migration is lost, so
recover before entering new data.

### User data (V8)

Stage 7 stores what people save: accounts, preference profiles and saved cars. Unlike the catalogue, none of it can
be reloaded from a file, so the database refuses what it can (owner, 2027-01-01 and 2027-01-02).

```
users 1──* preference_profiles 1──* profile_vehicle_types        (body_style)
  │                             1──* profile_drivetrains          (kind REQUIRED/PREFERRED, drivetrain)
  │                             1──* profile_transmissions        (kind, transmission)
  │                             1──* profile_secondary_use_cases  (use_case)
  │                             1──* profile_importance           (criterion, rating 0-10)
  └──* saved_vehicles *──1 configurations
```

- **`users`** keeps minimal personal data: a random `public_id` (UUID, the only id that leaves the database), the
  email, a display name, the password's BCrypt hash and the creation time. The email is stored as typed and is unique
  ignoring case (a unique index on `lower(email)`), with a basic format check (one `@`, a dot after it, no spaces, at
  most 254 characters). The hash column accepts only the BCrypt format (`$2a$`, `$2b$` or `$2y$`, a two-digit cost,
  53 characters of salt and hash), so a plain password can't be stored by mistake. Login itself is item 7.
- **`preference_profiles`** is a saved request: one column per single value of `UserPreferences`, under the engine's
  names (`budget_max`, `required_budget_min`, `preferred_min_mpg`, `primary_use_case`...), with the same defaults
  (`min_passengers` 2, `condition` EITHER). A user can have several, each with a name unique for that user ignoring
  case ("Daily driver", "Weekend project"). `version` starts at 1 for optimistic locking (item 4; the transactions
  walkthrough, section 6). A trigger sets `updated_at` on every change, whoever makes it.
- **Sets and ratings are child tables** (normalized, owner's decision): each value a row, and the primary key
  refuses the same value twice. The required and preferred drivetrains share one table with a `kind` column, as do
  the transmissions. No rows means no choice made, as a `null` set does in Java. `profile_importance` holds only the
  ratings the user gave; a criterion without a row keeps its default (`ScoringWeights.DEFAULT_IMPORTANCE`).
- **`saved_vehicles`** is one row per user and configuration, with the time it was saved. A configuration someone
  has saved can't be deleted from the catalogue (`ON DELETE RESTRICT`; an index on `configuration_id` makes the
  lookup cheap).
- **Deleting a user deletes everything of theirs** (`ON DELETE CASCADE` from `users` to profiles, from profiles to
  their child rows, and from `users` to saved vehicles): a hard delete, and the database guarantees nothing is left
  behind. Item 6 runs it as one transaction.

**Which rules live where.** The database holds every rule one row can show: the allowed values (the same lists as
the Java enums), budgets above 0, a minimum at most its maximum, MPG and horsepower above 0, a horsepower range in
order, ratings 0-10. Rules that compare rows stay in Java (`UserPreferences.build()`, decision 2026-12-27): not every
importance rated 0, and the primary use case is not also a secondary one. `UserDataSchemaTest` shows both: each check
refusing a bad value and accepting the edge values, every Java enum value accepted, and the rules across rows
accepted by the database. It runs every test in one rolled-back transaction, with a savepoint before each statement
expected to fail (transactions walkthrough, section 3).

**Privileges.** V5's default privileges give the application role `carmatch_app` SELECT, INSERT, UPDATE and DELETE on
every new table and the use of its id sequence; `UserDataSchemaTest` checks the app can do all of it, cascades
included.

**The repositories (Stage 7 item 3).** Plain JDBC, one class per part: `UserRepository`, `ProfileRepository`,
`SavedVehicleRepository`. Each method takes the `Connection` to work on and never commits; the caller runs it
inside `Transactions.inTransaction` (transactions walkthrough, section 7).

- **Public ids only:** a user, a profile and a car are named by their public ids (UUIDs, and `c001` for cars). The
  internal ids stay inside SQL.
- **Only the owner's rows:** every method names the user and matches `user_id`, so another user's profile or saved
  car is simply "not found" (`Optional.empty()`, `false`), never returned or changed.
- **A profile is a `UserPreferences`** (owner, 2027-01-02). Saving writes the row, then the child rows (batched, one
  table after another). An update changes the row, raises `version` by 1, deletes the old child rows and inserts the
  new ones. Reading builds the preferences through `UserPreferences.builder()`, so the core's rules check a stored
  profile again. A row they refuse, such as every rating set to 0 through `psql`, is reported as a
  `RepositoryException`; it isn't repaired. Amounts come back with two decimals (`45000` reads as `45000.00`, the
  same value).
- **Refusals are their own exceptions, not `RepositoryException`:** `EmailAlreadyUsedException` and
  `ProfileNameTakenException` (recognised by the unique index's name in PostgreSQL's error), `UnknownUserException`,
  `UnknownCarException`. The API can answer them as the client's mistake instead of a 503 (item 8). After a
  refusal, PostgreSQL has aborted the transaction, so it ends there.
- **Saving a car twice is harmless** (owner, 2027-01-02): `INSERT ... ON CONFLICT DO NOTHING`. The second save
  changes nothing, keeps the first time and answers `SaveResult.ALREADY_SAVED`. Two saves at the same moment can't
  both insert, and neither fails.
- **Not here yet:** refusing a stale save (item 4), deleting a user (item 6), the password hash for login (item 7).
  `User` has no hash field, so it can't leak into a log or a response.

### Catalogue kinds (REAL, DEMO, TEST)

The made-up fixtures and the real catalogue never share a database (decision D6). Each database records what it holds
in `catalogue_info`, one row, set once by `DatabaseMain init` and never changed: its primary key can only be `TRUE`, and
a trigger refuses `UPDATE`, `DELETE`, and `TRUNCATE`. A migration can't know which kind an existing database is, so V2
leaves it empty and every program refuses the database until it is set.

| Kind | Database | Allowed writers |
|---|---|---|
| REAL | `car_dealership` (starts empty) | `CatalogueLoader` (`ImportMain`), `AssessmentPublisher`, `record_assessment.sql`, `decide_assessment.sql` |
| DEMO | `car_dealership_demo` | the fixture loader (`seed_cars.sql`, `recreate-demo`); development-only fuel-economy sources (V5), written by `FuelEconomyImporter` (`FuelEconomyImportMain`) |
| TEST | `*_test` | all of them |

Since V5, `CatalogueLoader` refuses curated MPG in a REAL catalogue: REAL MPG comes only from a selected, approved
fuel-economy record.

- **The rule lives in PostgreSQL:** `require_catalogue_kind(action, allowed...)` raises an error unless the kind is
  one of `allowed`. Every writer calls it first, inside its own transaction, so a psql script is refused exactly like
  Java. `CatalogueInfo` is the Java side (`read`, `init`, `require`).
- **Names must fit the kind** (`CatalogueInfo.init`): TEST only on names ending in `_test`, REAL never there and never
  on `car_dealership_demo`, DEMO never on `car_dealership`. DEMO is allowed on `_test` names so tests can rebuild a demo
  of their own.
- **Defaults** (`DatabaseConfig`): `Main` and Spring read `car_dealership_demo`; `ImportMain`, `PublishAssessmentMain`
  and `DatabaseMain` use `car_dealership`. `DB_URL` overrides all of them, and the kind check still applies.
- **`recreate-demo`** (`DemoCatalogue.recreate`) drops a database only if it is already a DEMO catalogue or has no
  tables at all, and refuses `car_dealership` by name.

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
- **One query, two uses:** `SELECT_CARS` (the seven-table join) is shared by `findAll` (`ORDER BY c.public_id COLLATE "C"`)
  and `findById` (`WHERE c.public_id = ?`). `COLLATE "C"` sorts by character codes like Java's `String.compareTo`, so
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

## Transactions walkthrough (Stage 7)

Stage 7 stores data that cannot be reloaded: a user's profile and saved cars. A half-written profile, or one silently
overwritten by another tab, would be lost for good. This section explains the tools, on code that already exists.
Every claim marked *(test)* is shown by `TransactionBehaviourTest`, which opens two or three connections to its own
`car_dealership_tx_test` database (table `demo`: an id, a budget and a version, standing in for a profile). The
exercises at the end let you watch the same things happen in two `psql` windows.

### 1. What a transaction guarantees

A transaction is a group of statements that the database treats as one:
- **All or nothing** (atomicity): it ends with `COMMIT` (everything stays) or `ROLLBACK` (nothing happened).
- **Invisible until commit** (isolation): other connections never see its unfinished work, not even for a moment
  (no "dirty reads" in PostgreSQL). *(test: `uncommittedWorkIsInvisibleToOthersAndRollbackUndoesIt`)*
- **Consistent and durable:** constraints hold at the end, and once `COMMIT` returns, the data survives a crash.

Together these are called ACID. Both statements of a committed transaction appear to others at the same moment.
*(test: `committedWorkBecomesVisibleToEveryone`)*

### 2. Autocommit, and taking control of it

JDBC starts every connection in **autocommit** mode: each statement is its own transaction, committed as soon as it
finishes, and there is nothing left for `rollback()` to undo (the driver refuses it). *(test:
`withAutocommitEachStatementIsItsOwnTransaction`)* That is right for `JdbcCarRepository`: each of its methods is one
`SELECT`.

When several statements must succeed together, the code turns autocommit off. `CatalogueLoader.load`
([CatalogueLoader.java:88-109](src/main/java/com/dealership/etl/CatalogueLoader.java#L88-L109)) is the pattern used
throughout the project:

```java
try (Connection conn = dataSource.getConnection()) {
    conn.setAutoCommit(false);              // from here on, nothing is visible until commit()
    try {
        ... every car, each a few INSERTs ...
        conn.commit();                      // all of it appears at once
        return new LoadResult(inserted, cars.size() - inserted);
    } catch (SQLException | RuntimeException e) {
        conn.rollback();                    // undo every car written so far
        throw e;
    }
} catch (SQLException e) {
    throw new RepositoryException("Failed to load the curated catalogue (nothing was written)", e);
}
```

- **`RuntimeException` too:** a Java bug or a refused value halfway is just as much a reason to undo as an SQL error.
- **One connection:** a transaction belongs to a connection. Every statement of it must use the same `conn`; a
  second `getConnection()` would be a different transaction, committed on its own.
- **The pool:** the app and the commands use a Hikari pool, where `close()` hands the connection back rather than
  closing it. If code hands it back mid-transaction, Hikari rolls the unfinished work back and turns autocommit on
  again, so the next borrower starts clean. *(test: `thePoolRollsBackAndResetsAConnectionHandedBackMidTransaction`)*
  That is a safety net, not a way of working: always end a transaction yourself.

### 3. Errors inside a transaction

In PostgreSQL, one failed statement spoils the whole transaction. After, say, a duplicate key (SQLSTATE `23505`),
every further statement is refused with `25P02` ("current transaction is aborted, commands ignored until end of
transaction block"), even a harmless `SELECT 1`, until `ROLLBACK`; and the rollback also undoes the statements that
worked before the error. *(test: `oneFailedStatementAbortsTheWholeTransaction`)*

A **savepoint** is a marker inside a transaction: `rollback(savepoint)` undoes only what came after it, and the
transaction can go on and commit. *(test: `aSavepointKeepsTheWorkBeforeIt`)* Useful when one step is allowed to fail;
not needed when any failure means "undo everything", which is the usual case here.

### 4. Isolation levels

Isolation says what a transaction sees of other transactions that commit while it runs. PostgreSQL offers three
levels (it treats a request for the fourth, Read Uncommitted, as Read Committed):

| Level | What each statement sees | What can go wrong |
|---|---|---|
| **Read Committed** (the default) | Everything committed before *that statement* started | The same query can give a new answer within one transaction (a non-repeatable read) *(test: `readCommittedSeesOtherCommitsMidTransaction`)*; read, then write a value computed in Java, loses another transaction's update *(test: `readThenWriteUnderReadCommittedLosesAnUpdate`)* |
| **Repeatable Read** | One snapshot, taken at the transaction's first query *(test: `repeatableReadKeepsOneSnapshot`)* | Updating a row that someone else changed and committed after the snapshot is refused with `40001` (serialization failure) *(test: `repeatableReadRefusesTheSecondWriterInstead`)* |
| **Serializable** | As Repeatable Read, and the result must equal *some* one-at-a-time order | More `40001` refusals; it also prevents "write skew" (two transactions each reading what the other changes). Not shown in the tests. |

- **Lost update, concretely:** two tabs both read a budget of 100; one saves 110 (+10), the other 120 (+20). Under
  Read Committed the result is 120, and the +10 is silently gone. Under Repeatable Read the second save is refused
  instead, and nothing is lost.
- **`40001` means "try again":** the whole transaction is rolled back and run again from the start (reading fresh
  data). Code that uses Repeatable Read or Serializable must be ready to retry.
- **In JDBC:** `conn.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ)`, set *before* the
  transaction's first statement.

### 5. Locks

Every `UPDATE` or `DELETE` locks the rows it changes until its transaction ends; a second transaction that wants to
change the same row waits. Reads never wait for writers, and writers never wait for readers.

- **`SELECT … FOR UPDATE`** locks rows while only reading them, so nobody can change them between the check and the
  write. V4's `publish_assessment` does exactly this: `SELECT * INTO a FROM assessments WHERE id = target_id FOR
  UPDATE`, then checks the assessment's status and publishes it, with no other transaction able to withdraw it in
  between. A second writer waits; with `SET LOCAL lock_timeout = '200ms'` it gives up with `55P03` instead of waiting
  until the holder commits. Other rows are not locked. *(test: `selectForUpdateMakesASecondWriterWait`)*
- **Deadlock:** A holds row 1 and wants row 2, while B holds row 2 and wants row 1. Neither can go on. PostgreSQL
  checks for this after `deadlock_timeout` (1 second by default) and cancels one of them with `40P01`; the other
  then finishes. *(test: `locksTakenInOppositeOrderDeadlockAndOneTransactionIsCancelled`)* The cure is a fixed order:
  if every transaction locks rows in the same order (for example by id), this cannot happen.

### 6. Optimistic vs pessimistic locking

A web user opens a profile, thinks for five minutes and saves. A lock (pessimistic locking) can't be held across
that: a transaction must not stay open between HTTP requests, and the user may never come back.

**Optimistic locking** holds nothing. The row carries a `version` number; a save says which version it started from:

```sql
UPDATE preference_profiles SET ..., version = version + 1 WHERE id = ? AND version = ?
```

One row updated: the save worked. Zero rows: someone saved in between, and the save is reported as a conflict
instead of overwriting their work. *(test: `aVersionCheckRefusesAStaleSaveWithoutHoldingAnyLock`)* That is item 4.

### 7. Where a transaction belongs

A transaction should match one thing the user does: "save my profile" is one profile row plus its child rows, all
or nothing. So it belongs around the **use case**, in the service, not inside each repository method (a repository
method that committed on its own could not be combined with another into one unit). Two common ways to do that:

- **By hand:** the service opens the connection, turns autocommit off, passes the `Connection` to each repository
  call, and commits or rolls back (the pattern of section 2).
- **Spring's `@Transactional`:** Spring opens the transaction when the annotated method starts, keeps the connection
  for the current thread so repository code picks it up, and commits or rolls back when the method ends.

**The project passes the `Connection` by hand** (owner, 2027-01-02, item 3), through one small class,
[Transactions.java](src/main/java/com/dealership/repository/Transactions.java):

```java
StoredProfile saved = transactions.inTransaction(conn -> profiles.create(conn, user, "Weekend car", prefs));
```

`inTransaction` borrows one connection and turns autocommit off. It runs the work, commits if the work returns,
and rolls back if it throws anything (an SQL error, a refusal, a bug, even an `Error`). An `SQLException`
reaches the caller as a `RepositoryException`; anything else reaches it unchanged.

Why by hand rather than `@Transactional`:

- **Plain-Java core** (design decision 1): the repositories and the services stay testable with plain JUnit on a
  `_test` database, without a Spring context.
- **Nothing hidden:** `@Transactional` only covers code that fetches its connection through Spring
  (`DataSourceUtils` or `JdbcTemplate`). A plain `dataSource.getConnection()`, as every repository here does, would
  quietly get a second connection outside the transaction: nothing fails, and "all or nothing" is lost.
- **No proxy traps:** with `@Transactional`, a call from one method to another in the same class skips the
  transaction, and by default checked exceptions commit instead of rolling back.
- **No new dependency:** `spring-boot-starter-jdbc`, plus a transaction manager around `AppConfig`'s own pool.
- **The price:** a `Connection` parameter in every repository method, and later in the services.

**Tests and the pool.** Because a repository works on the connection it is given, a test gives it its own and rolls
back at the end. `ProfileRepositoryTest` proves "a failure halfway leaves nothing stored": a test-only wrapper around
the connection makes the importance ratings' insert fail after the profile row and its first child rows were written.
After a failed create, not one row is kept; after a failed update, the old profile is unchanged. Closing a plain
connection would discard unfinished work anyway, so `TransactionsTest` reuses one connection, as a pool does, to show
the runner's own rollback matters.

Switching to `@Transactional` stays possible later (Stage 9), for instance if the project moves to many services
or to JPA.

### Try it in two `psql` windows

Use a practice database of your own, ending in `_test` so nothing real is ever touched. In one window:

```
createdb -U postgres car_dealership_psql_test
psql -U postgres -d car_dealership_psql_test
CREATE TABLE demo (id INTEGER PRIMARY KEY, budget INTEGER NOT NULL, version INTEGER NOT NULL DEFAULT 1);
INSERT INTO demo (id, budget) VALUES (1, 100), (2, 200);
```

Then open a second window with the same `psql` command. `psql` is in autocommit mode like JDBC; `BEGIN` starts a
transaction. Reset the data between exercises with `UPDATE demo SET budget = id * 100, version = 1;`.

1. **Invisible until commit.** A: `BEGIN; UPDATE demo SET budget = 150 WHERE id = 1;` B: `SELECT * FROM demo;` (still
   100). A: `COMMIT;` B: select again (150).
2. **An aborted transaction.** A: `BEGIN; INSERT INTO demo VALUES (1, 0);` (duplicate key) then `SELECT 1;` (refused:
   "current transaction is aborted"). `ROLLBACK;`
3. **A savepoint.** A: `BEGIN; UPDATE demo SET budget = 150 WHERE id = 1; SAVEPOINT s; INSERT INTO demo VALUES (1, 0);
   ROLLBACK TO SAVEPOINT s; COMMIT;` The budget is 150.
4. **Read Committed vs Repeatable Read.** A: `BEGIN; SELECT budget FROM demo WHERE id = 1;` B: `UPDATE demo SET
   budget = 150 WHERE id = 1;` A: select again (150), `COMMIT;`. Reset, then repeat with A starting
   `BEGIN ISOLATION LEVEL REPEATABLE READ;` (still 100 until A commits).
5. **The lost update, then its refusal.** A and B: `BEGIN;` and `SELECT budget FROM demo WHERE id = 1;` (both 100).
   A: `UPDATE demo SET budget = 110 WHERE id = 1; COMMIT;` B: `UPDATE demo SET budget = 120 WHERE id = 1; COMMIT;`
   (120: A's change is gone). Reset, then repeat with both starting `BEGIN ISOLATION LEVEL REPEATABLE READ;`: B's
   update is refused ("could not serialize access due to concurrent update"); `ROLLBACK;`
6. **A lock makes you wait.** A: `BEGIN; SELECT * FROM demo WHERE id = 1 FOR UPDATE;` B: `UPDATE demo SET budget = 0
   WHERE id = 1;` (B hangs). A: `COMMIT;` (B finishes at once). Then do it again, this time with B starting
   `BEGIN; SET LOCAL lock_timeout = '2s';`: after two seconds B gives up ("canceling statement due to lock
   timeout"). `ROLLBACK;` in both.
7. **A deadlock.** A: `BEGIN; UPDATE demo SET budget = 101 WHERE id = 1;` B: `BEGIN; UPDATE demo SET budget = 202 WHERE
   id = 2;` A: `UPDATE demo SET budget = 102 WHERE id = 2;` (waits) B: `UPDATE demo SET budget = 201 WHERE id = 1;`
   About a second later one window says "deadlock detected". `ROLLBACK;` in both.
8. **Optimistic locking.** A and B: `SELECT version FROM demo WHERE id = 1;` (both 1). A: `UPDATE demo SET budget = 110,
   version = version + 1 WHERE id = 1 AND version = 1;` (`UPDATE 1`). B: the same with `budget = 120` (`UPDATE 0`:
   the conflict).

When you are done: `dropdb -U postgres car_dealership_psql_test`.

## Spring layer walkthrough (Stage 6)

The recommendation engine is plain Java (`model`, `filter`, `scoring`, `service`): `Main` and the tests run it without
Spring. Spring Boot adds one thing on top, an HTTP front door: `api/` (controller, DTOs, error handler) and
`config/AppConfig` (how the objects are built). The endpoints and JSON fields are in [API.md](API.md).

```
HTTP request ─► DispatcherServlet ─► RecommendationController ─► RecommendationEngine ─► CarRepository
  (JSON)           (Spring MVC)        │ @Valid RecommendationRequest    (plain Java)        (in-memory or JDBC)
                                       │ toUserPreferences(...)
                                       ▼
HTTP response ◄── Jackson ◄──────── RecommendationResponse (DTO)       GlobalExceptionHandler ─► ApiError (4xx/5xx)
```

### Start-up: how Spring finds the pieces

- `CarDealershipApplication` is annotated `@SpringBootApplication`. That turns on **component scanning** of its
  package, `com.dealership`, and everything below it, plus Spring Boot's auto-configuration (the embedded Tomcat
  server on port 8080, Jackson for JSON, Bean Validation).
- Scanning finds three kinds of classes by their annotations: `@Configuration` (`AppConfig`), `@RestController`
  (`RecommendationController`) and `@RestControllerAdvice` (`GlobalExceptionHandler`). The engine classes have no
  annotations, so Spring never creates them on its own: only through `AppConfig`.
- `application.properties` supplies the settings: `server.port`, `spring.datasource.*` (read from `DB_URL`, `DB_USER`,
  `DB_PASSWORD`), `dealership.repository.type` (from `REPOSITORY_TYPE`, default `inmemory`), and
  `spring.flyway.enabled=false` (the app never migrates; see "Migrations (Flyway)").

### Dependency injection

A class **asks** for the objects it needs in its constructor instead of creating them:

```java
public RecommendationController(RecommendationEngine engine, CarRepository repository) {
    this.engine = engine;
    this.repository = repository;
}
```

- The controller never writes `new JdbcCarRepository(...)`. It depends on the `CarRepository` **interface**, and
  Spring passes in whichever implementation `AppConfig` built. The same controller therefore serves the in-memory
  fixtures in tests and PostgreSQL in JDBC mode, unchanged.
- With a single constructor Spring needs no annotation (`@Autowired` is optional). Constructor injection also makes
  the fields `final`: a controller can't exist half-built.
- This is the same idea as the plain-Java core, where `RecommendationEngine` takes a repository, a filter and a
  scorer. Spring only automates the wiring that `Main` does by hand.

### `@Configuration` and `@Bean`

`AppConfig` is the recipe. Each `@Bean` method returns one object (a **bean**) that Spring builds once at start-up
and shares with everything that asks for that type (a singleton):

| Bean | What the method does |
|---|---|
| `carRepository` | Reads `dealership.repository.type`. `jdbc`: checks the database first (schema at the latest migration, catalogue kind set; it refuses to start otherwise), then a HikariCP pool that runs every statement as the application role. Anything else: `InMemoryCarRepository` (the 44 fixtures). Either way it is wrapped in `ExcludedMakesCarRepository`, so the dealership policy applies to every car the app can return. |
| `recommendationEngine` | `new RecommendationEngine(carRepository, new CarFilter(), new RecommendationScorer())`. Its parameter is the bean above: Spring resolves the dependency by type. |

- `@Value("${dealership.repository.type:inmemory}")` injects a setting; the text after `:` is the default when the
  setting is missing.
- Spring decides the **order**: `recommendationEngine` needs a `CarRepository`, so `carRepository` is built first. A
  missing bean, or two beans of one type with no way to choose, stops start-up with an error naming them.
- **No default password** (Stage 6 item 3): `application.properties` reads `${DB_PASSWORD:}` (empty when missing),
  and in JDBC mode `AppConfig` refuses to start on an empty password (`DatabaseConfig.requirePassword`). The commands
  (`DatabaseConfig.fromEnvironment`) and the test helper (`TestDatabase`) refuse the same way. A missing secret stops
  the program with a clear message instead of trying a well-known password. In-memory mode needs none.

### The controller

```java
@RestController                      // every method's return value is written as the response body (JSON)
@RequestMapping("/api")              // prefix for every path below
public class RecommendationController {
    @PostMapping("/recommendations")
    public ResponseEntity<RecommendationResponse> recommend(@Valid @RequestBody RecommendationRequest request) { ... }

    @GetMapping("/cars/{id}")
    public ResponseEntity<RecommendationResponse.CarDto> getCar(@PathVariable("id") String id) { ... }
}
```

- `@RequestBody`: Jackson reads the JSON body into a `RecommendationRequest`, matching JSON names to setters. An
  unknown enum value or a wrong type fails here (`HttpMessageNotReadableException`, 400).
- `@Valid`: Bean Validation then checks the DTO's annotations (`@NotNull`, `@DecimalMin`) before the method runs;
  a failure is `MethodArgumentNotValidException` (400). These check only the request's **shape**. The business rules
  (for example budget minimum at most maximum) are in `UserPreferences.build()`, the same for the API, `Main` and the
  tests, so they are written once (see "Validation rules").
- `toUserPreferences` copies every field to the `UserPreferences` builder under the same name: since Stage 6 item 4
  the request uses the engine's names (`requiredMinMpg`, `preferredBudgetMin`, ...) and exposes all 19 options plus
  `importance`, so no translation is needed. `spring.jackson.deserialization.fail-on-unknown-properties=true` makes an
  unknown field a 400 instead of being ignored (a misspelt requirement would otherwise vanish silently).
- `ResponseEntity` sets the status: `ok(...)` is 200; `getCar` answers 404 with an empty body when the repository has
  no such car (or the policy hides it).
- The controller holds no logic of its own: translate, call the engine, translate back. That keeps every rule
  testable without HTTP.

### DTOs (data transfer objects)

`RecommendationRequest` and `RecommendationResponse` are the API's **public contract**, separate from the internal
`UserPreferences`, `Car` and `CarRecommendation`.

- The core can change without breaking clients, and the API chooses what to show. `CarDto.from(car)` copies only the
  fields a client should see.
- The request is a mutable JavaBean (no-argument constructor plus setters), because that is what Jackson fills in by
  default. Defaults live in the field initialisers: `minPassengers = 2`, `condition = EITHER`.
- The response classes are read-only (final fields and getters). Jackson writes a getter `getMatchPercentage()` as
  `"matchPercentage"`. A `null` is written as `null` (missing MPG or an unassessed score is never 0); `ApiError` uses
  `@JsonInclude(NON_EMPTY)` to leave out empty `violations`.
- **What the API chooses not to show** (item 6): `Car` keeps the reliability and aftermarket scores, because the
  scorer ranks with them, but `CarDto` has no field for either. It has `reliability` and `aftermarket` instead, built
  from `Car.getReliabilityForShoppers()` and `getAftermarketForShoppers()`: a `ShopperAssessment` with the band's
  description (`ReliabilityBand`, `AftermarketBand`, the CURATION.md tables word for word, checked by
  `ShopperAssessmentTest`) and the shopper notes. `JdbcCarRepository` reads them from the published assessment that
  `car_specs` points to (`assessments.band`, `research_areas.shopper_note`, `assessment_notes`). A car without a
  published assessment, such as every demo fixture, gets `null`: leaving a field out of the DTO is the only way to be
  sure no client sees it. `ShopperAssessmentApiTest` checks that no score appears anywhere in either endpoint's JSON.
- **The match in detail** (item 5): `RecommendationItem.from` copies `ScoreBreakdown`'s three figures
  (`matchPercentage` = `total()`, `potentialMatch`, `coverage`) and one `CriterionDto` per scored criterion. The
  importance comes from the request's `UserPreferences` (the user's rating, or `ScoringWeights.DEFAULT_IMPORTANCE`),
  which is why `RecommendationResponse.from` takes the preferences as well as the result. Rows for RELIABILITY and
  AFTERMARKET (`CriterionDto.REVIEWED`) keep their status but no numbers. The hidden scores can still be worked out
  from the match by a client that chooses the weights; the owner accepted that (API.md).

### Errors

`@RestControllerAdvice` makes `GlobalExceptionHandler` apply to every controller: each `@ExceptionHandler` method
turns one exception type into an `ApiError` response, so controllers never catch exceptions themselves. The statuses
and the rule that 5xx bodies never leak details are in "Errors and status codes" below.

### MockMvc tests

The four API test classes (29 tests) use `@WebMvcTest(RecommendationController.class)`:

- It starts a **slice** of Spring: the web layer only (this controller, the `@RestControllerAdvice`, Jackson, Bean
  Validation). No server, no port, no database, and `AppConfig` is **not** loaded.
- `MockMvc` sends a request straight into Spring MVC, in memory, and checks the result:

  ```java
  mockMvc.perform(post("/api/recommendations").contentType(MediaType.APPLICATION_JSON).content(json))
         .andExpect(status().isOk())
         .andExpect(jsonPath("$.recommendations[0].rank").value(1));
  ```

  `jsonPath` reads the JSON response (`$` is the root). The tests cover the happy path, 400s, 404 for the hidden
  Tesla, unknown enum values, the 503 that never leaks "db-host:5432", and the fuel-economy fields.
- Because `AppConfig` isn't loaded, each test class supplies its own beans: three build them in a nested
  `@TestConfiguration` ("mirrors AppConfig's wiring"), and `ApiErrorHandlingTest` uses `@MockBean` (Mockito mocks it
  programs to throw, for the 500 and 503 cases). The slices alone would not notice a change to `AppConfig` (for
  example dropping the `ExcludedMakesCarRepository` wrapper), so `AppConfigTest` loads the **real** configuration:
  `@SpringBootTest` plus `@AutoConfigureMockMvc` runs the whole app in memory (the Tesla is hidden, a recommendation
  works), and an `ApplicationContextRunner` loads `AppConfig` alone in JDBC mode (refused without a password; with
  one, it reads the `_test` database through the policy).
- Slices are fast (no database) and isolate the web layer. The engine's rules are already tested in plain JUnit; the
  MockMvc tests check only what HTTP adds: paths, statuses, JSON names, and error bodies.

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
 "violations": [{"field": "preferredBudgetMin", "message": "must be at most budgetMax (30000)"}]}
```

| Situation | Exception | Status | Body |
|---|---|---|---|
| required request field missing (shape) | `MethodArgumentNotValidException` (`@Valid`) | 400 | "Invalid request" + violations |
| business rule broken (see "Validation rules") | `InvalidPreferencesException` | 400 | "Invalid preferences" + violations (the request's field names are the engine's) |
| unknown enum value, wrong type, unknown field | `HttpMessageNotReadableException` (Jackson cause) | 400 | "Unreadable request" + the field, and the allowed values for an enum |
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
- **Field names:** the request uses the `UserPreferences` names (Stage 6 item 4), so a violation names the field the
  client sent without any translation (`ApiFieldNames`, which translated four older names, was removed).
- **The catch-all keeps Spring's statuses:** a plain `@ExceptionHandler(Exception.class)` would also catch Spring's
  405/415/404 exceptions and wrongly answer 500. They implement `ErrorResponse`, which carries their status, so the
  handler uses it.

## Assumptions

- **New vs used follows the model year.** For a catalogue entry, "new" means the model year is still sold
  new: `currentYear - modelYear < 1`. The current year is passed in (not read inside the rule) so tests
  can pin it.

## Open questions

- ~~How should electric vehicles' MPGe be compared with gasoline MPG?~~ Resolved (issue #12): it never is. Option A
  was approved on 2026-12-28 and implemented in V5 (PR #22): BEVs and PHEVs have fuel efficiency not assessed (see
  "Fuel-economy provenance (V5)").
- Where vehicle data comes from, and the trim-to-EPA-row mapping: see [DATA_SOURCES.md](DATA_SOURCES.md) and, for
  fuel economy, [FUEL_ECONOMY_DATA_SOURCES.md](FUEL_ECONOMY_DATA_SOURCES.md). Licensing and redistribution of EPA and
  fueleconomy.gov data are unresolved, so no source can be used in the REAL catalogue yet.
- ~~Should hard filters move into SQL `WHERE` clauses for scalability?~~ Done in Stage 3 (`findMatching`).
