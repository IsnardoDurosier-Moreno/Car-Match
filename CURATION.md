# Human-reviewed vehicle assessments

**Status: rubric version 1 was approved by the owner on 2026-12-30.** The record, lifecycle, validation and publishing rules are enforced by the database (V3, V4), and **version 1 is enforced from V6** (Stage 5, item 16): one model year per reliability assessment, a score for each area, a calculated final score with decimals, and both powertrain codes required. Every published score is a decision the owner made.

CarMatch has two human-reviewed dimensions, both scored **1-100**:

| Dimension | 1 means | 100 means |
|---|---|---|
| Reliability | extremely poor | exceptionally reliable |
| Aftermarket support | virtually nonexistent | exceptionally extensive |

## Principles

1. **Research is assisted; decisions are human.** AI may gather and summarize evidence and propose a score with its reasoning. Only the owner sets a final score. A proposed score is never shown to shoppers or used in rankings.

2. **A score describes a configuration, not a car.** A reliability assessment is about one model year of one configuration, identified by its engine code and transmission code: for example, a 2019 Honda Civic with its specific 1.5L turbo engine code and CVT code. It describes how that design tends to hold up. It says nothing about one used vehicle's condition, maintenance, accident history, or mileage. That would belong to an individual listing or a vehicle-history report, which CarMatch does not have. The shopper-facing explanation (Stage 8) must say so.

3. **Every score shows its evidence.** A final score keeps its research summary, sources, confidence, configuration, review date, and the rubric version it was scored against.

4. **Respect each source's terms.** Public visibility is not permission to scrape or republish. See [Using sources](#using-sources).

## Research questions

**Reliability**
- Which problems recur, and which mechanical weaknesses are known?
- How severe is each (safety, breakdown, drivability, comfort, cosmetic), and what does a repair typically cost?
- Which model years, engines, and transmissions are affected, and was the problem fixed (recall, technical service bulletin, revised part, redesign)?
- What do long-term owners report at high mileage?

**Aftermarket support**
- Are replacement and maintenance parts easy to get (manufacturer and independent)?
- Which aftermarket manufacturers support the car, and with what: performance, cosmetic, functional (suspension, lighting, towing, storage) parts?
- Is there an active community, with build threads, guides, and technical documentation (service manuals, wiring)?
- Is there tuning support (engine management software, tuners who know the platform)?

**Both:** where do findings conflict, and what are the limits of the evidence (few owners, one region, old data)?

## Scope: what an assessment covers

- **Reliability: one assessment per model year.** The same model with the same engine and transmission description can differ between years: a later year may have been revised or improved. Only the engine code and the transmission code say whether it is the same design.
- **Aftermarket support: one assessment per generation.** Parts usually fit every year of a generation. The assessment's year range is that generation, with a written justification.

For each facet (engine, transmission, drivetrain), an assessment has a scope:

| Scope | Meaning |
|---|---|
| SPECIFIED | the exact value (an engine from the catalogue's `engines` with its engine code, a transmission type with its code, a drivetrain) |
| ANY | the evidence applies whatever the value; needs a written justification |
| UNKNOWN | not known; never approved, and never treated as ANY |

- **Reliability** needs a SPECIFIED engine, transmission and drivetrain (owner, 2026-12-31: the assessment covers the specific drivetrain too).

- **Aftermarket support** may use ANY for any facet, with a justification.

- **Powertrain codes (reliability) are required.** Both the engine code and the transmission code must be known. A transmission type without its code is not enough (this replaces the 2026-12-28 rule that a code was only preferred). A configuration whose engine or transmission code is not known can't have an approved reliability assessment: it stays not assessed until the codes are found. NULL or missing information is never read as ANY.

- **Coverage** is the explicit list of catalogue configurations the assessment applies to. Every covered configuration must match the scope (years, engine, transmission, code, drivetrain).

## Research areas

Each assessment researches and scores every area of its dimension. No findings are invented to complete an area.

- **Reliability (seven areas):** engine; transmission; cooling system; electrical architecture; chassis and suspension; brakes; maintenance demands (how frequent, costly or critical the scheduled maintenance is, such as timing belts, CVT fluid or carbon cleaning). Maintenance demands describe the configuration, never one vehicle's maintenance history (principle 2).

- **Aftermarket support (eight categories):** performance parts; cosmetic parts; functional parts; independent manufacturers; replacement parts; community; documentation; tuning support.

- **Every area must be assessed and scored before submission** (owner, 2026-12-31: the owner only reviews complete work). An area left NOT_ASSESSED or INCONCLUSIVE, concluded INCONCLUSIVE, or without a score blocks submission.

- **An area with no reported problems is flagged** for the reviewer, who researches it further (AI-assisted) and reaches a conclusion. It never gets a default value. A search that finds nothing is still never positive evidence (see Basis below): if no REPORTED evidence turns up, the area can't be concluded POSITIVE and the assessment waits.

- **Body, rust and paint** are not reliability areas and are not scored. A known concern (for example, hood corrosion or peeling paint reported for one model year) can be recorded as a one-line "worth knowing" note for shoppers.

Each area has a status and, unless it was not assessed, a conclusion (POSITIVE, NEGATIVE, MIXED or INCONCLUSIVE):

| Status | Needs, for every covered configuration |
|---|---|
| SUPPORTED | verified technical or repeated independent DIRECT evidence supporting the finding |
| LIMITED | the same, or isolated reports |
| INCONCLUSIVE | nothing more; the evidence doesn't settle it |
| NOT_ASSESSED | nothing; no conclusion |

## Weighing evidence

Each source used is classified. Only some kinds add weight.

| Kind | Meaning | Weight |
|---|---|---|
| Verified technical | recall, technical service bulletin, manufacturer documentation, a teardown or diagnosis by a qualified source | strong |
| Repeated independent | the same problem reported by different owners in separate threads or sites, with first-hand detail | strong when numerous |
| Isolated | one first-hand report | weak; noted, not scored on its own |
| Speculation | opinion or prediction without first-hand evidence | none; may point to what to verify |
| Duplicate | the same story re-posted, cross-posted, quoted, or summarized elsewhere | none beyond the original |

- **NHTSA complaints** are structured owner reports. They are de-duplicated by complaint number (`odiNumber`), and counts are not divided by sales volume, so a best-seller collects more. They are inputs to the research, not a score (see [DATA_SOURCES.md](DATA_SOURCES.md)).

- **Severity beats volume.** One verified transmission failure pattern matters more than many cosmetic complaints.

- **Fixes count.** A problem fixed by a recall, a revised part, or a later model year is scored for the years and configurations it actually affects.
- **Conflicts are recorded,** not averaged away.

Every piece of evidence is a link between one finding, one source, and one configuration:

- **DIRECT** evidence is about a covered configuration, or, for reliability, about another car or model year with **exactly the same engine code and transmission code**. **RELATED** evidence is about a similar one, including one where only one of the two codes matches. Related evidence is recorded but never authorizes publication.

- **Evidence carries over; scores don't.** Evidence about an engine code and transmission code can be linked to every car-year with those codes, but each car-year is scored on its own (its repair costs, for instance, are judged against its own used value).

- **SUPPORTS** or **CONTRADICTS** the finding. Only supporting evidence counts toward a status; contradicting evidence is the record of a conflict.

- **Basis:** REPORTED (the source states it) or SEARCHED (the result of a deliberate search, such as a complaint count). A search that finds nothing is never positive evidence: a POSITIVE conclusion needs, for every covered configuration, counting evidence that was REPORTED.

## Confidence

Confidence is written, not calculated. Each assessment records:

- **Six factors**, each SUPPORTS, LIMITS or UNKNOWN, with a note: independence of the sources; their quality; recency; applicability to the configuration; conflicts; gaps.

- **An overall label**, LOW, MEDIUM or HIGH, assigned by hand alongside the factors, with written reasoning. No formula or numeric threshold produces it. If the owner changes the label on approval, the approval note says why. Strong evidence means confirmed, reliable sources, including owners' first-hand reports on forums and Reddit, judged by the reviewer as a whole. A final score of 90 or more needs the HIGH label (see the rubrics).

The guide below is preliminary, a starting point for the label, not a rule:

| Level | Proposed meaning |
|---|---|
| High | several strong sources agree; affected years and configurations are clear |
| Medium | some strong sources, or many consistent weaker ones; some gaps |
| Low | little evidence, mostly isolated reports, or major conflicts |

## Rubrics, version 1 (approved by the owner, 2026-12-30)

Shoppers never see a score. They see the description of the band the reviewer places it in, and a one-line note for each area or category the reviewer flags as worth mentioning. The number is for reviewers and for ranking.

### Reliability

1. The reviewer scores each of the seven areas 1-100, reading the band table below for that area, and writes a note explaining any low area score.
2. The final score is the **harmonic mean** of the seven area scores: 7 / (1/a1 + 1/a2 + ... + 1/a7). It is not rounded. A low area pulls the result down more than an ordinary average would: one area at 25 and six at 90 give 65.6, not 80.7.
3. **Cap:** a final score of 90 or more, or the 90-100 band, needs the HIGH confidence label. With MEDIUM or LOW, submission and approval are refused (owner, 2026-12-31): the reviewer either raises the confidence with the evidence to support it or revisits the area scores. The score is never held at 89.99.
4. The reviewer decides which band description the score falls into, using their best unbiased judgement; there is no separate rule for scores near a band edge.

| Band | Description |
|---|---|
| 90-100 | no recurring serious problems in strong evidence; expected costs are routine maintenance |
| 75-89 | minor recurring issues with well-understood, inexpensive fixes |
| 60-74 | some recurring moderate issues, or one serious issue limited to specific years or parts |
| 40-59 | recurring moderate-to-serious issues across the configuration |
| 20-39 | widely reported major failures (engine, transmission, electrical) with expensive repairs |
| 1-19 | systemic, expensive, or safety-relevant failures across the configuration |

The top band is narrower than the others on purpose: a high score should be hard to earn.

Factors weighed within each area: severity (safety-related failures count here, as one severity factor among others); how often it occurs; repair cost (tiers below); affected scope; whether a fix exists (recall, revised part, redesign); and the age and mileage when failures start.

**Repair-cost tiers** (set on 2026-12-30; may be revised later, with a new date; guidance for the reviewer, not recorded or checked by the database, owner 2026-12-31). A repair is placed in a tier by the **midpoint** of its cost range (independent shop to dealer, parts and labour), as a share of the car-year's **typical used value**:

| Tier | Repair cost, share of typical used value | Wording it defines |
|---|---|---|
| Routine | under 2% | "routine maintenance" |
| Moderate | 2% to 10% | "inexpensive fixes" |
| Major | 10% to 25% | "expensive repairs" |
| Severe | over 25% | "systemic, expensive" |

General amounts, for orientation only: at a typical used value of $12,000, Routine is under $240, Moderate $240-1,200, Major $1,200-3,000, Severe over $3,000; at $25,000, under $500, $500-2,500, $2,500-6,250, over $6,250.

### Aftermarket support

1. The reviewer scores each of the eight categories 1-100, reading the band table below for that category.
2. The final score is the **plain average** of the eight category scores, **but no more than 25 points above the replacement-parts score**: min(average, replacement parts + 25). It is not rounded. Replacement parts matter to every owner, so scarce parts hold the score down; a weak category such as tuning support only moves the average.
3. **Cap:** a final score of 90 or more needs the HIGH confidence label, as for reliability.
4. The reviewer decides which band description the score falls into.

| Band | Description |
|---|---|
| 90-100 | huge choice of performance, cosmetic, and functional parts from many manufacturers; large, active community; extensive documentation and tuning support |
| 75-89 | broad choice in most categories; active community; good documentation |
| 60-74 | solid choice in some categories; parts and help findable with effort |
| 40-59 | limited choice, mostly maintenance and replacement parts; small community |
| 20-39 | few aftermarket parts; replacement parts sometimes hard to find |
| 1-19 | virtually no aftermarket; even replacement parts are scarce |

Factors: breadth by category (performance, cosmetic, functional), number of independent manufacturers, replacement parts availability, community size and activity, documentation, tuning support.

### Shopper notes

- One line for each area or category the reviewer flags, and for any "worth knowing" body, rust or paint concern.
- Short, plain and calm: the shopper sees the band description and only the notes worth mentioning, never a list of every finding.

## Assessment record

Every assessment keeps:

- dimension (reliability or aftermarket support), a title in words, the model year (reliability) or generation's year range (aftermarket), the scope of each facet with its justifications, and the catalogue configurations it covers

- the research areas with status, conclusion, summary, the area's score and, when flagged, its one-line shopper note; their findings, in our own words; and the evidence links (source, configuration, relation, direction, evidence kind, basis)

- sources: link, title, kind of source, date accessed; shared between assessments, and frozen once submitted research uses them

- the six confidence factors, the overall label and its reasoning, and the research summary, including conflicts and limits

- proposed area scores (from research, whole numbers 1-100) and the final area scores (owner's decision, set only on approval with `approve_assessment`: the proposed score unless the owner gives another); the **final score** is calculated from the final area scores (harmonic mean for reliability, capped average for aftermarket), together with the band description the reviewer chose

- rubric (methodology) version, revision number, and the history: who created it and who made every status change (role OWNER or RESEARCHER, a name, a note, a time)

Only an **approved** and **published** assessment's final score reaches the catalogue. A car with no published assessment has **no score**: the criterion is left out of that car's match (as for any criterion that can't be measured) and the explanation says it has not been assessed yet. No placeholder is invented for real catalogue data. (The fixed test data in `cars.csv` keeps its placeholder scores; it is test data, not the catalogue, and the database admits those scores only while the fixture loader runs in a DEMO or TEST catalogue.)

## Lifecycle

```
DRAFT --submit--> PROPOSED --owner--> APPROVED --owner--> SUPERSEDED (by a published replacement)
                               |                   \----> WITHDRAWN (with a reason; its scores are cleared)
                               |---> REJECTED
                               \---> RETURNED --revise_assessment--> new DRAFT (revision + 1)
```

- Anyone (OWNER or RESEARCHER) creates and submits; every decision after submission is the OWNER's.

- Content can change only while DRAFT. Submitting freezes the assessment and everything under it. A RETURNED assessment stays as it was; corrections go into a copy, and every submitted version is kept.

- Submitting and approving run the validation: every problem is listed at once, and the status doesn't change until none is left.

- Nothing is deleted. The history can't be edited.

## Publishing

- **Publish** (owner): re-runs the validation against the catalogue as it is now, then copies the final score, with the assessment's id, into the catalogue for every covered configuration. Earlier approved assessments of the same dimension that it fully covers become SUPERSEDED; their records, evidence and scores stay readable. An earlier approved assessment that also covers configurations this one doesn't is refused: split or replace it explicitly.

- **Withdraw** (owner, with a reason): clears the scores the assessment published (those cars become "not assessed", never 0) and marks it WITHDRAWN.

- A score in the catalogue always matches an APPROVED assessment that covers its configuration; the database refuses anything else.

- **Consistency check** (`PublishAssessmentMain check`, since V7) prints two sections:
  - **Problems** (the check fails, exit 1): a score a shopper could see that is wrong or unsupported. That is a published score that no longer matches its record (for example, the catalogue's engine for a configuration changed after the approval), or a score without an assessment outside the demo.
  - **Waiting to publish** (listed; the check doesn't fail): an approved assessment a covered configuration doesn't show yet, because it was never published there or an earlier approved score is still showing. If it can't be published as it stands (the catalogue changed after the approval), the line says why; revise or withdraw it (owner, 2026-12-31).

## Fuel economy: claims, mappings and selection (V5)

Fuel-economy figures are not scored by hand: they are copied from an EPA source record. What is curated is which record describes which configuration. The database enforces every rule below (see [ARCHITECTURE.md](ARCHITECTURE.md), Fuel-economy provenance). Until licensing is resolved, sources are development-only and exist only in DEMO and TEST catalogues; the REAL catalogue's MPG stays "not assessed".

1. **Powertrain claim** (owner only): `SELECT set_powertrain_claim(configuration id, 'GASOLINE' | 'CONVENTIONAL_HYBRID' | 'BEV' | 'PHEV', document, field and quoted value, applicability);` The evidence is the manufacturer document's title and URL (or an identifiable reference), the exact specification field with its quoted value, and the model year and configuration it applies to. Never a model or trim name, and never the cylinder count. The claim is curated evidence: it is not published or scored, and the selected record stays the authority for the published powertrain.

2. **Propose a mapping** (researcher or owner): `SELECT propose_fuel_economy_mapping(configuration id, record id, trim coverage note, engine note [, drivetrain resolution, transmission resolution]);` The notes are evidence for the owner, not an approval. When the record leaves the drivetrain or transmission ambiguous (for example "4-Wheel or All-Wheel Drive"), the matching resolution says how it was settled; when the record states it, no resolution is allowed and it must match.

3. **Decide** (owner only, with a note): `approve_fuel_economy_mapping(mapping, note)` or `reject_fuel_economy_mapping(mapping, note)`. Approval is refused unless the record's model year, drivetrain, transmission and cylinder count fit the configuration and its powertrain matches the claim.

4. **Select** (owner only): `SELECT select_fuel_economy_mapping(mapping);` copies the record's city and highway MPG exactly (a BEV or PHEV publishes none). Prefer an eligible fueleconomy.gov mapping; EPA Trends is a fallback, allowed only when no fueleconomy.gov mapping is eligible, and only for FINAL model years with original sticker values. Records from a PRELIMINARY year may be selected in DEMO and TEST; the status stays visible and never becomes FINAL. Differences between researched sources are kept (`SELECT * FROM fuel_economy_differences`).

5. **Clear or withdraw** (owner only, withdrawal with a reason): `clear_fuel_economy_selection(configuration)` or `withdraw_fuel_economy_mapping(mapping, reason)`. The configuration's fuel economy becomes "not assessed"; nothing else is chosen.

6. **Suspend** (owner only, with a reason kind and a reason): `SELECT suspend_fuel_economy('SOURCE' | 'RECORD' | 'MAPPING', id, 'SOURCE_CORRECTION' | 'CONFIGURATION_MISMATCH' | 'RELIABILITY_CONCERN', reason);` for a source correction, a discovered mismatch or a reliability concern. It clears every selection it reaches and lists them; the source data and its history stay as they were. After investigating, the owner deliberately selects a replacement (or none). `lift_fuel_economy_suspension(suspension, reason)` republishes nothing.

Every step runs in one transaction after `SELECT assessment_act_as('OWNER' | 'RESEARCHER', name, note);`, and every step is recorded in `fuel_economy_events`.

## Using sources

- Use an official API where one exists, under its terms (NHTSA's open-data APIs are used this way).
- Read and follow a site's terms of use and `robots.txt` before any automated access. Forums, Reddit, retailers, and manufacturers each have their own terms, and some forbid automated collection or require an approved API key. Until a site's terms have been checked and allow it, research there is done by reading pages, not by scraping.
- Store our own summaries and links, never copied posts or articles.
- **Owner-report sites** such as carcomplaints.com are research leads, read by hand. Their content is copyrighted and their reports are unverified accounts from site visitors, so a problem found there is confirmed in other sources before it counts as more than an isolated or repeated owner report. See [DATA_SOURCES.md](DATA_SOURCES.md).
- Store no personal data about posters (no usernames, no partial VINs).

## How it is built

```
research (AI-assisted, outside the app) -> sql/record_assessment.sql (DRAFT, then PROPOSED)
        -> owner review: sql/decide_assessment.sql (approve / reject / return)
        -> PublishAssessmentMain publish | withdraw | check -> catalogue score
```

- **Now (Stage 5):** the tables and rules are migrations `V3__assessment_records.sql`, `V4__assessment_publishing.sql`, `V6__rubric_version_1.sql` and `V7__check_split.sql` (see [ARCHITECTURE.md](ARCHITECTURE.md)). The psql templates record research and the owner's decision; `PublishAssessmentMain` publishes, withdraws, and runs the consistency check. The database enforces every rule, whoever writes. No dashboard, no automated research.

- **Later:** an automated research assistant that only uses sources whose terms allow it, and an admin page for reviewing proposals (with Stage 7's users and Stage 8's frontend). Both are out of scope for Stage 5.
