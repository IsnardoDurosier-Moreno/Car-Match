# CarMatch Progress

## Current status

- **Stage:** 7 (users and saved data), in progress. Stages 0-6 complete.
- **Branch:** `stage-7-user-repository` (Stage 7 item 3). Items 1 and 2 were merged as #36 and #37; the local
  databases are at V8 (2027-01-02).
- **Open in Stage 7:** items 4-9.

## Stage progress

Percent = completed checklist items / total items for that stage. Stages run in ROADMAP order.

| Stage | Focus | Progress |
|---|---|---|
| 0 | Setup | 100% |
| 1 | Recommendation engine | **100%** (10 of 10) |
| 2 | SQL and database design | **100%** (10 of 10) |
| 3 | JDBC | **100%** (8 of 8) |
| 4 | Backend architecture | **100%** (9 of 9) |
| 5 | Vehicle data import (ETL) | **100%** (17 of 17) |
| 6 | REST API (Spring Boot) | **100%** (7 of 7) |
| 7 | Users and saved data | **33%** (3 of 9) |
| 8 | Frontend | 0% |
| 9 | Refinement | 0% |

### Stage 1 checklist
- [x] Single effective-price rule (issue #7)
- [x] New/used rule without a hardcoded year (issue #8; catalogue-vs-listing question moves to Stage 2)
- [x] Requirements separated from preferences, incl. required/preferred budget min, MPG, horsepower (issue #3)
- [x] Range-based budget fit replaces the undocumented sweet spot (issue #6)
- [x] User importance weights (issue #1)
- [x] Criteria with nothing to measure don't inflate or distort scores (issue #4)
- [x] Reliability counted once (issue #5)
- [x] Per-criterion score breakdown returned with each recommendation
- [x] Recommendation explanations (issue #2)
- [x] Scoring methodology documented ([SCORING.md](SCORING.md))

### Stage 2 checklist
Work order: item 1; then one PR for items 2-5 and 8; then 6-7; then 9-10.
- [x] 1. Local PostgreSQL 16 (16.16) installed; `car_dealership` database created; schema and seeds loaded with `psql`
- [x] 2. Rerunnable schema: running the scripts twice changes nothing and errors on nothing (issue #9)
- [x] 3. Unique trims: re-seeding can't duplicate cars (issue #9)
- [x] 4. Enum CHECKs: invalid body style / drivetrain / transmission rejected by the database (issue #11)
- [x] 5. Model-year range that doesn't expire (issue #10)
- [x] 6. Catalogue vs listing decided, documented, reflected in schema if needed (issue #8 carry-over)
- [x] 7. Single source of seed data for in-memory and database (issue #13)
- [x] 8. Schema tests run by `mvn test` against real PostgreSQL
- [x] 9. JOIN practice ([sql/join_practice.sql](sql/join_practice.sql)): Claude wrote the queries, user reviews (user's choice)
- [x] 10. Database design documented in ARCHITECTURE.md (diagram, tables, constraints)

Deferred: consistent car IDs / `findById("c001")` (Stage 3); real towing capacity and MPGe vs MPG, issue #12 (Stage 5).

### Stage 3 checklist
Work order: one PR for items 1-5 (ids and tests), then one for items 6-8 (filter push-down).
- [x] 1. JDBC walkthrough documented (ARCHITECTURE.md "JDBC walkthrough")
- [x] 2. Database tests run without Docker (Testcontainers removed; `JdbcCarRepositoryTest` uses local PostgreSQL)
- [x] 3. Stable public ids: `trims.public_id` ("c001") is the `Car` id in both repositories
- [x] 4. `findById` never crashes: unknown/blank/malformed/injection ids return empty (404), not 500
- [x] 5. Same order in both repositories, so the engine's results are identical (`RepositoryParityTest`)
- [x] 6. Hard filters in parameterized SQL (`CarRepository.findMatching`)
- [x] 7. Parity (SQL filter = `CarFilter`) and SQL-injection tests for filtering
- [x] 8. `Main` demo can run against PostgreSQL

### Stage 4 checklist
Work order: PR 1 = items 1-5 (plain Java), PR 2 = items 6-9 (API error handling).
- [x] 1. Validation rules decided and documented (ARCHITECTURE.md "Validation rules")
- [x] 2. `InvalidPreferencesException` lists every broken rule; `UserPreferences.build()` validates (issue #14 in the core)
- [x] 3. Primary use case removed from secondary use cases (no double counting)
- [x] 4. Service-layer tests for `RecommendationEngine` with fake repositories
- [x] 5. Direct `UseCaseScorer` tests with exact values (issue #16)
- [x] 6. `GlobalExceptionHandler`: 400 / 404 / 503 / 500 with one error body format; API field names
- [x] 7. 5xx logged with cause; response bodies never show internals
- [x] 8. MockMvc tests for every error path
- [x] 9. Docs: "Validation and errors", issue #14 closed

### Stage 5 checklist
Work order: PR 1 = items 1-2 and 11 (research, draft), PR 2 = items 3-7 (schema and importer; the schema is presented
for approval first), PR 3 = items 8-10.
- [x] 1. `DATA_SOURCES.md`: every source, its terms, limits, gaps; field-by-field table. fueleconomy.gov checked on
  the live site on 2027-01-01 (after 503s from 2026-12-27); fuel economy research: `FUEL_ECONOMY_DATA_SOURCES.md`
- [x] 2. Sourcing decision (option A) and the trim-to-EPA-row mapping recorded
- [x] 3. Schema: curated fields with sources and dates, NHTSA mapping and counts, assessment records (EPA columns, fuel type and MPGe wait for verification)
- [x] 4. Importer (`etl`: extract -> transform -> load), raw files kept, run by command, never per user request
- [x] 5. Transform tests on saved sample responses (no network in tests)
- [x] 6. Load tests: importing twice gives the same database
- [x] 7. Import report: loaded, rejected with reasons, missing fields
- [x] 8. Issue #12 in scoring: EV efficiency not compared directly with gasoline MPG (owner decisions 2026-12-28:
  separate EV and PHEV measures, MPGe never compared with MPG; **option A approved**: EVs and PHEVs unassessed for
  fuel efficiency; implemented in V5, PR A, merged as #22 on 2026-12-29; confirmed by the owner on 2026-12-30)
- [x] 9. `cars.csv` stays fixed test data; imported data lives in the database (real rows go in `data/curated/cars.csv`)
- [x] 10. Docs: ARCHITECTURE (ETL flow), README (running an import), PROGRESS
- [x] 11. Curation methodology and rubrics approved by the owner (`CURATION.md`, rubric version 1, 2026-12-30)

Assessment design (approved 2026-12-28 after the owner's review of CURATION.md; each PR authorized separately):
- [x] 12. PR 1, recommendation scoring: fixed weights for every car; demonstrated match, potential match, and
  coverage; unassessed criteria never strengths, drawbacks, or a score of 0; explicit all-zero ratings rejected
- [x] 13. PR 2a, Flyway: `V1__stage5_baseline.sql` = today's `schema.sql` moved unchanged; databases rebuilt from
  migrations (no `baseline` command); app and commands validate, never migrate on their own
- [x] 14. PR 2, catalogue configurations: `engines` and `configurations` (V2, data-preserving); separate REAL, DEMO,
  and TEST databases with `catalogue_info` guards
- [x] 15. PR 3, assessment records and publishing (V3, V4): scope, research areas, findings, evidence links,
  confidence factors, events, immutability and validation in PostgreSQL, A+ publishing, consistency check
  (split in two: PR 3a = V3 records, lifecycle, events, immutability (merged, #20); PR 3b = V4 validation,
  publishing, consistency check, CURATION.md rewrite)

Rubric version 1 (approved 2026-12-30; added to Stage 5 by the owner; each PR authorized separately):
- [x] 16. V6: the database enforces rubric version 1 (one model year per reliability assessment, one generation per
  aftermarket assessment; scores per area and category; final score calculated in PostgreSQL with decimals; both
  powertrain codes required; same-codes evidence DIRECT; every area assessed and scored before submission; 90+ needs
  HIGH)
- [x] 17. Consistency check split: "Problems" (fail) and "Waiting to publish" (listed, doesn't fail)

### Stage 6 checklist
Approved by the owner on 2027-01-01. Work order: PR A = items 1-2 (docs), PR B = items 3 and 7, PR C = item 4,
PR D = item 6, PR E = item 5 (owner, 2027-01-01: item 6 first); each PR is planned and authorized separately.
- [x] 1. Walkthrough of the existing Spring code: dependency injection, `@Bean`, controllers, DTOs, MockMvc tests
  (ARCHITECTURE.md, "Spring layer walkthrough")
- [x] 2. API reference: endpoints, request and response fields, error format (`API.md`)
- [x] 3. No default database password: start-up refuses without `DB_PASSWORD` in JDBC mode (owner: also the commands
  and the database tests)
- [x] 4. The request exposes importance weights and the required/preferred variants, validated, with MockMvc tests
  (owner: the engine's names; the budget minimum optional)
- [x] 5. The response adds the potential match, coverage and the per-criterion breakdown
- [x] 6. Reliability and aftermarket for shoppers: the band description and notes from the published assessment,
  never the number (owner: hidden in the API, not only in the frontend)
- [x] 7. Cleanups (the commented-out import in the controller)

### Stage 7 checklist
Approved by the owner on 2027-01-01. PR A = this checklist (docs); every later PR is planned and authorized
separately.
- [x] 1. Walkthrough of JDBC transactions: autocommit, commit and rollback, isolation levels, locking (ARCHITECTURE.md;
  owner: with `TransactionBehaviourTest` and `psql` exercises)
- [x] 2. V8 migration: `users`, normalized `preference_profiles` with child tables for the sets, `saved_vehicles`;
  constraints; upgrade test; local databases backed up and migrated after merge (migrated 2027-01-02)
- [x] 3. Repository: users, profiles and saved vehicles; saving a profile is one transaction (a failure halfway leaves
  nothing stored)
- [ ] 4. Optimistic locking on profiles (`version`): a concurrent second save is refused, never a lost update
- [ ] 5. Service: profile <-> `UserPreferences` (the core's rules validate a profile on save); recommendations from
  a saved profile; a saved car hidden by policy or removed is reported, never silently dropped
- [ ] 6. Deleting a user removes everything of theirs in one transaction (hard delete)
- [ ] 7. Login: passwords hashed with BCrypt (Spring Security), session login; no user-data endpoint exists without it
- [ ] 8. API endpoints for profiles and saved vehicles, each user reaching only their own data
- [ ] 9. Docs: ARCHITECTURE.md (user data model, transactions, login), API.md, PROGRESS.md

## Decisions

| Date | Decision |
|---|---|
| 2026-12-21 | Keep the existing code; study and rework it layer by layer instead of rebuilding. |
| 2026-12-21 | This repository (`Car-Dealership`) is canonical. `d:\Coding\CarMatch` is an older flattened copy with unresolved merge-conflict markers in 22 files; left untouched for now. |
| 2026-12-21 | Database remains PostgreSQL. |
| 2026-12-25 | MPG ranking: keep "one job per field" (API `minMpg` = required only). Tesla rank jump is a data problem (issue #12). |
| 2026-12-26 | PostgreSQL installed natively (option A) rather than Docker or embedded Postgres, for hands-on `psql` practice. Password lives in the user-level `DB_PASSWORD` environment variable, never in code. |
| 2026-12-26 | Allowed column values enforced with `CHECK (... IN (...))` matching the Java enums, not PostgreSQL `ENUM` types or lookup tables (simple, readable; the ROADMAP names CHECKs). |
| 2026-12-26 | Model year: `1990 <= year <= EXTRACT(YEAR FROM CURRENT_DATE) + 1`. Next year's models are sold this year; the bound only grows, so existing rows never become invalid. |
| 2026-12-26 | `schema.sql` stays a build-from-scratch definition (`IF NOT EXISTS`); after schema changes, local databases are rebuilt with `reset.sql`. Versioned migrations (e.g. Flyway) deferred to Stage 7, when user data can't be reloaded. |
| 2026-12-26 | **`Car` is a catalogue entry** at the trim level (make/model/year/trim, specs, MSRP, typical used value), not an inventory listing (one physical vehicle with VIN/mileage/asking price). `Car` gains `trim`. Real inventory, if ever needed, would be a separate `listings` table referencing `trims` (not planned). |
| 2026-12-26 | **`cars.csv` is the single source of seed data** (option C): Java reads it for the in-memory repository; SQL loads it into a staging table and normalizes it with set-based upserts. Chosen over generating SQL from Java (option B). Trims not in the old SQL seed are "Base" placeholders until Stage 5. |
| 2026-12-27 | **Public ids** keep the CSV's `c001` format (stored in `trims.public_id`); `trims.id` stays internal. Chosen over readable slugs (`2024-honda-civic-sport`), which are longer and change when a trim is renamed. |
| 2026-12-27 | **Hard requirements are filtered in SQL** by `JdbcCarRepository.findMatching`; the engine still runs `CarFilter` afterwards as a cheap safety net. `CarRepository.findMatching` has a default (filter in Java) so the in-memory and test repositories need no change. The current year is passed in, so SQL and Java use the same new-vs-used rule. |
| 2026-12-27 | **Validation lives in the core** (`UserPreferences.build()`), reporting every problem at once. Rule: reject contradictions and meaningless values; requests that make sense but match nothing are valid (empty result). |
| 2026-12-27 | Stage 4 touches only `GlobalExceptionHandler` (and its tests) in the Spring layer, since "400 vs 500" is a Stage 4 outcome; `AppConfig` and the request mapping wait for Stage 6. |
| 2026-12-27 | **Database failures answer 503**, not 500: not a bug, and retrying may work. Every error uses the `ApiError` body; 5xx bodies are fixed sentences and the details are logged. |
| 2026-12-27 | **Vehicle data, option A:** free official sources (fueleconomy.gov, NHTSA) plus a hand-curated `curated.csv` for fields with no free source (MSRP, used value, horsepower, seats, cargo, towing, aftermarket, trim, body style), each row with `sources` and `as_of`. Commercial APIs rejected for now (cost, storage/display terms). |
| 2026-12-27 | **Trims vs EPA rows:** a `Car` is a trim; fueleconomy.gov rows are powertrain variants. Each curated car names its EPA row (`epa_id`); no guessing when it is missing. NHTSA recall/complaint counts are stored raw; turning them into a reliability score needs a method (not in Stage 5). |
| 2026-12-27 | **Reliability and aftermarket support are human-reviewed**, 1-100. AI may research and propose; the owner sets every final score. Proposed scores are never published. Scores describe a configuration, not an individual used vehicle. A car without an approved assessment has no score (the criterion is left out), not a placeholder. |
| 2026-12-27 | **NHTSA responses:** only HTTP 200 is success (with or without records); 4xx/5xx/timeouts are failures and never become zero. NHTSA model names are mapped per car, never guessed; complaint counts overlap across names and are not added. |
| 2026-12-27 | **Two NHTSA names per car** (`nhtsa_recalls_model`, `nhtsa_complaints_model`) instead of the one `nhtsa_model` in the approved schema: the recall endpoint accepts `CIVIC` and rejects `CIVIC SEDAN` for 2024, the complaint endpoint the reverse. `nhtsa_counts` gains a `kind` column (RECALLS or COMPLAINTS). |
| 2026-12-27 | **Published scores are copies.** `AssessmentPublisher` copies an approved assessment's final score into `car_specs` for its trims in one transaction; the app keeps reading one column. A NULL score means not assessed: the criterion is left out of that car's match. |
| 2026-12-27 | **EPA data stays unverified** while fueleconomy.gov returns 503: no EPA columns, mappings, MPGe handling, or licence assumptions until read on the site. |
| 2026-12-28 | **Missing assessments (D1, D5):** every car is scored with the user's weights; an unassessed criterion adds no demonstrated points (missing information, never a score of 0), so it can never raise a rank. Shown as demonstrated match, potential match (best case, not a prediction), and coverage; the potential match only below 100% coverage. Ranking uses the demonstrated match. Explicit all-zero ratings are rejected; unrated criteria keep their defaults; an explicit 0 is never replaced. |
| 2026-12-28 | **Catalogue model (D2):** trims, powertrain configurations, and shared engines are separate. Engine identity is `(builder, engine_code)`; an unknown engine is NULL, never a guess or a shared placeholder. Transmission stays a type plus an optional `transmission_code` (no entity yet). |
| 2026-12-28 | **Assessment scope (D3) and evidence (D4):** every assessment has a year range and a scope status per facet (SPECIFIED, ANY with written justification, UNKNOWN); UNKNOWN is never approved and never behaves like ANY. Reliability needs a SPECIFIED engine and transmission (a transmission type alone is not enough when variants differ materially); drivetrain may be ANY with justification; aftermarket may use ANY with justification. Evidence links tie a finding, a source, and a configuration (DIRECT or RELATED); SUPPORTED needs verified technical or repeated independent DIRECT evidence per configuration, LIMITED also accepts isolated reports; speculation and duplicates never count; related evidence never authorizes publication. Absence of negative findings is never positive evidence. |
| 2026-12-28 | **Research areas:** reliability = recurring problems; severity and repair cost; affected scope and fixes; long-term ownership (high-mileage experience, repair frequency, durability over time, recurring maintenance, age-related weaknesses). Aftermarket = the 8 categories of CURATION.md (performance, cosmetic and functional parts, independent manufacturers, replacement parts, community, documentation, tuning support; "7" corrected by the owner on 2026-12-28), one overall score (option A). Each area has a status (SUPPORTED, LIMITED, NOT_ASSESSED, INCONCLUSIVE) and a conclusion (POSITIVE, NEGATIVE, MIXED, INCONCLUSIVE); no findings are invented to complete an area. No weights for areas or categories. |
| 2026-12-28 | **Confidence:** six written factors (independence, quality, recency, applicability, conflicts, gaps), each supports / limits / unknown with a note, plus reasoning; guide rules stay preliminary; no numeric thresholds. |
| 2026-12-28 | **Lifecycle and history (D7):** DRAFT -> PROPOSED -> APPROVED / REJECTED / RETURNED; APPROVED -> SUPERSEDED / WITHDRAWN. Content is frozen on submission; a correction is a new revision copied from the returned one; every submitted version is kept. Append-only `assessment_events`, written by trigger in the same transaction, with actor and note. |
| 2026-12-28 | **Publishing (A+):** the score is copied into `car_specs` with the ID of the immutable approved assessment; publish, supersede, and withdraw are transactional SQL functions; PostgreSQL enforces integrity, validation, and state changes; Java orchestrates. A consistency check finds stale or mismatched scores. Tests must show a replacement superseding an approved assessment while the original evidence and score stay accessible. |
| 2026-12-28 | **Databases (D6):** real catalogue in `car_dealership` (starts empty), fixtures in `car_dealership_demo`, tests in `*_test`; fixtures and fixture assessments are refused in the real catalogue. |
| 2026-12-28 | **Migrations brought forward from Stage 7 (M1, owner-approved change to the ROADMAP order):** Flyway is introduced immediately before PR 2, so human-reviewed records are never protected only by backups. |
| 2026-12-28 | **Flyway 10.22.0**, set explicitly in `pom.xml` with `flyway-database-postgresql`: the Spring Boot 3.2.5 BOM's Flyway 9.22.3 ran on PostgreSQL 16 but warned that 16 is untested (supported up to 15). `reset.sql` removed; a local rebuild is drop, create, migrate, reload. |
| 2026-12-28 | **PR 2 details (owner-approved with the plan):** assessment links move to `assessment_configurations` (each `assessment_trims` row to its trim's single configuration; PR 3 replaces it); one trim can't list the same powertrain twice, and unknown engines or transmission codes count as equal (`UNIQUE NULLS NOT DISTINCT`); engine aliases are stored but edited in SQL only; `public_id` lives only on `configurations`. A `Car` is now a configuration, not a trim (supersedes the trim-level wording of 2026-12-26 and 2026-12-27). `engine_cylinders` stays in `car_specs`. |
| 2026-12-28 | **Catalogue kinds in practice:** the kind is set once by `DatabaseMain init` (a migration can't know it) and the rule is a SQL function (`require_catalogue_kind`) that every writer calls first, in its own transaction. Names must fit: TEST only on `_test`, REAL never on `_test` or the demo name, DEMO never on `car_dealership` (DEMO is allowed on `_test` so tests can run `recreate-demo`). `recreate-demo` drops only a DEMO catalogue or a database without tables. `DB_URL` still overrides every default. |
| 2026-12-28 | **PR 3 split (owner-approved):** PR 3a = V3 (records, lifecycle, events, frozen content, revision by copy); PR 3b = V4 (validation, publish / supersede / withdraw as SQL functions, scores carrying their assessment ID, consistency check, CURATION.md rewrite). |
| 2026-12-28 | **PR 3a decisions (owner):** aftermarket research areas are all 8 CURATION.md categories; evidence links carry a required `basis`, REPORTED (the source states it) or SEARCHED (the result of a deliberate search; a search with no hits is never positive evidence); actors are recorded as role (OWNER or RESEARCHER) plus name, and only OWNER approves, rejects, returns, supersedes or withdraws. No login exists, so the actor is a recorded claim, not proof. Still open for 3b: keep or drop the overall LOW / MEDIUM / HIGH label; whether reliability always needs a `transmission_code`. |
| 2026-12-28 | **PR 3b decisions (owner):** (1) the overall LOW / MEDIUM / HIGH confidence label is **kept**, assigned by hand alongside the six factors, always with written reasoning, never calculated by a formula. (2) Transmission codes are **preferred, not universally required**: a type without a code only when it sufficiently identifies the relevant variant, with a written justification; genuinely unknown = UNKNOWN; NULL or missing is never ANY; several transmission variants need a justification of why the evidence applies across them; reliability evidence is never applied across materially different transmission configurations without supporting evidence. (3) The owner's CURATION.md line-wrap edits are preserved (committed unchanged before the rewrite). (4) PR 3b authorized; the eight aftermarket areas stay, with no weights; no real scores; rubrics not finalized. |
| 2026-12-28 | **V4 implementation choices (for the owner's review):** an owner who changes the confidence label on approval must write why (the approval note); a POSITIVE conclusion needs, per covered configuration, counting evidence with basis REPORTED (searches alone are an absence of reported problems); per-configuration DIRECT evidence is how "not applied across variants without supporting evidence" is enforced; a score without an assessment is allowed only while the fixture loader runs in DEMO or TEST (`allow_fixture_scores`); the consistency check also lists approved assessments not yet published; withdrawal needs a reason; publishing re-validates against the current catalogue. Not enforced (no rule exists): that at least one area is assessed. |
| 2026-12-28 | **V3 implementation choices:** old assessment rows are refused, not converted (none existed); `assessment_configurations` stays as the explicit coverage list, which the scope describes and PR 3b checks; the actor is passed with transaction-local settings (`assessment_act_as`); sources are shared rows, frozen once submitted research uses them; each RETURNED assessment can be revised once; nothing is ever deleted (an abandoned draft stays a DRAFT). |
| 2026-12-28 | **Fuel economy sources (owner, after reviewing `FUEL_ECONOMY_DATA_SOURCES.md`):** (1) the archived 2026-11-29 fueleconomy.gov `vehicles.csv` (Wayback) is approved for development, testing and validation only. Keep its archived URL, retrieval date and SHA-256; call it an archived snapshot, never current or necessarily final; not a permanent production source until licensing and redistribution are verified. (2) EPA Automotive Trends is a restricted fallback: only for model years EPA calls final, confident configuration matches, values labelled original-sticker with source and limits; never silently mixed with revised fueleconomy.gov values; unmatched configurations stay unassessed. (3) EV and PHEV efficiency is not forced into the gasoline MPG criterion; gasoline/hybrid MPG, EV MPGe and kWh/100 mi, PHEV electric MPGe, electric range, gasoline-mode MPG and combined values stay distinct; MPGe is never compared directly with MPG; scoring unchanged for now. (4) Combined MPG approved as a nullable attribute when implementation is authorized; city and highway stay; the official combined value is preferred over a calculated one. |
| 2026-12-28 | **EV/PHEV fuel efficiency, option A (owner, after reviewing sections 9 and 12):** gasoline vehicles and conventional hybrids keep the existing MPG criterion; battery EVs and plug-in hybrids have the fuel-efficiency criterion unassessed (no demonstrated points, never 0; demonstrated match, potential match and coverage behave as for any unassessed criterion). Option B (separate electric-efficiency criterion) is a possible future enhancement; option C (annual energy cost) is not approved. Separate fields are kept for gasoline-mode MPG, electric-mode MPGe, kWh/100 mi, city/highway/combined where available, electric range, total range and composite MPGe; PHEV measures are never collapsed into one field. Fuel efficiency is powertrain-dependent: the data design must not lock CarMatch into a gasoline-only representation. Licensing and redistribution stay unresolved; no production or commercial use is authorized on the current evidence; unexplained source mismatches are preserved, not settled by picking a source; EPA and fueleconomy.gov identifiers are not assumed stable without verification. No implementation is authorized by this decision. |
| 2026-12-28 | **Fuel economy implementation rules (owner, after reviewing the dependencies):** (1) minimum MPG requirement: known MPG meeting it passes, known MPG below it fails, unknown or unassessed MPG does not qualify and the car is excluded; never zero or estimated MPG; the exclusion is explained ("required efficiency could not be verified"); MPGe never compared with MPG; PHEV gasoline-mode MPG never treated as overall PHEV efficiency. (2) Official combined MPG is stored (as approved) but scoring does not change: the derived city/highway average stays until a scoring change is separately approved; the official value stays distinguishable from the calculated average. (3) The data model distinguishes gasoline, conventional hybrid, battery electric and plug-in hybrid, classified from verified source data, never model names; powertrain-specific measurements and provenance stay separate; conflicting source values stay traceable, never silently overwritten. Schema and migration design proposed in `FUEL_ECONOMY_DATA_SOURCES.md` section 15; not authorized. |
| 2026-12-29 | **V5 design, PR A (owner, approving FUEL_ECONOMY_DATA_SOURCES.md section 15; recorded here on 2026-12-30 from the V5 header, SCORING.md sections 4.2 and 5, and section 15.7):** (1) four powertrain classes only (GASOLINE, CONVENTIONAL_HYBRID, BEV, PHEV); anything else stays unclassified (NULL) with no measures, classified from source fields, never from names. (2) One row per measure and cycle (`fuel_economy_values`), not wide columns. (3) The official combined MPG is not copied into `car_specs`; it is read from the selected record. (4) Stricter than proposed: a REAL catalogue holds no DEVELOPMENT_ONLY source at all, so its MPG stays NULL (not assessed). (5) `getMpgCombined()` renamed `getMpgAverage()` and the API's `mpgAverage`; `mpgCombined` is now the official, nullable figure. (6) The Tesla fixture's MPG is blank (132 was MPGe). (7) The "not assessed" and daily-driving explanation wording is the owner's (SCORING.md 4.2 and 5); a required minimum MPG excludes unknown MPG with the reason `FUEL_ECONOMY_NOT_VERIFIED`; preliminary EPA figures in use are always flagged. (8) A configuration's powertrain claim comes from manufacturer documentation (document, the exact field with its quoted value, model year and configuration), never from a model or trim name; OWNER only. (9) Suspending a source, record or mapping clears the selections it reaches; no other source is chosen automatically, the OWNER selects a replacement after investigating. (10) The application runs as the `carmatch_app` role (Requirement A), with no write access to `fuel_economy_events`, `flyway_schema_history` or `catalogue_info`. (11) The PR split stands: PR A (V5, #22), then PR B (the importer, #24). |
| 2026-12-30 | **PR B, fuel-economy importer (owner, after reviewing the design and the profile of the archived `vehicles.csv`):** (1) PR B reads only the archived fueleconomy.gov `vehicles.csv`; EPA Trends is deferred to a later PR (undefined columns, a wrong `FE_UNIT` seen, repeated rows without an id, no recorded checksum). (2) Only the model years named are imported (default: the years in the target catalogue); more can be added to the same source later. (3) Year status as the source states it: MY2027 PRELIMINARY (the download page's "2027 Guide (Preliminary)"), every other year NOT_STATED; nothing is inferred as FINAL. (4) Powertrain from `atvType`, `fuelType1`, `fuelType2` only: GASOLINE, CONVENTIONAL_HYBRID, BEV, PHEV as in ARCHITECTURE.md; everything else unclassified. Mild hybrids (`eng_dscr` "Mild Hybrid", `atvType` Hybrid) follow EPA's `atvType`: CONVENTIONAL_HYBRID, with `eng_dscr` in the evidence. (5) Transmissions are AUTOMATIC (a number of gears), CVT or MANUAL: 'Manual N-spd' (and 'Doubled') MANUAL; 'Automatic N-spd', '(SN)', '(A2)' AUTOMATIC; '(AV-SN)', '(variable gear ratios)' CVT; '(A1)', '(AM…)', '(L…)' and blank NULL; nothing becomes DCT. The gear count is shown in `candidates`, not stored. Drive: 'Part-time 4-Wheel Drive' FOUR_WD; '4-Wheel or All-Wheel Drive', '2-Wheel Drive' and blank NULL. Cylinders 'NA' NULL. (6) A 0 or blank value is "not given": no row, never a 0. (7) `fuel_economy_sources` stores the zip's SHA-256 and size; the CSV entry's are checked too and recorded in the notes; the manifest's limitations and notes text is drafted for the owner's approval in review. (8) `candidates` may filter by make or model text, as a search aid only. (9) `recreate-demo` refuses while fuel-economy mappings exist, unless `--force`. (10) Fields the research did not define (PHEV `range`, PHEV `cityE`/`highwayE`/`combE`, `rangeCity`/`rangeHwy`) are not stored for now; they stay in the raw row. |
| 2026-12-30 | **Rubric version 1, reliability (owner, item 11 review):** (1) one assessment per **model year**: the same model, engine and transmission description can differ between years (revisions), so only the engine and transmission **codes** identify the design; replaces D3's year ranges for reliability. (2) Both codes are **required** (replaces the 2026-12-28 "transmission codes preferred, not required"); an unknown code means not assessed. (3) Evidence from another car or year with exactly the same engine and transmission codes is **DIRECT**; one matching code stays RELATED. Only evidence carries over; each car-year is scored on its own. (4) Seven areas, each scored 1-100: engine, transmission, cooling system, electrical architecture, chassis and suspension, brakes, maintenance demands (frequency, cost and criticality of scheduled maintenance; past maintenance of one vehicle is out, per principle 2). Body, rust and paint are not scored but may get a "worth knowing" note. (5) Final score = **harmonic mean** of the area scores, not rounded, with a note explaining any low area. (6) Every area assessed before approval; an area with no reported problems is flagged for AI-assisted research and a conclusion, never a default value; the V4 rule stays (a search that finds nothing is never positive; no REPORTED evidence means no POSITIVE conclusion, and the assessment waits). (7) Bands kept, wording "across the configuration"; the narrower top band is intended; the number inside a band is the reviewer's best unbiased judgement; the reviewer decides which band description a score falls into (no band-edge rule). (8) Strong evidence = confirmed reliable sources, including owner reports on forums and Reddit, judged overall; a score of 90 or more needs the HIGH confidence label (option a). Option b, a separate yes/no "strong evidence" field, is kept on file to revisit. (9) Safety-related failures are one severity factor among others. (10) Factors kept: severity, frequency, repair cost, affected scope, fix exists, failure onset. |
| 2026-12-30 | **Repair-cost tiers and aftermarket rubric (owner):** tiers (set on 2026-12-30; may change later) as a share of the car-year's **typical used value**, placed by the **midpoint** of the repair's cost range: Routine under 2%, Moderate 2-10%, Major 10-25%, Severe over 25%. Aftermarket: one assessment per **generation**; bands kept; eight categories each scored, every category assessed, the no-reports flag and V4 rule as for reliability; final score = **plain average, no more than 25 points above the replacement-parts score** (replaces "no weights for categories" for replacement parts); 90 or more needs HIGH. |
| 2026-12-30 | **Shoppers, V4 review points, sources (owner):** shoppers never see the number, only the band description and a one-line note per flagged area or category; information stays short and calm, never overwhelming. The confidence-label note on approval is kept. The consistency check is split into "Problems" (fail) and "Waiting to publish" (listed, doesn't fail) (item 17; today both fail). carcomplaints.com is a research lead read by hand (terms: all content copyrighted, unverified visitor reports; DATA_SOURCES.md). Items 16 and 17 added to Stage 5; item 8 confirmed. |
| 2026-12-31 | **V6 design (owner, before item 16):** (1) reliability's drivetrain scope is **SPECIFIED** only (no longer ANY with a justification). (2) Area and category scores are **whole numbers** 1-100; only the calculated score has decimals. (3) A score of 90 or more without the HIGH label **refuses** submission and approval; it is never held at 89.99. (4) Repair-cost tiers are **reviewer guidance only**: nothing records or checks them. (5) Every area is assessed and scored **at submission** (not only at approval), so the owner reviews complete work only. |
| 2026-12-31 | **Check split (owner, before item 17):** an approved assessment that can no longer be published as it stands (the catalogue changed after the approval) is listed under **Waiting to publish** with the reason, not counted as a problem; the check still passes, and the line says it needs a revision or a withdrawal. | Shoppers see nothing wrong (it isn't published), so it is work to do, not an error |
| 2027-01-01 | **API request (owner, Stage 6 item 4):** the request uses the engine's field names (`preferredBudgetMin`, `requiredMinMpg`, `requiredMinHorsepower`, `requiredMaxHorsepower` replace `budgetMin`, `minMpg`, `minHorsepower`, `maxHorsepower`), so every field says whether it is required or preferred; a breaking change, accepted because no client exists yet. The budget minimum is optional, as in the engine. | One vocabulary from request to engine; no translation layer |
| 2027-01-01 | **Hidden scores (owner, Stage 6 items 5 and 6):** no API field carries the reliability or aftermarket number, and their breakdown rows have none; that a client choosing the weights can still work them out from the match is accepted and documented (API.md). Demo fixtures show `null` words; no notes = an empty list; the potential match and coverage are always sent (showing them only below 100% is the frontend's choice); the USE_CASE row keeps its numbers. | Shoppers are never shown the number; full secrecy would mean no exact match figures |
| 2027-01-01 | **Stage 7 design (owner):** login is part of Stage 7 (BCrypt through Spring Security, session login), before any user-data endpoint; preference profiles are **normalized** (a row for single values, child tables for sets and importance ratings), not JSONB; the user row is minimal (public UUID, email unique ignoring case, display name, created_at, password hash); a saved vehicle's configuration is `ON DELETE RESTRICT`; deleting a user is a hard delete in one transaction. | User data can't be reloaded; the database checks what it can; personal data kept minimal |
| 2027-01-02 | **V8 details (owner, Stage 7 item 2):** the password hash is a column from V8 on (`NOT NULL`, BCrypt format), not added with login; deleting a user cascades to profiles, their child rows and saved vehicles; several profiles per user, each named, the name unique per user (ignoring case, added with the plan); no note on a saved vehicle. | The database guarantees what one row can show; nothing left behind after a delete; minimal data |
| 2027-01-02 | **User-data repository (owner, Stage 7 item 3):** transactions are run **by hand**: repository methods take the `Connection` and never commit, and `Transactions.inTransaction` commits the work or rolls all of it back. Not Spring's `@Transactional`. The repository stores and returns a profile as a `UserPreferences`, whose builder checks a stored profile again on read (a refused row is reported, never repaired). Saving a car already saved is harmless and reported as "already saved". | Plain-Java core (design decision 1) and nothing hidden: with `@Transactional`, a plain `getConnection()` silently escapes the transaction; one vocabulary from request to database |
| 2026-12-27 | **Testcontainers removed**: every database test uses local PostgreSQL through `TestDatabase` and skips without a server, so `mvn test` has no Docker-only failure. |
| 2026-12-25 | **No Tesla vehicles are ever offered to any user.** The site should say so, e.g. "Yes, all cars, except Teslas. We don't deal with that over here." Implemented via `ExcludedMakesCarRepository` + `DealershipPolicy` (branch `stage-1-no-tesla`). |

## Stage 0 checklist

- [x] Install Temurin JDK 17 (17.0.21.1) and set `JAVA_HOME` (user)
- [x] Install Maven 3.10.3 to `%USERPROFILE%\tools\apache-maven-3.10.3` (SHA-512 verified) and add it to user PATH
- [x] Run `mvn test` and record the baseline below
- [x] Commit pending edits (`CarDto.from` made public, unused imports commented out, `Main` reformatted)
- [x] Create ROADMAP.md, PROGRESS.md, ARCHITECTURE.md

## Test baseline

Run 2026-12-23 on JDK 17.0.21.1 / Maven 3.10.3. **19 tests: 17 pass, 1 failure, 1 error.**
All main and test sources compile.

| Test class | Result |
|---|---|
| `RecommendationControllerTest` | 2/2 pass |
| `RecommendationScorerTest` | 2/2 pass |
| `RecommendationEngineTest` | 5/5 pass |
| `CarFilterTest` | 8/9 pass. **`usesUsedPriceForUsedCondition` fails** (expected `true`, got `false`). Pre-existing bug, see issue #8. Diagnosis is the first Stage 1 exercise. |
| `JdbcCarRepositoryTest` | Error: no Docker environment (expected; see issue #16) |

## Known issues (from the initial audit)

Numbers are referenced in later work. Check off when resolved.

### Recommendation engine
- [x] 1. No user importance weights; `ScoringWeights.defaults()` is fixed.
- [x] 2. No explanations; sub-scores are computed then discarded in `RecommendationScorer.score`. (Sub-scores kept in `ScoreBreakdown`; explanations from `RecommendationExplainer`.)
- [x] 3. Requirements and preferences conflated: `preferredDrivetrains`/`preferredTransmissions` are hard filters in `CarFilter`, so the scorer's mismatch branch (30) and the over-budget branch are unreachable.
- [x] 4. Neutral defaults (70 performance, 75 drivetrain) inflate the match percentage when the user states no preference.
- [x] 5. Reliability counted twice (own 10% weight and inside `DAILY_DRIVING` use-case score).
- [x] 6. Budget "sweet spot" (70–90% of max) penalizes cheaper cars; undocumented. (Replaced by a range-based rule in issue #3.)
- [x] 7. `getEffectivePrice` duplicated in `CarFilter` and `RecommendationScorer`.
- [x] 8. New/used decided by hardcoded `year >= 2024` in `Car.isNewModelYear`; unclear whether `Car` is a catalogue entry or an inventory listing.

### Database
- [x] 9. `schema.sql` not rerunnable (`CREATE INDEX` without `IF NOT EXISTS`); `trims` lacks `UNIQUE(model_year_id, trim_name)`, so re-seeding duplicates cars.
- [x] 10. `CHECK (year <= 2026)` rejects 2027 model years.
- [x] 11. Enum columns (`body_style`, `drivetrain`, `transmission`) are free text; bad values throw `IllegalArgumentException` from `CarRowMapper`.
- [ ] 12. Towing uses `cargo_capacity_lbs`; Tesla "mpg" is MPGe (mixed units).
- [x] 13. Two data sources (44 cars in `CarSeedData`, 10 in `seed_cars.sql`) with different ID formats; JDBC `findById("c001")` causes `NumberFormatException` (HTTP 500). (Data sources unified via `cars.csv` in Stage 2; consistent public ids in Stage 3.)

### API, config, tests
- [x] 14. `budgetMin > budgetMax` not validated; builder `IllegalStateException` returns 500 instead of 400. (Validated in the core in Stage 4 PR 1; answered with 400 by the API in PR 2.)
- [ ] 15. `AppConfig` duplicates `DatabaseConfig`; its Hikari pool is not a Spring bean and is never closed.
- [x] 16. Scorer tests only check relative ordering; `UseCaseScorer` untested; JDBC test requires Docker. (Exact-value scorer tests added in Stage 1; Docker requirement removed in Stage 3; `UseCaseScorer` exact-value tests added in Stage 4.)

## Log

### 2026-12-21
- Completed read-only codebase audit.
- Created branch `stage-0-setup`; committed pending edits.
- Created ROADMAP.md, PROGRESS.md, ARCHITECTURE.md.

### 2026-12-23
- Installed Temurin JDK 17 and Maven 3.10.3; recorded the `mvn test` baseline.

### 2026-12-25 (Stage 1, branch `stage-1-engine`)
- Diagnosed `usesUsedPriceForUsedCondition`: `Car.isNewModelYear()` used a hardcoded `year >= 2024` cutoff.
- New rule (proxy, no sale history available): a car is new when `currentYear - modelYear < 1`.
  `isNewModelYear(int currentYear)`; `CarFilter` receives the year via constructor (`Year.now()` by default).
- `CarFilter.getEffectivePrice` now uses the car's actual condition (MSRP if new, used value otherwise),
  not the user's requested condition.
- `CarFilterTest` pins the year (2026; 2024 for the NEW test) so results don't depend on the calendar.
- `mvn test`: 18/19 pass; only `JdbcCarRepositoryTest` errors (no Docker).
- Issue #8 partly resolved (hardcoded cutoff removed; catalogue-vs-listing question still open).
- Known gap: `RecommendationScorer.getEffectivePrice` still uses the old rule (issue #7, next task).
- Added `CarFilterTest` boundary tests (2025 car is used in 2026; 2026 car is new); added ROADMAP Stage 5 (vehicle data import).
- Issue #7 resolved: price rule lives only in `Car.getEffectivePrice(int currentYear)`; `CarFilter` and
  `RecommendationScorer` both call it. Scorer takes `currentYear` via constructor (`Year.now()` by default).
  New `CarTest`; `RecommendationScorerTest` pins the year. `mvn test`: 22/23 pass (only the Docker test errors).
- Noted trade-off: filter and scorer each hold their own `currentYear`; they could disagree if constructed with
  different years. Acceptable for now (both default to `Year.now()`).
- Issue #3 resolved (option A, separate fields):
  - Requirements (filtered): budgetMax, vehicleTypes, minPassengers, condition, `requiredDrivetrains`,
    `requiredTransmissions`, minMpg, min/max horsepower.
  - Preferences (scored only): budgetMin, `preferredDrivetrains`, `preferredTransmissions`, use cases.
  - Budget fit is now range-based: 100 inside [min, max], `100 * price / min` below min (resolves #6).
  - New tests: required vs preferred drivetrain/transmission, below-min car kept, and exact-value scorer
    tests (+7.0 for preferred drivetrain, −5.0 for a car 25% under budget min).
  - `mvn test`: 27/28 pass (only the Docker test errors).
- ~~Open: min MPG and min/max horsepower stay requirements~~ (resolved 2026-12-25, below).
- Open: the API (`RecommendationRequest`) does not expose `required*`/`preferred*` variants beyond the
  original fields; deferred to Stage 6.

### 2026-12-25 (branch `stage-1-flexible-constraints`)
- PR #1 (`stage-1-engine`) merged on GitHub. Remote repository renamed to `Car-Match`.
- Budget min, min MPG, and min/max horsepower can each be **required** (filtered) or **preferred**
  (scored), or both. Fields renamed for a consistent pattern: `preferredBudgetMin`/`requiredBudgetMin`,
  `requiredMinMpg`/`preferredMinMpg`, `requiredMin/MaxHorsepower`/`preferredMin/MaxHorsepower`.
  `preferredBudgetMin` is now optional (null = any affordable price scores 100).
- API JSON field names unchanged; controller maps `budgetMin` → preferred, `minMpg`/`min/maxHorsepower`
  → required (two-line change in `RecommendationController.toUserPreferences`).
- Fixed pre-existing bug (now reachable): a car just below the preferred minimum MPG scored ~97 while a car
  meeting it scored 70. Below-minimum formula is now `70 * actual / min`. Regression test added and
  verified to fail against the old formula.
- New tests: required budget min filters; preferred MPG/horsepower don't filter; exact-value scorer tests
  (MPG just below preference, horsepower below preference −3.75). `mvn test`: 32/33 (Docker test only).
- Behavior change: a *required* MPG no longer sets the fuel-economy baseline. With no preferred MPG the
  generic 15–60 scale is used, which compresses gas cars (~50) and lets the Tesla's MPGe value (132)
  dominate; `Main` now ranks the Model 3 #2 (was #6). Root cause is issue #12 (mixed units).

### 2026-12-25 (branch `stage-1-no-tesla`, based on `stage-1-flexible-constraints`)
- Dealership policy: Tesla is never offered. `DealershipPolicy` holds the excluded makes and the
  customer message; `ExcludedMakesCarRepository` (decorator) wraps any `CarRepository` and hides
  excluded makes from both `findAll` and `findById`. Wired in `AppConfig` and `Main`.
- Tesla stays in the seed data on purpose so tests can prove it is never returned.
- Found and fixed pre-existing bug: `GET /api/cars/{id}` always failed when built with Maven
  (`@PathVariable` had no explicit name and the compiler lacks `-parameters`). Fixed with
  `@PathVariable("id")`.
- New tests: `ExcludedMakesCarRepositoryTest` (5), controller tests for 404 on the Tesla, 200 on an
  allowed car, and no Tesla in recommendations. `mvn test`: 40/41 (Docker test only).
- Known limit: the rule is applied where repositories are wired (AppConfig, Main). Code that builds
  a raw repository directly (e.g. `RecommendationEngineTest`) bypasses it; the Stage 5 importer
  must also use the policy.
- Follow-up idea: add `<parameters>true</parameters>` to the compiler plugin in `pom.xml` (what
  Spring Boot's parent POM does) so future `@PathVariable`/`@RequestParam` need no explicit names.

### 2026-12-25 (branch `stage-1-importance-weights`)
- Issue #1 resolved: users rate each `Criterion` 0-10 (`UserPreferences.Builder.importance(criterion, rating)`,
  out-of-range ratings rejected). `ScoringWeights.from(ratings)` normalizes: weight = rating / sum of ratings.
  Unrated criteria use defaults (original weights x 40: budget 8, fuel 6, performance 6, drivetrain 4,
  use case 10, reliability 4, aftermarket 2); all-zero ratings fall back to defaults.
- `Criterion` enum lives in `preference` (not `scoring`) to avoid a circular package dependency.
- Scorer builds an `EnumMap<Criterion, Double>` of sub-scores and sums them with per-user weights
  (groundwork for issue #2 explanations). Removed the unused `ScoringWeights` constructors.
- Performance with no preferred range now uses a 100-500 hp scale (was a constant 70), so a performance
  rating can actually change rankings.
- New tests: `ScoringWeightsTest` (5), `UserPreferencesTest` (5), scorer tests for performance-only rating
  (exact 14.5 / 95.0) and for a higher performance rating widening a powerful car's lead.
  `mvn test`: 52/53 (Docker test only).
- Behavior change: default users (no ratings) now see horsepower affect rankings through the default
  performance weight (0.15). Economy cars score low on the hp scale, so match percentages drop ~10 points
  in the `Main` demo; top of the ranking is unchanged (Prius, Civic, Corolla). Revisit with issue #4.
- API does not accept importance ratings yet (Stage 6).

### 2026-12-25 (branch `stage-1-meaningful-scores`)
- Issue #4 resolved: a criterion counts only if it can tell cars apart for this user
  (`RecommendationScorer.applicableCriteria`). Drivetrain/transmission needs a preferred drivetrain or
  transmission; performance needs a rating above 0 or a preferred hp range; all others always count.
  Non-applicable criteria get weight 0 and the rest are rescaled (`ScoringWeights.from(ratings, applicable)`).
  The constant-75 drivetrain branch was removed.
- Issue #5 resolved (option A): reliability removed from the `DAILY_DRIVING` and `STORAGE` use-case formulas;
  it now counts only through the RELIABILITY criterion, so rating it 0 removes it completely.
- Exact-value tests recalculated for rescaled weights (drivetrain bonus 8.24, below-min budget 6.67,
  MPG regression 0.47, hp below preference 4.17); arithmetic is written in each test.
- New tests: drivetrain without a preference doesn't dilute the score (88 vs old 81.5), applicability rules
  for drivetrain and performance, reliability rated 0 is ignored for daily driving, weight rescaling, and
  fallback when only non-applicable criteria are rated. `mvn test`: 58/59 (Docker test only).
- Demo: same top five; Prius back to 90.1% (default users are no longer scored on horsepower).
- Known trade-off (option B, not done): MPG, horsepower, and aftermarket still appear both as their own
  criteria and inside some use-case scores (DAILY_DRIVING, TRACK/RACE, PROJECT/SHOW_CAR). Removing them needs
  per-use-case default ratings; described in SCORING.md section 10.
- Noted: `STORAGE` still averages in a constant 60, which compresses that score; left as-is (out of scope).

### 2026-12-26 (branch `stage-1-score-breakdown`)
- Per-criterion score breakdown: `RecommendationScorer.scoreWithBreakdown` returns a `ScoreBreakdown`
  holding one `CriterionScore` (sub-score, weight, contribution = sub-score x weight) per applicable
  criterion, in `Criterion` order. `score()` now returns `scoreWithBreakdown(...).total()`.
- Only the total is rounded (1 decimal); the details keep full precision so contributions add up to it.
- `CarRecommendation` stores the breakdown; `getMatchPercentage()` reads `breakdown.total()`.
- `Main` prints each car's breakdown. Demo ranking unchanged (Prius 90.1%, Civic 77.1%, Corolla 75.7%).
- New tests: `ScoreBreakdownTest` (exact breakdown 81.2 with arithmetic, contributions sum to total,
  weights sum to 1, non-applicable absent, Criterion order, `score` = breakdown total) and an engine test
  that every recommendation carries a matching breakdown. `mvn test`: 65/66 (Docker test only).
- Follow-ups: breakdown not in the REST response yet (Stage 6). `model.CarRecommendation` now imports
  `scoring.ScoreBreakdown` while `scoring` imports `model.Car` (a package cycle); revisit in Stage 4.

### 2026-12-26 (branch `stage-1-explanations`)
- Issue #2 resolved: new `explanation` package. `RecommendationExplainer.explain(car, prefs, breakdown)` returns an
  `Explanation` (record: `strengths`, `drawbacks`) built only from the breakdown, so scoring stays pure math.
- Rules (named constants): only criteria with weight > 0; strength = sub-score >= 80, up to 3, most points earned
  first; drawback = sub-score < 60, up to 2, most points lost first (points lost = (100 - sub-score) x weight).
  60-79 is "fine" and not mentioned. Each car is explained against the user's preferences, not other cars.
- One sentence template per criterion using the car's real figures (e.g. "Priced at $22,000, inside your
  $20,000-$40,000 range", "FWD is one of your preferred drivetrains"). Slightly-out-of-range values that still score
  as strengths read "just under/over" rather than as a complaint. ASCII hyphen used (en dash broke the Windows console).
- The explainer uses the scorer's year (`RecommendationScorer.currentYear()`) so stated prices match scored prices.
  `CarRecommendation` gains `getExplanation()`; the engine's 3-argument constructor (used by `AppConfig`) is unchanged.
- `Main` prints `+` strengths and `-` drawbacks under each car. Ranking unchanged.
- Tests: `RecommendationExplainerTest` (ordering and limits, weight 0 ignored, 80/60 boundaries, every sentence
  template, new-car price uses MSRP) and an engine test. `mvn test`: 75/76 (Docker test only).
- Not done (by decision): comparisons between cars (Stage 8 comparison page); a "not considered" list;
  only the primary use case is named. Explanations not in the REST response yet (Stage 6).

### 2026-12-26 (branch `stage-1-methodology`)
- Added `SCORING.md` (for developers): plain-English summary, pipeline, requirements table, ratings/applicability/
  weights, every criterion and use-case formula with constants, rounding and tie order, two worked examples
  (default-ratings Civic = 77.1%, matching `Main`; custom-ratings Civic = 81.2%, asserted by `ScoreBreakdownTest`),
  explanation rules, assumptions, known limitations, and a code/test map. Linked from README and ARCHITECTURE.
- Documenting surfaced two small quirks, logged as limitations rather than changed: `STORAGE` uses the used market
  value directly (not the effective price), and a primary use case repeated in the secondary set counts again.
- A shopper-facing "how scoring works" page is planned for a later stage (likely Stage 8), based on the summary.
- No code changes. `mvn test`: 75/76 (Docker test only).

### Stage 1 complete (2026-12-26)
Single price rule, requirements vs preferences, range-based budget, importance weights, applicability (no inflated
scores), reliability counted once, per-criterion breakdown, explanations, exact-value tests, and SCORING.md.
Test suite grew from 19 to 76 tests. Carried forward: catalogue-vs-listing (Stage 2); breakdown/explanations/ratings
in the API (Stage 6); shopper scoring page (Stage 8); limitations in SCORING.md section 10 (Stage 9).

### 2026-12-26 (Stage 2 start, branch `stage-2-schema`)
- Stage 1 final: 100%. Stage 2 checklist (10 items) approved.
- Installed PostgreSQL 16.16 via winget (interactive EDB installer; service `postgresql-x64-16`, automatic, port 5432;
  `C:\Program Files\PostgreSQL\16\bin` added to user PATH). User set `DB_PASSWORD` themselves.
- User created `car_dealership`, loaded schema + seeds with `psql`, ran a 5-table JOIN (10 rows), and reproduced issue #9: rerunning
  `schema.sql` fails on every `CREATE INDEX` ("relation ... already exists").

### 2026-12-26 (branch `stage-2-schema`: items 2-5 and 8)
- `schema.sql`: `CREATE INDEX IF NOT EXISTS`; `UNIQUE (model_year_id, trim_name)` on `trims` (so the seeds'
  `ON CONFLICT DO NOTHING` finally has something to conflict on); CHECKs on `body_style` (10 values), `drivetrain` (4),
  `transmission` (4) matching the Java enums; model year `1990 .. current year + 1`. Header explains why
  `IF NOT EXISTS` can't add constraints to an existing table.
- New `reset.sql` (dev only): drops all six tables so a local database can be rebuilt after schema changes.
- New `SchemaTest` (7 tests) against real PostgreSQL. Uses DB_URL/DB_USER/DB_PASSWORD (app defaults); drops and
  recreates its own `car_dealership_test` database each run; each test rolls back; rejections checked by SQLSTATE
  (23505 unique, 23514 check). Skips (not fails) when no server is reachable.
  Verified three ways: 7/7 pass on the new schema; 6/7 fail on the old schema (the 1990 bound was already right);
  7/7 skipped with a wrong password.
- `mvn test`: 83 tests, 82 pass; the only error is the Docker-only `JdbcCarRepositoryTest`.
- Found for Stage 3: `JdbcCarRepositoryTest.splitStatements` drops any chunk starting with a `--` comment line,
  silently skipping `CREATE TABLE makes` and the first insert of each car. (Fixed on `stage-2-seed-data`: the splitter was removed.)
- Environment note: VS Code sessions started before `DB_PASSWORD` was set don't see it; `mvn test` from such a terminal
  skips `SchemaTest`. Open a new terminal (or fully restart VS Code) to pick it up.

### 2026-12-26 (branch `stage-2-seed-data`: items 6-7)
- Correction: an earlier entry said the SQL seed's 1998 Camry and Tesla Model 3 were not in `CarSeedData`. Wrong: a
  line-by-line comparison showed the 10 SQL cars were an exact subset of the 44 Java cars with identical values; SQL
  only added trim names. The entry above was corrected.
- Item 6: `Car` is a catalogue entry (decision table). `Car` gained `trim` (constructor + 17 call sites, mostly tests
  using "Base"); `JdbcCarRepository`/`CarRowMapper` read `trim_name`; `toString` and `Main` show it. Javadoc on `Car`,
  `isNewModelYear`, `getEffectivePrice` now state the catalogue meaning. ARCHITECTURE design note 11.
- Item 7: new `db/cars.csv` (44 rows, generated from the old `CarSeedData` values, so nothing changed; 9 real trim names
  from the old SQL seed, others "Base"; `make_discontinued_year` replaces `seed_makes.sql`, which was deleted).
  - Java: `CarSeedData` reads the CSV from the classpath with a strict reader (header check, column count, enum and
    number parsing; errors name the line). `InMemoryCarRepository` keeps file order (LinkedHashMap) and rejects
    duplicate ids, so `findAll()` and tie order are deterministic.
  - SQL: `seed_staging.sql` (TEMP staging table), `seed_cars.sql` rewritten as 6 set-based `INSERT ... SELECT ... JOIN`
    statements that upsert by natural key (`ON CONFLICT ... DO UPDATE SET ... = EXCLUDED...`), `load_seed.sql` (psql
    entry point: `\copy` + `\ir`, all-or-nothing transaction). Verified with psql: loading twice gives 22 makes and
    44 of everything else.
- Tests: shared `TestDatabase` helper (throwaway DB + same loader via the JDBC COPY API); `SchemaTest` uses it;
  `CarSeedDataTest` (9: count, unique ids and natural keys, exact first row, discontinued flag, bad header/row/enum,
  blank lines); `SeedConsistencyTest` (database via `JdbcCarRepository` equals in-memory, every field except id). A
  deliberate column swap in `seed_cars.sql` made it fail. `JdbcCarRepositoryTest` (Docker) now uses the same loader.
- `mvn test`: 93 tests, 92 pass; the only error is the Docker-only `JdbcCarRepositoryTest`. Demo scores unchanged.
- Not done: consistent ids between in-memory ("c001") and database (trim number) remain Stage 3.

### 2026-12-26 (branch `stage-2-joins-and-docs`: items 9-10)
- Workflow change (user): no more "check your understanding" questions; for practice exercises Claude writes the
  code/SQL and the user reviews it.
- Item 9: `sql/join_practice.sql`, 12 read-only queries, each with question, concept, and real result: INNER JOIN chain,
  GROUP BY/COUNT, HAVING, LEFT JOIN anti-join, NOT EXISTS, filtering on a joined table, computed columns + LIMIT,
  window function (ROW_NUMBER over PARTITION BY) in a CTE, join to a per-group aggregate, self-join, CASE bands,
  and a Stage 3 preview applying a user's requirements in WHERE.
  - Every result was run against the real database. Two first guesses were wrong and corrected from the actual output
    (Q10: 6 pairs, not 10; Q12: 9 cars, not 7).
  - Q8 surfaces issue #12 plainly: the "best mpg" sedan is the Tesla Model 3 at 132, which is MPGe.
  - New `JoinPracticeTest`: one dynamic test per query (Q1-Q12) on the throwaway database; checks each query still runs
    and each `-- expect: N rows` line matches. A deliberately wrong count failed with "Q2 row count expected 21 but was 22".
- Item 10: ARCHITECTURE.md "Database (PostgreSQL)" section: relationship diagram and columns, table purposes and natural
  keys, surrogate vs natural keys, constraints table (and what is not enforced yet), indexes (every join column is
  covered by a PK or a UNIQUE index), files and loading flow, schema-change policy. Packages table brought up to date
  (`policy`, `explanation`, `ScoreBreakdown`, `ExcludedMakesCarRepository`, `CarSeedData`).
- `mvn test`: 105 tests, 104 pass; the only error is the Docker-only `JdbcCarRepositoryTest`.

### Stage 2 complete (2026-12-26)
PostgreSQL 16 installed and used hands-on; rerunnable schema with unique trims, enum CHECKs, and a non-expiring model
year; `Car` defined as a catalogue entry (with `trim`); `cars.csv` as the single seed source loaded by set-based SQL;
schema, seed-consistency, and JOIN-practice tests against real PostgreSQL; database design documented.
Test suite grew from 76 to 105 tests. Carried forward: consistent car ids and `findById("c001")`, filters in SQL, the
Docker-only test (Stage 3); MPGe vs MPG and real towing data (Stage 5); migrations (Stage 7); unenforced value rules (Stage 9).

### 2026-12-27 (Stage 3 start, branch `stage-3-jdbc`: items 1-5)
- Stage 2 final: 100%. Stage 3 checklist (8 items) approved; public ids in `c001` format; Testcontainers removed.
- Schema: `trims.public_id VARCHAR(50) NOT NULL UNIQUE`; `seed_cars.sql` loads it from the CSV's `id` column (and the
  upsert updates it). Local `car_dealership` rebuilt (reset + schema + load_seed): 44 trims, c001-c044.
- `JdbcCarRepository`: one shared six-table `SELECT_CARS`; `findAll` orders by `public_id COLLATE "C"`; `findById`
  matches `public_id` with a `?` placeholder (no more `Integer.parseInt`), returns empty for null/blank ids. Comments walk
  through the four JDBC layers. `CarRowMapper` reads `public_id`.
- `CarRepository` contract documented: `findAll` ordered by id; `findById` empty for bad input, never throws.
  `InMemoryCarRepository` sorts by id and handles a null id.
- Tests: `JdbcCarRepositoryTest` rewritten for local PostgreSQL (11: 44 cars in id order, ids equal in-memory, c001 is the
  Civic Sport, 7 bad ids incl. two injection strings return empty with tables untouched, null id). New
  `RepositoryParityTest` (4 users: same ranks, ids, percentages, tie order). `SchemaTest` +2 (duplicate and missing
  `public_id`). `SeedConsistencyTest` now also compares ids.
  Mutation check: reversing the database sort made 4 tests fail, including parity (tied Civic/CR-V at 53.4% swapped).
- pom: Testcontainers dependencies removed.
- `mvn test`: **121 tests, 0 failures, 0 errors, 0 skipped** (first fully green build).

### 2026-12-27 (branch `stage-3-sql-filters`: items 6-8)
- Built on `stage-3-jdbc`, because that PR wasn't merged on GitHub yet when this work started.
- `CarRepository.findMatching(prefs, currentYear)`: the hard requirements. Default filters `findAll()` with `CarFilter`;
  `JdbcCarRepository` overrides it with a WHERE clause built from only the requirements the user set (budget via
  `CASE WHEN my.year >= ? THEN msrp ELSE used END`, sets via `= ANY(?)` with a `text[]` array, integer MPG average,
  horsepower range, seats, new/used). `buildMatchingQuery` returns the SQL text and its values separately.
  `ExcludedMakesCarRepository` delegates, then hides excluded makes. `CarFilter.currentYear()` added; the engine calls
  `findMatching` and keeps `CarFilter` as a final check.
- Tests: `SqlFilterParityTest` (26 cases + 1 guard that the cases aren't trivial) compares SQL results with `CarFilter`
  on boundaries: price exactly at the budget, a half-MPG average, the new-vs-used year (2024/2025/2026), empty sets,
  every requirement at once. `MatchingQueryTest` (6, no database): one value per `?`, user values never in the SQL text,
  same requirements give the same text. `ExcludedMakesCarRepositoryTest` +2.
  Injection note: every filter value is a number, `BigDecimal`, or enum, so there is no free text to inject; the
  test proves values only travel as parameters. String injection was already tested on `findById` (items 1-5).
- Mutation checks: new-car price `>` instead of `>=` (3 failures), budget max exclusive (2), used rule `<=` (1).
  Dropping the MPG truncation changed nothing, correctly: for a whole-number threshold t, 36.5 >= t exactly when 36 >= t.
- `Main` reads `REPOSITORY_TYPE` (like the Spring app): `jdbc` runs on PostgreSQL through `DatabaseConfig` and closes the
  pool at the end. Both modes print identical recommendations (201 lines; only HikariCP log lines differ).
- `mvn clean test`: **156 tests, 0 failures, 0 errors, 0 skipped**.

### Stage 3 complete (2026-12-27)
Stage 3 final: 100% (8 of 8). Public `c001` ids everywhere, `findById` safe for any input, Docker-free database tests,
hard requirements filtered in parameterized SQL with proven parity, and a demo on PostgreSQL. Tests grew from 105 to 156.
Carried forward: failing database calls still surface as a bare 500, and budget validation (#14) in Stage 4;
`AppConfig` duplicating `DatabaseConfig` (#15) in Stage 6.

### 2026-12-27 (Stage 4 start, branch `stage-4-validation`: PR 1, items 1-5)
- Stage 3 final: 100%. Stage 4 checklist (9 items, 2 PRs) approved.
- New `preference/InvalidPreferencesException` (extends `IllegalArgumentException`) with `violations()`
  (`Violation(field, message)`). `UserPreferences.build()` collects every broken rule in field order; replaces the old
  `IllegalStateException`s. Out-of-range importance ratings are now reported by `build()` with the rest (a later valid
  rating for the same criterion replaces an invalid one); a null criterion still fails immediately.
- Rules: see ARCHITECTURE.md "Validation rules". Not validated on purpose: requests that are impossible but sensible
  (20 seats, 2000 hp) and relations between required and preferred values (required MPG 20, preferred 30 is fine).
- `UserPreferences` removes the primary use case from the secondaries (SCORING.md limitation 5 fixed).
- Tests: `UserPreferencesTest` rewritten (23: every rule, boundaries, field order, message, cleanup).
  New `RecommendationEngineServiceTest` (6, fake repositories: database failure passes through unchanged, safety net
  drops a car a faulty repository returned, the filter's year reaches the repository, ties keep repository order,
  empty catalogue, ranks). New `UseCaseScorerTest` (11: exact values for all 8 use cases incl. clamping and the
  match branches, range check, secondaries at half weight).
- Mutation checks: removing the engine's safety net and allowing budget min > max were each caught.
- `mvn clean test`: **191 tests, 0 failures, 0 errors, 0 skipped**.

### 2026-12-27 (branch `stage-4-api-errors`: PR 2, items 6-9)
- Built on `stage-4-validation` (PR 1 not merged yet).
- New `api/ApiError` (status, error, message, violations; empty violations left out) and `api/ApiFieldNames`
  (core -> API field names, also inside messages). `GlobalExceptionHandler` rewritten: `@Valid` shape errors and
  `InvalidPreferencesException` -> 400 with violations; `HttpMessageNotReadableException` -> 400 naming the field and,
  for enums, the allowed values (from Jackson's `InvalidFormatException`), or "not valid JSON"; `RepositoryException`
  -> 503; anything else -> 500. 5xx are logged (SLF4J) with cause; bodies are fixed sentences.
- Found while designing: a catch-all `Exception` handler would turn Spring's 405/415/404 into 500. Spring's MVC
  exceptions implement `ErrorResponse`, so the catch-all keeps their status.
- Tests: new `ApiErrorHandlingTest` (14, MockMvc with `@MockBean` engine and repository; `OutputCaptureExtension`
  proves 5xx details reach the log but not the response). Existing `RecommendationControllerTest` unchanged (5 pass).
  Mutation checks: ignoring Spring's status (405 and 415 tests failed); dropping field-name translation (3 failed).
- Real app check (`CarDealershipApplication` on port 8099, in-memory): budget min > max, `"SEDNA"`, broken JSON,
  GET on a POST endpoint, and an unknown path gave the documented 400/400/400/405/404 bodies; a valid request 200.
  A real database outage was not simulated (the pool connects at startup); the 503 path is covered by the mocks.
- Not changed: 404 for an unknown car id keeps its empty body (controller is Stage 6).
- `mvn clean test`: **205 tests, 0 failures, 0 errors, 0 skipped**.

### Stage 4 complete (2026-12-27)
Stage 4 final: 100% (9 of 9). Business rules validated in the core with every problem reported at once; consistent
API errors with honest status codes and no leaked internals; service-layer and use-case tests. Tests grew from 156
to 205. Issues #14 and #16 closed. Carried forward: `AppConfig` duplicating `DatabaseConfig` (#15) and the 404 body
(Stage 6); MPGe and towing data (#12, Stage 5).

### 2026-12-27 (Stage 5 start, branch `stage-5-data-sources`: PR 1, items 1-2)
- Stage 4 final: 100%. Stage 5 checklist (10 items) approved; option A chosen for fields with no free source.
- New `DATA_SOURCES.md`: field-by-field table, one section per source with quoted terms, live-call observations,
  commercial sources and why they are not used, trim-to-EPA mapping, curated file design.
- Live calls: vPIC models for Honda 2024 (79); recalls for the 2024 Civic (3); complaints for the 2022 Civic (893);
  complaints for the 2024 Civic returned HTTP 400 with "Results returned successfully" and an empty list (importer must
  treat it as none); safety ratings for "civic" 2024 returned 0 (name matching needed).
- fueleconomy.gov returned HTTP 503 for its docs, download page, and REST API (web-fetch agent and `curl`). Its column
  meanings, EV representation, and licence are written down as **unverified** and item 1 stays open until checked.

### 2026-12-27 (PR 1 revised after the owner's review)
- NHTSA complaints investigated: HTTP 400 with "Results returned successfully" and an empty list is returned for an
  unknown model name, a vehicle that doesn't exist, and a malformed request alike, so it is a failure, not "zero".
  Cause for the 2024 Civic: NHTSA has no `CIVIC` for 2024, only `CIVIC SEDAN` (200, 135 complaints), `CIVIC HATCHBACK`
  (200, 144), and others. All 135 sedan complaints also appear under the hatchback: counts overlap across names.
- Safety ratings: the zero result was a name mismatch; `CIVIC SEDAN` 2024 returns variant 19596.
- fueleconomy.gov still HTTP 503; its section rewritten as explicitly unverified.
- New `CURATION.md` (draft): principles, research questions, evidence kinds (verified technical, repeated
  independent, isolated, speculation, duplicate), proposed confidence levels and rubrics for the owner to approve,
  the assessment record, source-terms rules, configuration vs individual vehicle, intended architecture (no dashboard
  or automated research in Stage 5). Checklist item 11 added for the owner's approval.

### 2026-12-27 (Stage 5 PR 2, branch `stage-5-importer`: items 3-7, 9)
- Schema: `nhtsa_counts`, `assessments`, `assessment_trims`, `assessment_sources`; two NHTSA name columns and curation
  `sources`/`as_of` on `trims`; nullable 1-100 scores and `towing_capacity_lbs` on `car_specs`. No EPA columns.
- Core: `Car` scores are `Integer` (NULL = not assessed); the scorer leaves an unassessed criterion out of that car's
  match; PROJECT/SHOW_CAR average their other parts; explanations gain notes ("not yet assessed").
- New `etl` package: NHTSA client (only HTTP 200 counts; failures carry a reason and store nothing; raw successes
  saved under `data/raw/nhtsa`, git-ignored), curated-file reader (every problem per row), loader (one transaction,
  upserts, never touches scores), importer, report, publisher, and the `ImportMain` / `PublishAssessmentMain` commands.
  `data/curated/cars.csv` ships with a header only: no invented rows. `sql/record_assessment.sql` template.
- Live run against a throwaway database with 3 sample rows: 3 cars loaded; 3 NHTSA counts written (recalls CIVIC
  2024 = 3; complaints CIVIC SEDAN = 135, CIVIC HATCHBACK = 144); 2 failures reported with nothing stored (recalls
  `CIVIC SEDAN` HTTP 400; complaints `CIVIC` not in the index). Throwaway database dropped afterwards.
- Mutation checks (each reverted): accepting HTTP 400 as success, loading without a transaction, publishing a
  non-approved assessment, and reading NULL scores as 0 are each caught by tests.
- Local `car_dealership` rebuilt with `reset.sql` + `schema.sql` + `load_seed.sql`; demo checked on PostgreSQL.
- `mvn clean test`: **258 tests, 0 failures, 0 errors, 0 skipped**.
- Still open: item 1 (fueleconomy.gov unverified), item 8 (MPGe, needs EPA data), item 10 (final docs), item 11
  (owner approves rubrics; no scores are entered before that).

### 2026-12-28 (assessment design PR 1, branch `stage-5-scoring-coverage`: item 12)
- Reviewed CURATION.md with the owner over several rounds; the decisions above were approved, and the work split
  into PRs 1, 2a, 2, and 3, each authorized separately. Only PR 1 is authorized so far.
- Found while reviewing: the scorer re-weighted each car around a missing score (an unassessed car could outrank an
  assessed one: owner's example, B 90% vs A 87.5%), and `ScoringWeights` replaced explicit all-zero ratings with the
  defaults.
- `UserPreferences.applicableCriteria()` (moved from the scorer) and a validation rule for explicit all-zero ratings.
- `CriterionScore` records ASSESSED / PARTLY_ASSESSED / NOT_ASSESSED with demonstrated and potential sub-scores;
  `subScore()` refuses to return a number when not assessed. `ScoreBreakdown` adds `potential()`, `coverage()`,
  `isComplete()`. `UseCaseScorer.Bounds` for PROJECT and SHOW_CAR with unassessed aftermarket support.
- The explainer never makes an unassessed criterion a strength or drawback; notes give the demonstrated and
  potential match and coverage (below 100% only) and the rating of each missing criterion. `Main` prints them.
- Tests: rewritten `UnassessedScoresTest` (13), `UserPreferencesTest` +5, `ScoringWeightsTest` (fallback tests
  replaced). No existing exact value changed; the demo output on the fixture data is identical to `master`.
- Mutation checks (each reverted, each caught): re-weighting around a missing score; restoring the default fallback;
  dropping the all-zero validation; letting unassessed criteria be strengths or drawbacks; a best case that ignores
  the missing score; showing the potential match at 100% coverage.
- `mvn clean test`: **271 tests, 0 failures, 0 errors, 0 skipped**.
- Not changed: CURATION.md (rewritten in PR 3); it still says an unassessed criterion is "left out of that car's
  match", which this PR makes out of date.

### 2026-12-28 (assessment design PR 2a, branch `stage-5-flyway-baseline`: item 13)
- Backed up `car_dealership` (`pg_dump -Fc` into the git-ignored `backups/`), restored it into a scratch database,
  and compared row counts table by table: identical. Scratch database dropped.
- Checked Flyway against PostgreSQL 16 in a throwaway database before building on it: 9.22.3 works but warns that
  16 is untested; 10.22.0 works without warnings, so 10.22.0 is used.
- `schema.sql` moved with `git mv` to `db/migration/V1__stage5_baseline.sql`, unedited (git: rename, 100%).
  `reset.sql` removed. New `DatabaseMigrations` (one place for Flyway's settings; `migrate`, `history`,
  `requireUpToDate`, `problems`) and `DatabaseMain migrate | info | validate`.
- `Main` (JDBC mode), `ImportMain`, `PublishAssessmentMain`, and `AppConfig` check the schema at startup and never
  migrate; `spring.flyway.enabled=false`.
- Tests build every database with the real migrations; `TestDatabase` creates and drops only names ending in
  `_test`. New `DatabaseMigrationsTest` (9): built from V1, migrating twice applies nothing, empty database refused,
  tables without history refused and never baselined, a database behind the code refused, an edited migration
  refused, clean disabled, non-test names refused, the app refuses to start on an unmigrated database.
- Local `car_dealership` rebuilt through Flyway (history starts at V1) and reloaded: row counts equal the backup;
  the demo on PostgreSQL prints the same 201 lines as in memory.
- Mutation checks (each reverted, each caught by a test): baselining tables without history, allowing Flyway
  clean, the app skipping its schema check, the test helper dropping any database name, ignoring pending
  migrations, ignoring an edited migration.
- `mvn clean test`: **280 tests, 0 failures, 0 errors, 0 skipped**.

### 2026-12-28 (assessment design PR 2, branch `stage-5-catalogue-configurations`: item 14)
- Plan approved by the owner, with four details: assessment links become `assessment_configurations`, the powertrain
  key is `UNIQUE NULLS NOT DISTINCT`, engine aliases are SQL-only, `public_id` moves to `configurations`.
- `V2__catalogue_configurations.sql`, one transaction, data-preserving: `engines`, `configurations` (each trim copied
  to one configuration: same public id, transmission and drivetrain, engine NULL), `car_specs` and `pricing` re-keyed
  by configuration, assessment links moved, `trims` reduced to the window-sticker fields, `catalogue_info` with its
  permanence triggers and `require_catalogue_kind`. Refuses to run if a trim lacks specs or pricing.
- Java: `CatalogueInfo` (read, init with name rules, require), `DemoCatalogue` (fixture loading moved here from the
  test helper; `recreate`), `DatabaseMain init`, `recreate-demo` and `--demo`, `DatabaseConfig` defaults (real for
  the commands, demo for `Main` and Spring). `JdbcCarRepository`, `CatalogueLoader`, `AssessmentPublisher`,
  `seed_cars.sql`, `join_practice.sql` and `record_assessment.sql` read and write configurations, and each writer checks
  the kind first. The curated file gained optional `engine_builder`, `engine_code`, `transmission_code` (still
  header-only); rows may share a trim when their powertrains differ.
- Tests: new `CatalogueUpgradeTest` (4: V1 with the 44 fixtures, loaded by a frozen copy of the V1 loader, then V2;
  every stored value, every `Car` field against `cars.csv`, assessment links, refusal on an incomplete trim) and
  `CatalogueKindTest` (11); `SchemaTest`, `CatalogueLoaderTest`, `CuratedCatalogueReaderTest`, `AssessmentPublisherTest`
  extended. The test-only pending migration was renamed V2 -> V900 so it can't collide with real versions.
- Mutation checks (each reverted, each caught): V2 not copying the NHTSA names, not moving assessment links, skipping
  the incomplete-trim check; unknown engines counted as distinct; `catalogue_info` updatable; fixtures allowed in REAL;
  loader or publisher allowed on DEMO; `recreate-demo` dropping any database; each of the three name rules and the
  name check itself; the app starting without a kind; the reader allowing duplicate configurations; the repository
  joining specs from the wrong configuration. The first run missed the TEST-name rule (no test can create a non-`_test`
  database); it was moved into `CatalogueInfo.fitsName` and tested directly.
- Local databases: `car_dealership` turned out to be empty (no tables, no Flyway history; recreated at 02:45, after
  the PR 2a backup at 02:36 and before this work). The PR 2a backup holds only the 44 fixtures (no NHTSA counts, no
  assessments), so nothing irreplaceable was lost. Backed up the empty database
  (`backups/car_dealership-2026-12-28-before-v2.dump`, restore checked), then: `car_dealership` migrated to V2 and
  marked REAL (empty); `car_dealership_demo` built by `recreate-demo` (44 cars). Every value of every demo car equals
  the PR 2a backup, compared column by column. Guards checked on the real databases: `load_seed.sql` refused on
  `car_dealership`; `ImportMain` refused on the demo. The demo on PostgreSQL prints the same output as in memory.
- `mvn clean test`: **307 tests, 0 failures, 0 errors, 0 skipped** (280 before).

### 2026-12-28 (assessment design PR 3a, branch `stage-5-assessment-records`: item 15, first half)
- PR 3 split by the owner into 3a (V3, records) and 3b (V4, validation and publishing). Owner decisions: all 8
  aftermarket categories as research areas (PROGRESS.md's "7" corrected), `basis` REPORTED / SEARCHED, actors as role
  plus name with decisions OWNER-only.
- `V3__assessment_records.sql`: refuses to run if old assessment rows exist (none did), then replaces `assessments`,
  `assessment_configurations` and `assessment_sources` with `assessments` (year range, scope per facet with CHECKs,
  revision), `assessment_configurations`, `research_areas` (area tied to the dimension by a composite foreign key and
  a CHECK; conclusion exactly when assessed), `findings`, shared `sources`, `finding_evidence`, `confidence_factors`
  and `assessment_events`. Triggers: lifecycle and OWNER-only decisions, a status change edits nothing else, final
  score only on approval, content (and every child table, old and new parent) frozen after DRAFT with a `FOR SHARE`
  lock, used sources frozen, events written only by triggers and never changed, nothing deleted or truncated,
  assessments only in REAL or TEST. Functions: `assessment_act_as`, `revise_assessment`.
- Java: `AssessmentPublisher.publish(id, ownerName)` names the owner for the supersessions it makes;
  `PublishAssessmentMain <id> <owner name>`. `sql/record_assessment.sql` rewritten for the new tables;
  new `sql/decide_assessment.sql` (approve, reject, return, revise). Both templates run on a scratch database with
  their placeholders filled in.
- Tests: new `AssessmentRecordsTest` (23) and `AssessmentRecordsUpgradeTest` (2); `AssessmentPublisherTest` builds its
  records through the lifecycle (two rule tests moved to the new class); `CatalogueUpgradeTest` stops at V2.
- Mutation checks (24, each reverted): 23 caught at once. "No actor needed to create" was not: the creation event
  already requires an actor, so the before-insert check was a duplicate. It was removed, and removing the event's
  actor check instead is caught.
- Local databases: backed up (`backups/car_dealership{,_demo}-2026-12-28-before-v3.dump`, each restored and its counts
  compared), then `DatabaseMain migrate` on both: `car_dealership` REAL at V3, empty; `car_dealership_demo` DEMO at V3,
  44 cars. The demo prints the same 201 lines on PostgreSQL as in memory.
- Not changed: CURATION.md (rewritten in PR 3b; it still mentions `assessment_sources`).
- `mvn clean test`: **330 tests, 0 failures, 0 errors, 0 skipped** (307 before).

### 2026-12-28 (assessment design PR 3b, branch `stage-5-assessment-publishing`: item 15, second half)
- Owner decisions: overall confidence label kept (by hand, with reasoning, no formula); transmission codes preferred,
  not universally required (see the decisions table); CURATION.md edits preserved; PR 3b authorized.
- CURATION.md: the owner's uncommitted line-wrap edits (whitespace only; every word identical, checked) were
  committed unchanged first (`ea4ad79`), with a patch and a copy in `backups/`. The rewrite keeps 71 of the 97
  non-blank lines word for word (principles, research questions, weighing evidence, the confidence guide table, both
  proposed rubrics, using sources) in the owner's one-line style; the status line, the confidence heading, "Assessment
  record" and "Intended architecture" were rewritten; scope, research areas, evidence links, confidence, lifecycle and
  publishing sections were added. Rubrics unchanged and still proposals.
- `V4__assessment_publishing.sql`: refuses to run over real-catalogue scores without assessment ids or confidence
  labels without reasoning (none existed); `assessment_problems(id)` (validation, all problems at once), run by a
  trigger on submission and approval; `car_specs.reliability_assessment_id` / `aftermarket_assessment_id` and a
  trigger keeping every score consistent with its APPROVED assessment (fixture scores only through
  `allow_fixture_scores()` in DEMO or TEST); `publish_assessment`, `withdraw_assessment` (OWNER only, one transaction
  each); no SUPERSEDED or WITHDRAWN while a score points at the assessment; confidence reasoning CHECK and a note
  when the owner changes the label on approval; `published_score_problems()` (consistency check).
- Java: `AssessmentPublisher` calls the SQL functions (publish, withdraw, problems, checkPublishedScores) and turns
  refusals into `IllegalStateException`s; `PublishAssessmentMain publish | withdraw | check`; `DemoCatalogue.loadFixtures`
  runs in one transaction; `seed_cars.sql` allows the fixture scores. Templates updated (`record_assessment.sql`,
  `decide_assessment.sql`) and run end to end on fixture data (record, submit, approve, publish in psql).
- Tests: new `AssessmentValidationTest` (18) and `PublishingUpgradeTest` (3); `AssessmentPublisherTest` rewritten
  (14: publishing, superseding with the original still readable, withdrawal, direct writes refused, fixture scores,
  consistency check, demo); `AssessmentRecordsTest`, `CatalogueLoaderTest`, `CatalogueKindTest`, migration counts
  adapted.
- Mutation checks (35, each reverted): 34 caught. "Fixtures loaded without a transaction" was not: the driver sends
  `seed_cars.sql` as one statement, which PostgreSQL runs as one implicit transaction, so the claim that the explicit
  transaction is required was wrong. It stays (all-or-nothing across staging and normalizing); the comments were
  corrected.
- Local databases: backed up (`backups/car_dealership{,_demo}-2026-12-28-before-v4.dump`, each restored and compared:
  same counts and score totals, at V3, which is the rollback), then migrated to V4: `car_dealership` REAL, empty;
  `car_dealership_demo` DEMO, 44 cars, score total 6364 unchanged; check consistent. `recreate-demo` with the new
  loader gives the same cars; the demo prints the same 201 lines on PostgreSQL as in memory.
- `mvn clean test`: **356 tests, 0 failures, 0 errors, 0 skipped** (330 before).

### 2026-12-28 (fuel economy research, branch `stage-5-fuel-economy-research`: item 1, documentation only)
- fueleconomy.gov still answers 503 on every path, including the static bulk files, so the outage is the whole site,
  not single endpoints. EPA's own pages and files answer 200.
- `FUEL_ECONOMY_DATA_SOURCES.md` compares five sources:
  - EPA Test Car List: unadjusted lab results.
  - fueleconomy.gov bulk files and API.
  - EPA Automotive Trends: sticker values, MY2024 only, original not revised.
  - EPA Fuel Economy Guide page: MY1978-2001 only.
  - EPA Annual Certification Data: test groups, no fuel economy.
  It also covers the archived MY2026 Guide's EV and PHEV sheets, cross-checks (Trends against the archived
  `vehicles.csv`: 1,227 of 1,277 MY2024 values match), licensing, and the mapping to configurations.
- Owner decisions recorded (decisions table). Provenance of the approved archived snapshot (URLs, snapshot time,
  SHA-256) is in the document's section 6.
- Licensing: EPA allows free non-commercial use of its documents and does not grant commercial use. fueleconomy.gov's
  own disclaimer, read only in an archived copy, says it will not assert its rights and requests a credit line; not a
  formal licence. The Internet Archive's terms could not be read. Production use, redistribution and commercial use
  stay unresolved.
- Unchanged: schema, importer, recommendation engine, application code. Item 1 stays open until the live site can be
  read. No tests run (documentation only).
- Second review (owner, same day): EV/PHEV option A approved (decisions table). Option B is future work; option C is
  not approved. Licensing, source mismatches and identifier stability stay explicitly unresolved.
  `FUEL_ECONOMY_DATA_SOURCES.md` records this as decisions 5 and 6 (sections 2, 9, 11 and 12) and lists the
  implementation dependencies in a new section 14:
  - MPG that can be missing (today `INTEGER NOT NULL` and `int` throughout).
  - A powertrain kind per configuration.
  - Every MPG reader treating missing as unassessed.
  - A decision on `requiredMinMpg` for unassessed cars.
  - The Tesla fixture's MPGe.
  - `getMpgCombined()` being a plain average, not EPA's combined value.
  Nothing implemented.
- Third review (owner, same day): the minimum-MPG rule, combined MPG as storage only (scoring unchanged), and the
  powertrain architecture are recorded (decisions table; the document's decisions 7-9).
  `FUEL_ECONOMY_DATA_SOURCES.md` section 15 proposes, for review:
  - a V5 schema: sources, records, per-measure values, explicit configuration links, `configurations.powertrain`
    with its evidence record, nullable MPG, official combined MPG;
  - the Java, scorer, filter, API and Tesla-fixture changes;
  - migration risks and a PR split.
  Not authorized; nothing implemented.
- Stage 5 table row corrected from 67% (10 of 15) to 73% (11 of 15). Item 15 was ticked in `6b1dec7` (PR 3b, merged
  as #21), but that commit did not update the row, which was last changed in `1afd0e9` (PR 2). This research
  completed no checklist item; item 1 stays open until fueleconomy.gov can be read live.
- Later on 2026-12-29 the section 15 design was approved and implemented as PR A (next entry); the "not authorized"
  notes above describe the state on 2026-12-28.

### 2026-12-29 (fuel-economy PR A merged as #22; local databases at V5; docs brought up to date)
- PR A (`5d357f7` golden-score baseline, `f7746a6` V5 and application changes), merged as #22:
  - `V5__powertrain_fuel_economy.sql`: permanent source data (sources, source years, records, values), powertrain
    claim, mappings (RESEARCHER or OWNER proposes, OWNER decides), suspensions, append-only `fuel_economy_events`,
    `fuel_economy_problems(configuration)`, nullable MPG naming its mapping, and the `carmatch_app` role. It refuses a
    REAL catalogue that already has MPG.
  - Application: MPG is `Integer` throughout; option A; a required minimum MPG excludes unknown MPG
    (`FUEL_ECONOMY_NOT_VERIFIED`); the API's `mpgAverage` and the official, nullable `mpgCombined` (a breaking change,
    documented in README); the Tesla fixture's 132 MPGe removed from its MPG.
  - Tests: 450 (356 before). Golden scores unchanged for every car with MPG.
  - The owner's 2026-12-29 decisions behind it are cited in the V5 header, SCORING.md (sections 4.2 and 5) and code
    comments. They are not yet in the decisions table above.
- Local databases: backed up (`backups/car_dealership{,_demo}-2026-12-29-before-v5.dump`; each restored into a
  `_test` copy with identical row counts in every table), then migrated with `DatabaseMain migrate` and
  `migrate --demo`:
  - `car_dealership`: REAL, V5, still empty.
  - `car_dealership_demo`: DEMO, V5; 44 cars, with MPG on all 44 car_specs rows.
  - `validate` passes on both.
- This branch: the uncommitted research was saved
  (`backups/research-2026-12-29-before-master-merge/`, plus the branch
  `backup/stage-5-fuel-economy-research-2026-12-29`). Master was merged in as a fast-forward with no conflicts, and
  the research diff came through byte for byte.
  - `mvn clean test`: 450 tests, 0 failures, 0 errors, 0 skipped.
  - `Main` with `REPOSITORY_TYPE=jdbc` on the V5 demo database prints output identical to the in-memory run, apart
    from the data-source line.
- Docs:
  - ARCHITECTURE.md:
    - decision 17 (missing MPG is NULL);
    - official combined MPG and BEV/PHEV treatment under option A in the V5 section;
    - the MPGe open question marked resolved, with links to `FUEL_ECONOMY_DATA_SOURCES.md`.
  - `FUEL_ECONOMY_DATA_SOURCES.md`, committed for the first time (V5 cites it): status line and section 15 updated
    to say what PR A implemented.
  - DATA_SOURCES.md: a note on V5.
  - Item 8 left unticked for the owner.

### 2026-12-30 (PR B: fuel-economy importer, branch `stage-5-fuel-economy-importer`)
- File: the owner downloaded the archived `vehicles.csv.zip` in a browser; the Wayback Machine refused automated
  downloads (HTTP 429, "suspected abusive bot traffic"). Both SHA-256 values match FUEL_ECONOMY_DATA_SOURCES.md
  section 6.
- Profile of the file, before the rules were final:
  - 50,744 rows, 84 columns, `id` unique, MY1984-2027.
  - Classes: 43,626 gasoline, 1,963 hybrid, 1,693 BEV, 464 PHEV, 2,998 unclassified.
  - 863 rows marked "Mild Hybrid" carry `atvType` Hybrid.
  - Every label MPG and MPGe value is whole, and no stored field holds a 0.
  - Owner decisions: decisions table, 2026-12-30.
- Code (`etl`):
  - `FuelEconomySourceManifest` reads the committed `data/sources/fuel-economy-sources.json`.
  - `FuelEconomySourceFile` checks the zip and the CSV entry (size and SHA-256).
  - `FuelEconomyGovVehicles` is the pure transform; any surprise refuses the file.
  - `FuelEconomyImporter` loads in one transaction, DEMO and TEST only, by model year; re-runs change nothing.
  - `FuelEconomyImportReport` prints the report.
  - `FuelEconomyMappingResearch` lists candidates and proposes mappings.
  - `FuelEconomyImportMain` is the command: `import`, `candidates`, `propose`.
  - `DemoCatalogue`/`DatabaseMain`: `recreate-demo` refuses while mappings exist, unless `--force`.
  - No schema change; approval and publishing stay with the OWNER in psql.
- Tests: 552 (450 before).
  - Pure: `FuelEconomyGovVehiclesTest`, `FuelEconomySourceTest`, `FuelEconomyImportMainTest`.
  - On `_test` databases: `FuelEconomyImporterTest` and `FuelEconomyMappingResearchTest`, plus new cases in
    `CatalogueKindTest` and `ApplicationRoleWritersTest` (both commands as `carmatch_app`).
  - The row fixtures (`VehiclesCsvFixture`) are made up; no EPA rows are committed.
- Mutation checks: 25, each reverted. 24 were caught on the first run. "Java catalogue-kind check removed" was not:
  V5's trigger still refused REAL. The test now asserts the importer's own message, and the mutation is caught.
- Local `car_dealership_demo`:
  - Backed up first (`backups/car_dealership_demo-2026-12-30-before-fuel-economy-import.dump`, restored and
    compared).
  - Imported its 11 model years: 12,980 records, 40,542 values, MY status NOT_STATED, as in the profile.
  - `candidates c001 --search civic` lists 8 Civic records with matching facts and hides 4 that conflict.
  - Nothing is proposed or approved. The demo cars have no powertrain claims yet, so no mapping can be approved
    there until claims are curated.
  - `Main` on the demo prints the same output as before.
- Found: BEV kWh/100 mi in `vehicles.csv` is unrounded (for example 39.6698), not the label's whole number. It is
  stored exactly as given.
- Not done (decided or out of scope): EPA Trends; the undefined PHEV and range fields; production use.

### 2026-12-30 (PR B merged as #24; Stage 5 item 10, branch `stage-5-final-docs`: docs and one test fixture)
- PR B (the fuel-economy importer) was merged as #24.
- ARCHITECTURE.md:
  - Overview: a second diagram for the data path (offline imports by command, read-only requests).
  - "Import flow (ETL)": the rules every importer shares (by command only; separate extract, transform and load;
    catalogue kind checked before writing; raw input kept; re-runs change nothing; nothing guessed; a report on every
    run). It also says which loads run in one transaction and that NHTSA counts are stored one at a time.
- README:
  - Tests: run `mvn -q -B clean test`, and why `clean` matters.
  - New "Before any import: back up" section (`pg_dump -Fc`, restore into a `_test` database, compare counts).
  - The reliability line now says scores are 1-100 from reviewed assessments and a missing score is never a 0.
  - Project structure: `policy`, `explanation`, `etl`, the migrations and the `data/` folders.
  - "Phases" replaced by the ten ROADMAP stages; phase labels removed from the CLI and API headings.
- This file: item 10 ticked (Stage 5: 12 of 15); the owner's 2026-12-29 V5 decisions added to the decisions table,
  taken from the V5 header, SCORING.md and FUEL_ECONOMY_DATA_SOURCES.md section 15.7 (no new decisions).
- Flaky test found and fixed (owner-approved, test code only):
  `FuelEconomyImporterTest.moreYearsCanBeAddedToTheSameSourceLater` failed once in a full run and once in three runs
  of its class. Cause: `VehiclesCsvFixture.zip` created its `ZipEntry` without a fixed time, so Java stamped the
  current time (2-second resolution) into the zip. When the test's two loads fell in different 2-second windows, the
  zip's SHA-256 differed, the importer correctly treated it as a new source, and 2024 was loaded again. The importer
  was right; the fixture was not. Fix: a fixed entry time (`ENTRY_TIME`), so the same lines always give the same
  bytes.
  - Check: a temporary test wrote the zip twice, 2.1 s apart, and compared the bytes. It passed with the fix and
    failed with the fix removed; the fix was restored and the temporary test deleted.
- Tests: `mvn -q -B clean test`: 552 tests, 0 failures, 0 errors, 0 skipped. `FuelEconomyImporterTest` then passed
  five runs in a row.
- fueleconomy.gov: still HTTP 503 (item 1 stays open).

### 2026-12-30 (item 11 review; branch `stage-5-curation-rubrics`: items 8 and 11, documentation only)
- PR #25 (item 10 and the fixture fix) was merged.
- Item 11: the owner reviewed the proposed rubrics question by question and approved **rubric version 1** (decisions
  table, 2026-12-30). Items 16 (V6 enforcement) and 17 (check split) were added to Stage 5 by the owner; item 8
  confirmed.
- CURATION.md:
  - The status line says version 1 is approved and that the database enforces it from V6, so no real assessment is
    entered before then.
  - Principle 2 example changed to one model year.
  - Scope: one model year (reliability), one generation (aftermarket); both codes required.
  - Research areas: the seven reliability areas; every area assessed; the no-reports flag; body, rust and paint as
    notes.
  - Evidence: same-codes evidence DIRECT; evidence carries over, scores don't. Confidence: what strong evidence means.
  - "Proposed rubrics" replaced by "Rubrics, version 1": both formulas, the caps, the bands, the factors, the
    repair-cost tiers with general amounts, and shopper notes.
  - Assessment record and consistency check updated; owner-report sites under "Using sources".
- DATA_SOURCES.md: carcomplaints.com, with what its terms say (read 2026-12-30). Correction to what was said during
  the review: its data is not from NHTSA; the disclaimer says it comes only from site visitors and is unverified.
- SCORING.md: a note in 4.6 that rubric version 1 has decimal scores, stored as whole numbers until V6.
- Corrected during the review: the consistency check already reports approved-but-unpublished assessments as
  problems (it fails), not as a list that passes.
- Open question for V6 planning: drivetrain scope for reliability is still "SPECIFIED, or ANY with a justification"
  (D3); the owner's answer that an assessment covers the specific drivetrain may mean it should be SPECIFIED only.
- No code changes. fueleconomy.gov: still HTTP 503.

### 2026-12-31 (item 16; branch `stage-5-v6-rubric-v1`: V6, the database enforces rubric version 1)
- PR #26 (items 8 and 11) was merged. The owner answered the five V6 design questions (decisions table, 2026-12-31):
  drivetrain SPECIFIED for reliability; whole-number area scores; a 90+ score without HIGH confidence refuses approval
  (never held at 89.99); repair-cost tiers stay reviewer guidance; every area is complete at submission.
- Backups before V6: `backups/car_dealership{,_demo}-2026-12-31-before-v6.dump`, verified by restoring into a `_test`
  database and comparing every table's row count. The local databases stay at V5 until this PR is merged.
- `V6__rubric_version_1.sql` (new):
  - Refuses to run if any assessment exists (old-draft assessments can't be converted without inventing area scores);
    both local databases hold none.
  - Assessments: rubric version '1' only; one model year for reliability; a written generation justification for
    aftermarket; the band the reviewer chooses (90, 75, 60, 40, 20, 1); proposed and final scores NUMERIC and
    calculated by the database, never typed.
  - Research areas: the seven reliability areas and eight aftermarket categories; a whole-number score (1-100) per
    area, proposed by the reviewer and final by the owner; a one-line shopper note. New `assessment_notes` for body,
    rust and paint (noted, never scored).
  - `assessment_rubric_score`: reliability = harmonic mean of the seven areas, computed exactly; aftermarket =
    least(plain average, replacement parts + 25).
  - `assessment_problems` (replaces V4's): every facet SPECIFIED for reliability, both codes, every area SUPPORTED or
    LIMITED with a conclusion and a score, band chosen, 90+ score or 90-100 band needs HIGH; evidence about another
    configuration with the same engine and transmission codes counts as DIRECT for reliability.
  - `assessment_research_flags`: lists areas with no REPORTED evidence (doesn't block; such an area still can't be
    POSITIVE).
  - `approve_assessment(id, area scores, confidence, band)`: the only way to approve; the owner may change area scores,
    the confidence label (with a note) and the band. `revise_assessment` copies the new fields and recalculates.
  - `car_specs` scores become NUMERIC; `publish_assessment` returns the decimal score.
- Java: scores are `BigDecimal` from the database to the API (`Car`, row mapper, seed data, scorer, use-case scorer,
  explainer, CLI, API response, publisher). New `ScoreText`: whole scores print whole ("88"), others with one decimal.
  The fixture scores load unchanged.
- Templates `sql/record_assessment.sql` and `sql/decide_assessment.sql` rewritten for version 1. ARCHITECTURE.md
  (tables, "Rubric version 1 (V6)"), CURATION.md (status, drivetrain, submission rule, cap refuses, tiers as
  guidance), SCORING.md 4.6 updated.
- Interpretations for the owner's review: an INCONCLUSIVE area blocks submission (no conclusion reached); research
  flags don't block; notes topics are BODY, RUST and PAINT only; the owner may change area scores and the band on
  approval; explanation text shows one decimal (the shopper page should later show band descriptions, not numbers).
- Tests: assessment tests rewritten for version 1 (validation, records, publisher, fixtures); new
  `RubricVersion1UpgradeTest` (the demo keeps its 44 scores exactly; an old assessment stops V6 and leaves V5 intact),
  `ScoreTextTest`, and a scorer test that a calculated 65.625 counts with its decimals.
  `mvn -q -B clean test`: 571 tests, 0 failures, 0 errors, 0 skipped.
- Mutation checks: 23 rules broken one at a time (21 in V6, 2 in Java), each caught by a failing test; files restored
  and compared with clean copies.
- fueleconomy.gov: still HTTP 503 (item 1 stays open).

### 2027-01-01 (item 17; branch `stage-5-check-split`: V7, the consistency check split)
- PR #27 (item 16, V6) was merged. Both local databases were migrated to V6 after checking they were unchanged since
  the 2026-12-31 backups (still V5, no assessments); the demo's 44 scores are identical before and after, the score
  columns are `numeric`, and `validate` passes on both.
- `V7__check_split.sql` (new; no table changes):
  - `published_score_problems()` keeps its name and columns and returns only real problems (a published score that
    doesn't match its assessment, is no longer valid, or has no assessment outside the demo).
  - `assessments_waiting_to_publish()` (new) lists each approved assessment and covered configuration that doesn't
    show it yet, including a replacement while the older approved score still shows. If the assessment can't be
    published as it stands, the reason adds "it can't be published as it stands: ..." with its validation problems
    (owner decision, 2026-12-31).
- Java: `AssessmentPublisher.waitingToPublish()` and the `Waiting` record; `PublishAssessmentMain check` prints
  "Problems" and "Waiting to publish" (`report`) and exits 1 only when there are problems.
- Docs: CURATION.md (consistency check), ARCHITECTURE.md (V7), README (what `check` prints); item 17 ticked
  (Stage 5: 16 of 17).
- Tests: the consistency-check test no longer counts an unpublished approval as a problem; new tests for a waiting
  approval, a replacement waiting until published, a stale waiting approval with its reason, problems and waiting
  together; `PublishAssessmentMainTest` (exit codes and both sections). `mvn -q -B clean test`: 579 tests,
  0 failures, 0 errors, 0 skipped.
- Mutation checks: 6 rules (4 in V7, 2 in the report), each caught; files restored.
- fueleconomy.gov: no answer (timeout) at the start of this item, then **HTTP 200** at the end (2027-01-01), for
  both the REST API and `vehicles.csv.zip`, the first since the 503s began on 2026-12-27. Item 1 (verify the live
  site) can now be planned.

### 2027-01-01 (item 1; branch `stage-5-verify-fueleconomy`: fueleconomy.gov checked live, documentation only)
- PR #28 (item 17, V7) was merged. Both local databases were backed up
  (`backups/car_dealership{,_demo}-2027-01-01-before-v7.dump`, verified by restoring into a `_test` database and
  comparing every table's row count) and migrated to V7; `PublishAssessmentMain check` on the real catalogue: no
  problems, nothing waiting, exit 0.
- fueleconomy.gov read live (about 06:00 UTC), with `curl`:
  - Terms: every quoted sentence matches the archived 2026-12-06 copy; the page is dated "Effective Date:
    11/19/2026", before the data snapshot (answers unresolved question 4). Still not a formal licence, so decision 6
    (development only) stands.
  - Data file: the live `vehicles.csv.zip` has the same size and SHA-256 as the approved archived snapshot, although
    the download page says "Updated: Saturday December 26 2026". Nothing was imported.
  - Fields: 81 of 84 columns defined live; `range`, `rangeCity`, `rangeHwy` are not. The stored BEV `range` matches
    the EPA Guide (2026 Ioniq 5 RWD, 318 miles).
  - REST API record 31873 matches the file except fuel-price-derived costs (not stored) and date formats.
  - No stated rate limit or key; `robots.txt` timed out three times (unread). The Wayback Machine refused a second
    copy of the archived disclaimer (HTTP 429), so the comparison used the quotes in the docs.
- DATA_SOURCES.md: status final; field table and trims section updated; a "Verified on the live site" section.
  FUEL_ECONOMY_DATA_SOURCES.md: status update, section 10 live check, section 12 verified list and questions 1, 4, 7,
  9 updated. Item 1 ticked: **Stage 5 complete (17 of 17)**.
- For the owner, not done here: a written answer from DOE/ORNL on production use (FuelEconomy@ornl.gov), and whether
  to register the live file as a source (a new manifest entry, separately authorized).
- No code changes.

### 2027-01-01 (Stage 6 PR A; branch `stage-6-spring-walkthrough`: items 1 and 2, documentation)
- PR #29 (Stage 5 item 1) was merged: **Stage 5 complete**.
- The owner approved the Stage 6 checklist (7 items), chose to hide the reliability and aftermarket numbers in the API
  itself (item 6), and authorized PR A.
- ARCHITECTURE.md: new "Spring layer walkthrough" section: how `@SpringBootApplication` finds the pieces; dependency
  injection through constructors; `AppConfig`'s two `@Bean`s and `@Value`; the controller (`@RequestBody`, `@Valid`,
  `ResponseEntity`, the name translation); DTOs and Jackson; the error advice; `@WebMvcTest` slices and MockMvc.
- API.md (new): endpoints, every request field (type, required, default, rules, the four renamed fields), the response
  (moved from the README, unchanged), errors with each `error` name, and the planned Stage 6 changes, including the
  breaking change of item 6. README's REST section now points to it.
- Found while reading, recorded in the walkthrough: no Spring test loads `AppConfig` (each API test class supplies its
  own beans), so its wiring (the policy wrapper, the database checks) is untested; a `@SpringBootTest` is suggested
  with item 3. The default password fallback is in both `application.properties` and `AppConfig` (item 3).
- No code changes.

### 2027-01-01 (Stage 6 PR B; branch `stage-6-no-default-password`: items 3 and 7)
- PR #30 (items 1 and 2) was merged. The owner chose to remove the default password everywhere (app, commands, tests).
- No default `DB_PASSWORD`:
  - App: `application.properties` reads `${DB_PASSWORD:}`; `AppConfig`'s `@Value` default is empty; in JDBC mode
    start-up refuses with "DB_PASSWORD is not set; the app needs it to connect to the database (REPOSITORY_TYPE=jdbc)".
    In-memory mode needs no password.
  - Commands: `DatabaseConfig.fromEnvironment` refuses ("...; the commands need it to connect to the database"), via
    the shared `DatabaseConfig.requirePassword`. Checked by hand: `DatabaseMain info` without the variable stops with
    that message.
  - Tests: `TestDatabase` fails with "DB_PASSWORD is not set: set it to run the database tests" instead of trying
    `postgres` (checked by hand: without the variable, `JdbcCarRepositoryTest` errors with that message).
- `AppConfigTest` (new) loads the real `AppConfig`: the whole app in memory through MockMvc (the Tesla 404s, a
  recommendation works) and, with an `ApplicationContextRunner`, JDBC mode refused without a password (empty and
  blank) and started with one on the `_test` database, through the policy. This closes the gap found in PR A.
  `DatabasePasswordTest` (new): the commands' refusal, the defaults kept for the other settings, and no default in
  `application.properties`.
- Item 7: the commented-out imports removed from `RecommendationController` and `Main`.
- Docs: README (JDBC Mode without a password value; tests need `DB_PASSWORD`), ARCHITECTURE.md (walkthrough: the
  rule and the new test), API.md (start-up).
- Tests: `mvn -q -B clean test`: 587 tests, 0 failures, 0 errors, 0 skipped. Mutation checks: 5 rules (app refusal,
  blank password, commands' refusal, properties default, the policy wrapper in the real wiring), each caught; files
  restored.

### 2027-01-01 (Stage 6 PR C; branch `stage-6-request-preferences`: item 4)
- PR #31 (items 3 and 7) was merged. The owner chose the engine's names for every request field and an optional
  budget minimum (decisions table).
- `RecommendationRequest`: all 19 engine options under their engine names, plus `importance` (criterion -> 0-10,
  a null rating refused by `@Valid`). `budgetMax` and `primaryUseCase` stay required; `preferredBudgetMin` is
  optional. The controller copies every field; `ApiFieldNames` (the translation of four old names) was removed.
- Added without a separate question, because of the rename: **unknown request fields are refused** (400, "is not a
  field of this request (see API.md)", `spring.jackson.deserialization.fail-on-unknown-properties=true`). Otherwise a
  client still sending `minMpg` would silently lose its MPG requirement. For the owner's review.
- An exclusion's `requirement` is now `"requiredMinMpg"` (it names the request field).
- Tests: `RequestPreferencesApiTest` (new; every field reaches the engine, captured from a mock; the budget minimum
  optional; a rating of 11, a null rating, an unknown criterion and an unknown field each answer 400 with the field
  named, and the engine is never called); `RecommendationControllerTest` (a required drivetrain filters, a preferred
  one keeps the same cars in another order; importance changes the order, never the cars); existing API tests moved
  to the new names. `mvn -q -B clean test`: 595 tests, 0 failures, 0 errors, 0 skipped.
- Mutation checks: 8 (three field mappings, importance mapping, null rating, unknown fields refused and named, budget
  minimum optional), each caught; files restored.
- Docs: API.md (request fields, example, the breaking change, errors), ARCHITECTURE.md (walkthrough, errors).

### 2027-01-01 (Stage 6 PR D; branch `stage-6-shopper-assessments`: item 6)
- PR #32 (item 4) was merged. The owner chose to do item 6 before item 5, and decided: demo fixtures (scores but no
  published assessment) show `null`, never a band derived from their number; a published assessment without notes
  sends an empty list.
- **Breaking:** `reliabilityScore` and `aftermarketSupport` removed from the API's `car` (both endpoints). New
  `reliability` and `aftermarket`: `{description, notes}` from the published assessment, or `null`. The band's range
  ("75-89") is not sent either. The scores stay in `Car` and still rank the cars.
- `ReliabilityBand` and `AftermarketBand` (the CURATION.md band descriptions; a test compares them word for word);
  `ShopperAssessment` (description + immutable notes); `Car` gains both, refused without the published score.
- `JdbcCarRepository` joins the two assessments `car_specs` points to and reads their notes in a fixed order: area or
  category notes in rubric order (`assessment_areas`), then "worth knowing" notes in the order written. `CarRowMapper`
  refuses a published assessment without a band (the database already prevents it). No schema change.
- `FuelEconomyUpgradeTest` now migrates to the latest version before reading through the repository (it read a V5
  database with the current query, which needs V6's `assessments.band`).
- Tests: `ShopperAssessmentTest` (wording, bands match V6, notes, the `Car` rule), `ShopperAssessmentApiTest` (words
  and notes, empty list, `null` for fixtures, no score or band anywhere in either endpoint's JSON, the hidden scores
  still rank), `ShopperAssessmentReadTest` (`_test` database: note order, empty notes, unpublished, replacement, every
  read path). `mvn -q -B clean test`: 614 tests, 0 failures, 0 errors, 0 skipped.
- Mutation checks: 11 (score exposed, dimensions swapped, empty notes as null, note grouping, rubric order,
  worth-knowing notes dropped, wrong join, wrong wording table, wording edited, words without a score, words for a
  fixture), each caught; files restored. The first run missed "empty notes as null" (`exists()` accepts null); the
  test now checks for an array.
- Not covered: the mapper's refusal of a published assessment without a band (needs the database's guards bypassed).
  The developer CLI (`Main`) and the explanation text still show "N/100"; neither reaches the API.
- For item 5: the per-criterion breakdown must leave out the reliability and aftermarket points.
- Docs: API.md (response, field table, breaking change), ARCHITECTURE.md (DTOs), SCORING.md (4.6).


### 2027-01-01 (Stage 6 PR E; branch `stage-6-response-breakdown`: item 5)
- PR #33 (item 6) was merged. Found while planning and told to the owner: since item 6, a client can still work out
  a hidden score from `matchPercentage` (give only RELIABILITY any importance, or compare two requests). Owner's
  decisions: accept and document it (A); always send the potential match and coverage, leaving "show only below 100%"
  to the frontend (B); show the USE_CASE row's numbers even when it averages in aftermarket support (C);
  explanations (which print "N/100") stay out of the API.
- Each recommendation gains `potentialMatch`, `coverage` and `breakdown` (one row per scored criterion, in Criterion
  order: importance, weight, assessment, sub-score only when ASSESSED, points and potential points). RELIABILITY and
  AFTERMARKET rows never carry a number. Numbers rounded to 1 decimal (weights 3). Additive: nothing removed.
- `RecommendationResponse.from(result, prefs)`: the importance comes from the preferences.
- Tests: `ResponseBreakdownApiTest` (rows and order, applicability, importance and default, weight 0 kept, weights
  add up to 1, coverage 100 and potential = match when complete, coverage 80 and potential + 20 with both reviewed
  scores missing, points add up, reviewed rows without numbers and no score in the JSON, a partly assessed use case).
  `mvn -q -B clean test`: 621 tests, 0 failures, 0 errors, 0 skipped.
- Mutation checks: 9 (reviewed rows with numbers, the aftermarket row alone, potential, coverage, importance, a
  partly assessed sub-score, points as best case, weight-0 rows dropped, weight as a percentage), each caught; file
  restored.
- Docs: API.md (real example for `c001`, field table, what "never sent" covers), ARCHITECTURE.md (DTOs).
- **Stage 6 complete (7 of 7).**

### 2027-01-01 (Stage 7 PR A; branch `stage-7-checklist`: the checklist, documentation)
- PR #34 (Stage 6 item 5) was merged: **Stage 6 complete**.
- The owner approved the Stage 7 checklist (9 items) and its design: login within Stage 7, normalized profiles, a
  minimal user row; a saved vehicle's configuration `ON DELETE RESTRICT`; hard delete of a user (decisions table).
- ROADMAP.md: Stage 7's outcomes name login.
- No code changes.

### 2027-01-01 (Stage 7 item 1; branch `stage-7-transactions-walkthrough`: documentation and a test class)
- PR #35 (the Stage 7 checklist) was merged. The owner asked for the walkthrough to be proven by tests and to come with
  `psql` exercises.
- ARCHITECTURE.md, new "Transactions walkthrough (Stage 7)": what a transaction guarantees; autocommit and the
  `CatalogueLoader` pattern (one connection, `RuntimeException` too, the pool's reset); errors abort the transaction,
  savepoints; isolation levels (Read Committed, Repeatable Read, Serializable) and their anomalies, `40001` means
  retry; row locks, `SELECT … FOR UPDATE` (V4 publishing), lock timeouts, deadlocks and a fixed lock order; optimistic
  vs pessimistic locking (item 4); where a transaction belongs (the use case; by hand or `@Transactional`, decided
  with item 3); eight two-window `psql` exercises on a practice `_test` database.
- `TransactionBehaviourTest` (new, 13 tests, its own `car_dealership_tx_test`): each claim marked *(test)* in the
  walkthrough, with two or three connections, including a real deadlock (`40P01`) and a one-connection Hikari pool.
  Serializable's write skew is described but not shown. No app code changed.
- Tests: `mvn -q -B clean test`: 634 tests, 0 failures, 0 errors, 0 skipped.
- Mutation checks: 7 (isolation removed twice, `FOR UPDATE` removed, no version check, no rollback to the savepoint,
  a pooled connection and a writer left in autocommit), each caught; file restored. The class passed three runs in a
  row (the deadlock test waits about a second for PostgreSQL's check).

### 2027-01-02 (Stage 7 item 2; branch `stage-7-v8-user-data`: V8, user data)
- PR #36 (item 1) was merged. The owner's V8 choices: the hash now, cascade deletes, several named profiles, no note on
  a saved vehicle (decisions table).
- V8 (`V8__user_data.sql`): `users` (UUID `public_id`, email unique ignoring case with a format check, display name,
  BCrypt-format `password_hash`, `created_at`); `preference_profiles` (name unique per user ignoring case, `version`,
  `updated_at` kept by a trigger, one column per single value with CHECKs matching `UserPreferences`);
  `profile_vehicle_types`, `profile_drivetrains`, `profile_transmissions`, `profile_secondary_use_cases`,
  `profile_importance`; `saved_vehicles` (configuration `RESTRICT`). Cascades from users and profiles. No catalogue
  table changes. Rules across rows stay in Java.
- Tests: `UserDataSchemaTest` (new, 22: every check with bad and edge values, every enum value, duplicates, foreign
  keys, the trigger, cascades, `RESTRICT`, the app role; one rolled-back transaction per test with savepoints);
  `UserDataUpgradeTest` (new: a V7 database with the 44 fixtures and an assessment keeps every row of every table);
  `DatabaseMigrationsTest` expects V1 to V8. `mvn -q -B clean test`: 657 tests, 0 failures, 0 errors, 0 skipped.
- Mutation checks: 14 (email case, email format, BCrypt check, display-name trim, profile-name case, budget minimum,
  horsepower range, a missing body style, rating 0, the trigger, two cascades, `RESTRICT`, version 0), each caught;
  migration restored.
- Found on the way: the branch was first cut before #36 was merged; it was moved onto the new master before the docs
  were written.
- Still to do after merge: back up both local databases (verified), then `DatabaseMain migrate` to V8.
- Docs: ARCHITECTURE.md ("User data (V8)", Migrations), PROGRESS.md.

### 2027-01-02 (Stage 7 item 3; branch `stage-7-user-repository`: the user-data repository)
- PR #37 (item 2) was merged; both local databases were migrated to V8 the same day (rehearsed on restored copies,
  backups verified; see item 2). The owner's item 3 choices: transactions by hand, profiles stored as
  `UserPreferences` with the core's rules on read, saving a car twice harmless (decisions table).
- New, in `repository`: `Transactions` (one connection, autocommit off, commit or roll back on anything, an
  `SQLException` becomes a `RepositoryException`); `UserRepository` (create, find by public id, find by email
  ignoring case); `ProfileRepository` (create, update with `version + 1` and the child rows replaced, find, list by
  name, delete); `SavedVehicleRepository` (save answering `SAVED` or `ALREADY_SAVED`, list oldest first, remove).
  Records `User` (no hash), `StoredProfile`, `ProfileSummary`, `SavedVehicle`, `SaveResult`. Refusals:
  `EmailAlreadyUsedException`, `ProfileNameTakenException`, `UnknownUserException`, `UnknownCarException`. Every
  method names the user and touches only their rows. No migration; no Spring; nothing wired into `AppConfig` yet
  (the service is item 5).
- Tests (36 new): `TransactionsTest` (6: commit; rollback after an SQL error, a `RuntimeException`, an `Error`;
  nothing visible before the commit; a reused connection, as in a pool, carries nothing of a failed transaction);
  `UserRepositoryTest` (5); `ProfileRepositoryTest` (17: round trips of every field and of a minimal profile,
  required and preferred apart, ratings as given, update, list, delete with child rows, names, another user's
  profile, an unknown user, a stored profile the core refuses; **a create or an update failing halfway keeps
  nothing**, shown with a test-only wrapper that makes the ratings' insert fail; a refusal later in the same
  transaction undoes the saved profile; everything as the app role); `SavedVehicleRepositoryTest` (8).
  `mvn -q -B clean test`: 693 tests, 0 failures, 0 errors, 0 skipped.
- Mutation checks: 12 (no rollback, autocommit left on, required and preferred swapped, the owner check dropped
  from update, find, delete and the saved list, old child rows kept on update, the name and email refusals not
  recognised, already-saved reported as saved, reading without the core's rules), each caught; code restored.
- Found on the way: three of the new tests first proved less than they claimed (counting rows of the whole database,
  counting child rows after the profile row was gone, and an orphan check the foreign key already guarantees);
  each now counts exactly what it means. Without the reused-connection test, a missing rollback went unnoticed,
  because closing a plain connection discards the work anyway.
- Left open: amounts with more than two decimals are rounded by the database (`DECIMAL(12, 2)`), not refused
  (for item 5's validation on save, your call); a saved car of an excluded make, or one the catalogue no longer
  offers, is item 5.
- Docs: ARCHITECTURE.md (packages, "User data (V8)": the repositories, transactions walkthrough section 7: the
  decision), PROGRESS.md.
