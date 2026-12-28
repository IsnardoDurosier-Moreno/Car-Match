-- Record one human-reviewed assessment as research (CURATION.md), then submit it for the owner's review.
-- The owner decides with sql/decide_assessment.sql; an approved one is published with PublishAssessmentMain.
--
-- Copy this file, replace every <...> value, and run it in psql:
--   psql -U postgres -h localhost -d car_dealership -f my_assessment.sql
-- Everything is in one transaction: a mistake anywhere leaves nothing behind.
--
-- Rules the database enforces (V3):
--   * Name the actor first (assessment_act_as); it lasts until COMMIT. Every status change is logged with it.
--   * A new assessment is a DRAFT. Its content (and everything under it) can change only while it is a DRAFT.
--   * Scope: each facet is SPECIFIED (give the value), ANY (give a written justification) or UNKNOWN (no value).
--   * Areas must belong to the dimension (see research_areas in V3). An area NOT_ASSESSED has no conclusion;
--     every other status needs one. Never invent findings to complete an area.
--   * Nothing is ever deleted; a source used by submitted research can't be edited (add a new one instead).
--   * Submitting runs the validation (V4) and lists every problem at once; check first with
--       SELECT * FROM assessment_problems(:assessment_id);
--     It needs: covered configurations that match the scope; no UNKNOWN facet; for reliability, a SPECIFIED engine
--     and transmission (the code preferred; without one, a justification of why the type identifies the variant,
--     or why the evidence applies across several variants); every research area of the dimension; the six
--     confidence factors; the overall label with its reasoning; enough DIRECT supporting evidence for each
--     SUPPORTED or LIMITED area and covered configuration (see CURATION.md).

\set ON_ERROR_STOP on
BEGIN;

SELECT assessment_act_as('RESEARCHER', '<your name, e.g. AI-assisted research>');

INSERT INTO assessments (dimension, title, year_from, year_to,
                         engine_scope, engine_id, engine_scope_note,
                         transmission_scope, transmission, transmission_code, transmission_scope_note,
                         drivetrain_scope, drivetrain, drivetrain_scope_note,
                         proposed_score, confidence, confidence_reasoning, summary, methodology_version)
VALUES ('<RELIABILITY or AFTERMARKET>',
        '<configuration in words, e.g. 2016-2021 Honda Civic, 1.5L turbo, CVT>',
        <first model year>, <last model year>,
        '<SPECIFIED, ANY or UNKNOWN>',
        <engine id from engines if SPECIFIED, else NULL>,
        <justification if ANY, else NULL>,
        '<SPECIFIED, ANY or UNKNOWN>',
        <'MANUAL', 'AUTOMATIC', 'CVT' or 'DCT' if SPECIFIED, else NULL>,
        <maker's transmission code (preferred), or NULL>,
        <justification if ANY, or (reliability) if SPECIFIED without a code; else NULL>,
        '<SPECIFIED, ANY or UNKNOWN>',
        <'FWD', 'RWD', 'AWD' or 'FOUR_WD' if SPECIFIED, else NULL>,
        <justification if ANY, else NULL>,
        <proposed score 1-100, or NULL>,
        <'LOW', 'MEDIUM' or 'HIGH': assigned by hand, never calculated>,
        '<why that confidence, in our own words (required with the label)>',
        '<research summary in our own words, including conflicts and limits>',
        '<rubric version, e.g. reliability-v1>')
RETURNING id \gset assessment_

-- The catalogue configurations (cars) it covers, by public id.
INSERT INTO assessment_configurations (assessment_id, configuration_id)
SELECT :assessment_id, id FROM configurations WHERE public_id IN ('<id>', '<id>');

-- One row per research area. Reliability: RECURRING_PROBLEMS, SEVERITY_AND_REPAIR_COST, AFFECTED_SCOPE_AND_FIXES,
-- LONG_TERM_OWNERSHIP. Aftermarket: PERFORMANCE_PARTS, COSMETIC_PARTS, FUNCTIONAL_PARTS, INDEPENDENT_MANUFACTURERS,
-- REPLACEMENT_PARTS, COMMUNITY, DOCUMENTATION, TUNING_SUPPORT.
INSERT INTO research_areas (assessment_id, dimension, area, status, conclusion, summary)
VALUES (:assessment_id, '<same dimension>', '<area>',
        '<SUPPORTED, LIMITED, NOT_ASSESSED or INCONCLUSIVE>',
        <'POSITIVE', 'NEGATIVE', 'MIXED' or 'INCONCLUSIVE'; NULL only if NOT_ASSESSED>,
        '<what this area found, or why it was not assessed>')
RETURNING id \gset area_

-- Every other area of the dimension, even if not researched (no findings are invented to complete one), e.g.:
-- INSERT INTO research_areas (assessment_id, dimension, area, status, summary) VALUES
--     (:assessment_id, 'RELIABILITY', 'LONG_TERM_OWNERSHIP', 'NOT_ASSESSED', '<why not assessed>');

-- A finding in that area, in our own words (never copied text).
INSERT INTO findings (research_area_id, statement)
VALUES (:area_id, '<finding>')
RETURNING id \gset finding_

-- A source (reuse an existing sources row instead if it is already recorded).
INSERT INTO sources (url, title, source_kind, accessed_on)
VALUES ('<https://...>', '<title>', '<RECALL, TSB, FORUM, REDDIT, REPAIR_DATA, ...>', '<date accessed>')
RETURNING id \gset source_

-- The evidence link: this source, for this finding, about this configuration.
INSERT INTO finding_evidence (finding_id, source_id, configuration_id, relation, direction, evidence_kind, basis, note)
SELECT :finding_id, :source_id, id,
       '<DIRECT or RELATED>', '<SUPPORTS or CONTRADICTS>',
       '<VERIFIED_TECHNICAL, REPEATED_INDEPENDENT, ISOLATED, SPECULATION or DUPLICATE>',
       '<REPORTED (the source states it) or SEARCHED (result of a deliberate search)>',
       '<note, or NULL>'
FROM configurations WHERE public_id = '<id>';

-- The six confidence factors: INDEPENDENCE, QUALITY, RECENCY, APPLICABILITY, CONFLICTS, GAPS.
INSERT INTO confidence_factors (assessment_id, factor, rating, note) VALUES
    (:assessment_id, 'INDEPENDENCE',  '<SUPPORTS, LIMITS or UNKNOWN>', '<note>'),
    (:assessment_id, 'QUALITY',       '<SUPPORTS, LIMITS or UNKNOWN>', '<note>'),
    (:assessment_id, 'RECENCY',       '<SUPPORTS, LIMITS or UNKNOWN>', '<note>'),
    (:assessment_id, 'APPLICABILITY', '<SUPPORTS, LIMITS or UNKNOWN>', '<note>'),
    (:assessment_id, 'CONFLICTS',     '<SUPPORTS, LIMITS or UNKNOWN>', '<note>'),
    (:assessment_id, 'GAPS',          '<SUPPORTS, LIMITS or UNKNOWN>', '<note>');

-- Submit it: from here on it is frozen. Leave this line out to keep working on the DRAFT later.
UPDATE assessments SET status = 'PROPOSED' WHERE id = :assessment_id;

COMMIT;
\echo Recorded assessment :assessment_id
