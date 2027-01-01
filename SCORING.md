# CarMatch Scoring Methodology

How a car's **match percentage** is calculated, precisely enough to recompute it by hand.
Every formula and constant here is taken from the code; section 11 maps each one to its class and test.
If this document and the code disagree, treat it as a bug in one of them.

## How we score your matches (summary)

1. Cars that break any of your hard requirements (too expensive, wrong body style, too few seats, and so on)
   are removed before anything is scored. A great car you can't use never shows up.
2. Each remaining car is scored from 0 to 100 on up to seven criteria: budget fit, fuel economy, performance,
   drivetrain/transmission, fit for your use case, reliability, and aftermarket support.
3. You rate how much each criterion matters (0–10). Those ratings become weights that add up to 100%, so only
   their relative size matters. A criterion that can't tell cars apart for you is left out.
4. The match percentage is the weighted average of the criterion scores. Cars are listed from highest to lowest.
5. Each match comes with its biggest strengths and drawbacks, chosen from the same numbers.
6. Reliability and aftermarket support come from human-reviewed assessments, which may not exist yet for a car. A
   missing assessment is missing information, not a low score: it keeps its weight, adds no points to the
   **demonstrated match**, and can never lift a car above one with a known score. The result then also shows the
   **potential match** (the best case, not a prediction) and how much of your priorities is assessed.

---

## 1. Pipeline

```
UserPreferences
      │
CarRepository ──► ExcludedMakesCarRepository ──► CarFilter ──► RecommendationScorer ──► sort ──► RecommendationExplainer
(InMemory | JDBC)  (dealership policy)            (requirements)  (ScoreBreakdown)        + rank   (strengths/drawbacks)
```

`RecommendationEngine.recommend` runs this. Output: a list of `CarRecommendation` (car, rank,
`ScoreBreakdown`, `Explanation`), highest match percentage first.

**One price rule.** Everywhere a price is needed, it is `Car.getEffectivePrice(currentYear)`: the MSRP if the car
is new, otherwise its used market value. A car is new when `currentYear - modelYear < 1` (this year's model or
later). Filter, scorer, and explainer all use the same `currentYear`.

## 2. Requirements (pass/fail)

A car is scored only if it passes **every** rule below. Requirements never affect the score of a car that passes.

| Rule | Passes when | Unset means |
|---|---|---|
| Dealership policy | make is not in `DealershipPolicy.EXCLUDED_MAKES` (`Tesla`), case-insensitive | always applies |
| `budgetMax` (mandatory) | effective price ≤ `budgetMax` | — (must be set) |
| `requiredBudgetMin` | effective price ≥ `requiredBudgetMin` | no minimum |
| `vehicleTypes` | body style is in the set | any body style |
| `minPassengers` | seating capacity ≥ `minPassengers` | default 2 |
| `condition` | `NEW`: car is new; `USED`: car is not new; `EITHER`: always | default `EITHER` |
| `requiredDrivetrains` | drivetrain is in the set | any drivetrain |
| `requiredTransmissions` | transmission is in the set | any transmission |
| `requiredMinMpg` | MPG average ≥ value; unknown MPG fails (reported as an exclusion, below) | no minimum |
| `requiredMinHorsepower` / `requiredMaxHorsepower` | horsepower within the bound(s) | no bound |

`primaryUseCase` must also be set (it is scored, not filtered). The MPG average = `(city + highway) / 2`, integer
division (`Car.getMpgAverage()`, the API's `mpgAverage`; explanations say "N mpg (average of city and highway
ratings)"). It is not EPA's official combined figure, which the API shows separately as `mpgCombined` when a source
record is selected. "Combined" always means that official figure; scoring and the filter use only the average.

**Unknown MPG (V5).** A car may have no verified gasoline MPG: a BEV or PHEV (MPGe is never compared with MPG, and a
PHEV's gasoline-mode MPG is never used), or no source record. Its MPG is missing, never 0, and no arithmetic is done
on it. With `requiredMinMpg` set, such a car fails the requirement; if it meets every other requirement it is listed
in the response's `exclusions` with reason `FUEL_ECONOMY_NOT_VERIFIED` and the message "Excluded: You require at
least N MPG, but this vehicle's verified gasoline MPG is unavailable." Without `requiredMinMpg` it is still
recommended, with fuel economy not assessed (Option A, section 4.2).

Several things can be both a requirement and a preference ("at least 20 mpg, ideally 30"):
`requiredMinMpg = 20`, `preferredMinMpg = 30`. The `required*` field filters; the `preferred*` field scores.

## 3. Importance ratings and weights

### 3.1 Ratings
The user may rate each of the 7 criteria from 0 (don't care) to 10. Unrated criteria use these defaults
(`ScoringWeights.DEFAULT_IMPORTANCE`, the original fixed weights × 40):

| Criterion | Default rating | Default weight (all 7 applicable) |
|---|---|---|
| BUDGET | 8 | 0.20 |
| FUEL_ECONOMY | 6 | 0.15 |
| PERFORMANCE | 6 | 0.15 |
| DRIVETRAIN_TRANSMISSION | 4 | 0.10 |
| USE_CASE | 10 | 0.25 |
| RELIABILITY | 4 | 0.10 |
| AFTERMARKET | 2 | 0.05 |
| **Total** | **40** | **1.00** |

### 3.2 Applicability: which criteria count for this user
A criterion is scored only if it can tell cars apart for this user (`RecommendationScorer.applicableCriteria`):

| Criterion | Applicable when |
|---|---|
| DRIVETRAIN_TRANSMISSION | the user set `preferredDrivetrains` or `preferredTransmissions` |
| PERFORMANCE | the user **explicitly** rated it above 0, or set `preferredMinHorsepower` / `preferredMaxHorsepower` |
| all others | always |

Without this rule, a user with no drivetrain preference would give every car the same drivetrain score, which only
pulls every match toward that constant. Note that PERFORMANCE's default rating (6) is used only when a horsepower
range makes it applicable; a user who never mentions power is not scored on it.

### 3.3 Weights
```
weight(c) = rating(c) / Σ rating(a)   for applicable criteria a
weight(c) = 0                          for non-applicable criteria
```
Weights of the applicable criteria sum to 1, so the final score stays on 0–100 and only relative ratings matter
(rating everything 10 equals rating everything 5). A rating of 0 on an applicable criterion gives it weight 0.

Unrated criteria use the default ratings; an **explicit rating, including 0, is never replaced by a default**.
If every applicable criterion is explicitly rated 0, nothing matters to the user and no match can be calculated:
`UserPreferences.build()` rejects the preferences with a validation error (and `ScoringWeights` refuses them too).
Until Stage 5 this case quietly fell back to the default ratings, which overrode the user's zeros.

Weights depend only on the user. **Every car is scored with the same weights**, including a car missing a
human-reviewed score (section 6.1).

## 4. The seven criteria (sub-scores, each 0–100)

All sub-scores are clamped to [0, 100]. `price` means the effective price (section 1).

### 4.1 BUDGET: `scoreBudgetFit`
Uses the preferred range [`preferredBudgetMin`, `budgetMax`].

| Case | Sub-score |
|---|---|
| price > `budgetMax` | 0 (unreachable after filtering; kept so the scorer is safe on its own) |
| no `preferredBudgetMin`, or price ≥ it | 100 |
| price < `preferredBudgetMin` | 100 × price / `preferredBudgetMin` |

Example: preferred minimum $20,000, price $15,000 → 75.

### 4.2 FUEL_ECONOMY: `scoreFuelEconomy`
| Case | Sub-score |
|---|---|
| no `preferredMinMpg` | (mpg − 15) / (60 − 15) × 100 |
| mpg ≥ `preferredMinMpg` | 70 + 2 × (mpg − preferred) |
| mpg < `preferredMinMpg` | 70 × mpg / preferred |

Example: preferred 30. At 30 mpg → 70; at 35 → 80; at 29 → 67.7. A car that meets the preference always beats
one that misses it.

**Not assessed (Option A, owner 2026-12-28).** Without verified gasoline MPG, FUEL_ECONOMY is not assessed: it keeps
the same weight as for every other car, adds no demonstrated points (never a 0), counts 100 in the potential match,
and lowers coverage (section 6.1). The explanation says why, in the owner's words (2026-12-29):

| Car | Note |
|---|---|
| powertrain not verified (no source record) | Fuel efficiency has not been assessed because the vehicle's powertrain has not been verified. |
| BEV or PHEV | Fuel efficiency has not been assessed under the current matching model. Electric efficiency is recorded separately and is not compared directly with gasoline MPG. |
| gasoline or conventional hybrid without MPG | Fuel efficiency has not been assessed because verified gasoline MPG is unavailable. |

When the MPG in use comes from a PRELIMINARY model year, the notes add: "These are preliminary EPA figures and may be
revised."

### 4.3 PERFORMANCE: `scorePerformance` (only if applicable)
| Case | Sub-score |
|---|---|
| no preferred range (user rated it) | (hp − 100) / (500 − 100) × 100 |
| inside the range (min and/or max) | 100 |
| below `preferredMinHorsepower` | 100 × hp / min |
| above `preferredMaxHorsepower` | 100 − (hp − max) / max × 100 |

Example: preferred minimum 200 hp, car 150 hp → 75.

### 4.4 DRIVETRAIN_TRANSMISSION: `scoreDrivetrainTransmission` (only if applicable)
Each stated preference is one factor: 100 if the car matches, 30 if not. The sub-score is the average of the
factors present. Example: prefers AWD and CVT, car is FWD with CVT → (30 + 100) / 2 = 65.

### 4.5 USE_CASE: `UseCaseScorer.scoreForAllUseCases`
```
use case score = (score(primary) × 1 + Σ score(secondary) × 0.5) / (1 + 0.5 × number of secondaries)
```
Each use case's own score is the plain average of its components (section 5).

### 4.6 RELIABILITY
The car's `reliabilityScore` (1–100), unchanged. Reliability counts **only** here, not inside any use-case score.
The score ranks cars but never leaves the engine: the API shows the band description and notes instead (API.md).
If the car has no approved score (NULL), RELIABILITY is **not assessed**: it keeps its weight, has no sub-score,
adds no demonstrated points, and could add up to 100 × weight (section 6.1).

How the reliability and aftermarket scores themselves are reached (area scores, harmonic mean, capped average) is
CURATION.md's rubric version 1 (2026-12-30). Under it the scores have decimals, and since V6 the catalogue stores them
unrounded (`NUMERIC`); the formulas here use them as they are and are otherwise unchanged. Explanation text shows a
whole score as it is and any other to one decimal place.

### 4.7 AFTERMARKET: `scoreAftermarket`
The car's `aftermarketSupport` (1–100). If the primary use case is PROJECT, RACE, or SHOW_CAR it is multiplied by
1.15 (capped at 100). When not assessed it is handled like RELIABILITY (best case 100).

## 5. Use-case scores

Each use case averages its components equally. "Scaled a→b" means `(value − a) / (b − a) × 100`, clamped to 0–100.
A "match/else" component scores the first number if the car is in the listed set, otherwise the second.

| Use case | Components |
|---|---|
| DAILY_DRIVING | MPG average scaled 20→50; body SEDAN/HATCHBACK/CROSSOVER 70, else 40 |
| PROJECT | aftermarket support; RWD 85, else 50; body COUPE/CONVERTIBLE/HATCHBACK 75, else 40 |
| RACE | horsepower scaled 200→600; body COUPE/CONVERTIBLE 80, else 40; transmission MANUAL/DCT 90, else 50 |
| TRACK | horsepower scaled 250→550; RWD 90, else 70; transmission MANUAL/DCT 85, else 50 |
| SHOW_CAR | aftermarket support; body COUPE/CONVERTIBLE 85, else 40; discontinued make 75, else 55 |
| TOWING | cargo capacity scaled 3,000→12,000 lbs; body TRUCK/SUV 90, else 40; drivetrain 4WD/AWD 85, else 45 |
| STORAGE | 100 − used market value scaled $3,000→$30,000; constant 60 |
| HAULING | cargo capacity scaled 2,000→8,000 lbs; seats scaled 5→15; body VAN/MINIVAN/TRUCK/SUV 85, else 40 |

If a car's aftermarket support is not assessed, PROJECT and SHOW_CAR have two values: the **demonstrated** score
counts only the known components, each still worth a third (the missing one adds nothing), and the **potential**
score counts the missing one at 100. Example: a RWD coupe for PROJECT scores (85 + 75) / 3 = 53.3 demonstrated and
(100 + 85 + 75) / 3 = 86.7 potential. USE_CASE is then **partly assessed** in the breakdown. DAILY_DRIVING works
the same way when MPG is unknown (V5): a sedan scores 70 / 2 = 35 demonstrated and (100 + 70) / 2 = 85 potential.

The explanation names what is missing (owner's wording, 2026-12-29). When daily driving lacks verified MPG, whether
it is the primary or a secondary use case: "Fit for daily driving is only partly assessed because fuel efficiency has
not been assessed." When aftermarket support is missing too (PROJECT or SHOW_CAR is also a use case): "Fit for daily
driving is only partly assessed because aftermarket support and fuel efficiency have not been assessed." When only
aftermarket support is missing, the sentence is unchanged: "Fit for project is only partly assessed: aftermarket
support is not assessed yet, so only the known parts add points" (with the primary use case's name). The wording
never changes a score.

Because "match" values are below 100, most use cases have a ceiling. For example, DAILY_DRIVING tops out at
(100 + 70) / 2 = 85.

## 6. Final score, rounding, ranking

```
match % = Σ subScore(c) × weight(c)   over applicable criteria
```
Each term is the criterion's **contribution**; `ScoreBreakdown` keeps every sub-score, weight, and contribution at
full precision. Only the total is rounded: to 1 decimal place, half-up (`BigDecimal`, `RoundingMode.HALF_UP`).

Cars are sorted by the rounded match percentage, highest first, and ranked 1, 2, 3… The sort is stable, so cars with
equal percentages keep the order the repository returned them in.

### 6.1 Missing assessments: demonstrated match, potential match, coverage

Each criterion in the breakdown is **assessed**, **partly assessed** (a use case with an unassessed part), or **not
assessed**, and has a demonstrated and a potential sub-score (equal when assessed; 0 points demonstrated and 100
potential when not assessed, which is a range, not a score of 0; `CriterionScore.subScore()` refuses to return a
number for it).

```
demonstrated match = Σ demonstrated(c) × weight(c)     ← the match %, used for ranking
potential match    = Σ potential(c) × weight(c)        ← best case if every missing assessment were 100
coverage           = 100 − (potential − demonstrated)  ← share of the user's weighted priorities that is assessed
```

Worked example (checked by `UnassessedScoresTest`): reliability rated 10, budget and fuel economy 5, the rest 0, so
the weights are 0.50 / 0.25 / 0.25.

| | Reliability | Budget | Fuel economy | Demonstrated | Potential | Coverage |
|---|---|---|---|---|---|---|
| Vehicle A | 95 | 80 | 80 | **87.5%** | 87.5% | 100% |
| Vehicle B | not assessed | 90 | 90 | **45.0%** | 95.0% | 50% |

A ranks first. (Re-weighting B around the gap, as before Stage 5, gave B 90% and ranked it first: it assumed the
missing reliability equalled B's other scores.) Properties:

- A missing assessment can never raise a car's rank: any known score adds points that the missing one does not.
- When every car is missing the same criterion (the real catalogue starts that way), every car loses the same
  weight, so the **order is the same** as ranking on the known criteria; only the displayed numbers are lower.
- A criterion the user rated 0 changes nothing whether or not it is assessed, so it does not lower coverage.
- The potential match is shown only when coverage is below 100%.

## 7. Worked examples

### 7.1 Default ratings: the `Main` demo
User: `preferredBudgetMin` $20,000, `budgetMax` $40,000, preferred drivetrains FWD/AWD, primary use case
DAILY_DRIVING, no importance ratings. Car: 2024 Honda Civic in 2026 (used), $22,000 used value, 37 mpg average,
sedan, FWD, reliability 88, aftermarket 72.

**Applicable:** all except PERFORMANCE (not rated, no horsepower range). Rating total = 8 + 6 + 4 + 10 + 4 + 2 = 34.

| Criterion | Sub-score | Weight | Contribution |
|---|---|---|---|
| BUDGET | $22,000 is in [$20,000, $40,000] → 100 | 8/34 = 0.235 | 23.53 |
| FUEL_ECONOMY | no preference: (37 − 15) / 45 × 100 = 48.89 | 6/34 = 0.176 | 8.63 |
| DRIVETRAIN_TRANSMISSION | FWD is preferred → 100 | 4/34 = 0.118 | 11.76 |
| USE_CASE | DAILY_DRIVING: avg((37 − 20) / 30 × 100 = 56.67, sedan 70) = 63.33 | 10/34 = 0.294 | 18.63 |
| RELIABILITY | 88 | 4/34 = 0.118 | 10.35 |
| AFTERMARKET | 72 (no boost for daily driving) | 2/34 = 0.059 | 4.24 |
| **Total** | | **1.000** | **77.14 → 77.1%** |

Explanation (section 8): strengths are budget (23.5 points), drivetrain (11.8), and reliability (10.4); use case
(63.3) and aftermarket (72) are "fine". The one drawback is fuel economy (48.9; points lost (100 − 48.9) × 0.176 = 9.0).
This matches the `Main` output.

### 7.2 Custom ratings: checked by a unit test
`ScoreBreakdownTest.exactBreakdownForAKnownCar`: same Civic (37 mpg), budget $20,000–$30,000, DAILY_DRIVING,
ratings budget 5, fuel 5, reliability 10, everything else 0.

- PERFORMANCE rated 0 with no range and DRIVETRAIN_TRANSMISSION with no preference → not applicable.
- Applicable rating total = 5 + 5 + 0 (use case) + 10 + 0 (aftermarket) = 20.
- Budget 100 × 5/20 = 25.00; fuel 48.89 × 5/20 = 12.22; reliability 88 × 10/20 = 44.00; use case and aftermarket
  have weight 0 and contribute 0.
- Total = 81.22 → **81.2%**.

## 8. Explanations

`RecommendationExplainer` reads the `ScoreBreakdown`; it never changes a score.

- Only criteria with weight > 0 are mentioned.
- Only **assessed** criteria can be strengths or drawbacks. A criterion that is not (fully) assessed has no
  sub-score; it gets a note instead, e.g. "Reliability not yet assessed. This is missing information, not a low
  score: it adds no points to the demonstrated match (you rated it 10/10)".
- When coverage is below 100%, the first note states the demonstrated match, the potential match ("a possibility,
  not a prediction"), and the coverage.
- **Strength:** sub-score ≥ 80. Up to 3, ordered by contribution (points earned), highest first.
- **Drawback:** sub-score < 60. Up to 2, ordered by points lost = (100 − sub-score) × weight, highest first.
  A weak score on something the user barely cares about ranks low.
- 60–79 is "fine" and not mentioned.
- Each sentence uses the car's real figures and the user's preferences, e.g. "Priced at $22,000, inside your
  $20,000-$40,000 range". A value slightly outside a preferred range that still scores ≥ 80 is worded
  "just under/over" instead of as a complaint.
- Cars are explained against the user's preferences, not compared with each other.

## 9. Assumptions

- **A car is a catalogue entry** (one trim of one model year), not a specific vehicle, so "new" means the model year
  is still sold new and prices are typical prices. See ARCHITECTURE.md, design note 11.
- **Reliability, aftermarket support, and used market value are placeholder seed data** in the fixed test data
  (`db/cars.csv`). Real catalogue scores come only from approved assessments ([CURATION.md](CURATION.md)); until a
  car is assessed it has no score and the criterion is left out of its match.
- **Cargo capacity stands in for towing capacity** in TOWING (there is no towing field).

## 10. Known limitations (candidates for Stage 9)

1. **Partial double counting (issue #5, option B not done).** MPG, horsepower, and aftermarket support appear both
   as their own criteria and inside some use-case scores (DAILY_DRIVING; RACE/TRACK; PROJECT/SHOW_CAR). Reliability
   was fixed. Removing the rest needs per-use-case default ratings.
2. **Hand-picked constants.** Non-match fallbacks (body 40, drivetrain 45, transmission 50, preference mismatch 30),
   use-case match values (70–90), the 70 base for meeting a preferred MPG, +2 per extra mpg, the ×1.15 aftermarket
   boost, and the scale ranges (MPG 15→60, hp 100→500, …) are judgement calls with no data behind them.
3. **Use-case ceilings.** Match values below 100 cap most use-case scores (DAILY_DRIVING at 85), which compresses that
   criterion.
4. **STORAGE averages in a constant 60** and uses the used market value directly rather than the effective price.
5. ~~**A primary use case repeated in the secondary set** is counted again at half weight.~~ Fixed in Stage 4:
   `UserPreferences` removes the primary use case from the secondary set.
6. **Thresholds for explanations (80 / 60) and limits (3 / 2)** are not tuned against real users.
7. **Not exposed by the API yet.** Importance ratings, breakdowns, and explanations are available in Java and `Main`
   only; the REST API is updated in Stage 6.

## 11. Where it lives in the code

| Topic | Code | Tests |
|---|---|---|
| Pipeline | `service/RecommendationEngine` | `RecommendationEngineTest` |
| Price rule, new vs used | `model/Car.getEffectivePrice`, `isNewModelYear` | `CarTest`, `CarFilterTest` |
| Dealership policy | `policy/DealershipPolicy`, `repository/ExcludedMakesCarRepository` | `ExcludedMakesCarRepositoryTest` |
| Requirements | `filter/CarFilter` | `CarFilterTest` |
| Ratings, applicability, weights | `scoring/ScoringWeights`, `RecommendationScorer.applicableCriteria` | `ScoringWeightsTest`, `RecommendationScorerTest` |
| Criterion sub-scores | `scoring/RecommendationScorer` | `RecommendationScorerTest` |
| Use-case scores | `usecase/UseCaseScorer` | `UseCaseScorerTest` (exact values for all 8) |
| Breakdown, rounding | `scoring/ScoreBreakdown`, `CriterionScore` | `ScoreBreakdownTest` |
| Explanations | `explanation/RecommendationExplainer` | `RecommendationExplainerTest` |
