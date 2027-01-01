# Fuel economy data sources: research findings

**Status: research complete, for the owner's review.** Documentation only: the schema, importer, recommendation
engine and application code are unchanged. Researched on 2026-12-28, between about 19:45 and 21:10 UTC. The owner's
decisions on the first draft, on sections 9 and 12, and on the dependencies (all 2026-12-28) are in section 2.
Implementation dependencies are in section 14. The proposed schema and migration design is in section 15.
**Update 2026-12-29:** that design was approved and implemented as PR A (V5, merged as #22; see section 15.7). The
fueleconomy.gov live site still returns 503, so the live-site claims below remain unverified.
**Update 2027-01-01:** the site answered again and was checked live (sections 10 and 12; DATA_SOURCES.md). The live
`vehicles.csv.zip` is byte-for-byte the approved archived snapshot (section 6), and the live terms and field
documentation match the archived copies this document quotes. Licensing for production use stays unresolved.

How to read the claims:
- **Verified**: observed on 2026-12-28 in an HTTP response, or by downloading and parsing the file. The URL is given.
- **Archived**: read from a Wayback Machine copy of a page or file, not from the live site. The snapshot time is given.
- **Unresolved**: not established. Listed in section 12, never assumed.

## 1. Summary

- **fueleconomy.gov is down as a whole, not just some endpoints.** Every path tried returned the same 1,431-byte
  `HTTP/1.0 503` page ("Site Down for Maintenance", `Server: ITSDLB`), repeatedly, from 19:45 to 21:07 UTC. That
  covers the home page, the docs, the REST API, robots.txt and the static bulk files. DNS resolves (160.91.94.41). The
  bulk downloads are **not** independent of the web interface: they fail the same way. *(Verified.)*
- **No EPA-hosted file replaces fueleconomy.gov for current, final window-sticker values.**
  - The **Test Car List** has unadjusted lab results, one row per test. Not sticker values.
  - **Annual Certification Data** has emissions certification, with no fuel economy at all.
  - The **Fuel Economy Guide data page** on epa.gov hosts MY1978-2001 only.
  - The **Automotive Trends** model-type file has sticker values for **MY2024 only**, as originally published.
  *(Verified.)*
- **The archived `vehicles.csv` (snapshot 2026-11-29) is consistent with two other official files:**
  - EPA Trends MY2024: 1,227 of 1,277 sticker values agree.
  - The archived MY2026 Guide datafile: 807/808 conventional and 309/309 EV MPGe values agree.
  - Plug-in hybrids agree less often; see section 7.
  *(Verified against archived copies.)*
- **Licensing is only partly resolved** (section 10):
  - EPA's own pages allow free non-commercial use and do not grant commercial use.
  - fueleconomy.gov's own disclaimer, read only in an archived copy, says it "will not assert its rights" and asks
    for a credit line. That is not a formal licence.
  - The Internet Archive's terms could not be read.
  - Future commercial use of CarMatch is **not** cleared.
- **Recommendation** (section 11):
  - **Primary:** fueleconomy.gov `vehicles.csv`, imported from a saved, checksummed file. For now that is the
    owner-approved archived snapshot, for development, testing and validation only.
  - **Restricted fallback:** EPA Trends, under the owner's conditions.
  - The Test Car List and Certification Data are **not** MPG sources.

## 2. Owner decisions (2026-12-28) and how this document applies them

| # | Decision | Applied here |
|---|---|---|
| 1 | **Wayback archive approved for development, testing and validation.** Use the 2026-11-29 archived `vehicles.csv`. Keep its archived URL and retrieval date, record a SHA-256, call it an archived snapshot, never present it as current or necessarily final, and do not treat it as a permanent production source until licensing and redistribution terms are verified. | Provenance record in section 6. Licensing status in section 10. |
| 2 | **EPA Trends approved as a restricted fallback**, only when EPA marks the model year final, the configuration matches confidently, the value is labelled an original-sticker value, and its source and limits are kept. Original-sticker values are never silently mixed with later revised fueleconomy.gov values. Unmatched configurations stay unassessed. | Rules in section 11. Evidence of the difference in section 7. |
| 3 | **EVs and PHEVs are not forced into the gasoline MPG criterion.** Keep gasoline and hybrid city/highway/combined MPG; battery-electric city/highway/combined MPGe and kWh/100 mi; plug-in hybrid electric-mode MPGe, electric range, gasoline-mode MPG and combined values. MPGe is never compared directly with MPG. Document scoring implications only; no engine change. | Section 9. |
| 4 | **Combined MPG approved** as a nullable catalogue attribute when implementation is authorized. City and highway stay. The official combined value is preferred over calculating one. | Sections 8 and 11. |
| 5 | **EV/PHEV scoring: option A approved** (second review, 2026-12-28). Gasoline vehicles and conventional hybrids keep the existing MPG criterion. Battery EVs and plug-in hybrids have the fuel-efficiency criterion **unassessed**: no demonstrated points, never a score of 0, and demonstrated match, potential match and coverage behave as for any unassessed criterion. Option B (a separate electric-efficiency criterion) is a possible future enhancement, not implemented now. Option C (annual energy cost) is not approved. Powertrain measures stay in separate fields (gasoline-mode MPG, electric-mode MPGe, kWh/100 mi, city/highway/combined where available, electric range, total range, composite MPGe where available); PHEV measurements are never collapsed into one generic efficiency field. Fuel efficiency is powertrain-dependent: the data design must not lock CarMatch into a gasoline-only representation. | Section 9. Implementation is not authorized by this decision. |
| 6 | **Unresolved research stays unresolved** (second review). Licensing and redistribution questions stay explicitly open; no production or commercial use is authorized on the current disclaimer evidence. Unexplained source mismatches are preserved, never resolved by silently choosing one source. EPA and fueleconomy.gov identifiers are not assumed permanently stable without verification. | Sections 10, 11 and 12. |
| 7 | **Minimum MPG requirement** (third review, 2026-12-28). Known MPG meeting the requirement passes; known MPG below it fails; unknown or unassessed MPG does **not** qualify and the car is excluded from the results. Never substitute zero or an estimated MPG. Explain that the vehicle was excluded because the required efficiency could not be verified. MPGe is never compared with gasoline MPG, and a PHEV's gasoline-mode MPG is never treated as its overall efficiency. Documented before implementation. | Sections 14 and 15. |
| 8 | **Combined MPG: storage only for now** (third review). Storing the official EPA combined MPG is approved (decision 4), but scoring does not change. The current derived city/highway average stays in the recommendation engine until a scoring change is separately reviewed and approved. The official combined value stays distinguishable from a calculated average. | Section 15. |
| 9 | **Powertrain architecture** (third review). The data model distinguishes gasoline, conventional hybrid, battery electric and plug-in hybrid. Classification comes from verified source data, never from model names. Powertrain-specific measurements and their source provenance stay separate. Conflicting source values stay traceable and never silently overwrite each other. | Section 15. |

## 3. Terms used (kept separate throughout)

| Term | What it is | Where seen |
|---|---|---|
| Raw / unadjusted lab result | MPG measured on one dynamometer test cycle (FTP, HWFET, US06, SC03, cold FTP). Much higher than the sticker value. | Test Car List `RND_ADJ_FE`; Trends `UNRD_UNADJ_*`; vehicles.csv `UCity`/`UHighway`; Guide `* Unadj FE` |
| CAFE compliance fuel economy | 2-cycle (city/highway) test results weighted 55/45, used for fleet standards. | Trends `EPA CAFE MT Calc - * FE 4`, `BASE_LEVEL_*_FE_4` |
| Estimated real-world | 5-cycle results. Trends weights city/highway 43/57. | Trends report averages; `RND_5C_ADJ_MT_*` |
| Final consumer label (window sticker) | Rounded city/highway/combined on the sticker, combined weighted 55/45. Can be **voluntarily lowered** by the maker and later **revised** by EPA. | Trends `MFR_*_FE_LABEL`; vehicles.csv `city08`/`highway08`/`comb08`; Guide `* FE (Guide)` |
| MPGe / EV energy use | Electric efficiency as gasoline-equivalent MPG, and consumption in kWh/100 mi, both "includ[ing] losses that occur during charging" (fueleconomy.gov download page, archived). | vehicles.csv `city08` for EVs (footnote 11), `cityE`/`highwayE`/`combE`; Guide EV and PHEV sheets |

The Trends report's Appendix C (verified, section 5.3) shows all three for the **MY2024 Toyota Prius**:
- 2-cycle (unadjusted): 83 city / 78 highway / 80 combined.
- Sticker: 57 / 56 / 57.
- Estimated real-world: 57 / 56 / 56 (only the weighting differs).

CarMatch's MPG criterion uses the **final consumer label**. This document never derives a sticker value from lab
results.

## 4. Comparison table

| | EPA Test Car List | fueleconomy.gov bulk files and API | EPA Automotive Trends (model-type file) | Fuel Economy Guide data (epa.gov page) | EPA Annual Certification Data (light-duty) |
|---|---|---|---|---|---|
| **Owner** | EPA (OTAQ) | DOE and EPA; maintained by Oak Ridge National Laboratory (ORNL), managed by UT-Battelle, LLC (archived disclaimer) | EPA | EPA page; DOE publishes the Guide | EPA |
| **Download / API** | xlsx per MY (2017+), csv (2000-2016), zip (≤1999) | `vehicles.csv(.zip)`, `vehicles.xml.zip`, `emissions.*`, per-year `NNdata.zip`, REST API (JSON/XML) | csv per release (MY2024 only); Tableau summary tables | csv/zip MY1978-2001; 2002+ links to fueleconomy.gov | xlsx: Certified Vehicle Models (1.4 MB), Test Results (82 MB), evap results; archive zip 1979-2013; daily interactive report |
| **HTTP, 2026-12-28** | 200 | **503 everywhere** | 200 | 200 | 200 |
| **Model years** | 1984-2027 (2027 partial) | 1984-2027 | vehicle-level MY2024; summaries 1975-2025 (2025 preliminary) | 1978-2001 | 2014-2027 in current files (2027 partial: 835 rows) |
| **Level of detail** | One row per **test** | One row per **model type**, unique `id` | Model type, repeated per sub-configuration | Model type | Carline × test group × certificate (models); one row per emission result (test results) |
| **MPG / MPGe** | Unadjusted per cycle; EV units unclear | Sticker MPG; MPGe; kWh/100 mi; PHEV fields | Sticker MPG, unadjusted, 5-cycle, CAFE; EV MPGe and kWh rows; PHEV gasoline mode only | Sticker (old method) | **None** |
| **Fuel type** | Test fuel | `fuelType1/2`, `atvType` | `FUEL_USAGE_DESC` | Yes | Test fuel; "Vehicle Fuel Category" |
| **Transmission / drive** | As tested | `trany`, `drive` | Yes | Yes | Per test vehicle (test results) |
| **Engine** | Displacement, cylinders, test group, small index "Engine Code" | `displ`, `cylinders`, `eng_dscr`, turbo/super, `evMotor` | Displacement, cylinders, aspiration, HP, test group | Displacement, cylinders | Test group (engine family), displacement (test results) |
| **Definitions / units** | PDFs for ≤1999 and 2000-2009 only | Field list (archived) | **No column dictionary** (section 5.3) | `readme.txt` | No field-definition file linked |
| **Update frequency** | Files re-issued (MY2026 file dated 2026-11-24) | Frequent ("Updated: Friday November 20 2026", archived) | Annual | Frozen | Spreadsheets quarterly; interactive report daily |
| **Licence / terms** | EPA disclaimer | fueleconomy.gov disclaimer (archived) | EPA disclaimer | EPA disclaimer | EPA disclaimer |
| **Preliminary / final** | Not marked | Not per row; download page marks "2027 Guide (Preliminary)" | MY ≤2024 final, MY2025 preliminary (page) | Final (historical) | Not applicable |
| **Replaces the planned EPA import?** | **No** | It **is** the planned source | **Restricted fallback** (decision 2) | **No** | **No** (identifiers only, section 5.2) |

## 5. Sources in detail

### 5.1 EPA Test Car List (verified)

- Page: https://www.epa.gov/compliance-and-fuel-economy-data/data-cars-used-testing-fuel-economy
- MY2024-2027 files have the same 67 columns.
- MY2026: 4,183 rows, 938 test vehicles, 582 test groups. Tests by category: FTP 1,566, HWY 1,322, CD
  (charge-depleting) 592, US06 433, SC03 270.
- `Test Originator`: manufacturer 3,771 rows, EPA 412.
- `Analytically Derived FE?`: 229 rows say Yes.
- Field definitions exist only for MY1999 and earlier and MY2000-2009. In the 2000-2009 PDF, `RND_ADJ_FE` is
  "Rounded Adjusted Fuel Economy", entered per test procedure and fuel.
- EV rows carry `FE_UNIT = MPG` with values of 23-30 (BMW i4). That fits no MPG or MPGe reading. Unexplained.
- Example: 2026 Camry Hybrid FWD LE (test vehicle `26-AV3H`) tests at FTP 70.7, HWFE 69.6. Its sticker is
  52/49/51 (section 7).
- **Use:** none for MPG. At most a check of a configuration's tested transmission, gears and drive.

### 5.2 EPA Annual Certification Data (verified; new in this revision)

- Page: https://www.epa.gov/compliance-and-fuel-economy-data/annual-certification-data-vehicles-engines-and-equipment
  "Spreadsheets ... updated on a quarterly basis" (files dated October 2026). The interactive report is updated daily.
- **Certified Vehicle Models** (`light-duty-vehicle-models-2014-present.xlsx`, 200, 1,408,474 bytes, 27,501 rows).
  Columns: Model Year, Manufacturer Name, Manufacturer Code, Certified Engine Family/Testgroup, Certified Evaporative
  Family, Division, Carline, Certificate Number, Exhaust Standard, Evap Standard. MY2014-2027.
- **Certified Vehicle Test Results Report** (`light-duty-vehicle-test-results-report-2014-present.xlsx`, 200,
  82,084,596 bytes; first 4,000 rows read). One row per emission result per test.
  - Test vehicle: represented make/model, vehicle ID, displacement, curb weight, GVWR, test weight, drive,
    transmission type and gears, fuel category, hybrid Y/N.
  - Test: procedure, test fuel, emission standard, and "Carline Models Covered".
  - **No fuel economy columns.**
- **Identifier value:** the **test group** (e.g. `RTYXV02.5P3A`) is the shared key across EPA datasets:
  - It appears in Trends (`Basic Engine Testgroup`), the Test Car List (`Actual Tested Testgroup`) and the Guide
    (smog-rating test groups).
  - All **453** test groups in Trends MY2024 appear in the MY2024 certification list (537 test groups, 1,644
    carline/test-group pairs).
  - A test group is coarser than a CarMatch configuration. One test group covers several carlines and trims (e.g.
    `RTYXV02.5P3A` covers CAMRY LE/SE and CAMRY XLE/XSE). It does not fix the transmission.
  - The same carline name can appear under more than one test group and certificate. Example: MY2024 "Camry LE/SE"
    appears under `RBLMV02.5P3A` and `RBLMV02.5P3R` as well as Toyota's `RTYXV02.5P3A`. The reason is not
    established.
- **Use:** a possible later cross-check of a configuration's engine family and emissions standard. Not a source of
  MPG, and no manufacturer engine codes.

### 5.3 EPA Automotive Trends (verified)

- Model-type file `model-year-2024-fuel-economy-and-technology-data.csv`: 200, 1,870,791 bytes, 1,978 rows,
  178 columns.
  - EVs have two rows per model type: `FE_UNIT = MPG` (MPGe) and `KW-HR/100Miles`.
  - Plug-in hybrids have gasoline-mode rows only. `PHEV_COMPOSITE_COMB_MPGE` is empty in every row.
  - Rows repeat per model type (351 groups), differing in `DRIVE_SOURCE`, base level and volumes.
  - 383 rows have a sticker value different from EPA's rounded 5-cycle value. Each has a manufacturer "voluntarily
    lower" value.
- Status (About page): "Data for model years 1975 through 2024 are final ... Data for model year 2025 are
  preliminary".
- **Report appendices** (`420r26001.pdf`, 2025 report, EPA-420-R-26-001, 200, 2,392,150 bytes; read in full as
  text):
  - Appendices A-H describe methods: C metrics, D history, E PHEV fleet averages, F car/truck definitions.
  - **They do not define the CSV's columns.** No column name of the form `MFR_...` occurs anywhere in the report.
    Column meanings are taken from the names and checked against other files (section 7).
  - Appendix C: the 2-cycle / sticker / real-world distinction, with the Prius example in section 3.
  - Appendix D: three sticker-method changes (MY1985, 2008, 2017) were carried back through the Trends database.
    Alternative-fuel vehicles are included from MY2011, "reported as mpge".
  - **Appendix E: PHEV values in the report are not sticker values.** Sticker values use multi-day individual utility
    factors (MDIUF). The report uses fleet utility factors (FUF), built on its 43/57 weighting instead of the
    sticker's 55/45.
- **Units:** not stated per column anywhere. `FE_UNIT` gives MPG, KW-HR/100Miles or MPK per row. The swapped Audi
  Q4 row (section 7) shows that this field can be wrong.

### 5.4 Fuel Economy Guide data

- The epa.gov page (verified) hosts MY1978-2001 and links to fueleconomy.gov for 2002 onward.
- The **per-year Guide datafile** is published only on fueleconomy.gov (503 now). One archived copy was read
  (section 6): `26data.zip`, snapshot 2026-05-06.
  - It contains one workbook, "MY26 FE Guide for DOE - Release dates before 03-05-26", marked "(Not Confidential)".
  - Sheets: FEguide, EV, FCV, PHEV.
  - **It is a partial, in-year release** (release dates up to 2026-03-01), not the final MY2026 data.
- **FEguide** (808 model types): sticker city/highway/combined, unadjusted, unrounded adjusted, transmission, drive,
  fuel, `Release Date` (Excel serial), `EPA FE Label Dataset ID`, `Label Recalc?`, `Relabel`, `Suppressed?`.
- **EV** (311 model types, two rows each): one row in "miles per gallon" (MPGe) and one in "kilowatt-hour per 100
  miles". Also "City Range (miles)", "Hwy Range (miles)", "Comb Range as shown on FE Label (miles)". The sheet also
  has 323 rows that only repeat a vehicle name and carry no data.
  - Example: 2026 Hyundai Ioniq 5 RWD: 129/100/114 MPGe and 26/34/30 kWh/100 mi, range 318.
- **PHEV** (two-level header; 60 keyed rows, 37 model types):
  - "Charge Sustaining Information (Gasoline Operation)": city/highway/combined MPG.
  - "Charge Depleting Information (Electricity Operation)": city/highway/combined in "miles per gallon" (MPGe) on
    one row and "kilowatt-hour per 100 miles" on another.
  - City/highway/combined PHEV composite MPGe.
  - Electric range: city, highway, and "Comb Range on Electricity as shown on FE Label".
  - Total driving range (nearest 10 miles), MDIUF utility factors, blended-mode gal/100 mi, tank size, calculation
    approach.
  - Example: 2026 Mitsubishi Outlander PHEV:
    - Gasoline mode 27/27/27 MPG.
    - Electric mode 76/69/73 MPGe and 45/50/47 kWh/100 mi.
    - Composite 50/46/48 MPGe.
    - Electric range 44 miles; total range 420.
  - Quirk: on the second row of a pair, the "City Range" cell holds text ("All Electric Range = 0-45 miles
    (combined)").
  - Some model types have 1, 3 or 6 rows instead of 2. Not explained.
- **FCV:** 9 rows (hydrogen).

### 5.5 fueleconomy.gov `vehicles.csv` (archived)

- 50,744 rows, 84 columns, `id` unique, MY1984-2027.
- Fields per the archived web-services page (2026-12-06):
  - EVs: `city08`/`highway08`/`comb08` are MPGe (footnote 11), and `cityE`/`highwayE`/`combE` are kWh/100 mi.
  - PHEVs: gasoline in `city08`…, electricity in `cityA08`…, composite in `phevCity`/`phevHwy`/`phevComb`, electric
    range in `rangeA`, utility factors in `cityUF`….
  - Every row has `createdOn` and `modifiedOn`.
- There is no preliminary/final column.

## 6. Provenance record for the approved archived snapshot (decision 1)

| Field | Value |
|---|---|
| Dataset | fueleconomy.gov `vehicles.csv.zip` ("Datasets for All Model Years (1984–2026)" on the archived download page) |
| Kind | **Archived snapshot** (Internet Archive Wayback Machine), not the live site. Not necessarily current or final. |
| Original URL | `https://www.fueleconomy.gov/feg/epadata/vehicles.csv.zip` |
| Archived URL (raw bytes) | `https://web.archive.org/web/20261129155802id_/https://www.fueleconomy.gov/feg/epadata/vehicles.csv.zip` |
| Snapshot time | 2026-11-29 15:58:02 UTC (newest of five 2026 captures with distinct content: 05-06, 09-06, 09-17, 10-12, 11-29) |
| Retrieved | 2026-12-28, about 20:05 UTC; HTTP 200, `application/x-zip-compressed` |
| Zip | 2,233,015 bytes, SHA-256 `5aedc6ba26b38ffbfa7c5995a3c686b51af7151b7becc63e350a4d94ca4e25b4` |
| Contents | `vehicles.csv`, 21,950,673 bytes, dated 2026-11-20 09:30:24, SHA-256 `b8d177982bdee2decec93e06f83dfbae00bb791fcacb3ecac265447e0c59c23a` |
| Source's own date | "Updated: Friday November 20 2026" (archived download page, 2026-12-02) |
| Status | Not marked per row. The source labels MY2027 "Preliminary". Every value from this file is an archived value as of 2026-11-20, subject to later revision. |
| Licence | Not verified for production or redistribution (section 10). Approved for development, testing and validation only. |

Also read, but **not** approved as a data source (used for research and cross-checks only): `26data.zip`, archived
2026-05-06 (`.../20260506195800id_/https://www.fueleconomy.gov/feg/epadata/26data.zip`), 700,219 bytes, SHA-256
`a6203a97eb1e660f1bef51ca17bb0043206cec2839f113c4ebc03e15dcb503d2`.

The downloaded copies are in a temporary working folder and are not kept in the repository. An implementation would
download from the archived URL again and must get the same SHA-256 before using the file.

## 7. Cross-validation (verified against the archived copies)

**A. Trends MY2024 vs archived `vehicles.csv` MY2024.** Joined on `(Carline Mfr Code, MODEL_TYPE_INDEX)` =
`(mfrCode, engId)`, which is unique within fueleconomy.gov's MY2024 (1,277 keys, 1,277 rows):
- **1,227 exact matches** on city/highway/combined.
- **15 mismatches:**
  - EPA revisions: Nissan Altima (3 rows), Murano AWD, Frontier 4WD (2 rows), modified on fueleconomy.gov on
    2026-01-05 after "EPA Revises MPG Estimates for 2017–25 Nissan Vehicles". Example: Altima 27/38/31 on
    fueleconomy.gov against Trends 27/39/32.
  - A swapped unit in Trends: Audi Q4 40 e-tron.
  - Unexplained: Audi RS 6/RS 7, Jaguar XF P300, Toyota Tundra 4WD, Toyota Corolla, Cadillac LYRIQ, Mercedes GLC300,
    Mercedes EQE 500.
- **35** fueleconomy.gov rows have no Trends row, and **55** Trends model types have no fueleconomy.gov row.

**This is why decision 2 forbids silent mixing:** for the same car, Trends keeps the original sticker while
fueleconomy.gov carries EPA's revision.

**B. Archived Guide MY2026 vs archived `vehicles.csv` MY2026**, joined on manufacturer code and model type index:

| Sheet | Rows compared | Match | Mismatch | Missing in vehicles.csv |
|---|---|---|---|---|
| Conventional (sticker MPG) | 808 | 807 | 1 (Jeep Grand Cherokee 4X4: 21/26/23 against 20/25/22, modified 2026-06-15) | 0 |
| EV (MPGe) | 311 | 309 | 0 | 2 |
| PHEV gasoline mode | 30 | 17 | 9 | 4 |
| PHEV electric MPGe vs `cityA08`… | 30 | 17 | 9 | 4 |

- The PHEV mismatches (e.g. Alfa Romeo Tonale, Bentley Bentayga Hybrid) are rows that fueleconomy.gov modified on
  2026-03-18, after the Guide copy's cut-off.
- Some PHEV model types have several rows in the Guide. Whether the cause is a later correction or several
  configurations under one index is **unresolved**.
- **Conclusion:** gasoline and EV values agree across official files. PHEV values change after first release more
  often and need the most care.

## 8. Mapping to the CarMatch catalogue

Current schema:
- `car_specs.mpg_city` and `mpg_highway` are `INTEGER NOT NULL`. There is no combined value, unit, fuel type or MPG
  provenance.
- `configurations` has `transmission` (MANUAL/AUTOMATIC/CVT/DCT), `transmission_code`, `drivetrain`
  (FWD/RWD/AWD/FOUR_WD) and `engine_id` → `engines (builder, engine_code)`.

| CarMatch need | fueleconomy.gov `vehicles.csv` | EPA Trends | Issue |
|---|---|---|---|
| EPA identifier | `id`, unique across the file | none; `(Carline Mfr Code, CARLINE_CODE, MODEL_TYPE_INDEX)` per MY | Store the fueleconomy.gov `id` per configuration. `(MY, mfrCode, engId)` bridges to Trends and the Guide; it is not documented as stable across years. Test group (section 5.2) is a coarser cross-dataset key |
| Model year | `year` | `MODEL_YEAR` | None |
| Make / model | `make`, `model`, `baseModel` | `MFR_DIVISION_SHORT_NM`, `CARLINE_NAME` | EPA model types group trims ("LE/SE"). One EPA row can serve several configurations. The link is curated explicitly per configuration, never by name |
| Engine | `displ`, `cylinders`, `eng_dscr`, `tCharger`, `sCharger`, `evMotor` | displacement, cylinders, aspiration, HP, test group | No maker engine code in any EPA source. EPA can only **check** a curated `(builder, engine_code)` |
| Transmission | `trany` ("Automatic (S8)", "Automatic (AV-S6)", "Automatic (AM-S7)", "Manual 6-spd") | `TRANS_TYPE_DESC` | `AV` = CVT; `AM` = automated manual, which is either a DCT or a single-clutch automated manual. A curated value is needed |
| Drivetrain | `drive` (incl. "4-Wheel or All-Wheel Drive", "2-Wheel Drive", "Part-time 4-Wheel Drive") | 5 values | Ambiguous values; before MY2010 AWD and 4WD were not distinguished |
| Fuel type / powertrain kind | `fuelType1`, `fuelType2`, `atvType` | `FUEL_USAGE_DESC`, `HYBRID_YN`, `OFF_BOARD_CHARGE_CAPABLE_YN` | Decides which measures apply (section 9) |
| City / highway | `city08`, `highway08` | `MFR_CITY/HWY_FE_LABEL` | Gasoline and hybrid MPG only; EV and PHEV values go elsewhere (decision 3) |
| **Combined** (decision 4) | `comb08` (official, rounded) | `MFR_COMB_FE_LABEL` | Use the official value; do not calculate one. Nullable |
| EV | MPGe in `city08`/`highway08`/`comb08`; kWh in `cityE`/`highwayE`/`combE`; `range` | separate `FE_UNIT` rows | Never stored in the gasoline MPG columns |
| PHEV | gas `city08`…; electric `cityA08`… (MPGe), `rangeA`; composite `phevCity/Hwy/Comb`; `cityUF`… | gasoline mode only | Trends can't supply PHEV electric values |
| Provenance | file date; `createdOn`, `modifiedOn` per row | file publication date | Keep source, snapshot or retrieval time, checksum and the row's `modifiedOn` |
| Preliminary / final | not in the data | page statement per MY | Stored as the source states it at retrieval, never inferred |
| Original vs revised | revised values (e.g. Nissan) | original sticker | Must be labelled (decision 2) |

## 9. EVs and PHEVs: scoring (decisions 3 and 5)

Today, a Tesla's MPGe (e.g. 132) sits in `mpg_city`/`mpg_highway` and competes with gasoline MPG (issue #12, PROGRESS
item 8). Under decisions 3 and 5:

- **Fuel efficiency is powertrain-dependent**, not one universal MPG number. The data design must leave room for
  every powertrain's own measures, even while only gasoline MPG is scored.
- **Measures by powertrain** (separate fields an implementation would store; PHEV measures never collapsed into one
  generic field):
  - Gasoline and conventional hybrid: city, highway, combined MPG.
  - Battery electric: city, highway, combined MPGe; city, highway, combined kWh/100 mi; range.
  - Plug-in hybrid:
    - Gasoline-mode city/highway/combined MPG.
    - Electric-mode city/highway/combined MPGe, plus kWh/100 mi where available.
    - Electric range and total range.
    - Composite MPGe where available.
- **No cross-unit comparison.** The "fuel efficiency" criterion only compares cars measured in the same unit.
  - **(a) APPROVED (2026-12-28), for the current engine.**
    - Gasoline vehicles and conventional hybrids keep the existing MPG criterion.
    - For battery EVs and plug-in hybrids, the fuel-efficiency criterion is **unassessed**. Under the approved
      scoring rules (2026-12-28) it adds no demonstrated points and lowers coverage. It is never a score of 0, and
      it can never raise a rank.
    - Demonstrated match, potential match and coverage behave exactly as for any other unassessed criterion.
  - (b) A separate electric-efficiency criterion within EVs (kWh/100 mi or MPGe), compared only with other EVs:
    **possible future enhancement, not implemented now.**
  - (c) A unit-free measure such as annual energy cost: **not approved** for current implementation.
- **A conventional hybrid** has gasoline MPG only (no plug), so it stays in the MPG criterion. The line between a
  conventional hybrid and a PHEV has to come from the source's powertrain fields, never from the model name:
  vehicles.csv `atvType` (Hybrid vs Plug-in Hybrid) and Trends `OFF_BOARD_CHARGE_CAPABLE_YN`.
- **PHEVs are the hardest case.** Their real efficiency depends on how often they are charged. The sticker's
  composite MPGe assumes EPA's utility factors (MDIUF), and Trends uses different factors (Appendix E). Showing
  electric range and gasoline-mode MPG side by side avoids assuming a charging pattern.
- **Data readiness:** EV values agree across official files (309/309 in section 7). PHEV values change after first
  release more often (17 of 26 matched), so PHEV figures need the freshest source and their `modifiedOn`.
- **Shopper wording** (for the later plain-language scoring page): say which unit is used, and that MPGe is not
  gasoline MPG.

The recommendation engine and scoring are unchanged by this research. Implementing option A needs its own
authorization; what it depends on is listed in section 14.

## 10. Licensing and usage terms

**Verified statements:**

- **epa.gov** (https://www.epa.gov/web-policies-and-procedures/epa-disclaimers, read 2026-12-28), "Copyright Status":
  - "The U.S. Government retains a nonexclusive, royalty-free license to publish or reproduce these documents, or
    allow others to do so, for U.S. Government purposes."
  - "These documents may be freely distributed and used for non-commercial, scientific and educational purposes."
  - "Commercial use of the documents available from the EPA websites may be protected under the U.S. and Foreign
    Copyright Laws."
  - Applies to: the Test Car List, Trends, Certification Data and the epa.gov Guide files.
- **EPA Trends** asks for this citation: "US Environmental Protection Agency. 2025 EPA Automotive Trends Report. Data
  available at www.epa.gov/automotive-trends/explore-automotive-trends-data. Accessed Month DD, YYYY."

**Archived statement (fueleconomy.gov's own disclaimer, only capture since 2023: 2026-12-06):**

- URL: `https://web.archive.org/web/20261206041330id_/https://www.fueleconomy.gov/feg/disclaimer.shtml`
- "FuelEcnomy.gov is a federal website sponsored by the U.S. Department of Energy (DOE) and maintained by Oak Ridge
  National Laboratory (ORNL), which is managed by UT-Battelle, LLC."
- "Copyright Status":
  - "Documents provided from the web server were sponsored at least partially by the U.S. Government under contract
    DE-AC05-00OR22725 with UT-Battelle, LLC. Accordingly, the U.S. Government retains an irrevocable, nonexclusive,
    royalty-free license to publish, reproduce, prepare derivative works, distribute copies to the public, and
    perform publicly and display publicly these documents, or to allow others to do so, for U.S. Government purposes."
  - "Unless otherwise noted, we will not assert its rights in the documents against you, although we request the
    following credit line be used when data, documents, or figures (excluding photographs) are used elsewhere:
    'Courtesy of FuelEconomy.gov, U.S. Dept. of Energy.'"
  - Vehicle photographs "are owned by the manufacturer and are protected by United States Copyright laws".
- "Disclaimer of Liability": no warranty of "accuracy, completeness, or usefulness".

**What this means for CarMatch:**

1. **The EPA non-commercial statement does not directly govern the archived dataset.** `vehicles.csv` is published on
   fueleconomy.gov (DOE/ORNL), whose own disclaimer applies. The EPA statement governs the EPA-hosted files (Trends,
   Test Car List). CarMatch is a non-commercial learning project, so using those files fits the statement. **Future
   commercial use of EPA-hosted files is not granted by it.** Their own page says commercial use "may be protected",
   which is neither a permission nor a prohibition.
2. **fueleconomy.gov's terms do not distinguish commercial from non-commercial use.** They are a statement that the
   rights will not be asserted, "unless otherwise noted", plus a requested credit line. That is not a formal licence.
   For development, testing and validation (decision 1) nothing in them stands in the way. **Whether they cover
   production use and redistribution, commercial or not, is unresolved.** The text was read only in an archived copy,
   and the live page is down.
3. **Photographs are excluded:** CarMatch must not reuse vehicle photographs from fueleconomy.gov.
4. **The credit line** "Courtesy of FuelEconomy.gov, U.S. Dept. of Energy." should accompany any use of the data.
5. **The Internet Archive's own terms are unresolved.** https://archive.org/about/terms returned HTTP 200 with a
   JavaScript-only page (2,394 bytes, no terms text), both directly and through a web-fetch agent. Whether its terms
   restrict reuse of archived copies is not known.

**Can the original terms be established independently?** Only partly:
- The terms text above comes from an archived copy of fueleconomy.gov's own page, captured 2026-12-06, seven days
  after the data snapshot. It is the only capture since 2023, so the text in force on 2026-11-29 can't be compared
  directly.
- No second, independent statement was found. A data.gov catalogue search did not list the dataset, and its JSON API
  returned 404.
- Independent confirmation needs the live site, or a written answer from DOE/ORNL. The disclaimer names
  FuelEconomy@ornl.gov as the contact.

**Live check, 2027-01-01** (https://www.fueleconomy.gov/feg/disclaimer.shtml, about 06:00 UTC):
- Every fueleconomy.gov sentence quoted above is on the live page word for word.
- The page is dated "Effective Date: 11/19/2026", before the 2026-11-29 data snapshot, so it is the text that was in
  force then (this answers unresolved question 4 below).
- Also on the live page: "Other photographs on FuelEconomy.gov used for decorative purposes are licensed from sources
  other than the U.S. Government and may not be copied or used by third parties, including the public."; using the
  system "for other than intended purposes" or to "deny service to authorized users" is prohibited; "We reserve the
  right to change this disclaimer at any time."
- Nothing on the page is a formal licence. Point 2 above still holds: whether the terms cover production use and
  redistribution is unresolved. The contact for a written answer is FuelEconomy@ornl.gov (the owner's choice).

This section records what the sources say; it is not legal advice.

## 11. Recommendation

**Primary:** fueleconomy.gov `vehicles.csv`, imported from a **saved file**, never from the live API.
- Now: the archived 2026-11-29 snapshot, for development, testing and validation only (decision 1).
- Later: a live download once the site is back and its terms are confirmed.

**Restricted fallback: EPA Trends** (decision 2). A value may be used only if all of these hold:
- EPA's page calls the model year final (today MY ≤2024; the vehicle-level file exists for MY2024 only).
- The configuration's link to the Trends model type is explicit and confident. Name similarity is not enough.
- The value is stored and shown as an **original-sticker value**, with its source, file date and limits.
- It is never combined with a fueleconomy.gov value in one figure. Where both exist, the fueleconomy.gov value is
  used.
- `FE_UNIT` agrees with the value's size. The swapped Audi Q4 row would fail this check.

Configurations that don't match stay **unassessed**. Trends is never used for PHEV electric values (it has none).

**Disagreements between sources are kept, not settled** (decision 6). When two sources give different values for the
same configuration, both values and their sources stay on record. Nobody silently picks one. Which value is used is
shown with its origin. A mismatch with no known explanation (section 7) is flagged, not ignored. Identifiers (the
fueleconomy.gov `id`; `(model year, mfrCode, engId)`; test groups) are stored with the source file they came from,
and are not assumed stable across releases until that is verified.

**Not for MPG:** the Test Car List (lab results) and Certification Data (no fuel economy).

**Smallest change that makes the importer reliable** (for a later, separately authorized PR; nothing implemented):
1. Read a **local file** (`vehicles.csv` or `.zip`). A separate download step saves it to a git-ignored folder and
   checks the SHA-256 against the provenance record (section 6).
2. Record per import: source kind (live or archived), original URL, archived URL and snapshot time, retrieval time,
   SHA-256, size, the source's stated date, and the preliminary/final status per model year as the source states it.
   Per value: the row's `id` and `modifiedOn`.
3. **Fail loudly** on anything but the expected file. A 503 page, HTML, or an unexpected header changes nothing and
   is never read as an empty dataset.
4. Link values to configurations only through an explicit curated fueleconomy.gov `id`.
5. Schema changes then needed (their own plan and approval):
   - A nullable combined MPG (decision 4).
   - Fuel type or powertrain kind.
   - Separate EV and PHEV fields (decision 3).
   - An EPA id per configuration.
   - A value-origin marker (revised fueleconomy.gov vs original-sticker Trends).
   - Provenance columns.

## 12. Verified facts vs unresolved questions

**Verified (2026-12-28):**
- fueleconomy.gov returns 503 on every path, including static bulk files. EPA pages and files return 200.
- The Test Car List holds unadjusted lab results; Certification Data holds no fuel economy.
- The epa.gov Guide page stops at MY2001.
- Trends has sticker values for MY2024 only. Its MY ≤2024 data is final and MY2025 preliminary (EPA's statement).
- The Trends appendices do not define the CSV columns. Appendix E says Trends PHEV values use fleet utility factors,
  not the sticker's.
- The archived `vehicles.csv` (checksums in section 6) agrees with Trends and the archived Guide as described in
  section 7.
- EPA's disclaimer text; fueleconomy.gov's disclaimer text as archived on 2026-12-06.

**Verified on the live site (2027-01-01):**
- fueleconomy.gov answers again (REST API, download page, disclaimer, `vehicles.csv.zip`: HTTP 200). `robots.txt`
  timed out three times and is unread.
- The live `vehicles.csv.zip` is identical to the section 6 snapshot (same size and SHA-256; entry dated 2026-11-20),
  although the download page says "Updated: Saturday December 26 2026".
- The live field documentation defines 81 of the 84 columns, as the archived copy did; `range`, `rangeCity` and
  `rangeHwy` are not defined (footnote 6 is attached to no field). BEV `range` matches the Guide (2026 Ioniq 5 RWD:
  318 miles). EV `city08`… are MPGe (footnote 11).
- `/ws/rest/vehicle/31873` matches the file's row except the fuel-price-derived `fuelCost08` and `youSaveSpend` and
  the date format.
- No rate limit, API key or quota is stated.

**Unresolved** (kept open by the owner's decision 6: **no production, redistribution or commercial use is authorized
on the current evidence**):
1. Whether fueleconomy.gov's terms permit production use and redistribution, commercial or non-commercial. The live
   page was read on 2027-01-01 and matches the archived text; it is not a formal licence, so this needs a written
   answer from DOE/ORNL.
2. Whether EPA permits **commercial** use of its hosted files (Trends, Test Car List). The page says such use "may be
   protected".
3. The Internet Archive's terms for reusing archived copies (page unreadable without a browser).
4. ~~Whether the disclaimer text was the same on 2026-11-29.~~ Answered 2027-01-01: the live page is dated
   "Effective Date: 11/19/2026" and contains the quoted text.
5. Causes of the unexplained Trends/fueleconomy.gov mismatches (Audi RS 6/7, Jaguar XF, Tundra, Corolla, LYRIQ,
   GLC300, EQE) and of PHEV model types with several Guide rows.
6. The meaning of Test Car List EV values with `FE_UNIT = MPG`.
7. Whether `(model year, mfrCode, engId)` is a stable key, and whether fueleconomy.gov `id`s are ever reassigned.
   Not assumed either way. A check would compare two snapshots, e.g. the archived 2026-10-12 and 2026-11-29 files,
   for the same `id` with different content. The live file (2027-01-01) is identical to the 2026-11-29 one, so it
   can't answer this; the next changed release can.
8. Why one carline appears under several manufacturer codes in Certification Data (e.g. Camry under `BLM` and `TYX`).
9. ~~When fueleconomy.gov will return.~~ It answered 200 on 2027-01-01.

**Not investigated:** the Certification Data archive (MY1979-2013) and evaporative results, the full 82 MB test
results file beyond its first 4,000 rows, and the Guide's FCV sheet beyond its row count.

## 13. Sources consulted

- https://www.epa.gov/compliance-and-fuel-economy-data/data-cars-used-testing-fuel-economy (200)
- https://www.epa.gov/compliance-and-fuel-economy-data/test-data-annual-fuel-economy-guide (200; "Last updated on
  February 18, 2026")
- https://www.epa.gov/compliance-and-fuel-economy-data/annual-certification-data-vehicles-engines-and-equipment (200)
- https://www.epa.gov/automotive-trends/explore-automotive-trends-data (200; "Last updated on May 7, 2026")
- https://www.epa.gov/automotive-trends/about-automotive-trends-data (200; "Last updated on February 19, 2026")
- https://www.epa.gov/automotive-trends/download-automotive-trends-report (200) and
  https://www.epa.gov/system/files/documents/2026-02/420r26001.pdf (2025 report, appendices A-H)
- https://www.epa.gov/web-policies-and-procedures/epa-disclaimers (200)
- https://www.epa.gov/recalls/fuel-economy-label-updates (200)
- Data files: Test Car List MY2016 and MY2024-2027, Trends MY2024 (both files), Certification Data (models; test
  results, first 4,000 rows), downloaded and parsed on 2026-12-28
- fueleconomy.gov, live: 503 on every path. Archived (Wayback): download page 2026-12-02, web services 2026-12-06,
  disclaimer 2026-12-06, `vehicles.csv.zip` 2026-11-29, `26data.zip` 2026-05-06; capture lists from the Wayback CDX
  API
- https://archive.org/about/terms (200, no readable terms without JavaScript)
- https://catalog.data.gov (search page: no fueleconomy.gov dataset listed; JSON API 404)

## 14. Implementation dependencies (not authorized; listed for planning)

**Update 2026-12-29:** these were addressed by PR A (V5, merged as #22; section 15.7). The text below is the state
on 2026-12-28.

Nothing below is implemented or authorized. Each item needs its own plan and the owner's approval. The list comes from
reading the current code on 2026-12-28.

**A. Option A (EV/PHEV fuel efficiency unassessed) depends on:**
1. **A way to know a configuration's powertrain kind**: gasoline, conventional hybrid, battery electric, plug-in
   hybrid, and others such as diesel, flex-fuel and fuel cell. Nothing in the schema says this today. It has to come
   from a source field (`atvType`, `fuelType1/2`) or curation, never from a name.
2. **MPG that can be missing.** Today MPG is a required whole number end to end:
   - `car_specs.mpg_city` and `mpg_highway` are `INTEGER NOT NULL`.
   - `int` in `Car`, `CuratedCar` and `RecommendationResponse`.
   - `CuratedCatalogueReader` requires 1-200.

   An unassessed criterion needs a value that can be absent. Reliability and aftermarket already work this way (a
   `null` score is unassessed).
3. **Every place that reads MPG has to treat "missing" as unassessed, never as 0:**
   - `RecommendationScorer` (fuel economy score).
   - `UseCaseScorer` (commuter use case, which today averages MPG with body style).
   - `RecommendationExplainer` (the "mpg combined" sentence).
   - `CarFilter` and `JdbcCarRepository` (the `requiredMinMpg` hard filter).
   - `Main` (printing).
   - The API response (`mpgCombined` is an `int`).

   The scorer already has the pattern (`RecommendationScorer` for reliability and aftermarket; `averageWithUnassessed`
   in `UseCaseScorer`).
4. **Hard filters (decided: decision 7).** With "must be at least N mpg" (`requiredMinMpg`), a car whose efficiency is
   unassessed does not qualify and is excluded. The exclusion is explained. Today the engine never reports cars
   removed by a requirement, so the explanation needs a new mechanism (section 15).
5. **Existing demo data.** The fixture set (`src/main/resources/db/cars.csv`, 44 cars, also in `car_dealership_demo`)
   has one EV: `c039`, Tesla Model 3, with MPGe 132/132 in the MPG columns. The "no Tesla" policy already removes it
   from results, but the fixtures and their tests still carry the mixed units. `cars.csv` is fixed test data, so
   changing it is itself a decision.
6. **Tests:** scoring, coverage and potential-match tests for an EV and a PHEV, plus mutation checks.

**B. Powertrain-specific data (decisions 3, 4 and 5) depends on:**
1. A Flyway migration (the next free version) adding nullable fields:
   - combined MPG;
   - gasoline-mode MPG for PHEVs (or the existing MPG fields, defined as gasoline-mode);
   - electric-mode MPGe and kWh/100 mi (city/highway/combined);
   - electric range, total range, composite MPGe;
   - the powertrain kind.

   The design, e.g. columns on `car_specs` vs a separate efficiency table per configuration, needs its own plan. The
   point of decision 5 is that it must not be gasoline-only.
2. **`Car.getMpgCombined()` today returns `(city + highway) / 2`.** That is a plain average, not EPA's 55/45 harmonic
   combined value, and `JdbcCarRepository` repeats it in SQL. **Decision 8: it stays as the scoring input for now.**
   The official combined value is stored separately and is not used for scoring until a scoring change is approved.
3. Value origin and provenance per figure: source kind (live, archived, Trends), file checksum, row `id`,
   `modifiedOn`, original-sticker vs revised, preliminary/final.
4. A place to keep source disagreements side by side (decision 6), not overwritten by the last import.

**C. The importer (section 11) depends on:**
1. B above (somewhere to put the values).
2. The archived snapshot, downloaded again and checked against the SHA-256 in section 6.
3. A curated configuration → fueleconomy.gov `id` link for each real catalogue configuration (the real catalogue is
   empty today).
4. Licensing: development, testing and validation only until the questions in section 12 are resolved.

**D. Blocked or out of scope for now:** option B (electric-efficiency criterion); option C (energy cost, not
approved); any production or commercial use of the data; live fueleconomy.gov import (site down).

## 15. Proposed schema and migration design (for review; NOT authorized)

**Update 2026-12-29:** approved and implemented as PR A (V5, merged as #22). What was built, and how the questions in
15.6 were settled, is in 15.7. The proposal below is kept as it was reviewed.

A proposal only: no migration, Java or SQL has been written. It follows decisions 1-9 and the existing rules (Flyway;
`DatabaseMain migrate` is the only schema changer; never edit an applied migration; back up before any rebuild). It
was checked against the code on 2026-12-28.

### 15.1 Shape: one migration, `V5__powertrain_fuel_economy.sql`

V5 is the next free version (V1-V4 are applied; V900 is test-only). The migration only:
- adds tables and nullable columns;
- relaxes two NOT NULL constraints;
- adds checks that every existing row already satisfies.

No existing value is changed or derived. Sketch (names and types for review, not final SQL):

```sql
-- 1. Where a fuel-economy file came from (decision 1 provenance; one row per imported file).
CREATE TABLE fuel_economy_sources (
    id                  SERIAL PRIMARY KEY,
    source_kind         VARCHAR(30) NOT NULL CHECK (source_kind IN
                        ('FUELECONOMY_GOV_LIVE', 'FUELECONOMY_GOV_ARCHIVED', 'EPA_TRENDS', 'EPA_GUIDE_ARCHIVED')),
    original_url        TEXT NOT NULL,
    archived_url        TEXT,                       -- required when the kind is *_ARCHIVED (CHECK)
    snapshot_at         TIMESTAMPTZ,                -- Wayback capture time; required when archived
    retrieved_at        TIMESTAMPTZ NOT NULL,
    sha256              CHAR(64) NOT NULL UNIQUE,   -- the same file is never imported twice
    size_bytes          BIGINT NOT NULL,
    source_stated_date  DATE,                       -- e.g. "Updated: Friday November 20 2026"
    approved_use        VARCHAR(20) NOT NULL CHECK (approved_use IN ('DEVELOPMENT_ONLY', 'PRODUCTION')),
    notes               TEXT NOT NULL
);

-- 2. One vehicle row as a source gave it. Rows are never updated by a later file: a new file gives new rows.
CREATE TABLE fuel_economy_records (
    id                  SERIAL PRIMARY KEY,
    source_id           INTEGER NOT NULL REFERENCES fuel_economy_sources(id),
    model_year          INTEGER NOT NULL,
    external_id         VARCHAR(30),                -- fueleconomy.gov `id`; NULL for Trends (has none)
    mfr_code            VARCHAR(10),
    model_type_index    VARCHAR(10),                -- engId / MODEL_TYPE_INDEX
    make_text           TEXT NOT NULL,              -- as the source spells it; never matched by name
    model_text          TEXT NOT NULL,
    powertrain          VARCHAR(25) CHECK (powertrain IN
                        ('GASOLINE', 'CONVENTIONAL_HYBRID', 'BATTERY_ELECTRIC', 'PLUG_IN_HYBRID')),
    powertrain_evidence TEXT NOT NULL,              -- the raw source fields, e.g. 'atvType=Plug-in Hybrid; fuelType2=Electricity'
    value_kind          VARCHAR(20) NOT NULL CHECK (value_kind IN ('AS_PUBLISHED', 'ORIGINAL_STICKER')),
    year_status         VARCHAR(15) NOT NULL CHECK (year_status IN ('PRELIMINARY', 'FINAL', 'NOT_STATED')),
    source_modified_on  DATE,                       -- vehicles.csv modifiedOn
    raw_row             JSONB NOT NULL              -- the whole source row, kept for audit
);

-- 3. Measurements, one row each; a PHEV keeps every measure separately (decisions 3, 5, 9).
CREATE TABLE fuel_economy_values (
    record_id           INTEGER NOT NULL REFERENCES fuel_economy_records(id),
    measure             VARCHAR(25) NOT NULL CHECK (measure IN
                        ('GASOLINE_MPG', 'ELECTRIC_MPGE', 'ELECTRIC_KWH_PER_100MI', 'COMPOSITE_MPGE',
                         'ELECTRIC_RANGE_MI', 'TOTAL_RANGE_MI')),
    cycle               VARCHAR(10) NOT NULL CHECK (cycle IN ('CITY', 'HIGHWAY', 'COMBINED')),
    value               NUMERIC(8, 2) NOT NULL CHECK (value > 0),
    is_official_rounded BOOLEAN NOT NULL,           -- the sticker figure vs an unrounded source value
    PRIMARY KEY (record_id, measure, cycle)
);

-- 4. Explicit configuration -> EPA record link (decision 2: confident matches only; never by name).
CREATE TABLE configuration_fuel_economy_links (
    configuration_id    INTEGER NOT NULL REFERENCES configurations(id),
    record_id           INTEGER NOT NULL REFERENCES fuel_economy_records(id),
    match_note          TEXT NOT NULL CHECK (btrim(match_note) <> ''),   -- why this row is this configuration
    linked_by           VARCHAR(50) NOT NULL,
    linked_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (configuration_id, record_id)
);

-- 5. The catalogue side.
ALTER TABLE configurations ADD COLUMN powertrain VARCHAR(25)
    CHECK (powertrain IN ('GASOLINE', 'CONVENTIONAL_HYBRID', 'BATTERY_ELECTRIC', 'PLUG_IN_HYBRID'));
ALTER TABLE configurations ADD COLUMN powertrain_record_id INTEGER REFERENCES fuel_economy_records(id);
ALTER TABLE configurations ADD CONSTRAINT powertrain_has_source
    CHECK ((powertrain IS NULL) = (powertrain_record_id IS NULL));      -- a class always names its evidence

ALTER TABLE car_specs ALTER COLUMN mpg_city DROP NOT NULL;              -- NULL = unassessed (decision 5)
ALTER TABLE car_specs ALTER COLUMN mpg_highway DROP NOT NULL;
ALTER TABLE car_specs ADD CONSTRAINT mpg_both_or_neither
    CHECK ((mpg_city IS NULL) = (mpg_highway IS NULL));
ALTER TABLE car_specs ADD COLUMN mpg_combined_official INTEGER CHECK (mpg_combined_official > 0);
ALTER TABLE car_specs ADD COLUMN mpg_combined_official_record_id INTEGER REFERENCES fuel_economy_records(id);
-- plus: official value and record id both set or both NULL; a trigger refusing gasoline MPG in car_specs for a
-- configuration classified BATTERY_ELECTRIC or PLUG_IN_HYBRID (two tables, so a trigger, not a CHECK).
```

### 15.2 How the design meets each requirement

| Requirement | Design |
|---|---|
| **Powertrain classification** (decision 9) | `configurations.powertrain`, nullable. NULL = not classified, which changes nothing for gasoline scoring (15.3). It can only be set together with `powertrain_record_id`, the source record whose raw fields (`powertrain_evidence`, `raw_row`) justify it. A name can't classify a car, because there is no column for a guess. |
| **Nullable MPG** | `car_specs.mpg_city` / `mpg_highway` become nullable, both or neither. They keep their meaning: the gasoline MPG the existing criterion scores. They are NULL for battery EVs and PHEVs (decisions 5, 7), and the trigger enforces that once the configuration is classified. A PHEV's gasoline-mode MPG lives only in `fuel_economy_values`, never in these columns. |
| **Official combined MPG** (decisions 4, 8) | `car_specs.mpg_combined_official` with its record id. It is a different column from the calculated average, which stays `Car.getMpgCombined()` and is never stored. Scoring doesn't read it. |
| **EV and PHEV measures** | `fuel_economy_values` rows per measure and cycle: gasoline-mode MPG, electric MPGe, kWh/100 mi, composite MPGe, electric range, total range. Nothing is collapsed. |
| **Provenance** | `fuel_economy_sources` (URLs, snapshot, retrieval, SHA-256, `approved_use`) → `fuel_economy_records` (external id, `value_kind`, `year_status`, `source_modified_on`, raw row) → values. |
| **Conflicting values** (decision 6) | Every source's record is kept side by side. A new file adds records and never updates old ones. A read-only check (a view or SQL function like `published_score_problems()`) lists configurations whose linked records disagree, and catalogue MPG that differs from its linked record. Nothing picks a winner automatically. |
| **Explicit EPA mapping** | `configuration_fuel_economy_links`, with a required `match_note`. The link points at one record of one file, so a later file needs a new, deliberate link. That is how identifiers are not assumed stable (decision 6): the check can compare a new file's row with the same `external_id` against the linked one and report a mismatch. |
| **Dev-only archive** (decision 1) | `approved_use = 'DEVELOPMENT_ONLY'` for the archived snapshot. **Proposal:** a check refuses to copy any value from a DEVELOPMENT_ONLY source into `car_specs` in the REAL catalogue, using the existing `require_catalogue_kind` pattern. DEMO and TEST may use it. |

**Alternative for review: wide columns.** Instead of `fuel_economy_values` (one row per measure), the table could have
about 18 typed columns: `gasoline_mpg_city`, …, `electric_range_mi`. Wide columns are simpler to query and read, but
most of them are NULL for most powertrains, and a new measure needs a new migration either way. **Recommendation:**
one row per measure, for decision 9 ("separate measurements"), with the CHECK lists as the guard.

### 15.3 What changes in the existing code (when authorized)

| Area | Today | Change |
|---|---|---|
| `Car` (model) | `int mpgCity`, `int mpgHighway`; `getMpgCombined()` = `(city + highway) / 2` | `Integer`, NULL = unassessed. `getMpgCombined()` returns NULL when unassessed and keeps the same formula (decision 8). **Proposal:** rename it to `getMpgAverage()` so it can't be mistaken for the official value (12 files read MPG through these getters). |
| `CarRowMapper` | `rs.getInt("mpg_city")` | `rs.getObject(..., Integer.class)`, as already done for reliability. **`getInt` would silently turn NULL into 0**, which decision 7 forbids. A test must catch it. |
| `CuratedCatalogueReader` / `CuratedCar` / `CatalogueLoader` | MPG required, 1-200; `setInt` | Blank allowed (both or neither); `setObject`/`setNull`. |
| `CarSeedData`, `seed_staging.sql`, `seed_cars.sql` | `Integer.parseInt`; staging columns NOT NULL | Blank allowed; staging columns nullable. |
| `RecommendationScorer` | `FUEL_ECONOMY` always scored | `car.getMpgCity() == null` → `CriterionScore.notAssessed`, the path reliability already uses: no demonstrated points, coverage lowered, never 0 (decision 5). Unchanged for cars with MPG. |
| `UseCaseScorer` (commuter) | `average(mpg, bodyStyle)` | MPG treated as unassessed via the existing `averageWithUnassessed` pattern. |
| `RecommendationExplainer` | "N mpg combined" | When unassessed: a sentence that efficiency is not assessed, and that MPGe is not compared with MPG. Wording to be approved. |
| `CarFilter` (Java) and `JdbcCarRepository` (SQL) | `getMpgCombined() >= min`; `(cs.mpg_city + cs.mpg_highway) / 2 >= ?` | Java: NULL MPG fails the requirement (decision 7). SQL: add an explicit `cs.mpg_city IS NOT NULL AND ...`. NULL already fails today (`NULL >= ?` is not true), but the rule should be visible. `SqlFilterParityTest` gets a NULL case. |
| **Exclusion explanation** (decision 7) | The engine reports no excluded cars, for any requirement | New: when `requiredMinMpg` is set, count the cars that meet every other requirement but have unassessed MPG, and return a note like "N vehicles were excluded because the required fuel efficiency could not be verified." In SQL that is one extra `COUNT(*)` with the same conditions and `mpg_city IS NULL`. Cars the dealership policy excludes (Tesla) must not be counted. **Open:** the note's shape and wording. |
| API (`RecommendationResponse`) | `int mpgCombined` (the calculated average) | `Integer` (JSON `null` when unassessed), plus the new note list. **Proposal:** rename the field to `mpgAverage`, or keep `mpgCombined` and document that it is not EPA's. Stage 6 hasn't started and there are no outside clients, so a rename costs little now. |
| `Main` | prints `MPG: %d` | Prints "not assessed" for NULL (`%d` with NULL would throw). |
| **Tesla fixture** (`c039`, `src/main/resources/db/cars.csv`) | MPGe 132/132 in the MPG columns | **Proposal:** blank MPG in `cars.csv`, so the fixture no longer mixes units. It stays unclassified: fixture text is not verified source data. The "no Tesla" policy already removes it, so demo output should not change. `cars.csv` is fixed test data, so this needs the owner's approval. The frozen V1 seed (`seed_cars_v1.sql`) is **not** edited. |

The recommendation scores of every car with MPG stay identical: same formula, same weights.

### 15.4 Migration risks and backward compatibility

1. **Data-preserving.** Existing rows already satisfy every new check (MPG is never NULL today). REAL is empty; DEMO
   has 44 cars; TEST is rebuilt.
   - Before migrating: `pg_dump -Fc` both databases into `backups/`, then restore and compare counts (CLAUDE.md).
2. **No easy rollback.** Flyway Community has no undo. Rollback = restore the backup. Once any NULL MPG row exists, the
   old NOT NULL can't simply be put back. The V4 code can't run on a V5 database: the app validates migrations and
   refuses.
3. **Hidden zero.** Every `getInt` on an MPG column would turn NULL into 0 and quietly score or filter an EV as
   "0 mpg". Mitigation: change all of them, plus a test with a NULL-MPG car through JDBC, the in-memory repository,
   the scorer, the filter and the API.
4. **Unboxing crashes.** Code doing arithmetic on `getMpgCity()` would throw on NULL. Mitigation: review the 12 files
   that read MPG; tests for each path.
5. **Java/SQL parity.** Both filters must exclude NULL. `SqlFilterParityTest` and `RepositoryParityTest` cover it.
6. **Behaviour for existing cars is unchanged.** Check: the demo prints the same 201 lines on PostgreSQL as in memory,
   and scores are identical before and after.
7. **API.** `mpgCombined` can become `null`, and a rename (if approved) breaks any client using the old name. No
   external clients exist yet.
8. **Migration tests.** The tests that count migrations or upgrade from V1-V4 need V5 added. The test-only V900 stays
   above it.
9. **Licensing guard.** Without the DEVELOPMENT_ONLY check, archived values could reach the REAL catalogue by
   mistake.
10. **One row per measure** is less type-safe than columns. Mitigated by CHECK lists, the primary key, and a view
    that pivots it for reading.
11. **Size.** One vehicles.csv import is about 50,744 records plus several values each, with `raw_row` JSONB. That's
    tens of MB, small for PostgreSQL, but each new snapshot adds a full copy. A later decision may limit imports to
    the model years in use.

### 15.5 Suggested split into PRs (each authorized separately)

- **PR A (schema + Option A):**
  - V5 with every table above (empty).
  - Nullable MPG.
  - Java, scorer, filter, explainer, API and `Main` changes.
  - The exclusion note.
  - The Tesla fixture, if approved.
  - Tests and mutation checks.
  - No imported data.
- **PR B (importer):**
  - Reads the archived snapshot from a local file, checking the SHA-256.
  - Loads sources, records and values; classifies the powertrain from `atvType`/`fuelType`.
  - Links configurations only by hand (`match_note`); copies nothing into `car_specs` automatically.
  - The conflict check.

### 15.6 Questions for the owner before authorization

1. Other powertrains (diesel, flex-fuel, CNG, fuel cell): leave them unclassified (NULL), or add values to the list?
   Decision 9 names four.
2. One row per measure (recommended) or wide columns?
3. Copy the official combined MPG into `car_specs` (as proposed), or read it only from the linked record?
4. Refuse DEVELOPMENT_ONLY values in the REAL catalogue (proposed)?
5. Rename `getMpgCombined()` / the API field `mpgCombined` to say "average"?
6. Blank the Tesla fixture's MPG in `cars.csv`?
7. The shape and wording of the exclusion note, and of the "not assessed" explanation.
8. The PR split in 15.5.

### 15.7 What PR A implemented (V5, merged as #22 on 2026-12-29)

The design was approved on 2026-12-29 and implemented as PR A. The questions above were settled as follows; this
list describes the code, and the V5 header, SCORING.md and ARCHITECTURE.md ("Fuel-economy provenance (V5)") are the
reference.
1. Four classes only (GASOLINE, CONVENTIONAL_HYBRID, BEV, PHEV); anything else stays unclassified (NULL) and has no
   measures.
2. One row per measure and cycle (`fuel_economy_values`).
3. The official combined MPG is not copied into `car_specs`; it is read from the selected record.
4. Stricter than proposed: a REAL catalogue can hold no DEVELOPMENT_ONLY source at all, so its MPG stays NULL.
5. Renamed: `getMpgAverage()` and the API's `mpgAverage`; `mpgCombined` is now the official figure (nullable).
6. The Tesla fixture's MPG is blank (132 was MPGe).
7. The owner's wording, in SCORING.md sections 4.2 and 5, and the exclusion reason `FUEL_ECONOMY_NOT_VERIFIED`.
8. The split stands: PR A done; PR B (the importer) is next and needs its own authorization.

**PR B (2026-12-30):** the importer for the archived `vehicles.csv` (section 6), with the owner's decisions of
2026-12-30 (PROGRESS.md decisions table): EPA Trends deferred; named model years only; MY2027 PRELIMINARY and every
other year NOT_STATED; mild hybrids follow EPA's `atvType`; transmissions AUTOMATIC, CVT or MANUAL (ambiguous text NULL;
the gear count shown, not stored); zero means not given; the fields this document does not define (PHEV `range` and
`cityE`…, `rangeCity`/`rangeHwy`) are not stored. The file was downloaded again on 2026-12-30 (by hand; the Wayback
Machine refused automated requests with HTTP 429), and both SHA-256 values match section 6. How it works:
ARCHITECTURE.md, "Fuel-economy import"; how to run it: README, "Importing fuel economy".

Also beyond this section: a curated powertrain claim with evidence on `configurations`, suspensions, an append-only
event history, and the `carmatch_app` application role.
