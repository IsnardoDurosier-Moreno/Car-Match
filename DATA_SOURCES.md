# Vehicle data sources (Stage 5)

**Status: draft.** The fueleconomy.gov section is **unverified**: the site returned HTTP 503 on every attempt on
2026-12-27. No EPA field mapping, MPGe handling, or licensing assumption is final until it has been read on the site.

Where CarMatch's catalogue data comes from: what each source offers, its terms of use, its limits, and the gaps.
Researched on 2026-12-27. Claims about a source are quoted from the source, observed in a live call (with the date),
or marked **unverified**.

**Decision (option A, approved):** free official data where it exists, plus hand-curated data for the fields that
have no free source. Every value records where it came from and when. Reliability and aftermarket support are
**human-reviewed assessments** with their own evidence records: see [CURATION.md](CURATION.md). Commercial APIs were
rejected for now: they cost money, and their contracts usually limit how values may be stored and shown.

## Field by field

| Our field | Source | Status |
|---|---|---|
| make, model, year | fueleconomy.gov (EPA/DOE); vPIC can check names | EPA **unverified** |
| drivetrain, transmission, engine cylinders | fueleconomy.gov (`drive`, `trany`, cylinders column) | **unverified**: columns confirmed only by third parties; values and mapping not final |
| MPG city / highway, fuel type, EV efficiency | fueleconomy.gov | **unverified**: how EVs are stored (MPGe, issue #12) not confirmed |
| recalls, complaints | NHTSA | verified by live calls; see the findings below |
| crash safety rating (possible future field) | NHTSA | verified by live calls |
| reliability score (1-100) | human-reviewed assessment | see [CURATION.md](CURATION.md); NHTSA data is one input |
| aftermarket support (1-100) | human-reviewed assessment | see [CURATION.md](CURATION.md) |
| trim, body style, MSRP, used value, horsepower, seating, cargo, towing | curated by hand | each row records `sources` and `as_of` |
| discontinued make | curated by hand | |

## fueleconomy.gov (EPA / U.S. Department of Energy): UNVERIFIED

- **Status on 2026-12-27:** the web-services documentation, the download page, and the REST API all returned
  **HTTP 503** (through a web-fetch agent and with `curl`, several times between roughly 19:00 and 20:40 UTC).
- **What third parties say (not yet confirmed on the site):** a vehicle table for 1984 to the current model year, as a
  bulk CSV/XML download and REST web services; columns include `drive`, `trany`, and `atvType`; a bulk file is cited at
  `https://www.fueleconomy.gov/feg/epadata/vehicles.csv`.
- **Must be read on the site before use:** the full column list and meanings; how EV efficiency is stored; the
  licence or terms of use (government data is often public domain, but that is not assumed); any rate limit; the
  identifier for a vehicle row.
- **Until then:** no EPA columns are added to the schema and no EPA mapping is written. ETL work that doesn't depend on
  EPA fields (structure, NHTSA, curated data, fixtures) can go ahead.
- **Update 2026-12-28:** the fuel economy research is in [FUEL_ECONOMY_DATA_SOURCES.md](FUEL_ECONOMY_DATA_SOURCES.md).
  The whole site (including the bulk files) still returns 503. The column list, EV/PHEV fields and the site's terms
  were read in **archived** copies. The owner's nine fuel-economy decisions (2026-12-28) are listed in its section 2.
  Among them: the archived 2026-11-29 `vehicles.csv` for development, testing and validation only; EPA Automotive
  Trends as a restricted fallback; EVs and PHEVs unassessed for fuel efficiency (option A); unknown MPG never meeting a
  minimum-MPG requirement; and licensing still unresolved, so no production or commercial use. Its section 15 proposes
  a schema (not authorized). The live-site verification above stays open.
- **Update 2026-12-29:** the owner approved that schema, and it shipped as V5 (PR A, merged as #22). This replaces the
  "Until then" rule above: EPA data now has its own tables (sources, source years, records, values) and owner-approved
  mappings to configurations, rather than columns on the car tables. Sources are `DEVELOPMENT_ONLY` and allowed only in
  DEMO and TEST catalogues until licensing is resolved, so the REAL catalogue holds none and its MPG stays NULL (not
  assessed). V5 imports nothing; the importer is PR B. See ARCHITECTURE.md, "Fuel-economy provenance (V5)".
- **Update 2026-12-30:** PR B imports the archived `vehicles.csv` from a saved file checked against the committed
  manifest `data/sources/fuel-economy-sources.json` (size and SHA-256), into DEMO and TEST catalogues only. See README,
  "Importing fuel economy".

## NHTSA vPIC (Product Information Catalog)

- **Offers:** makes, models per make and year, VIN decoding. `GetModelsForMakeYear/make/honda/modelyear/2024` returned
  79 models (`Make_ID`, `Make_Name`, `Model_ID`, `Model_Name`).
- **Terms (NHTSA FAQ):** "the services provided on the API are free for use by the public as an offering as a part of
  our Open Data initiatives"; no registration. "Users/Applications attempting to use vPIC APIs will be controlled by
  an automated traffic rate control mechanism", so the importer pauses between calls.
- **Gap:** no towing or horsepower by trim; decoding works per VIN, and a catalogue entry has no VIN.

## NHTSA recalls, complaints, safety ratings

Official, keyless, same NHTSA open-data terms. All observations below are from live calls on 2026-12-27.

### Model names differ from ours

NHTSA names models per body variant, and the names change between years. For Honda, NHTSA's index of models with
complaints (`api.nhtsa.gov/products/vehicle/models?modelYear=&make=&issueType=c`, HTTP 200) lists:

| Year | Civic names in NHTSA's index |
|---|---|
| 2022 | `CIVIC`, `CIVIC HATCHBACK`, `CIVIC SEDAN SI` |
| 2024 | `CIVIC SEDAN`, `CIVIC HATCHBACK`, `CIVIC SEDAN SI`, `CIVIC HATCHBACK TYPE R` (no plain `CIVIC`) |

So each curated car must name its NHTSA model (`nhtsa_model`, e.g. `CIVIC SEDAN`), chosen from NHTSA's own list for
that year. Names are never guessed from ours.

### Complaints: HTTP 400 is not "zero complaints"

`api.nhtsa.gov/complaints/complaintsByVehicle?make=&model=&modelYear=`

| Request | HTTP | Body |
|---|---|---|
| honda / civic / 2022 | 200 | 893 complaints |
| honda / civic sedan / 2024 | 200 | 135 complaints |
| honda / civic hatchback / 2024 | 200 | 144 complaints |
| honda / civic / 2024 (name not in NHTSA's index) | **400** | `{"count":0,"message":"Results returned successfully","results":[]}` |
| honda / notacar / 2022 (model does not exist) | **400** | the same body |
| honda / civic, no model year (malformed on purpose) | **400** | the same body |

The 400 body is identical for an unknown name, a vehicle that doesn't exist, and a malformed request, and its message
says "successfully". It cannot tell "no complaints" from "asked wrongly", so:

- **200 with results:** success; store the count.
- **200 with zero results:** success; store 0.
- **400, 404, 5xx, timeout, or unparsable body:** failure, whatever the message says. Nothing is stored; the import
  report lists it with the status and body. A failure never becomes 0.
- The importer first checks that the name is in NHTSA's model index for that year (HTTP 200). An unlisted name is
  reported as a mapping problem, not queried.

### Complaints are shared between model names

All 135 complaints for the 2024 `CIVIC SEDAN` also appear among the 144 for the 2024 `CIVIC HATCHBACK` (same
`odiNumber`s). NHTSA links one complaint to several products, so counts per name overlap: they must never be added
across names, and a count is not proof that a complaint concerns that exact body style. Complaint records also include
partial VINs and incident details; CarMatch stores counts and complaint numbers only.

### Recalls

`api.nhtsa.gov/recalls/recallsByVehicle?make=&model=&modelYear=` (2024 Civic: HTTP 200, 3 recalls; fields include
`NHTSACampaignNumber`, `Component`, `Summary`, `Consequence`, `Remedy`, `overTheAirUpdate`). Same success rules as
complaints; recalls are verified technical evidence for reliability research (see [CURATION.md](CURATION.md)).

**The recall endpoint wants different names from the complaint endpoint.** Checked live on 2026-12-27:

| 2024 Honda, model name | Recalls | Complaints |
|---|---|---|
| `CIVIC` | HTTP 200, 3 recalls | HTTP 400 (not in the complaint index) |
| `CIVIC SEDAN` | HTTP 400 | HTTP 200, 135 |
| `CIVIC HATCHBACK` | not checked | HTTP 200, 144 |

NHTSA's recall index (`products/vehicle/models?issueType=r`) also lists `CIVIC SEDAN`, yet the recall endpoint
rejects it, so the index can't be trusted to name what the recall endpoint accepts. Each curated car therefore has
two names, `nhtsa_recalls_model` and `nhtsa_complaints_model`, both entered by hand after checking. The importer
checks the complaint name against the complaint index first and reports a mismatch without calling the endpoint.
Recalls are counted by distinct campaign number and complaints by distinct ODI number.

### Safety ratings: zero was a name mismatch

`api.nhtsa.gov/SafetyRatings/modelyear/2024/make/honda/model/civic` returned 0 results. The model list for the make
(`/SafetyRatings/modelyear/2024/make/honda`, HTTP 200) has no `CIVIC`, only `CIVIC SEDAN`, `CIVIC HATCHBACK`, and
others; `/model/civic sedan` returned variant `19596`, "2024 Honda CIVIC SEDAN 4 DR FWD". Zero results therefore mean
"no match for this name", not "not rated", until the name has been checked against NHTSA's list. Ratings exist only for
configurations NHTSA tested.

## Owner-report sites (research leads, read by hand)

**carcomplaints.com** (Autobeef LLC). Useful for spotting areas of concern for a model year, such as a known paint or
corrosion problem. Terms read on 2026-12-30 (`/termsofuse.shtml`, no date shown; footer "Copyright 2000-2021"):
- All content is the property of Autobeef and protected by copyright. The terms give no permission to reuse the site's
  complaint text, data or graphs; only the RSS feeds have an allowance (non-commercial, with attribution, unaltered).
  Framing is prohibited. The terms say nothing about automated access.
- The data comes only from the site's own visitors. The disclaimer says the accounts can't be checked or verified, and
  it doesn't mention NHTSA.

Use: a reviewer reads it by hand as a lead and records findings in our own words with a link. Nothing is scraped,
copied or republished, and its RSS feeds are not used. A problem found there counts as owner reports (isolated, or
repeated independent when numerous; CURATION.md, "Weighing evidence") and is checked against other sources such as
NHTSA complaints, recalls and technical service bulletins.

## Commercial sources (not used)

| Kind | Examples | Why not |
|---|---|---|
| Used values | Kelley Blue Book (licensed to businesses through Cox Automotive), VinAudit Market Values API (paid account), J.D. Power, CarsXE, iSeeCars | cost; contract terms on storing and displaying values |
| Specs by trim (hp, seats, towing) | CarAPI, CarsXE, VinAudit, others | cost; free tiers and availability were inconsistent across their own pages |

Revisit if the catalogue grows beyond what can be curated by hand (Stage 9).

## Trims vs source records

A CarMatch `Car` is one trim of one model year ("2024 Honda Civic Sport"). Sources describe vehicles differently:
fueleconomy.gov reportedly by powertrain variant (unverified), NHTSA by its own model names per body variant. Each
curated car therefore names its records in each source explicitly (`nhtsa_model` now; an EPA identifier once the EPA
data is verified). A car without a mapping is reported as missing, never matched by guesswork.

## Sources consulted

- NHTSA vPIC API FAQ: https://vpic.nhtsa.dot.gov/api/home/index/faq
- NHTSA vPIC API: https://vpic.nhtsa.dot.gov/api/
- NHTSA datasets and APIs: https://www.nhtsa.gov/node/102181
- fueleconomy.gov download page (503 on 2026-12-27): https://fueleconomy.gov/feg/download.shtml
- fueleconomy.gov web services (503 on 2026-12-27): https://fueleconomy.gov/feg/ws
- Third-party documentation of `vehicles.csv` columns: https://rdrr.io/github/MCMaurer/MCMsBasics/src/R/data.R,
  https://rdrr.io/cran/GmooG/man/VehEffUS.html
- KBB licensing: https://www.carwhere.com/guides/kbb-api
- VinAudit Market Values API: https://data.vinaudit.com/docs/api/market/values
- J.D. Power used-vehicle web service: https://jdpowervalues.com/node/136
- carcomplaints.com terms of use and disclaimer (read 2026-12-30): https://www.carcomplaints.com/termsofuse.shtml
