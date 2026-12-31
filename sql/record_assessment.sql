-- Record one human-reviewed assessment as research under rubric version 1 (CURATION.md), then submit it for the
-- owner's review. The owner decides with sql/decide_assessment.sql; an approved one is published with
-- PublishAssessmentMain.
--
-- Copy this file, replace every <...> value, and run it in psql:
--   psql -U postgres -h localhost -d car_dealership -f my_assessment.sql
-- Everything is in one transaction: a mistake anywhere leaves nothing behind.
--
-- Rules the database enforces (V3, V4, V6):
--   * Name the actor first (assessment_act_as); it lasts until COMMIT. Every status change is logged with it.
--   * A new assessment is a DRAFT. Its content (and everything under it) can change only while it is a DRAFT.
--   * Reliability: ONE model year (first = last), and engine, transmission and drivetrain all SPECIFIED, with the
--     engine from engines (it carries its code) and the transmission code. Aftermarket: one generation (a year
--     range) with a written justification (generation_note); any facet may be ANY with a justification.
--   * Every area of the dimension is recorded, assessed (SUPPORTED or LIMITED, with a conclusion that is not
--     INCONCLUSIVE) and scored (proposed_score, a whole number 1-100), before submission. Never invent findings.
--   * The assessment's score is calculated by the database at submission, never typed: reliability, the harmonic
--     mean of the seven areas; aftermarket, the average of the eight categories, held to replacement parts + 25.
--   * You choose the band the score falls into (band: 90, 75, 60, 40, 20 or 1). A score of 90 or more, or the
--     90-100 band, needs the HIGH confidence label. To see the score before submitting, once every area is scored:
--       SELECT assessment_rubric_score(:assessment_id, false);
--   * Nothing is ever deleted; a source used by submitted research can't be edited (add a new one instead).
--   * Submitting runs the validation and lists every problem at once; check first with
--       SELECT * FROM assessment_problems(:assessment_id);
--     and see which areas still have no REPORTED evidence (research them further; a flag never blocks by itself,
--     but such an area can't be concluded POSITIVE):
--       SELECT * FROM assessment_research_flags(:assessment_id);
--   * Repair-cost tiers (CURATION.md) are guidance for scoring an area; nothing records or checks them.

\set ON_ERROR_STOP on
BEGIN;

SELECT assessment_act_as('RESEARCHER', '<your name, e.g. AI-assisted research>');

INSERT INTO assessments (dimension, title, year_from, year_to, generation_note,
                         engine_scope, engine_id, engine_scope_note,
                         transmission_scope, transmission, transmission_code, transmission_scope_note,
                         drivetrain_scope, drivetrain, drivetrain_scope_note,
                         confidence, confidence_reasoning, band, summary, methodology_version)
VALUES ('<RELIABILITY or AFTERMARKET>',
        '<configuration in words, e.g. 2018 Honda Civic, L15B7 1.5L turbo, CVT, FWD>',
        <model year (reliability), or the generation's first year>,
        <the same model year (reliability), or the generation's last year>,
        <aftermarket: why this year range is one generation; reliability: NULL>,
        '<SPECIFIED, ANY or UNKNOWN>',
        <engine id from engines if SPECIFIED, else NULL>,
        <justification if ANY, else NULL>,
        '<SPECIFIED, ANY or UNKNOWN>',
        <'MANUAL', 'AUTOMATIC', 'CVT' or 'DCT' if SPECIFIED, else NULL>,
        <maker's transmission code (required for reliability), or NULL>,
        <justification if ANY, else NULL>,
        '<SPECIFIED, ANY or UNKNOWN>',
        <'FWD', 'RWD', 'AWD' or 'FOUR_WD' if SPECIFIED, else NULL>,
        <justification if ANY, else NULL>,
        <'LOW', 'MEDIUM' or 'HIGH': assigned by hand, never calculated>,
        '<why that confidence, in our own words (required with the label)>',
        <the band the score falls into: 90, 75, 60, 40, 20 or 1>,
        '<research summary in our own words, including conflicts and limits>',
        '1')
RETURNING id \gset assessment_

-- The catalogue configurations (cars) it covers, by public id.
INSERT INTO assessment_configurations (assessment_id, configuration_id)
SELECT :assessment_id, id FROM configurations WHERE public_id IN ('<id>', '<id>');

-- One row per area, every one of them. Reliability: ENGINE, TRANSMISSION, COOLING_SYSTEM, ELECTRICAL_ARCHITECTURE,
-- CHASSIS_AND_SUSPENSION, BRAKES, MAINTENANCE_DEMANDS. Aftermarket: PERFORMANCE_PARTS, COSMETIC_PARTS,
-- FUNCTIONAL_PARTS, INDEPENDENT_MANUFACTURERS, REPLACEMENT_PARTS, COMMUNITY, DOCUMENTATION, TUNING_SUPPORT.
INSERT INTO research_areas (assessment_id, dimension, area, status, conclusion, summary, proposed_score, shopper_note)
VALUES (:assessment_id, '<same dimension>', '<area>',
        '<SUPPORTED or LIMITED>',
        '<POSITIVE, NEGATIVE or MIXED>',
        '<what this area found, and why a low score is low>',
        <the area's score, a whole number 1-100, read from the band table for this area>,
        <one line for shoppers if this area is worth mentioning, else NULL>)
RETURNING id \gset area_

-- A finding in that area, in our own words (never copied text).
INSERT INTO findings (research_area_id, statement)
VALUES (:area_id, '<finding>')
RETURNING id \gset finding_

-- A source (reuse an existing sources row instead if it is already recorded).
INSERT INTO sources (url, title, source_kind, accessed_on)
VALUES ('<https://...>', '<title>', '<RECALL, TSB, FORUM, REDDIT, REPAIR_DATA, ...>', '<date accessed>')
RETURNING id \gset source_

-- The evidence link: this source, for this finding, about this configuration. For reliability, evidence about another
-- car or model year with exactly the same engine code and transmission code is DIRECT; one matching code is RELATED.
INSERT INTO finding_evidence (finding_id, source_id, configuration_id, relation, direction, evidence_kind, basis, note)
SELECT :finding_id, :source_id, id,
       '<DIRECT or RELATED>', '<SUPPORTS or CONTRADICTS>',
       '<VERIFIED_TECHNICAL, REPEATED_INDEPENDENT, ISOLATED, SPECULATION or DUPLICATE>',
       '<REPORTED (the source states it) or SEARCHED (result of a deliberate search)>',
       '<note, or NULL>'
FROM configurations WHERE public_id = '<id>';

-- Reliability only, if worth knowing: a body, rust or paint concern for shoppers (one line; not scored).
-- INSERT INTO assessment_notes (assessment_id, dimension, topic, note)
-- VALUES (:assessment_id, 'RELIABILITY', '<BODY, RUST or PAINT>', '<one line>');

-- The six confidence factors: INDEPENDENCE, QUALITY, RECENCY, APPLICABILITY, CONFLICTS, GAPS.
INSERT INTO confidence_factors (assessment_id, factor, rating, note) VALUES
    (:assessment_id, 'INDEPENDENCE',  '<SUPPORTS, LIMITS or UNKNOWN>', '<note>'),
    (:assessment_id, 'QUALITY',       '<SUPPORTS, LIMITS or UNKNOWN>', '<note>'),
    (:assessment_id, 'RECENCY',       '<SUPPORTS, LIMITS or UNKNOWN>', '<note>'),
    (:assessment_id, 'APPLICABILITY', '<SUPPORTS, LIMITS or UNKNOWN>', '<note>'),
    (:assessment_id, 'CONFLICTS',     '<SUPPORTS, LIMITS or UNKNOWN>', '<note>'),
    (:assessment_id, 'GAPS',          '<SUPPORTS, LIMITS or UNKNOWN>', '<note>');

-- Submit it: from here on it is frozen, and its proposed score is calculated. Leave this line out to keep working
-- on the DRAFT later.
UPDATE assessments SET status = 'PROPOSED' WHERE id = :assessment_id;

COMMIT;
SELECT id, status, proposed_score, band FROM assessments WHERE id = :assessment_id;
