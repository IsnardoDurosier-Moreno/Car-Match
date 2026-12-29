# Human-reviewed vehicle assessments (preliminary)

**Status: the record, validation and publishing rules below are approved and enforced by the database (V3, V4). The rubrics are still proposals.** No score is populated until the owner approves a rubric, and every published score is a decision the owner made.

CarMatch has two human-reviewed dimensions, both scored **1-100**:

| Dimension | 1 means | 100 means |
|---|---|---|
| Reliability | extremely poor | exceptionally reliable |
| Aftermarket support | virtually nonexistent | exceptionally extensive |

## Principles

1. **Research is assisted; decisions are human.** AI may gather and summarize evidence and propose a score with its reasoning. Only the owner sets a final score. A proposed score is never shown to shoppers or used in rankings.

2. **A score describes a configuration, not a car.** An assessment is about, for example, "2016-2021 Honda Civic with the 1.5L turbo and CVT": how that design tends to hold up. It says nothing about one used vehicle's condition, maintenance, accident history, or mileage. That would belong to an individual listing or a vehicle-history report, which CarMatch does not have. The shopper-facing explanation (Stage 8) must say so.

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

Every assessment has a model-year range and, for each facet (engine, transmission, drivetrain), a scope:

| Scope | Meaning |
|---|---|
| SPECIFIED | the exact value (an engine from the catalogue's `engines`, a transmission type and preferably its code, a drivetrain) |
| ANY | the evidence applies whatever the value; needs a written justification |
| UNKNOWN | not known; never approved, and never treated as ANY |

- **Reliability** needs a SPECIFIED engine and transmission. Drivetrain may be ANY with a justification.

- **Aftermarket support** may use ANY for any facet, with a justification.

- **Transmission identity (reliability).** An exact transmission code is preferred. A type without a code is allowed only when the type sufficiently identifies the relevant variant, with a written justification. If the covered configurations have several transmission variants, the justification must explain why the evidence applies across them. If the transmission is genuinely not known, the scope is UNKNOWN. NULL or missing information is never read as ANY: a configuration whose engine or transmission code is not known never matches a SPECIFIED one.

- **Coverage** is the explicit list of catalogue configurations the assessment applies to. Every covered configuration must match the scope (years, engine, transmission, code, drivetrain).

## Research areas

Each assessment records every area of its dimension. No weights are given to areas or categories, and no findings are invented to complete an area.

- **Reliability:** recurring problems; severity and repair cost; affected scope and fixes; long-term ownership (high-mileage experience, repair frequency, durability over time, recurring maintenance, age-related weaknesses).

- **Aftermarket support (eight categories, one overall score):** performance parts; cosmetic parts; functional parts; independent manufacturers; replacement parts; community; documentation; tuning support.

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

- **DIRECT** evidence is about a covered configuration; **RELATED** evidence is about a similar one. Related evidence is recorded but never authorizes publication, and reliability evidence is never applied across materially different transmission configurations without evidence of its own.

- **SUPPORTS** or **CONTRADICTS** the finding. Only supporting evidence counts toward a status; contradicting evidence is the record of a conflict.

- **Basis:** REPORTED (the source states it) or SEARCHED (the result of a deliberate search, such as a complaint count). A search that finds nothing is never positive evidence: a POSITIVE conclusion needs, for every covered configuration, counting evidence that was REPORTED.

## Confidence

Confidence is written, not calculated. Each assessment records:

- **Six factors**, each SUPPORTS, LIMITS or UNKNOWN, with a note: independence of the sources; their quality; recency; applicability to the configuration; conflicts; gaps.

- **An overall label**, LOW, MEDIUM or HIGH, assigned by hand alongside the factors, with written reasoning. No formula or numeric threshold produces it. If the owner changes the label on approval, the approval note says why.

The guide below is preliminary, a starting point for the label, not a rule:

| Level | Proposed meaning |
|---|---|
| High | several strong sources agree; affected years and configurations are clear |
| Medium | some strong sources, or many consistent weaker ones; some gaps |
| Low | little evidence, mostly isolated reports, or major conflicts |

## Proposed rubrics (for the owner's review)

These bands are a starting point to react to. Concrete thresholds such as repair-cost tiers are **left for the owner to set**; nothing here is final.

### Reliability (proposal)

| Band | Proposed description |
|---|---|
| 90-100 | no recurring serious problems in strong evidence; expected costs are routine maintenance |
| 75-89 | minor recurring issues with well-understood, inexpensive fixes |
| 60-74 | some recurring moderate issues, or one serious issue limited to specific years or parts |
| 40-59 | recurring moderate-to-serious issues in common configurations |
| 20-39 | widely reported major failures (engine, transmission, electrical) with expensive repairs |
| 1-19 | systemic, expensive, or safety-relevant failures across the configuration |

Factors the owner may want to weigh: severity, how often it occurs, repair cost (tiers to be set by the owner), affected scope (all versions vs one engine or year), whether a fix exists, and age and mileage when failures start.

### Aftermarket support (proposal)

| Band | Proposed description |
|---|---|
| 90-100 | huge choice of performance, cosmetic, and functional parts from many manufacturers; large, active community; extensive documentation and tuning support |
| 75-89 | broad choice in most categories; active community; good documentation |
| 60-74 | solid choice in some categories; parts and help findable with effort |
| 40-59 | limited choice, mostly maintenance and replacement parts; small community |
| 20-39 | few aftermarket parts; replacement parts sometimes hard to find |
| 1-19 | virtually no aftermarket; even replacement parts are scarce |

Factors: breadth by category (performance, cosmetic, functional), number of independent manufacturers, replacement parts availability, community size and activity, documentation, tuning support.

## Assessment record

Every assessment keeps:

- dimension (reliability or aftermarket support), a title in words, the year range, the scope of each facet with its justifications, and the catalogue configurations it covers

- the research areas with status, conclusion and summary; their findings, in our own words; and the evidence links (source, configuration, relation, direction, evidence kind, basis)

- sources: link, title, kind of source, date accessed; shared between assessments, and frozen once submitted research uses them

- the six confidence factors, the overall label and its reasoning, and the research summary, including conflicts and limits

- proposed score (from research) and the **final score** (owner's decision, set only on approval)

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

- **Consistency check:** lists every published score that no longer matches its record (for example, the catalogue's engine for a configuration changed after the approval), every score without an assessment outside the demo, and every approved assessment not published for a configuration it covers.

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
- Store no personal data about posters (no usernames, no partial VINs).

## How it is built

```
research (AI-assisted, outside the app) -> sql/record_assessment.sql (DRAFT, then PROPOSED)
        -> owner review: sql/decide_assessment.sql (approve / reject / return)
        -> PublishAssessmentMain publish | withdraw | check -> catalogue score
```

- **Now (Stage 5):** the tables and rules are migrations `V3__assessment_records.sql` and `V4__assessment_publishing.sql` (see [ARCHITECTURE.md](ARCHITECTURE.md)). The psql templates record research and the owner's decision; `PublishAssessmentMain` publishes, withdraws, and runs the consistency check. The database enforces every rule, whoever writes. No dashboard, no automated research.

- **Later:** an automated research assistant that only uses sources whose terms allow it, and an admin page for reviewing proposals (with Stage 7's users and Stage 8's frontend). Both are out of scope for Stage 5.
