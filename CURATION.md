# Human-reviewed vehicle assessments (preliminary)

**Status: draft for the owner's review.** The rubrics in this document are **proposals**. No score is populated until
the owner approves a rubric, and every published score is a decision the owner made.

CarMatch has two human-reviewed dimensions, both scored **1-100**:

| Dimension | 1 means | 100 means |
|---|---|---|
| Reliability | extremely poor | exceptionally reliable |
| Aftermarket support | virtually nonexistent | exceptionally extensive |

## Principles

1. **Research is assisted; decisions are human.** AI may gather and summarize evidence and propose a score with its
   reasoning. Only the owner sets a final score. A proposed score is never shown to shoppers or used in rankings.
2. **A score describes a configuration, not a car.** An assessment is about, for example, "2016-2021 Honda Civic with
   the 1.5L turbo and CVT": how that design tends to hold up. It says nothing about one used vehicle's condition,
   maintenance, accident history, or mileage. That would belong to an individual listing or a vehicle-history report,
   which CarMatch does not have. The shopper-facing explanation (Stage 8) must say so.
3. **Every score shows its evidence.** A final score keeps its research summary, sources, confidence, configuration,
   review date, and the rubric version it was scored against.
4. **Respect each source's terms.** Public visibility is not permission to scrape or republish. See
   [Using sources](#using-sources).

## Research questions

**Reliability**
- Which problems recur, and which mechanical weaknesses are known?
- How severe is each (safety, breakdown, drivability, comfort, cosmetic), and what does a repair typically cost?
- Which model years, engines, and transmissions are affected, and was the problem fixed (recall, technical service
  bulletin, revised part, redesign)?
- What do long-term owners report at high mileage?

**Aftermarket support**
- Are replacement and maintenance parts easy to get (manufacturer and independent)?
- Which aftermarket manufacturers support the car, and with what: performance, cosmetic, functional (suspension,
  lighting, towing, storage) parts?
- Is there an active community, with build threads, guides, and technical documentation (service manuals, wiring)?
- Is there tuning support (engine management software, tuners who know the platform)?

**Both:** where do findings conflict, and what are the limits of the evidence (few owners, one region, old data)?

## Weighing evidence

Each source used is classified. Only some kinds add weight.

| Kind | Meaning | Weight |
|---|---|---|
| Verified technical | recall, technical service bulletin, manufacturer documentation, a teardown or diagnosis by a qualified source | strong |
| Repeated independent | the same problem reported by different owners in separate threads or sites, with first-hand detail | strong when numerous |
| Isolated | one first-hand report | weak; noted, not scored on its own |
| Speculation | opinion or prediction without first-hand evidence | none; may point to what to verify |
| Duplicate | the same story re-posted, cross-posted, quoted, or summarized elsewhere | none beyond the original |

- **NHTSA complaints** are structured owner reports. They are de-duplicated by complaint number (`odiNumber`), and
  counts are not divided by sales volume, so a best-seller collects more. They are inputs to the research, not a score
  (see [DATA_SOURCES.md](DATA_SOURCES.md)).
- **Severity beats volume.** One verified transmission failure pattern matters more than many cosmetic complaints.
- **Fixes count.** A problem fixed by a recall, a revised part, or a later model year is scored for the years and
  configurations it actually affects.
- **Conflicts are recorded,** not averaged away.

## Confidence (proposed)

| Level | Proposed meaning |
|---|---|
| High | several strong sources agree; affected years and configurations are clear |
| Medium | some strong sources, or many consistent weaker ones; some gaps |
| Low | little evidence, mostly isolated reports, or major conflicts |

## Proposed rubrics (for the owner's review)

These bands are a starting point to react to. Concrete thresholds such as repair-cost tiers are **left for the owner
to set**; nothing here is final.

### Reliability (proposal)

| Band | Proposed description |
|---|---|
| 90-100 | no recurring serious problems in strong evidence; expected costs are routine maintenance |
| 75-89 | minor recurring issues with well-understood, inexpensive fixes |
| 60-74 | some recurring moderate issues, or one serious issue limited to specific years or parts |
| 40-59 | recurring moderate-to-serious issues in common configurations |
| 20-39 | widely reported major failures (engine, transmission, electrical) with expensive repairs |
| 1-19 | systemic, expensive, or safety-relevant failures across the configuration |

Factors the owner may want to weigh: severity, how often it occurs, repair cost (tiers to be set by the owner),
affected scope (all versions vs one engine or year), whether a fix exists, and age and mileage when failures start.

### Aftermarket support (proposal)

| Band | Proposed description |
|---|---|
| 90-100 | huge choice of performance, cosmetic, and functional parts from many manufacturers; large, active community; extensive documentation and tuning support |
| 75-89 | broad choice in most categories; active community; good documentation |
| 60-74 | solid choice in some categories; parts and help findable with effort |
| 40-59 | limited choice, mostly maintenance and replacement parts; small community |
| 20-39 | few aftermarket parts; replacement parts sometimes hard to find |
| 1-19 | virtually no aftermarket; even replacement parts are scarce |

Factors: breadth by category (performance, cosmetic, functional), number of independent manufacturers, replacement
parts availability, community size and activity, documentation, tuning support.

## Assessment record

Every assessment keeps (see the schema proposal for Stage 5 PR 2):

- dimension (reliability or aftermarket support)
- the configuration it covers, in words, and the catalogue trims it applies to
- proposed score and its reasoning (from research), and the **final score** (owner's decision)
- confidence
- research summary, in our own words, including conflicts and limits
- sources: link, title, kind of source, evidence kind (table above), date accessed, our one-line finding
- status: draft -> proposed -> approved, or rejected; an approved assessment is superseded, not edited, when the
  evidence changes
- rubric (methodology) version, review date, and who prepared it (e.g. "AI-assisted research", "owner")

Only an **approved** assessment's final score reaches the catalogue. A car with no approved assessment has **no
score**: the criterion is left out of that car's match (as for any criterion that can't be measured) and the
explanation says it has not been assessed yet. No placeholder is invented for real catalogue data. (The fixed test
data in `cars.csv` keeps its placeholder scores; it is test data, not the catalogue.)

## Using sources

- Use an official API where one exists, under its terms (NHTSA's open-data APIs are used this way).
- Read and follow a site's terms of use and `robots.txt` before any automated access. Forums, Reddit, retailers, and
  manufacturers each have their own terms, and some forbid automated collection or require an approved API key.
  Until a site's terms have been checked and allow it, research there is done by reading pages, not by scraping.
- Store our own summaries and links, never copied posts or articles.
- Store no personal data about posters (no usernames, no partial VINs).

## Intended architecture (not built yet)

```
research (AI-assisted, outside the app) -> research report + proposed score
        -> owner review (approve / reject / adjust) -> approved assessment -> catalogue score
```

- **Now (Stage 5):** the tables that hold assessments and their sources (`assessments`, `assessment_trims`,
  `assessment_sources`), a psql template to record one ([sql/record_assessment.sql](sql/record_assessment.sql)), and
  a command that publishes an approved one (`PublishAssessmentMain <id>`). Publishing refuses anything not APPROVED,
  copies the final score to the trims it covers in one transaction, and marks the approved assessment it replaces as
  SUPERSEDED. No dashboard, no automated research.
- **Later:** an automated research assistant that only uses sources whose terms allow it, and an admin page for
  reviewing proposals (with Stage 7's users and Stage 8's frontend). Both are out of scope for Stage 5.
