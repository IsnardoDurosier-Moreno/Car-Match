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
| `model` | `Car` (immutable), enums, `CarRecommendation` | No |
| `preference` | `UserPreferences` (Builder pattern), `VehicleUseCase` | No |
| `filter` | `CarFilter`: pass/fail requirements | No |
| `scoring` | `RecommendationScorer`, `ScoringWeights`: weighted scoring | No |
| `usecase` | `UseCaseScorer`: per-use-case suitability rules | No |
| `service` | `RecommendationEngine`: pipeline orchestration | No |
| `repository` | `CarRepository` interface; `InMemoryCarRepository`, `JdbcCarRepository`, `CarRowMapper` | No |
| `config` | `DatabaseConfig` (plain Java), `AppConfig` (Spring wiring) | `AppConfig` only |
| `api` | REST controller, DTOs, exception handler | Yes |

Entry points: `Main` (console demo, no Spring) and `CarDealershipApplication` (Spring Boot).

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
   on trims. See `src/main/resources/db/schema.sql`.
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

## Assumptions

- **New vs used follows the model year.** For a catalogue entry, "new" means the model year is still sold
  new: `currentYear - modelYear < 1`. The current year is passed in (not read inside the rule) so tests
  can pin it.

## Open questions

- How should electric vehicles' MPGe be compared with gasoline MPG? (Issue #12)
- Should hard filters move into SQL `WHERE` clauses for scalability? (Stage 3)
