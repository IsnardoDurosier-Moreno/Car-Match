# CarMatch REST API

The HTTP interface to the recommendation engine (Spring Boot; how it is built: ARCHITECTURE.md, "Spring layer
walkthrough"). JSON in and out. There is no authentication yet (Stage 7).

```bash
mvn spring-boot:run
```

It listens on `http://localhost:8080`. By default it uses the in-memory demo fixtures; `REPOSITORY_TYPE=jdbc` reads
PostgreSQL (`car_dealership_demo` unless `DB_URL` names another database; see README, "JDBC Mode"). In JDBC mode it
refuses to start if `DB_PASSWORD` isn't set (there is no default password), if the database schema isn't at the
latest migration, or if its catalogue kind isn't set.

| Method and path | Does | Success | Other statuses |
|---|---|---|---|
| `POST /api/recommendations` | Ranks the cars that meet the requirements | 200 | 400, 415, 503, 500 |
| `GET /api/cars/{id}` | One car by its public id (e.g. `c001`) | 200 | 404, 503, 500 |

Cars from excluded makes (dealership policy) never appear in either endpoint: `GET` answers 404 for them.

## POST /api/recommendations

Example request:

```json
{
  "budgetMax": 40000,
  "preferredBudgetMin": 20000,
  "vehicleTypes": ["SEDAN", "SUV"],
  "requiredMinMpg": 25,
  "minPassengers": 4,
  "condition": "EITHER",
  "preferredDrivetrains": ["FWD", "AWD"],
  "primaryUseCase": "DAILY_DRIVING",
  "importance": {"FUEL_ECONOMY": 9, "PERFORMANCE": 3}
}
```

### Request fields

The names are the engine's own, so each says what kind of field it is:
- **Requirements** (`required…`, `budgetMax`, `vehicleTypes`, `minPassengers`, `condition`) are pass/fail: a car that
  fails one is left out.
- **Preferences** (`preferred…`, the use cases) only change the ranking.
- A criterion can have both, e.g. `"requiredMinMpg": 20, "preferredMinMpg": 30` = "at least 20, ideally 30".

| Field | Type | Required | Default | Meaning and rules |
|---|---|---|---|---|
| `budgetMax` | number | **yes** | | Highest price, a requirement; greater than 0. A car's price is its MSRP for the current model year, otherwise its used market value. |
| `requiredBudgetMin` | number | no | | Lowest price, a requirement; at least 0, at most `budgetMax`. |
| `preferredBudgetMin` | number | no | | Preferred lowest price (scored); at least 0, at most `budgetMax`. |
| `vehicleTypes` | array of `SEDAN`, `HATCHBACK`, `COUPE`, `CONVERTIBLE`, `WAGON`, `SUV`, `CROSSOVER`, `TRUCK`, `VAN`, `MINIVAN` | no | any | Required body styles. |
| `minPassengers` | integer | no | 2 | Required seats; at least 1. |
| `condition` | `NEW`, `USED`, `EITHER` | no | `EITHER` | New means the current model year. |
| `requiredDrivetrains` | array of `FWD`, `RWD`, `AWD`, `FOUR_WD` | no | any | Required drivetrains. |
| `preferredDrivetrains` | same values | no | | Preferred drivetrains (scored). |
| `requiredTransmissions` | array of `MANUAL`, `AUTOMATIC`, `CVT`, `DCT` | no | any | Required transmissions. |
| `preferredTransmissions` | same values | no | | Preferred transmissions (scored). |
| `requiredMinMpg` | integer | no | | Required minimum MPG (city/highway average); greater than 0. A car without verified gasoline MPG is excluded and listed in `exclusions`. |
| `preferredMinMpg` | integer | no | | Preferred minimum MPG (scored); greater than 0. |
| `requiredMinHorsepower`, `requiredMaxHorsepower` | integer | no | | Required horsepower range; each greater than 0, min at most max. |
| `preferredMinHorsepower`, `preferredMaxHorsepower` | integer | no | | Preferred horsepower range (scored); each greater than 0, min at most max. |
| `primaryUseCase` | `DAILY_DRIVING`, `PROJECT`, `RACE`, `TRACK`, `SHOW_CAR`, `TOWING`, `STORAGE`, `HAULING` | **yes** | | What the car is mainly for; sets the use-case score. |
| `secondaryUseCases` | array of the same values | no | | Also scored; the primary use case is removed from this list if repeated. |
| `importance` | object: criterion -> integer 0-10 | no | every criterion at its default | How much each criterion counts; 0 = don't care. Criteria: `BUDGET`, `FUEL_ECONOMY`, `PERFORMANCE`, `DRIVETRAIN_TRANSMISSION`, `USE_CASE`, `RELIABILITY`, `AFTERMARKET`. A criterion left out keeps its default weight; rating every criterion 0 is refused. |

Arrays must not contain `null`, and a rating must not be `null`. **An unknown field is refused** (400, "is not a field
of this request"), never ignored, so a misspelt or old name can't silently drop a requirement.

> **Breaking change (Stage 6 item 4, 2027-01-01).** Four fields were renamed to the engine's names: `budgetMin` ->
> `preferredBudgetMin` (and it is no longer required), `minHorsepower` -> `requiredMinHorsepower`, `maxHorsepower` ->
> `requiredMaxHorsepower`, `minMpg` -> `requiredMinMpg`. An exclusion's `requirement` is now `"requiredMinMpg"`. The
> old names are refused as unknown fields.

### Response

Response (abridged). The car is demo fixture `c001`, for `{"budgetMax": 40000, "primaryUseCase": "DAILY_DRIVING"}`
on the in-memory demo data. Its MPG is fixture data, so it has an average but no official combined value. Its
reliability and aftermarket rows say `ASSESSED` because the fixture has made-up scores that the engine ranks with,
while its `reliability` and `aftermarket` are `null` because no assessment was published. The exclusion is
illustrative: the demo fixtures produce no exclusions, since the only fixture without MPG (the Tesla) is hidden by
dealership policy.

```json
{
  "recommendations": [
    {
      "rank": 2,
      "matchPercentage": 74.1,
      "potentialMatch": 74.1,
      "coverage": 100.0,
      "breakdown": [
        {"criterion": "BUDGET", "importance": 8, "weight": 0.267, "assessment": "ASSESSED",
         "subScore": 100.0, "points": 26.7, "potentialPoints": 26.7},
        {"criterion": "FUEL_ECONOMY", "importance": 6, "weight": 0.2, "assessment": "ASSESSED",
         "subScore": 48.9, "points": 9.8, "potentialPoints": 9.8},
        {"criterion": "USE_CASE", "importance": 10, "weight": 0.333, "assessment": "ASSESSED",
         "subScore": 63.3, "points": 21.1, "potentialPoints": 21.1},
        {"criterion": "RELIABILITY", "importance": 4, "weight": 0.133, "assessment": "ASSESSED",
         "subScore": null, "points": null, "potentialPoints": null},
        {"criterion": "AFTERMARKET", "importance": 2, "weight": 0.067, "assessment": "ASSESSED",
         "subScore": null, "points": null, "potentialPoints": null}
      ],
      "car": {
        "id": "c001", "make": "Honda", "model": "Civic", "year": 2024, "bodyStyle": "SEDAN",
        "msrp": 24500, "usedMarketValue": 22000, "horsepower": 158,
        "mpgAverage": 37,
        "mpgCombined": null,
        "mpgSource": "FIXTURE",
        "powertrain": null,
        "fuelEconomySource": null,
        "drivetrain": "FWD", "engineCylinders": 4, "transmission": "CVT",
        "reliability": null,
        "aftermarket": null
      }
    }
  ],
  "exclusions": [
    {
      "carId": "c099", "make": "Example", "model": "Unverified", "year": 2024, "trim": "Base",
      "requirement": "requiredMinMpg", "reason": "FUEL_ECONOMY_NOT_VERIFIED",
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

A car with no reliability or aftermarket score at all shows those rows as `NOT_ASSESSED`; with the default weights
above they weigh 20%, so its `coverage` is 80.0 and its `potentialMatch` is its `matchPercentage` + 20.

Here city 30 and highway 38 average to 34, while EPA's official combined figure is 33: the two are different
numbers and are never interchangeable.

A car with published assessments (made-up notes) shows their words instead of `null`:

```json
"reliability": {
  "description": "minor recurring issues with well-understood, inexpensive fixes",
  "notes": ["The water pump can fail early; check it has been replaced.", "Rust on the rear arches is reported."]
},
"aftermarket": {
  "description": "solid choice in some categories; parts and help findable with effort",
  "notes": []
}
```

> **What "never sent" covers.** No field carries either number, and the breakdown's reliability and aftermarket
> rows have none. The numbers still shape the match, though, and the client chooses the weights: a request that
> gives only RELIABILITY any importance gets the reliability score back as `matchPercentage`, and comparing two
> requests gives it away too. The owner accepted this (2027-01-01): shoppers are never shown the number, but the
> API does not make it impossible to work out.

> **Breaking change (Stage 6 item 6, 2027-01-01).** `reliabilityScore` and `aftermarketSupport` were removed. The
> numbers still rank the cars, but the API never sends them (owner decision: shoppers never see the number, hidden in
> the API itself, not only in a frontend). Use `reliability` and `aftermarket` instead.

| Field | Meaning |
|---|---|
| `mpgAverage` | The calculated average of the city and highway MPG ratings, `(city + highway) / 2` in whole numbers. This is what scoring, `requiredMinMpg` and `preferredMinMpg` use, and what explanations call "N mpg (average of city and highway ratings)". `null` when gasoline MPG is not assessed (never 0). |
| `mpgCombined` | EPA's **official combined MPG**, from the selected source record. **Nullable, and not the calculated average.** `null` for a car without approved source provenance, which includes **every demo fixture car**, and always `null` for a BEV or PHEV (a PHEV's gasoline-mode combined figure is a separate measurement, never this field). Shown only, never used for scoring. |
| `mpgSource` | `SOURCE_RECORD` (copied from an approved record), `FIXTURE` (made-up demo or test data), or `null` (no MPG). |
| `powertrain` | `GASOLINE`, `CONVENTIONAL_HYBRID`, `BEV` or `PHEV` from the selected source record; `null` = not verified. |
| `fuelEconomySource` | Where the figures come from: source kind, value kind (`AS_PUBLISHED`, or `ORIGINAL_STICKER` for EPA Trends), the model year's status (`FINAL`, `PRELIMINARY`, `NOT_STATED`), the source's stated date, retrieval time and archive snapshot time. `null` without a source record. |
| `reliability`, `aftermarket` | What the published assessment says, in words: `description` is the description of the band the reviewer chose (CURATION.md, rubric version 1); `notes` are the reviewer's one-line notes worth mentioning, in a fixed order (areas or categories in rubric order, then "worth knowing" body, rust or paint notes), and an **empty list** when there are none. `null` when the car has no published assessment, which includes **every demo fixture car**: their scores are made up, and no reviewer chose a band for them. Neither the score nor the band's range is ever sent. |
| `matchPercentage` | The **demonstrated** match, 0-100, 1 decimal: the points the evidence shows. Ranking uses it. A criterion that is not assessed adds nothing (missing information, never a 0). |
| `potentialMatch` | The best case if every missing assessment turned out as favourable as possible. A possibility, not a prediction. Always sent; equal to `matchPercentage` when `coverage` is 100. |
| `coverage` | The share of the user's weighted priorities that is assessed, 0-100: `100 - (potentialMatch - matchPercentage)`. Always sent; a frontend may show the potential and coverage only below 100. |
| `breakdown` | One row per criterion scored for this user, in the order BUDGET, FUEL_ECONOMY, PERFORMANCE, DRIVETRAIN_TRANSMISSION, USE_CASE, RELIABILITY, AFTERMARKET. A criterion that can't tell cars apart for this user is left out (DRIVETRAIN_TRANSMISSION without a preferred drivetrain or transmission; PERFORMANCE unless rated above 0 or with a preferred horsepower range); one rated 0 stays, with weight 0. |
| `breakdown[].importance` | The 0-10 rating the criterion was scored with: the user's, or the default (BUDGET 8, FUEL_ECONOMY 6, PERFORMANCE 6, DRIVETRAIN_TRANSMISSION 4, USE_CASE 10, RELIABILITY 4, AFTERMARKET 2). |
| `breakdown[].weight` | Its share of the match, 0-1, 3 decimals; the weights add up to 1. |
| `breakdown[].assessment` | `ASSESSED`, `PARTLY_ASSESSED` (a use case with a component not assessed yet) or `NOT_ASSESSED`. |
| `breakdown[].subScore` | 0-100, 1 decimal, only when `ASSESSED`; otherwise `null`, never 0. |
| `breakdown[].points`, `potentialPoints` | What the evidence demonstrates (sub-score x weight) and the most the criterion could add once fully assessed, 1 decimal. Because of rounding, the rows can differ from `matchPercentage` by a few tenths. |
| RELIABILITY and AFTERMARKET rows | Never carry a number: `subScore`, `points` and `potentialPoints` are always `null`, because the sub-score would be the hidden score. Whether they are assessed is shown; what they say is in the car's `reliability` and `aftermarket`. |
| `exclusions` | Cars left out for a stated reason, today only `FUEL_ECONOMY_NOT_VERIFIED`: `requiredMinMpg` is set and the car meets every other requirement, but its verified gasoline MPG is unavailable. Cars hidden by dealership policy are never listed. |

> **Breaking change (V5, PR A).** `mpgCombined` used to be a whole number holding the calculated city/highway
> average. That value is now `mpgAverage`. `mpgCombined` now means EPA's official combined MPG and may be `null`;
> for the demo fixtures it is always `null`. A client that read `mpgCombined` as the average must switch to
> `mpgAverage`, and must handle `null` in both fields.


## GET /api/cars/{id}

Returns one `car` object as above, with the same fields. An unknown id, a malformed one, or a car hidden by
dealership policy answers **404 with an empty body**.

## Errors

Every 4xx and 5xx body except 404 from `GET /api/cars/{id}` has the same shape:

```json
{"status": 400, "error": "Invalid preferences", "message": "The request has 1 problem.",
 "violations": [{"field": "preferredBudgetMin", "message": "must be at most budgetMax (30000)"}]}
```

`violations` is present only when there are some. Every problem in a request is reported at once.

| Status | `error` | When |
|---|---|---|
| 400 | `Invalid request` | A required field is missing (`budgetMax`, `primaryUseCase`), a budget is below 0, or a rating is `null` |
| 400 | `Invalid preferences` | A rule is broken, e.g. `preferredBudgetMin` above `budgetMax`, a minimum above its maximum, a rating outside 0-10 |
| 400 | `Unreadable request` | The body isn't JSON, a value has the wrong type, an enum value or criterion is unknown (the allowed values are listed), or a field is unknown |
| 404 | `Not Found` | Unknown path (an unknown car answers 404 with an empty body) |
| 405 / 415 | `Method Not Allowed` / `Unsupported Media Type` | Wrong method / content type is not `application/json` |
| 503 | `Service unavailable` | The database is unreachable or failing; retrying later may work. The message never includes internal details. |
| 500 | `Internal error` | Anything else: "Something went wrong on our side." |

Details of each case: ARCHITECTURE.md, "Errors and status codes".

## Changes planned in Stage 6

- ~~Item 4: the request gains importance weights and required/preferred variants.~~ Done (see the breaking change above).
- ~~Item 5: each recommendation gains the potential match, coverage and the per-criterion breakdown.~~ Done
  (additive: no field was removed or renamed).
- ~~Item 6 (**breaking**): `reliabilityScore` and `aftermarketSupport` stop being numbers.~~ Done (see the breaking
  change under Response).
