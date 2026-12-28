-- The owner's decision on one PROPOSED assessment (CURATION.md). Only the OWNER role can make these changes; each is
-- logged in assessment_events with your name and note.
--
-- Copy this file, keep ONE of the three choices below, replace every <...> value, and run it in psql:
--   psql -U postgres -h localhost -d car_dealership -f my_decision.sql
-- Then, for an approval, publish the score:
--   mvn -q compile exec:java -Dexec.mainClass=com.dealership.etl.PublishAssessmentMain -Dexec.args="<id> '<name>'"

\set ON_ERROR_STOP on
BEGIN;

SELECT assessment_act_as('OWNER', '<your name>', '<why: the reason for this decision>');

-- 1. Approve with your final score (1-100). Confidence is required with a score (the label stays until PR 3b).
UPDATE assessments SET status = 'APPROVED', final_score = <1-100>, confidence = '<LOW, MEDIUM or HIGH>'
WHERE id = <assessment id>;

-- 2. Reject it (it stays on record, never published):
-- UPDATE assessments SET status = 'REJECTED' WHERE id = <assessment id>;

-- 3. Return it for corrections. It stays as it was; the researcher continues on a copy:
-- UPDATE assessments SET status = 'RETURNED' WHERE id = <assessment id>;
-- and later, as the researcher (in a new transaction, after assessment_act_as('RESEARCHER', ...)):
-- SELECT revise_assessment(<assessment id>);   -- returns the new DRAFT's id

COMMIT;
