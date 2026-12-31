-- V6: the database enforces rubric version 1 (CURATION.md, "Rubrics, version 1"; the owner's decisions of 2026-12-30
-- and 2026-12-31 in PROGRESS.md). Stage 5, item 16.
--
-- What changes, on top of the V3 records and the V4 validation and publishing:
--   * Scope. Reliability: one model year (year_from = year_to); engine, transmission AND drivetrain SPECIFIED; the
--     transmission code is required (an engine row always has its code). Aftermarket: one generation, whose year
--     range needs a written justification (generation_note).
--   * Research areas. Reliability's four research-style areas become the seven parts of the car: ENGINE,
--     TRANSMISSION, COOLING_SYSTEM, ELECTRICAL_ARCHITECTURE, CHASSIS_AND_SUSPENSION, BRAKES, MAINTENANCE_DEMANDS.
--     The eight aftermarket categories stay. Every area is assessed (SUPPORTED or LIMITED, with a conclusion that is
--     not INCONCLUSIVE) and scored before submission.
--   * Area scores. Each area has a proposed score (whole number 1-100, the researcher's), a final score (the owner's,
--     set only on approval; the proposed one unless the owner changes it) and an optional one-line shopper note.
--   * The score is calculated, never typed. Reliability: the harmonic mean of the seven area scores. Aftermarket: the
--     average of the eight category scores, but no more than replacement parts + 25. Not rounded (NUMERIC). The
--     proposed score is calculated at submission, the final score at approval; both are refused if written by hand.
--   * Band and cap. The researcher records the band the score falls into (its lowest score: 90, 75, 60, 40, 20 or
--     1); the owner may change it on approval. A score of 90 or more, or the 90-100 band, needs the HIGH confidence
--     label: otherwise submission and approval are refused (owner, 2026-12-31: refuse, never hold the score at 89.99).
--   * Evidence. For reliability, evidence about any configuration with exactly the same engine and transmission
--     codes counts as DIRECT for every covered configuration (evidence carries over; scores don't).
--   * Flags. assessment_research_flags(id) lists, without failing, every area with no REPORTED evidence for a covered
--     configuration: the reviewer researches it further. The V4 rule stays: such an area can't be POSITIVE.
--   * "Worth knowing" notes (assessment_notes): one-line body, rust or paint notes for shoppers, not scored.
--   * Approving is approve_assessment(id, area scores, confidence, band): one call sets the final area scores and the
--     status together. A plain UPDATE to APPROVED is refused.
--   * car_specs.reliability_score and aftermarket_support become NUMERIC, so a published score keeps its decimals.
--
-- Repair-cost tiers are reviewer guidance only (owner, 2026-12-31): nothing here records or checks them.
--
-- Flyway runs this file in one transaction: a failure anywhere leaves the database at V5, unchanged. There is no undo
-- migration; recovery after a successful V6 is restoring the pg_dump backup (ARCHITECTURE.md, Migrations).

-- 0. Refuse to convert assessments. V3/V4 records follow the old draft rubric (other areas, a typed score, year
--    ranges); converting them would invent area scores. No database held any assessment when V6 was written.
DO $$
DECLARE
    existing BIGINT;
BEGIN
    SELECT count(*) INTO existing FROM assessments;
    IF existing > 0 THEN
        RAISE EXCEPTION 'V6 refused: % assessment(s) follow the old draft rubric and can''t be converted without '
            'inventing area scores', existing
            USING HINT = 'Back up (pg_dump), decide with the owner how to re-record them under rubric version 1, '
                      || 'then migrate. Nothing was changed.';
    END IF;
END $$;

-- 1. Assessments: rubric version, years, generation, band; calculated scores keep their decimals.
ALTER TABLE assessments ALTER COLUMN proposed_score TYPE NUMERIC;   -- the V3 CHECKs (1-100) stay
ALTER TABLE assessments ALTER COLUMN final_score TYPE NUMERIC;
ALTER TABLE assessments ADD COLUMN generation_note TEXT;
ALTER TABLE assessments ADD COLUMN band INTEGER CHECK (band IN (90, 75, 60, 40, 20, 1));

COMMENT ON COLUMN assessments.proposed_score IS
    'Calculated by the database at submission from the proposed area scores (rubric version 1); never typed.';
COMMENT ON COLUMN assessments.final_score IS
    'Calculated by the database at approval from the final area scores (rubric version 1); never typed.';
COMMENT ON COLUMN assessments.band IS
    'The band the score falls into, by its lowest score (90, 75, 60, 40, 20 or 1); chosen by the reviewer.';
COMMENT ON COLUMN assessments.generation_note IS
    'Aftermarket only: why the year range is one generation (parts fit every year of it).';

ALTER TABLE assessments ADD CONSTRAINT assessments_rubric_version CHECK (methodology_version = '1');
ALTER TABLE assessments ADD CONSTRAINT assessments_one_model_year
    CHECK (dimension <> 'RELIABILITY' OR year_from = year_to);
ALTER TABLE assessments ADD CONSTRAINT assessments_generation_note
    CHECK ((dimension = 'AFTERMARKET') = (generation_note IS NOT NULL)
           AND (generation_note IS NULL OR btrim(generation_note) <> ''));

-- 2. Research areas: the seven reliability areas; scores and the shopper note.
ALTER TABLE research_areas DROP CONSTRAINT research_areas_area;
ALTER TABLE research_areas ADD CONSTRAINT research_areas_area CHECK (
    (dimension = 'RELIABILITY' AND area IN ('ENGINE', 'TRANSMISSION', 'COOLING_SYSTEM', 'ELECTRICAL_ARCHITECTURE',
                                            'CHASSIS_AND_SUSPENSION', 'BRAKES', 'MAINTENANCE_DEMANDS'))
    OR (dimension = 'AFTERMARKET' AND area IN ('PERFORMANCE_PARTS', 'COSMETIC_PARTS', 'FUNCTIONAL_PARTS',
                                               'INDEPENDENT_MANUFACTURERS', 'REPLACEMENT_PARTS', 'COMMUNITY',
                                               'DOCUMENTATION', 'TUNING_SUPPORT')));
-- NUMERIC with a whole-number CHECK, not INTEGER: PostgreSQL would silently round a typed 70.5 into an INTEGER
-- column, and area scores are whole numbers that are never rounded (owner, 2026-12-31). 70.5 is refused instead.
ALTER TABLE research_areas ADD COLUMN proposed_score NUMERIC
    CONSTRAINT research_areas_proposed_score CHECK (proposed_score BETWEEN 1 AND 100
                                                    AND proposed_score = trunc(proposed_score));
ALTER TABLE research_areas ADD COLUMN final_score NUMERIC
    CONSTRAINT research_areas_final_score CHECK (final_score BETWEEN 1 AND 100 AND final_score = trunc(final_score));
ALTER TABLE research_areas ADD COLUMN shopper_note TEXT
    CHECK (shopper_note IS NULL OR (btrim(shopper_note) <> '' AND shopper_note !~ '[\r\n]'));

COMMENT ON COLUMN research_areas.proposed_score IS 'The researcher''s score for this area, 1-100 (whole number).';
COMMENT ON COLUMN research_areas.final_score IS
    'The owner''s score for this area, set only by approve_assessment (the proposed score unless changed).';
COMMENT ON COLUMN research_areas.shopper_note IS 'One line for shoppers when the area is worth mentioning.';

-- The areas of each dimension, in their fixed order.
CREATE FUNCTION assessment_areas(target_dimension TEXT) RETURNS TEXT[]
LANGUAGE sql IMMUTABLE AS $$
    SELECT CASE target_dimension
        WHEN 'RELIABILITY' THEN ARRAY['ENGINE', 'TRANSMISSION', 'COOLING_SYSTEM', 'ELECTRICAL_ARCHITECTURE',
                                      'CHASSIS_AND_SUSPENSION', 'BRAKES', 'MAINTENANCE_DEMANDS']
        WHEN 'AFTERMARKET' THEN ARRAY['PERFORMANCE_PARTS', 'COSMETIC_PARTS', 'FUNCTIONAL_PARTS',
                                      'INDEPENDENT_MANUFACTURERS', 'REPLACEMENT_PARTS', 'COMMUNITY', 'DOCUMENTATION',
                                      'TUNING_SUPPORT']
    END
$$;

-- 3. "Worth knowing" notes: body, rust and paint are not scored, but a known concern can be noted for shoppers.
CREATE TABLE assessment_notes (
    id              SERIAL PRIMARY KEY,
    assessment_id   INTEGER NOT NULL,
    dimension       VARCHAR(20) NOT NULL CHECK (dimension = 'RELIABILITY'),
    topic           VARCHAR(20) NOT NULL CHECK (topic IN ('BODY', 'RUST', 'PAINT')),
    note            TEXT NOT NULL CHECK (btrim(note) <> '' AND note !~ '[\r\n]'),
    FOREIGN KEY (assessment_id, dimension) REFERENCES assessments(id, dimension)
);
CREATE INDEX idx_assessment_notes_assessment ON assessment_notes(assessment_id);

CREATE TRIGGER assessment_notes_draft_only BEFORE INSERT OR UPDATE OR DELETE ON assessment_notes
    FOR EACH ROW EXECUTE FUNCTION assessment_content_only_in_draft();
CREATE TRIGGER assessment_notes_no_truncate BEFORE TRUNCATE ON assessment_notes
    FOR EACH STATEMENT EXECUTE FUNCTION assessment_records_are_kept();

-- 4. The score of rubric version 1, from the proposed (decided = false) or final (decided = true) area scores. NULL
--    until every area of the dimension has that score. Reliability: the harmonic mean, n / (1/a1 + ... + 1/an),
--    computed as n*P / (P/a1 + ... + P/an) with P the product of the scores: every P/ai is a whole number, so the
--    single division is the only inexact step (PostgreSQL keeps at least 16 significant digits). Aftermarket:
--    least(average, replacement parts + 25); the average of eight whole numbers is exact. trim_scale drops trailing
--    zeros, so 82 is stored as 82, not 82.00000000000000000000. Nothing is rounded.
CREATE FUNCTION assessment_rubric_score(target_id INTEGER, decided BOOLEAN) RETURNS NUMERIC
LANGUAGE plpgsql STABLE AS $$
DECLARE
    target_dimension TEXT;
    scores NUMERIC[];
    expected INTEGER;
    product NUMERIC := 1;
    denominator NUMERIC := 0;
    s NUMERIC;
    replacement NUMERIC;
BEGIN
    SELECT dimension INTO target_dimension FROM assessments WHERE id = target_id;
    expected := array_length(assessment_areas(target_dimension), 1);
    SELECT array_agg(CASE WHEN decided THEN final_score ELSE proposed_score END),
           max(CASE WHEN area = 'REPLACEMENT_PARTS' THEN CASE WHEN decided THEN final_score ELSE proposed_score END END)
    INTO scores, replacement
    FROM research_areas
    WHERE assessment_id = target_id AND area = ANY (assessment_areas(target_dimension));
    IF coalesce(array_length(scores, 1), 0) <> expected OR array_position(scores, NULL) IS NOT NULL THEN
        RETURN NULL;
    END IF;

    IF target_dimension = 'RELIABILITY' THEN
        FOREACH s IN ARRAY scores LOOP
            product := product * s;
        END LOOP;
        FOREACH s IN ARRAY scores LOOP
            denominator := denominator + product / s;
        END LOOP;
        RETURN trim_scale(expected * product / denominator);
    END IF;
    RETURN trim_scale(least((SELECT sum(x) FROM unnest(scores) AS x) / expected, replacement + 25));
END $$;

-- 5. Evidence that applies to a covered configuration: about that configuration itself, or, for reliability, about any
--    configuration with exactly the scope's engine and transmission codes (owner, 2026-12-30: same codes = DIRECT).
CREATE FUNCTION assessment_evidence_applies(a assessments, evidence_configuration INTEGER, covered INTEGER)
    RETURNS BOOLEAN
LANGUAGE sql STABLE AS $$
    SELECT evidence_configuration = covered
        OR (a.dimension = 'RELIABILITY' AND a.engine_id IS NOT NULL AND a.transmission_code IS NOT NULL
            AND EXISTS (SELECT 1 FROM configurations ec
                        WHERE ec.id = evidence_configuration
                          AND ec.engine_id = a.engine_id AND ec.transmission_code = a.transmission_code))
$$;

-- 6. Validation, rubric version 1. One sentence per problem, in a fixed order; none = valid. Submitting, approving,
--    publishing and the consistency check all use it.
CREATE OR REPLACE FUNCTION assessment_problems(target_id INTEGER) RETURNS SETOF TEXT
LANGUAGE plpgsql STABLE AS $$
DECLARE
    a assessments%ROWTYPE;
    expected_areas TEXT[];
    missing TEXT[];
    cfg RECORD;
    area_row research_areas%ROWTYPE;
    counting TEXT[];
    facet TEXT;
    facet_scope TEXT;
    decided BOOLEAN;
    score NUMERIC;
BEGIN
    SELECT * INTO a FROM assessments WHERE id = target_id;
    IF NOT FOUND THEN
        RETURN NEXT format('no assessment with id %s', target_id);
        RETURN;
    END IF;
    decided := a.status IN ('APPROVED', 'SUPERSEDED', 'WITHDRAWN');
    expected_areas := assessment_areas(a.dimension);

    -- Coverage.
    IF NOT EXISTS (SELECT 1 FROM assessment_configurations WHERE assessment_id = target_id) THEN
        RETURN NEXT 'it covers no configurations (add rows to assessment_configurations)';
    END IF;

    -- Scope: UNKNOWN is never approved. Reliability needs every facet SPECIFIED (owner, 2026-12-31: the drivetrain
    -- too); aftermarket may use ANY with a justification (a CHECK constraint requires the justification).
    FOREACH facet IN ARRAY ARRAY['engine', 'transmission', 'drivetrain'] LOOP
        facet_scope := CASE facet WHEN 'engine' THEN a.engine_scope WHEN 'transmission' THEN a.transmission_scope
                                  ELSE a.drivetrain_scope END;
        IF facet_scope = 'UNKNOWN' THEN
            RETURN NEXT format('%s scope is UNKNOWN; an unknown facet is never approved', facet);
        ELSIF facet_scope = 'ANY' AND a.dimension = 'RELIABILITY' THEN
            RETURN NEXT format('%s scope is ANY; reliability needs a SPECIFIED %s', facet, facet);
        END IF;
    END LOOP;

    -- Both powertrain codes (owner, 2026-12-30, C3). An engines row always has its code; the transmission code is
    -- given on the assessment, and every covered configuration must have the same one (below).
    IF a.dimension = 'RELIABILITY' AND a.transmission_scope = 'SPECIFIED' AND a.transmission_code IS NULL THEN
        RETURN NEXT 'transmission: reliability needs the transmission code (transmission_code), not only the type';
    END IF;

    -- Every covered configuration must match the scope. NULL (not known) never matches a SPECIFIED value.
    FOR cfg IN
        SELECT c.id, c.public_id, my.year, c.engine_id, c.transmission, c.transmission_code, c.drivetrain
        FROM assessment_configurations ac
        JOIN configurations c ON c.id = ac.configuration_id
        JOIN trims t ON t.id = c.trim_id
        JOIN model_years my ON my.id = t.model_year_id
        WHERE ac.assessment_id = target_id
        ORDER BY c.public_id COLLATE "C"
    LOOP
        IF cfg.year NOT BETWEEN a.year_from AND a.year_to THEN
            RETURN NEXT format('configuration %s is model year %s, outside %s',
                cfg.public_id, cfg.year,
                CASE WHEN a.year_from = a.year_to THEN a.year_from::TEXT ELSE a.year_from || '-' || a.year_to END);
        END IF;
        IF a.engine_scope = 'SPECIFIED' AND cfg.engine_id IS DISTINCT FROM a.engine_id THEN
            RETURN NEXT format('configuration %s has %s, not the specified engine', cfg.public_id,
                CASE WHEN cfg.engine_id IS NULL THEN 'an unknown engine' ELSE 'another engine' END);
        END IF;
        IF a.transmission_scope = 'SPECIFIED' AND cfg.transmission <> a.transmission THEN
            RETURN NEXT format('configuration %s has a %s transmission, not %s',
                cfg.public_id, cfg.transmission, a.transmission);
        END IF;
        IF a.transmission_scope = 'SPECIFIED' AND a.transmission_code IS NOT NULL
           AND cfg.transmission_code IS DISTINCT FROM a.transmission_code THEN
            RETURN NEXT format('configuration %s has transmission code %s, not %s', cfg.public_id,
                coalesce(cfg.transmission_code, 'unknown'), a.transmission_code);
        END IF;
        IF a.drivetrain_scope = 'SPECIFIED' AND cfg.drivetrain <> a.drivetrain THEN
            RETURN NEXT format('configuration %s is %s, not %s', cfg.public_id, cfg.drivetrain, a.drivetrain);
        END IF;
    END LOOP;

    -- Every area of the dimension is recorded, assessed and scored (owner: every area, at submission).
    SELECT array_agg(e ORDER BY ord) INTO missing
    FROM unnest(expected_areas) WITH ORDINALITY AS x(e, ord)
    WHERE e NOT IN (SELECT area FROM research_areas WHERE assessment_id = target_id);
    IF missing IS NOT NULL THEN
        RETURN NEXT format('research areas not recorded: %s', array_to_string(missing, ', '));
    END IF;
    FOR area_row IN
        SELECT * FROM research_areas WHERE assessment_id = target_id ORDER BY array_position(expected_areas, area)
    LOOP
        IF area_row.status IN ('NOT_ASSESSED', 'INCONCLUSIVE') THEN
            RETURN NEXT format('%s is %s; every area is assessed (SUPPORTED or LIMITED) and scored before submission',
                area_row.area, area_row.status);
        ELSIF area_row.conclusion = 'INCONCLUSIVE' THEN
            RETURN NEXT format('%s concludes INCONCLUSIVE; every area reaches a conclusion before submission',
                area_row.area);
        END IF;
        IF area_row.proposed_score IS NULL THEN
            RETURN NEXT format('%s has no score (proposed_score, 1-100)', area_row.area);
        END IF;
        IF decided AND area_row.final_score IS NULL THEN
            RETURN NEXT format('%s has no final score', area_row.area);
        END IF;
    END LOOP;

    -- The six confidence factors, and the overall label with its reasoning (a CHECK requires the reasoning).
    SELECT array_agg(f ORDER BY ord) INTO missing
    FROM unnest(ARRAY['INDEPENDENCE', 'QUALITY', 'RECENCY', 'APPLICABILITY', 'CONFLICTS', 'GAPS'])
         WITH ORDINALITY AS x(f, ord)
    WHERE f NOT IN (SELECT factor FROM confidence_factors WHERE assessment_id = target_id);
    IF missing IS NOT NULL THEN
        RETURN NEXT format('confidence factors not recorded: %s', array_to_string(missing, ', '));
    END IF;
    IF a.confidence IS NULL THEN
        RETURN NEXT 'no overall confidence (LOW, MEDIUM or HIGH, with its reasoning)';
    END IF;

    -- Band and cap (owner, 2026-12-30, F4 option a; 2026-12-31: refuse, never hold the score below 90).
    IF a.band IS NULL THEN
        RETURN NEXT 'no band: choose the band description the score falls into (band: 90, 75, 60, 40, 20 or 1)';
    ELSIF a.band = 90 AND a.confidence IS DISTINCT FROM 'HIGH' THEN
        RETURN NEXT format('the 90-100 band needs the HIGH confidence label (confidence is %s)',
            coalesce(a.confidence, 'not set'));
    END IF;
    score := assessment_rubric_score(target_id, decided);
    IF score >= 90 AND a.confidence IS DISTINCT FROM 'HIGH' THEN
        RETURN NEXT format('the score is %s; a score of 90 or more needs the HIGH confidence label (confidence is %s)',
            score, coalesce(a.confidence, 'not set'));
    END IF;

    -- Direct evidence is about a covered configuration, or (reliability) one with the same engine and transmission
    -- codes. Anything else is RELATED.
    FOR cfg IN
        SELECT DISTINCT c.public_id
        FROM research_areas ra
        JOIN findings f ON f.research_area_id = ra.id
        JOIN finding_evidence fe ON fe.finding_id = f.id
        JOIN configurations c ON c.id = fe.configuration_id
        WHERE ra.assessment_id = target_id AND fe.relation = 'DIRECT'
          AND NOT EXISTS (SELECT 1 FROM assessment_configurations ac
                          WHERE ac.assessment_id = target_id
                            AND assessment_evidence_applies(a, fe.configuration_id, ac.configuration_id))
        ORDER BY c.public_id
    LOOP
        RETURN NEXT format('DIRECT evidence is about %s, which this assessment does not cover%s (cover it, or mark the '
            || 'evidence RELATED)', cfg.public_id,
            CASE WHEN a.dimension = 'RELIABILITY' THEN ' and whose engine and transmission codes differ' ELSE '' END);
    END LOOP;

    -- Area status (D4): SUPPORTED needs verified technical or repeated independent DIRECT supporting evidence for
    -- every covered configuration; LIMITED also accepts isolated reports. A POSITIVE conclusion needs, per
    -- configuration, counting evidence that was REPORTED: a search that finds nothing is never positive evidence.
    FOR area_row IN
        SELECT * FROM research_areas WHERE assessment_id = target_id AND status IN ('SUPPORTED', 'LIMITED')
        ORDER BY array_position(expected_areas, area)
    LOOP
        counting := CASE area_row.status
            WHEN 'SUPPORTED' THEN ARRAY['VERIFIED_TECHNICAL', 'REPEATED_INDEPENDENT']
            ELSE ARRAY['VERIFIED_TECHNICAL', 'REPEATED_INDEPENDENT', 'ISOLATED'] END;
        FOR cfg IN
            SELECT c.id, c.public_id
            FROM assessment_configurations ac JOIN configurations c ON c.id = ac.configuration_id
            WHERE ac.assessment_id = target_id
            ORDER BY c.public_id COLLATE "C"
        LOOP
            IF NOT EXISTS (
                SELECT 1 FROM findings f JOIN finding_evidence fe ON fe.finding_id = f.id
                WHERE f.research_area_id = area_row.id AND assessment_evidence_applies(a, fe.configuration_id, cfg.id)
                  AND fe.relation = 'DIRECT' AND fe.direction = 'SUPPORTS' AND fe.evidence_kind = ANY (counting)) THEN
                RETURN NEXT format('%s is %s but has no %s DIRECT supporting evidence for %s',
                    area_row.area, area_row.status,
                    CASE area_row.status WHEN 'SUPPORTED' THEN 'verified technical or repeated independent'
                                         ELSE 'verified technical, repeated independent or isolated' END,
                    cfg.public_id);
            ELSIF area_row.conclusion = 'POSITIVE' AND NOT EXISTS (
                SELECT 1 FROM findings f JOIN finding_evidence fe ON fe.finding_id = f.id
                WHERE f.research_area_id = area_row.id AND assessment_evidence_applies(a, fe.configuration_id, cfg.id)
                  AND fe.relation = 'DIRECT' AND fe.direction = 'SUPPORTS' AND fe.evidence_kind = ANY (counting)
                  AND fe.basis = 'REPORTED') THEN
                RETURN NEXT format('%s concludes POSITIVE for %s from searches only; an absence of reported problems '
                    || 'is never positive evidence', area_row.area, cfg.public_id);
            END IF;
        END LOOP;
    END LOOP;
END $$;

-- 7. Flags (owner, 2026-12-30, F2): areas with no REPORTED evidence for a covered configuration. Listed for the
--    reviewer to research further (AI-assisted); never a problem by itself, and never a default score.
CREATE FUNCTION assessment_research_flags(target_id INTEGER) RETURNS TABLE (area TEXT, flag TEXT)
LANGUAGE sql STABLE AS $$
    SELECT ra.area::TEXT,
           format('no REPORTED evidence for %s yet: research it further (AI-assisted); until reported evidence turns '
                  || 'up, the area can''t be concluded POSITIVE', c.public_id)
    FROM assessments a
    JOIN research_areas ra ON ra.assessment_id = a.id
    JOIN assessment_configurations ac ON ac.assessment_id = a.id
    JOIN configurations c ON c.id = ac.configuration_id
    WHERE a.id = target_id
      AND NOT EXISTS (
          SELECT 1 FROM findings f JOIN finding_evidence fe ON fe.finding_id = f.id
          WHERE f.research_area_id = ra.id AND assessment_evidence_applies(a, fe.configuration_id, c.id)
            AND fe.relation = 'DIRECT' AND fe.direction = 'SUPPORTS' AND fe.basis = 'REPORTED'
            AND fe.evidence_kind IN ('VERIFIED_TECHNICAL', 'REPEATED_INDEPENDENT', 'ISOLATED'))
    ORDER BY array_position(assessment_areas(a.dimension), ra.area::TEXT), c.public_id COLLATE "C"
$$;

-- 8. Creating: the V3 rules, plus the calculated scores start empty.
CREATE OR REPLACE FUNCTION assessment_before_insert() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    original RECORD;
BEGIN
    PERFORM require_catalogue_kind('recording an assessment', 'REAL', 'TEST');
    IF NEW.status <> 'DRAFT' THEN
        RAISE EXCEPTION 'A new assessment starts as DRAFT, not %', NEW.status
            USING HINT = 'Insert it as DRAFT, then change its status: every change is recorded.';
    END IF;
    IF NEW.proposed_score IS NOT NULL OR NEW.final_score IS NOT NULL THEN
        RAISE EXCEPTION 'The proposed and final scores are calculated by the database, never typed'
            USING HINT = 'Score each research area (proposed_score); the score is calculated at submission.';
    END IF;
    IF NEW.revision_of IS NOT NULL THEN
        SELECT status, dimension, revision INTO original FROM assessments WHERE id = NEW.revision_of;
        IF original.status IS DISTINCT FROM 'RETURNED' OR original.dimension <> NEW.dimension
           OR NEW.revision <> original.revision + 1 THEN
            RAISE EXCEPTION 'Assessment % can''t be revised this way', NEW.revision_of
                USING HINT = 'Only a RETURNED assessment is revised, with revise_assessment(id).';
        END IF;
    END IF;
    RETURN NEW;
END $$;

-- 9. Changing: the V4 rules, plus the calculated scores. The proposed score is calculated at submission and the final
--    score at approval; neither is ever typed. Approval goes through approve_assessment, which sets the final area
--    scores in the same transaction. The owner may change the confidence label and the band on approval (a changed
--    label needs a written reason, as in V4).
CREATE OR REPLACE FUNCTION assessment_before_update() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    needed TEXT;
    actor RECORD;
BEGIN
    IF NEW.id <> OLD.id OR NEW.revision_of IS DISTINCT FROM OLD.revision_of OR NEW.revision <> OLD.revision
       OR NEW.created_at <> OLD.created_at THEN
        RAISE EXCEPTION 'Assessment %: id, revision and creation time never change', OLD.id;
    END IF;
    IF NEW.proposed_score IS DISTINCT FROM OLD.proposed_score OR NEW.final_score IS DISTINCT FROM OLD.final_score THEN
        RAISE EXCEPTION 'Assessment %: the proposed and final scores are calculated by the database, never typed',
            OLD.id
            USING HINT = 'Score the research areas; approve with approve_assessment(id, area scores, confidence, band).';
    END IF;

    IF NEW.status = OLD.status THEN
        IF OLD.status <> 'DRAFT' THEN
            RAISE EXCEPTION 'Assessment % is %: its content is frozen', OLD.id, OLD.status
                USING HINT = 'Only a DRAFT can be edited. A RETURNED assessment is corrected with '
                          || 'revise_assessment(id), which copies it into a new DRAFT.';
        END IF;
        RETURN NEW;
    END IF;

    needed := assessment_transition_role(OLD.status, NEW.status);
    IF needed IS NULL THEN
        RAISE EXCEPTION 'Assessment %: % -> % is not an allowed status change', OLD.id, OLD.status, NEW.status
            USING HINT = 'DRAFT -> PROPOSED -> APPROVED / REJECTED / RETURNED; APPROVED -> SUPERSEDED / WITHDRAWN.';
    END IF;
    SELECT * INTO actor FROM assessment_actor();
    IF needed = 'OWNER' AND actor.actor_role <> 'OWNER' THEN
        RAISE EXCEPTION 'Assessment %: only the OWNER can change % to % (actor is %)',
            OLD.id, OLD.status, NEW.status, actor.actor_role;
    END IF;
    IF (to_jsonb(NEW) - 'status' - 'confidence' - 'band') <> (to_jsonb(OLD) - 'status' - 'confidence' - 'band') THEN
        RAISE EXCEPTION 'Assessment %: a status change can''t also change its content', OLD.id;
    END IF;
    IF NOT (OLD.status = 'PROPOSED' AND NEW.status = 'APPROVED')
       AND (NEW.confidence IS DISTINCT FROM OLD.confidence OR NEW.band IS DISTINCT FROM OLD.band) THEN
        RAISE EXCEPTION 'Assessment %: the confidence and the band change only on approval', OLD.id;
    END IF;
    IF NEW.confidence IS DISTINCT FROM OLD.confidence AND OLD.confidence IS NOT NULL AND actor.note IS NULL THEN
        RAISE EXCEPTION 'Assessment %: changing the confidence from % to % needs a written reason',
            OLD.id, OLD.confidence, NEW.confidence
            USING HINT = 'Give it as the note: assessment_act_as(''OWNER'', name, reason).';
    END IF;
    IF NEW.status IN ('SUPERSEDED', 'WITHDRAWN') AND EXISTS (
        SELECT 1 FROM car_specs WHERE reliability_assessment_id = OLD.id OR aftermarket_assessment_id = OLD.id) THEN
        RAISE EXCEPTION 'Assessment %: its score is still published; use withdraw_assessment(id, reason) or publish '
            'a replacement', OLD.id;
    END IF;

    IF OLD.status = 'DRAFT' AND NEW.status = 'PROPOSED' THEN
        NEW.proposed_score := assessment_rubric_score(OLD.id, false);
    ELSIF OLD.status = 'PROPOSED' AND NEW.status = 'APPROVED' THEN
        IF coalesce(current_setting('carmatch.approving', true), '') <> OLD.id::TEXT THEN
            RAISE EXCEPTION 'Assessment %: approve it with approve_assessment(id, area scores, confidence, band)',
                OLD.id
                USING HINT = 'It sets the final area scores and calculates the final score in the same step.';
        END IF;
        NEW.final_score := assessment_rubric_score(OLD.id, true);
    ELSIF OLD.status = 'PROPOSED' AND EXISTS (
        SELECT 1 FROM research_areas WHERE assessment_id = OLD.id AND final_score IS NOT NULL) THEN
        RAISE EXCEPTION 'Assessment %: final area scores are set only by an approval', OLD.id;
    END IF;
    RETURN NEW;
END $$;

-- 10. Content changes only in a DRAFT (V3), with one exception: approve_assessment writes the final area scores of
--     the PROPOSED assessment it is approving, as the OWNER, changing nothing else. A final area score is never
--     written in a DRAFT.
CREATE OR REPLACE FUNCTION assessment_content_only_in_draft() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    ids INTEGER[] := '{}';
    target INTEGER;
    current_status TEXT;
    approving TEXT := coalesce(current_setting('carmatch.approving', true), '');
BEGIN
    -- Nested IFs: PL/pgSQL doesn't stop at the first false AND, and only research_areas has these columns.
    IF TG_TABLE_NAME = 'research_areas' AND TG_OP IN ('INSERT', 'UPDATE') THEN
        IF TG_OP = 'UPDATE' AND approving = OLD.assessment_id::TEXT AND NEW.assessment_id = OLD.assessment_id
           AND (to_jsonb(NEW) - 'final_score') = (to_jsonb(OLD) - 'final_score') THEN
            SELECT status INTO current_status FROM assessments WHERE id = OLD.assessment_id FOR SHARE;
            IF current_status = 'PROPOSED' AND (SELECT actor_role FROM assessment_actor()) = 'OWNER' THEN
                RETURN NEW;
            END IF;
        END IF;
        IF NEW.final_score IS NOT NULL THEN
            RAISE EXCEPTION '% on research_areas refused: a final area score is the owner''s, set only by '
                'approve_assessment', TG_OP;
        END IF;
    END IF;

    IF TG_OP IN ('UPDATE', 'DELETE') THEN
        ids := ids || assessment_id_of(TG_TABLE_NAME, to_jsonb(OLD));
    END IF;
    IF TG_OP IN ('INSERT', 'UPDATE') THEN
        ids := ids || assessment_id_of(TG_TABLE_NAME, to_jsonb(NEW));
    END IF;
    FOREACH target IN ARRAY ids LOOP
        CONTINUE WHEN target IS NULL;   -- no such parent: the foreign key refuses the row
        SELECT status INTO current_status FROM assessments WHERE id = target FOR SHARE;
        IF current_status <> 'DRAFT' THEN
            RAISE EXCEPTION '% on % refused: assessment % is %, and its content is frozen',
                TG_OP, TG_TABLE_NAME, target, current_status
                USING HINT = 'Only a DRAFT can be edited; correct a RETURNED one with revise_assessment(id).';
        END IF;
    END LOOP;
    RETURN coalesce(NEW, OLD);
END $$;

-- 11. Approving (OWNER only), in one step: each area's final score is the owner's score for it in area_scores
--     (a JSON object, e.g. '{"ENGINE": 60}') or else its proposed score; the confidence label and the band are kept
--     unless given. The final score is then calculated, and the validation (cap included) runs on the result: any
--     problem refuses the whole approval. Returns the final score.
CREATE FUNCTION approve_assessment(target_id INTEGER, area_scores JSONB DEFAULT '{}',
                                   new_confidence TEXT DEFAULT NULL, new_band INTEGER DEFAULT NULL)
    RETURNS NUMERIC
LANGUAGE plpgsql AS $$
DECLARE
    a assessments%ROWTYPE;
    actor RECORD;
    key TEXT;
    value JSONB;
    result NUMERIC;
BEGIN
    SELECT * INTO actor FROM assessment_actor();
    IF actor.actor_role <> 'OWNER' THEN
        RAISE EXCEPTION 'Only the OWNER approves an assessment (actor is %)', actor.actor_role;
    END IF;
    SELECT * INTO a FROM assessments WHERE id = target_id FOR UPDATE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'No assessment with id %', target_id;
    END IF;
    IF a.status <> 'PROPOSED' THEN
        RAISE EXCEPTION 'Assessment % is %; only a PROPOSED assessment is approved', target_id, a.status;
    END IF;
    IF area_scores IS NULL OR jsonb_typeof(area_scores) <> 'object' THEN
        RAISE EXCEPTION 'Area scores are a JSON object of area and score, e.g. ''{"ENGINE": 60}''';
    END IF;
    FOR key, value IN SELECT * FROM jsonb_each(area_scores) LOOP
        IF NOT EXISTS (SELECT 1 FROM research_areas WHERE assessment_id = target_id AND area = key) THEN
            RAISE EXCEPTION 'Assessment % has no area %', target_id, key;
        END IF;
        IF jsonb_typeof(value) <> 'number' OR value::TEXT !~ '^[0-9]+$' OR value::TEXT::INTEGER NOT BETWEEN 1 AND 100
        THEN
            RAISE EXCEPTION 'The score for % must be a whole number from 1 to 100, not %', key, value;
        END IF;
    END LOOP;

    PERFORM set_config('carmatch.approving', target_id::TEXT, true);
    UPDATE research_areas SET final_score = coalesce((area_scores ->> area)::NUMERIC, proposed_score)
    WHERE assessment_id = target_id;
    UPDATE assessments SET status = 'APPROVED', confidence = coalesce(new_confidence, confidence),
                           band = coalesce(new_band, band)
    WHERE id = target_id
    RETURNING final_score INTO result;
    PERFORM set_config('carmatch.approving', '', true);
    RETURN result;
END $$;

-- 12. Revision by copy (V3), with the rubric version 1 fields. The proposed score is recalculated when the copy is
--     submitted; final area scores are never copied (a returned assessment has none).
CREATE OR REPLACE FUNCTION revise_assessment(returned_id INTEGER) RETURNS INTEGER
LANGUAGE plpgsql AS $$
DECLARE
    src assessments%ROWTYPE;
    copy_id INTEGER;
    area_row research_areas%ROWTYPE;
    area_copy INTEGER;
    finding_row findings%ROWTYPE;
    finding_copy INTEGER;
BEGIN
    SELECT * INTO src FROM assessments WHERE id = returned_id FOR UPDATE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'No assessment with id %', returned_id;
    END IF;
    IF src.status <> 'RETURNED' THEN
        RAISE EXCEPTION 'Assessment % is %; only a RETURNED assessment is revised', returned_id, src.status;
    END IF;

    INSERT INTO assessments (dimension, title, year_from, year_to, generation_note,
                             engine_scope, engine_id, engine_scope_note,
                             transmission_scope, transmission, transmission_code, transmission_scope_note,
                             drivetrain_scope, drivetrain, drivetrain_scope_note,
                             confidence, confidence_reasoning, band, summary, methodology_version,
                             revision_of, revision)
    VALUES (src.dimension, src.title, src.year_from, src.year_to, src.generation_note,
            src.engine_scope, src.engine_id, src.engine_scope_note,
            src.transmission_scope, src.transmission, src.transmission_code, src.transmission_scope_note,
            src.drivetrain_scope, src.drivetrain, src.drivetrain_scope_note,
            src.confidence, src.confidence_reasoning, src.band, src.summary, src.methodology_version,
            src.id, src.revision + 1)
    RETURNING id INTO copy_id;

    INSERT INTO assessment_configurations (assessment_id, configuration_id)
    SELECT copy_id, configuration_id FROM assessment_configurations WHERE assessment_id = returned_id;

    INSERT INTO confidence_factors (assessment_id, factor, rating, note)
    SELECT copy_id, factor, rating, note FROM confidence_factors WHERE assessment_id = returned_id;

    INSERT INTO assessment_notes (assessment_id, dimension, topic, note)
    SELECT copy_id, dimension, topic, note FROM assessment_notes WHERE assessment_id = returned_id ORDER BY id;

    FOR area_row IN SELECT * FROM research_areas WHERE assessment_id = returned_id ORDER BY id LOOP
        INSERT INTO research_areas (assessment_id, dimension, area, status, conclusion, summary, proposed_score,
                                    shopper_note)
        VALUES (copy_id, area_row.dimension, area_row.area, area_row.status, area_row.conclusion, area_row.summary,
                area_row.proposed_score, area_row.shopper_note)
        RETURNING id INTO area_copy;
        FOR finding_row IN SELECT * FROM findings WHERE research_area_id = area_row.id ORDER BY id LOOP
            INSERT INTO findings (research_area_id, statement)
            VALUES (area_copy, finding_row.statement)
            RETURNING id INTO finding_copy;
            INSERT INTO finding_evidence (finding_id, source_id, configuration_id, relation, direction,
                                          evidence_kind, basis, note)
            SELECT finding_copy, source_id, configuration_id, relation, direction, evidence_kind, basis, note
            FROM finding_evidence WHERE finding_id = finding_row.id ORDER BY id;
        END LOOP;
    END LOOP;

    RETURN copy_id;
END $$;

-- 13. Published scores keep their decimals.
ALTER TABLE car_specs ALTER COLUMN reliability_score TYPE NUMERIC;   -- the V1 CHECKs (1-100) stay
ALTER TABLE car_specs ALTER COLUMN aftermarket_support TYPE NUMERIC;

DROP FUNCTION published_score_allowed(INTEGER, TEXT, INTEGER, INTEGER);
CREATE FUNCTION published_score_allowed(configuration INTEGER, score_dimension TEXT, score NUMERIC,
                                        source_id INTEGER) RETURNS VOID
LANGUAGE plpgsql AS $$
DECLARE
    a RECORD;
BEGIN
    IF source_id IS NULL THEN
        IF score IS NOT NULL AND (coalesce(current_setting('carmatch.fixture_scores', true), '') <> 'on'
                                  OR (SELECT kind FROM catalogue_info) NOT IN ('DEMO', 'TEST')) THEN
            RAISE EXCEPTION 'A % score needs the approved assessment it comes from', lower(score_dimension)
                USING HINT = 'Scores are published with publish_assessment(id), never written directly.';
        END IF;
        RETURN;
    END IF;
    SELECT status, dimension, final_score INTO a FROM assessments WHERE id = source_id;
    IF a.status IS DISTINCT FROM 'APPROVED' OR a.dimension <> score_dimension OR a.final_score <> score
       OR score IS NULL
       OR NOT EXISTS (SELECT 1 FROM assessment_configurations
                      WHERE assessment_id = source_id AND configuration_id = configuration) THEN
        RAISE EXCEPTION 'A % score of % can''t come from assessment % (% %, final score %, %)',
            lower(score_dimension), coalesce(score::TEXT, 'NULL'), source_id, coalesce(a.status, 'missing'),
            a.dimension, a.final_score,
            CASE WHEN EXISTS (SELECT 1 FROM assessment_configurations
                              WHERE assessment_id = source_id AND configuration_id = configuration)
                 THEN 'covers this configuration' ELSE 'does not cover this configuration' END;
    END IF;
END $$;

-- publish_assessment returns the published score: NUMERIC now, so the function is recreated (same body as V4).
DROP FUNCTION publish_assessment(INTEGER);
CREATE FUNCTION publish_assessment(target_id INTEGER)
    RETURNS TABLE (published_dimension TEXT, published_score NUMERIC, configurations_updated INTEGER,
                   superseded_ids INTEGER[])
LANGUAGE plpgsql AS $$
DECLARE
    a assessments%ROWTYPE;
    actor RECORD;
    problems TEXT[];
    other INTEGER;
    others INTEGER[];
    not_covered TEXT[];
    updated INTEGER;
BEGIN
    PERFORM require_catalogue_kind('publishing an assessment', 'REAL', 'TEST');
    SELECT * INTO actor FROM assessment_actor();
    IF actor.actor_role <> 'OWNER' THEN
        RAISE EXCEPTION 'Only the OWNER publishes an assessment (actor is %)', actor.actor_role;
    END IF;
    SELECT * INTO a FROM assessments WHERE id = target_id FOR UPDATE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'No assessment with id %', target_id;
    END IF;
    IF a.status <> 'APPROVED' THEN
        RAISE EXCEPTION 'Assessment % is %; only an APPROVED assessment can be published', target_id, a.status;
    END IF;
    problems := ARRAY(SELECT assessment_problems(target_id));
    IF array_length(problems, 1) > 0 THEN
        RAISE EXCEPTION 'Assessment % can''t be published: %', target_id, array_to_string(problems, '; ');
    END IF;

    others := ARRAY(
        SELECT o.id FROM assessments o
        WHERE o.status = 'APPROVED' AND o.dimension = a.dimension AND o.id <> target_id
          AND EXISTS (SELECT 1 FROM assessment_configurations oc
                      JOIN assessment_configurations mine ON mine.configuration_id = oc.configuration_id
                      WHERE oc.assessment_id = o.id AND mine.assessment_id = target_id)
        ORDER BY o.id
        FOR UPDATE);
    FOREACH other IN ARRAY others LOOP
        not_covered := ARRAY(
            SELECT c.public_id FROM assessment_configurations oc JOIN configurations c ON c.id = oc.configuration_id
            WHERE oc.assessment_id = other
              AND oc.configuration_id NOT IN
                  (SELECT configuration_id FROM assessment_configurations WHERE assessment_id = target_id)
            ORDER BY c.public_id COLLATE "C");
        IF array_length(not_covered, 1) > 0 THEN
            RAISE EXCEPTION 'Approved assessment % also covers configurations [%] that assessment % does not; '
                'replace or split it explicitly', other, array_to_string(not_covered, ', '), target_id;
        END IF;
    END LOOP;

    IF a.dimension = 'RELIABILITY' THEN
        UPDATE car_specs SET reliability_score = a.final_score, reliability_assessment_id = target_id
        WHERE configuration_id IN (SELECT configuration_id FROM assessment_configurations WHERE assessment_id = target_id);
    ELSE
        UPDATE car_specs SET aftermarket_support = a.final_score, aftermarket_assessment_id = target_id
        WHERE configuration_id IN (SELECT configuration_id FROM assessment_configurations WHERE assessment_id = target_id);
    END IF;
    GET DIAGNOSTICS updated = ROW_COUNT;

    FOREACH other IN ARRAY others LOOP
        PERFORM assessment_act_as('OWNER', actor.actor_name, format('superseded by assessment %s', target_id));
        UPDATE assessments SET status = 'SUPERSEDED' WHERE id = other;
    END LOOP;
    PERFORM assessment_act_as('OWNER', actor.actor_name, actor.note);

    RETURN QUERY SELECT a.dimension::TEXT, a.final_score, updated, others;
END $$;
