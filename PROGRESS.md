# CarMatch Progress

## Current status

- **Stage:** 1 (Recommendation engine) complete. Next: Stage 2 (SQL and database design).
- **Branch:** `stage-1-methodology` (explanations PR #6 merged)

## Stage progress

Percent = completed checklist items / total items for that stage. Stages run in ROADMAP order.

| Stage | Focus | Progress |
|---|---|---|
| 0 | Setup | 100% |
| 1 | Recommendation engine | **100%** (10 of 10) |
| 2 | SQL and database design | 0% |
| 3 | JDBC | 0% |
| 4 | Backend architecture | 0% |
| 5 | Vehicle data import (ETL) | 0% |
| 6 | REST API (Spring Boot) | 0% |
| 7 | Users and saved data | 0% |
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

## Decisions

| Date | Decision |
|---|---|
| 2026-12-21 | Keep the existing code; study and rework it layer by layer instead of rebuilding. |
| 2026-12-21 | This repository (`Car-Dealership`) is canonical. `d:\Coding\CarMatch` is an older flattened copy with unresolved merge-conflict markers in 22 files; left untouched for now. |
| 2026-12-21 | Database remains PostgreSQL. |
| 2026-12-25 | MPG ranking: keep "one job per field" (API `minMpg` = required only). Tesla rank jump is a data problem (issue #12). |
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
- [ ] 8. New/used decided by hardcoded `year >= 2024` in `Car.isNewModelYear`; unclear whether `Car` is a catalogue entry or an inventory listing.

### Database
- [ ] 9. `schema.sql` not rerunnable (`CREATE INDEX` without `IF NOT EXISTS`); `trims` lacks `UNIQUE(model_year_id, trim_name)`, so re-seeding duplicates cars.
- [ ] 10. `CHECK (year <= 2026)` rejects 2027 model years.
- [ ] 11. Enum columns (`body_style`, `drivetrain`, `transmission`) are free text; bad values throw `IllegalArgumentException` from `CarRowMapper`.
- [ ] 12. Towing uses `cargo_capacity_lbs`; Tesla "mpg" is MPGe (mixed units).
- [ ] 13. Two data sources (44 cars in `CarSeedData`, 10 in `seed_cars.sql`) with different ID formats; JDBC `findById("c001")` causes `NumberFormatException` (HTTP 500).

### API, config, tests
- [ ] 14. `budgetMin > budgetMax` not validated; builder `IllegalStateException` returns 500 instead of 400.
- [ ] 15. `AppConfig` duplicates `DatabaseConfig`; its Hikari pool is not a Spring bean and is never closed.
- [ ] 16. Scorer tests only check relative ordering; `UseCaseScorer` untested; JDBC test requires Docker.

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
