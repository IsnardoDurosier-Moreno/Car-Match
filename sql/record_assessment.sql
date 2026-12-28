-- Record one human-reviewed assessment (CURATION.md), then publish it with PublishAssessmentMain.
--
-- Copy this file, replace every <...> value, and run it in psql:
--   psql -U postgres -h localhost -d car_dealership -f my_assessment.sql
-- Everything is in one transaction: a mistake anywhere leaves nothing behind.
-- Status rules (enforced by the database): an APPROVED row needs final_score, confidence and reviewed_at.
-- Record it as PROPOSED first if the owner has not decided yet; change it to APPROVED only after review.

\set ON_ERROR_STOP on
BEGIN;

-- Assessments belong in the real catalogue (or a test database), never in the demo fixtures.
SELECT require_catalogue_kind('recording an assessment', 'REAL', 'TEST');

INSERT INTO assessments (dimension, configuration, proposed_score, final_score, confidence, summary,
                         status, methodology_version, prepared_by, reviewed_at)
VALUES ('<RELIABILITY or AFTERMARKET>',
        '<configuration in words, e.g. 2016-2021 Honda Civic, 1.5L turbo, CVT>',
        <proposed score 1-100, or NULL>,
        <final score 1-100, or NULL until decided>,
        '<LOW, MEDIUM or HIGH>',
        '<research summary in our own words, including conflicts and limits>',
        '<PROPOSED or APPROVED>',
        '<rubric version, e.g. reliability-v1>',
        '<who prepared it, e.g. AI-assisted research>',
        <review date like '2026-12-27', or NULL>)
RETURNING id \gset assessment_

-- The catalogue configurations (cars) it covers, by public id.
INSERT INTO assessment_configurations (assessment_id, configuration_id)
SELECT :assessment_id, id FROM configurations WHERE public_id IN ('<id>', '<id>');

-- One row per source: our own one-line finding, never copied text.
INSERT INTO assessment_sources (assessment_id, url, title, source_kind, evidence_kind, accessed_on, finding)
VALUES (:assessment_id, '<url>', '<title>', '<RECALL, TSB, FORUM, REDDIT, ...>',
        '<VERIFIED_TECHNICAL, REPEATED_INDEPENDENT, ISOLATED, SPECULATION or DUPLICATE>',
        '<date accessed>', '<finding>');

COMMIT;
\echo Recorded assessment :assessment_id
