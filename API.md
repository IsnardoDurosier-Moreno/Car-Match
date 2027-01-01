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
- Item 5: each recommendation gains the potential match, coverage and the per-criterion breakdown.
- ~~Item 6 (**breaking**): `reliabilityScore` and `aftermarketSupport` stop being numbers.~~ Done (see the breaking
  change under Response).
