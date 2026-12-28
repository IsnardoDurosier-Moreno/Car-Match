-- V4: validating and publishing assessments (assessment design PR 3b; decisions D3, D4, D7, A+ publishing and the
-- owner's PR 3b decisions of 2026-12-28 in PROGRESS.md).
--
-- Adds, on top of the V3 records:
--   * assessment_problems(id): every reason an assessment can't be submitted, approved or published, all at once.
--     Submitting and approving run it (the status change is refused if it finds anything), and so does publishing,
--     because the catalogue may have changed since the approval.
--   * car_specs keeps, next to each published score, the id of the APPROVED assessment it came from. A trigger
--     refuses any score that doesn't match its assessment (status, dimension, final score, coverage); a score with
--     no assessment is allowed only for the made-up fixtures, while the fixture loader runs, in DEMO or TEST.
--   * publish_assessment(id) and withdraw_assessment(id, reason): one transaction each, OWNER only. Publishing a
--     replacement supersedes the approved assessments it fully covers. An assessment can't become SUPERSEDED or
--     WITHDRAWN while a car_specs score still points at it.
--   * published_score_problems(): the consistency check (stale or mismatched scores).
--
-- Overall confidence (owner, 2026-12-28): the LOW / MEDIUM / HIGH label stays, assigned by hand with written
-- reasoning; nothing calculates it. Transmission (owner, 2026-12-28): an exact code is preferred; a type without a
-- code needs a written justification; several transmission variants need a justification of why the evidence applies
-- across them; NULL or missing is never ANY.

-- 0. Refuse what can't be carried over safely. None existed when V4 was written (no assessments anywhere, and
--    car_dealership was empty): published scores in the real catalogue would need their assessment ids, which can't
--    be recovered safely; and a confidence label without reasoning would break the new rule.
DO $$
DECLARE
    scored BIGINT;
    unreasoned BIGINT;
BEGIN
    -- V3 allowed a confidence label without reasoning; a submitted record can't be edited to add it.
    SELECT count(*) INTO unreasoned FROM assessments
    WHERE confidence IS NOT NULL AND btrim(coalesce(confidence_reasoning, '')) = '';
    IF unreasoned > 0 THEN
        RAISE EXCEPTION 'V4 refused: % assessment(s) have a confidence label without written reasoning', unreasoned
            USING HINT = 'Add the reasoning to the drafts; decide with the owner about submitted ones.';
    END IF;
    IF EXISTS (SELECT 1 FROM catalogue_info WHERE kind = 'REAL') THEN
        SELECT count(*) INTO scored FROM car_specs
        WHERE reliability_score IS NOT NULL OR aftermarket_support IS NOT NULL;
        IF scored > 0 THEN
            RAISE EXCEPTION 'V4 refused: % real catalogue configuration(s) have scores without an assessment id', scored
                USING HINT = 'Back up (pg_dump), clear or re-publish them with the owner, then migrate.';
        END IF;
    END IF;
END $$;

-- 1. The overall confidence label always comes with its reasoning.
ALTER TABLE assessments ADD CONSTRAINT assessments_confidence_reasoning
    CHECK (confidence IS NULL OR btrim(coalesce(confidence_reasoning, '')) <> '');

-- 2. Which assessment each published score came from.
ALTER TABLE car_specs ADD COLUMN reliability_assessment_id INTEGER REFERENCES assessments(id);
ALTER TABLE car_specs ADD COLUMN aftermarket_assessment_id INTEGER REFERENCES assessments(id);
ALTER TABLE car_specs ADD CONSTRAINT car_specs_reliability_has_score
    CHECK (reliability_assessment_id IS NULL OR reliability_score IS NOT NULL);
ALTER TABLE car_specs ADD CONSTRAINT car_specs_aftermarket_has_score
    CHECK (aftermarket_assessment_id IS NULL OR aftermarket_support IS NOT NULL);
CREATE INDEX idx_car_specs_reliability_assessment ON car_specs(reliability_assessment_id);
CREATE INDEX idx_car_specs_aftermarket_assessment ON car_specs(aftermarket_assessment_id);

-- 3. Validation. Returns one sentence per problem, in a fixed order; none = valid.
CREATE FUNCTION assessment_problems(target_id INTEGER) RETURNS SETOF TEXT
LANGUAGE plpgsql STABLE AS $$
DECLARE
    a assessments%ROWTYPE;
    expected_areas TEXT[];
    missing TEXT[];
    variant_codes TEXT[];
    cfg RECORD;
    area_row research_areas%ROWTYPE;
    counting TEXT[];
    facet TEXT;
    facet_scope TEXT;
BEGIN
    SELECT * INTO a FROM assessments WHERE id = target_id;
    IF NOT FOUND THEN
        RETURN NEXT format('no assessment with id %s', target_id);
        RETURN;
    END IF;

    -- Coverage.
    IF NOT EXISTS (SELECT 1 FROM assessment_configurations WHERE assessment_id = target_id) THEN
        RETURN NEXT 'it covers no configurations (add rows to assessment_configurations)';
    END IF;

    -- Scope (D3): UNKNOWN is never approved and never behaves like ANY. Reliability needs a SPECIFIED engine and
    -- transmission; drivetrain, and every facet of an aftermarket assessment, may be ANY with a justification
    -- (the justification itself is a CHECK constraint).
    FOREACH facet IN ARRAY ARRAY['engine', 'transmission', 'drivetrain'] LOOP
        facet_scope := CASE facet WHEN 'engine' THEN a.engine_scope WHEN 'transmission' THEN a.transmission_scope
                                  ELSE a.drivetrain_scope END;
        IF facet_scope = 'UNKNOWN' THEN
            RETURN NEXT format('%s scope is UNKNOWN; an unknown facet is never approved', facet);
        ELSIF facet_scope = 'ANY' AND a.dimension = 'RELIABILITY' AND facet IN ('engine', 'transmission') THEN
            RETURN NEXT format('%s scope is ANY; reliability needs a SPECIFIED %s', facet, facet);
        END IF;
    END LOOP;

    -- Transmission identity for reliability (owner, 2026-12-28): a code is preferred; without one, a written
    -- justification must say why the type identifies the variant, or, when the covered configurations have several
    -- transmission variants, why the evidence applies across them. An unknown code counts as its own variant.
    IF a.dimension = 'RELIABILITY' AND a.transmission_scope = 'SPECIFIED' AND a.transmission_code IS NULL
       AND btrim(coalesce(a.transmission_scope_note, '')) = '' THEN
        SELECT array_agg(DISTINCT coalesce(c.transmission_code, 'unknown code') ORDER BY coalesce(c.transmission_code, 'unknown code'))
        INTO variant_codes
        FROM assessment_configurations ac JOIN configurations c ON c.id = ac.configuration_id
        WHERE ac.assessment_id = target_id;
        IF coalesce(array_length(variant_codes, 1), 0) > 1 THEN
            RETURN NEXT format('transmission: the covered configurations have %s transmission variants (%s) and no '
                || 'justification says why the evidence applies across them (transmission_scope_note)',
                array_length(variant_codes, 1), array_to_string(variant_codes, ', '));
        ELSE
            RETURN NEXT format('transmission: the type %s is given without a code and without a justification of why '
                || 'the type identifies the variant (transmission_scope_note)', a.transmission);
        END IF;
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
            RETURN NEXT format('configuration %s is model year %s, outside %s-%s',
                cfg.public_id, cfg.year, a.year_from, a.year_to);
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

    -- Every research area of the dimension is recorded, even if NOT_ASSESSED (nothing is invented to complete one).
    expected_areas := CASE a.dimension
        WHEN 'RELIABILITY' THEN ARRAY['RECURRING_PROBLEMS', 'SEVERITY_AND_REPAIR_COST', 'AFFECTED_SCOPE_AND_FIXES',
                                      'LONG_TERM_OWNERSHIP']
        ELSE ARRAY['PERFORMANCE_PARTS', 'COSMETIC_PARTS', 'FUNCTIONAL_PARTS', 'INDEPENDENT_MANUFACTURERS',
                   'REPLACEMENT_PARTS', 'COMMUNITY', 'DOCUMENTATION', 'TUNING_SUPPORT'] END;
    SELECT array_agg(e ORDER BY ord) INTO missing
    FROM unnest(expected_areas) WITH ORDINALITY AS x(e, ord)
    WHERE e NOT IN (SELECT area FROM research_areas WHERE assessment_id = target_id);
    IF missing IS NOT NULL THEN
        RETURN NEXT format('research areas not recorded: %s', array_to_string(missing, ', '));
    END IF;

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

    -- Direct evidence is about a configuration this assessment covers (otherwise it is RELATED).
    FOR cfg IN
        SELECT DISTINCT c.public_id
        FROM research_areas ra
        JOIN findings f ON f.research_area_id = ra.id
        JOIN finding_evidence fe ON fe.finding_id = f.id
        JOIN configurations c ON c.id = fe.configuration_id
        WHERE ra.assessment_id = target_id AND fe.relation = 'DIRECT'
          AND fe.configuration_id NOT IN
              (SELECT configuration_id FROM assessment_configurations WHERE assessment_id = target_id)
        ORDER BY c.public_id
    LOOP
        RETURN NEXT format('DIRECT evidence is about %s, which this assessment does not cover (cover it, or mark the '
            || 'evidence RELATED)', cfg.public_id);
    END LOOP;

    -- Area status (D4): SUPPORTED needs verified technical or repeated independent DIRECT supporting evidence for
    -- every covered configuration; LIMITED also accepts isolated reports. Speculation, duplicates, RELATED and
    -- contradicting evidence never count. A POSITIVE conclusion needs, per configuration, counting evidence that was
    -- REPORTED: searches alone only show an absence of reported problems, which is never positive evidence.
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
                WHERE f.research_area_id = area_row.id AND fe.configuration_id = cfg.id
                  AND fe.relation = 'DIRECT' AND fe.direction = 'SUPPORTS' AND fe.evidence_kind = ANY (counting)) THEN
                RETURN NEXT format('%s is %s but has no %s DIRECT supporting evidence for %s',
                    area_row.area, area_row.status,
                    CASE area_row.status WHEN 'SUPPORTED' THEN 'verified technical or repeated independent'
                                         ELSE 'verified technical, repeated independent or isolated' END,
                    cfg.public_id);
            ELSIF area_row.conclusion = 'POSITIVE' AND NOT EXISTS (
                SELECT 1 FROM findings f JOIN finding_evidence fe ON fe.finding_id = f.id
                WHERE f.research_area_id = area_row.id AND fe.configuration_id = cfg.id
                  AND fe.relation = 'DIRECT' AND fe.direction = 'SUPPORTS' AND fe.evidence_kind = ANY (counting)
                  AND fe.basis = 'REPORTED') THEN
                RETURN NEXT format('%s concludes POSITIVE for %s from searches only; an absence of reported problems '
                    || 'is never positive evidence', area_row.area, cfg.public_id);
            END IF;
        END LOOP;
    END LOOP;
END $$;

-- 4. Submitting and approving require a valid assessment. AFTER the row is updated, so the check sees the owner's
--    confidence label set in the same statement; raising here undoes the whole statement.
CREATE FUNCTION assessment_validate_on_status_change() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    problems TEXT[];
BEGIN
    problems := ARRAY(SELECT assessment_problems(NEW.id));
    IF array_length(problems, 1) > 0 THEN
        RAISE EXCEPTION 'Assessment % can''t be %: %', NEW.id, NEW.status, array_to_string(problems, '; ')
            USING HINT = 'SELECT * FROM assessment_problems(id) lists the problems; fix them in a DRAFT '
                      || '(a RETURNED assessment: revise_assessment(id)).';
    END IF;
    RETURN NULL;
END $$;

CREATE TRIGGER assessments_validate_on_status_change AFTER UPDATE ON assessments
    FOR EACH ROW WHEN (OLD.status IS DISTINCT FROM NEW.status AND NEW.status IN ('PROPOSED', 'APPROVED'))
    EXECUTE FUNCTION assessment_validate_on_status_change();

-- 5. The V3 update rules, plus: an owner who changes the confidence label on approval writes why (the note), since
--    the recorded reasoning was written for the proposed label.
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
    IF (to_jsonb(NEW) - 'status' - 'final_score' - 'confidence')
       <> (to_jsonb(OLD) - 'status' - 'final_score' - 'confidence') THEN
        RAISE EXCEPTION 'Assessment %: a status change can''t also change its content', OLD.id;
    END IF;
    IF NOT (OLD.status = 'PROPOSED' AND NEW.status = 'APPROVED')
       AND (NEW.final_score IS DISTINCT FROM OLD.final_score OR NEW.confidence IS DISTINCT FROM OLD.confidence) THEN
        RAISE EXCEPTION 'Assessment %: the final score and confidence are set only on approval', OLD.id;
    END IF;
    IF NEW.confidence IS DISTINCT FROM OLD.confidence AND OLD.confidence IS NOT NULL AND actor.note IS NULL THEN
        RAISE EXCEPTION 'Assessment %: changing the confidence from % to % needs a written reason',
            OLD.id, OLD.confidence, NEW.confidence
            USING HINT = 'Give it as the note: assessment_act_as(''OWNER'', name, reason).';
    END IF;
    -- A published score points at this assessment: retire it only through publish_assessment (a replacement) or
    -- withdraw_assessment, which move or clear the scores first.
    IF NEW.status IN ('SUPERSEDED', 'WITHDRAWN') AND EXISTS (
        SELECT 1 FROM car_specs WHERE reliability_assessment_id = OLD.id OR aftermarket_assessment_id = OLD.id) THEN
        RAISE EXCEPTION 'Assessment %: its score is still published; use withdraw_assessment(id, reason) or publish '
            'a replacement', OLD.id;
    END IF;
    RETURN NEW;
END $$;

-- 6. Published scores match their assessment. Checked for each dimension whose score or assessment id changes.
CREATE FUNCTION published_score_allowed(configuration INTEGER, score_dimension TEXT, score INTEGER,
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

CREATE FUNCTION car_specs_scores_match_assessments() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'INSERT' OR NEW.reliability_score IS DISTINCT FROM OLD.reliability_score
       OR NEW.reliability_assessment_id IS DISTINCT FROM OLD.reliability_assessment_id THEN
        PERFORM published_score_allowed(NEW.configuration_id, 'RELIABILITY', NEW.reliability_score,
                                        NEW.reliability_assessment_id);
    END IF;
    IF TG_OP = 'INSERT' OR NEW.aftermarket_support IS DISTINCT FROM OLD.aftermarket_support
       OR NEW.aftermarket_assessment_id IS DISTINCT FROM OLD.aftermarket_assessment_id THEN
        PERFORM published_score_allowed(NEW.configuration_id, 'AFTERMARKET', NEW.aftermarket_support,
                                        NEW.aftermarket_assessment_id);
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER car_specs_scores_match_assessments BEFORE INSERT OR UPDATE ON car_specs
    FOR EACH ROW EXECUTE FUNCTION car_specs_scores_match_assessments();

-- The fixture loader (seed_cars.sql) calls this first, in its transaction: the made-up fixture scores have no
-- assessments. Refused outside DEMO and TEST, so it can never open the real catalogue.
CREATE FUNCTION allow_fixture_scores() RETURNS VOID
LANGUAGE plpgsql AS $$
BEGIN
    PERFORM require_catalogue_kind('loading fixture scores', 'DEMO', 'TEST');
    PERFORM set_config('carmatch.fixture_scores', 'on', true);
END $$;

-- 7. Publishing (A+), OWNER only, one transaction: re-validate, check overlaps, copy the final score and the
--    assessment id into car_specs for every covered configuration, then supersede the earlier approved assessments
--    of the same dimension that this one fully covers. An earlier approved assessment that also covers
--    configurations this one doesn't is refused: split or replace it explicitly, or some cars would keep a score
--    whose record was superseded.
CREATE FUNCTION publish_assessment(target_id INTEGER)
    RETURNS TABLE (published_dimension TEXT, published_score INTEGER, configurations_updated INTEGER,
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

    -- Earlier approved assessments of the same dimension sharing a configuration; locked so they can't change now.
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

    -- Supersede: their scores now point here, so nothing published still points at them. Same actor, own note.
    FOREACH other IN ARRAY others LOOP
        PERFORM assessment_act_as('OWNER', actor.actor_name, format('superseded by assessment %s', target_id));
        UPDATE assessments SET status = 'SUPERSEDED' WHERE id = other;
    END LOOP;
    PERFORM assessment_act_as('OWNER', actor.actor_name, actor.note);

    RETURN QUERY SELECT a.dimension::TEXT, a.final_score, updated, others;
END $$;

-- 8. Withdrawing, OWNER only, with a reason: the scores it published are cleared (the criterion becomes "not
--    assessed" for those cars, never a 0), then it becomes WITHDRAWN. The record and its history stay.
CREATE FUNCTION withdraw_assessment(target_id INTEGER, reason TEXT) RETURNS INTEGER
LANGUAGE plpgsql AS $$
DECLARE
    a assessments%ROWTYPE;
    actor RECORD;
    cleared INTEGER;
BEGIN
    PERFORM require_catalogue_kind('withdrawing an assessment', 'REAL', 'TEST');
    SELECT * INTO actor FROM assessment_actor();
    IF actor.actor_role <> 'OWNER' THEN
        RAISE EXCEPTION 'Only the OWNER withdraws an assessment (actor is %)', actor.actor_role;
    END IF;
    IF reason IS NULL OR btrim(reason) = '' THEN
        RAISE EXCEPTION 'Withdrawing assessment % needs a written reason', target_id;
    END IF;
    SELECT * INTO a FROM assessments WHERE id = target_id FOR UPDATE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'No assessment with id %', target_id;
    END IF;
    IF a.status <> 'APPROVED' THEN
        RAISE EXCEPTION 'Assessment % is %; only an APPROVED assessment can be withdrawn', target_id, a.status;
    END IF;

    IF a.dimension = 'RELIABILITY' THEN
        UPDATE car_specs SET reliability_score = NULL, reliability_assessment_id = NULL
        WHERE reliability_assessment_id = target_id;
    ELSE
        UPDATE car_specs SET aftermarket_support = NULL, aftermarket_assessment_id = NULL
        WHERE aftermarket_assessment_id = target_id;
    END IF;
    GET DIAGNOSTICS cleared = ROW_COUNT;

    PERFORM assessment_act_as('OWNER', actor.actor_name, reason);
    UPDATE assessments SET status = 'WITHDRAWN' WHERE id = target_id;
    PERFORM assessment_act_as('OWNER', actor.actor_name, actor.note);
    RETURN cleared;
END $$;

-- 9. The consistency check: published scores that no longer match their records, or records not reflected in the
--    catalogue. The triggers prevent most of these; this finds what they can't (the catalogue changed after an
--    approval) and anything written with the triggers switched off. Empty = consistent.
CREATE FUNCTION published_score_problems()
    RETURNS TABLE (public_id TEXT, dimension TEXT, problem TEXT)
LANGUAGE plpgsql STABLE AS $$
DECLARE
    kind TEXT := (SELECT ci.kind FROM catalogue_info ci);
    row_data RECORD;
    p TEXT;
BEGIN
    FOR row_data IN
        SELECT c.id AS configuration_id, c.public_id AS pid, d.dim, d.score, d.source_id
        FROM configurations c
        JOIN car_specs cs ON cs.configuration_id = c.id
        CROSS JOIN LATERAL (VALUES ('RELIABILITY', cs.reliability_score, cs.reliability_assessment_id),
                                   ('AFTERMARKET', cs.aftermarket_support, cs.aftermarket_assessment_id))
                           AS d(dim, score, source_id)
        ORDER BY c.public_id COLLATE "C", d.dim DESC
    LOOP
        IF row_data.source_id IS NULL THEN
            IF row_data.score IS NOT NULL AND kind IS DISTINCT FROM 'DEMO' THEN
                RETURN QUERY SELECT row_data.pid::TEXT, row_data.dim::TEXT,
                    format('score %s has no assessment', row_data.score);
            END IF;
        ELSE
            RETURN QUERY
                SELECT row_data.pid::TEXT, row_data.dim::TEXT, x.msg
                FROM assessments a
                CROSS JOIN LATERAL (VALUES
                    (CASE WHEN a.status <> 'APPROVED'
                          THEN format('assessment %s is %s', a.id, a.status) END),
                    (CASE WHEN a.dimension <> row_data.dim
                          THEN format('assessment %s is %s', a.id, a.dimension) END),
                    (CASE WHEN a.final_score IS DISTINCT FROM row_data.score
                          THEN format('score %s, but assessment %s says %s', row_data.score, a.id, a.final_score) END),
                    (CASE WHEN NOT EXISTS (SELECT 1 FROM assessment_configurations ac
                                           WHERE ac.assessment_id = a.id
                                             AND ac.configuration_id = row_data.configuration_id)
                          THEN format('assessment %s does not cover it', a.id) END)) AS x(msg)
                WHERE a.id = row_data.source_id AND x.msg IS NOT NULL;
            -- Stale: the catalogue changed after the approval (an engine, a code, a year).
            FOR p IN SELECT assessment_problems(row_data.source_id) LOOP
                RETURN QUERY SELECT row_data.pid::TEXT, row_data.dim::TEXT,
                    format('assessment %s is no longer valid: %s', row_data.source_id, p);
            END LOOP;
        END IF;
    END LOOP;

    -- Approved but not (or no longer) what the catalogue shows for a configuration it covers.
    RETURN QUERY
        SELECT c.public_id::TEXT, a.dimension::TEXT, format('assessment %s is approved but not published here', a.id)
        FROM assessments a
        JOIN assessment_configurations ac ON ac.assessment_id = a.id
        JOIN configurations c ON c.id = ac.configuration_id
        JOIN car_specs cs ON cs.configuration_id = c.id
        WHERE a.status = 'APPROVED'
          AND a.id IS DISTINCT FROM CASE a.dimension WHEN 'RELIABILITY' THEN cs.reliability_assessment_id
                                                     ELSE cs.aftermarket_assessment_id END
        ORDER BY c.public_id COLLATE "C", a.dimension DESC, a.id;
END $$;
