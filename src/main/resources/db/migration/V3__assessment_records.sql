-- V3: assessment records (assessment design PR 3a; decisions D3, D4, D7, research areas, confidence and the
-- 2026-12-28 PR 3a decisions in PROGRESS.md).
--
-- Before: one assessments row held a score, a status and a free-text configuration; assessment_sources listed its
--         sources; nothing stopped anyone from editing an approved record or deleting its history.
-- After:  an assessment is a tree of records whose rules PostgreSQL itself enforces, whoever writes (Java or psql):
--
--   assessments ── scope (years; engine, transmission, drivetrain: SPECIFIED / ANY / UNKNOWN)
--     ├─ assessment_configurations   the catalogue configurations it covers (explicit, never guessed)
--     ├─ research_areas              one per area researched, with status and conclusion
--     │    └─ findings               what was found, in our own words
--     │         └─ finding_evidence  finding + source + configuration (DIRECT / RELATED, SUPPORTS / CONTRADICTS)
--     ├─ confidence_factors          the six written factors
--     └─ assessment_events           every status change: who (role + name), when, why. Append-only.
--   sources                          shared: one source can back findings in many assessments
--
-- Rules enforced here (triggers below):
--   * Lifecycle: DRAFT -> PROPOSED -> APPROVED / REJECTED / RETURNED; APPROVED -> SUPERSEDED / WITHDRAWN. Nothing
--     else. Submitting is open to OWNER or RESEARCHER; every decision after that is OWNER only.
--   * Content can change only while DRAFT. From submission on, the assessment and everything under it is frozen,
--     and so is every source it uses. A correction is a new revision copied from a RETURNED one (revise_assessment).
--   * Every status change (and the creation) writes an assessment_events row in the same transaction. Events can't
--     be inserted by hand, changed, or deleted; assessments can't be deleted.
--   * Validation of content (complete areas, evidence rules, scope matching the configurations) and publishing are
--     PR 3b (V4).
--
-- Who is acting: there is no login, so the actor is a recorded claim, not proof. Call assessment_act_as(role, name,
-- note) in the same transaction as the change; it lasts until COMMIT or ROLLBACK. A superuser can still disable
-- triggers: these guards stop mistakes, not a determined database administrator.

-- 0. Refuse to drop records. Old rows have no scope or research areas, and converting them would invent data.
--    No database held any assessment when V3 was written (2026-12-28).
DO $$
DECLARE
    old_rows BIGINT;
BEGIN
    SELECT (SELECT count(*) FROM assessments) + (SELECT count(*) FROM assessment_sources)
         + (SELECT count(*) FROM assessment_configurations)
    INTO old_rows;
    IF old_rows > 0 THEN
        RAISE EXCEPTION 'V3 refused: % old assessment row(s) exist and can''t be converted without inventing data',
            old_rows
            USING HINT = 'Back them up (pg_dump), decide with the owner how to re-record them, then migrate.';
    END IF;
END $$;

DROP TABLE assessment_sources;
DROP TABLE assessment_configurations;
DROP TABLE assessments;

-- 1. The actor. set_config(..., true) is local to the transaction: it disappears at COMMIT or ROLLBACK, so an actor
--    can't leak into a later change made on the same connection.
CREATE FUNCTION assessment_act_as(actor_role TEXT, actor_name TEXT, note TEXT DEFAULT NULL) RETURNS VOID
LANGUAGE plpgsql AS $$
BEGIN
    IF actor_role IS NULL OR actor_role NOT IN ('OWNER', 'RESEARCHER') THEN
        RAISE EXCEPTION 'Unknown actor role %: use OWNER or RESEARCHER', actor_role;
    END IF;
    IF actor_name IS NULL OR btrim(actor_name) = '' THEN
        RAISE EXCEPTION 'An actor needs a name';
    END IF;
    PERFORM set_config('carmatch.actor_role', actor_role, true);
    PERFORM set_config('carmatch.actor_name', btrim(actor_name), true);
    PERFORM set_config('carmatch.actor_note', coalesce(note, ''), true);
END $$;

-- The actor set by assessment_act_as in this transaction, or an error. current_setting(..., true) gives NULL for a
-- setting never set, and '' for one set in an earlier, finished transaction: both mean "no actor".
CREATE FUNCTION assessment_actor(OUT actor_role TEXT, OUT actor_name TEXT, OUT note TEXT)
LANGUAGE plpgsql STABLE AS $$
BEGIN
    actor_role := nullif(current_setting('carmatch.actor_role', true), '');
    actor_name := nullif(current_setting('carmatch.actor_name', true), '');
    note := nullif(current_setting('carmatch.actor_note', true), '');
    IF actor_role IS NULL OR actor_name IS NULL THEN
        RAISE EXCEPTION 'No actor for this change'
            USING HINT = 'Call assessment_act_as(''OWNER'' or ''RESEARCHER'', name, note) first, '
                      || 'in the same transaction (BEGIN ... COMMIT).';
    END IF;
END $$;

-- 2. Assessments. Each facet of the scope is SPECIFIED (with its value), ANY (with a written justification), or
--    UNKNOWN (no value; never approved, PR 3b). transmission_code is optional for now (PR 3b decision).
CREATE TABLE assessments (
    id                      SERIAL PRIMARY KEY,
    dimension               VARCHAR(20) NOT NULL CHECK (dimension IN ('RELIABILITY', 'AFTERMARKET')),
    title                   TEXT NOT NULL CHECK (btrim(title) <> ''),   -- in words, e.g. '2016-2021 Civic 1.5T CVT'
    year_from               INTEGER NOT NULL CHECK (year_from >= 1990),
    year_to                 INTEGER NOT NULL,
    engine_scope            VARCHAR(9) NOT NULL CHECK (engine_scope IN ('SPECIFIED', 'ANY', 'UNKNOWN')),
    engine_id               INTEGER REFERENCES engines(id),
    engine_scope_note       TEXT,
    transmission_scope      VARCHAR(9) NOT NULL CHECK (transmission_scope IN ('SPECIFIED', 'ANY', 'UNKNOWN')),
    transmission            VARCHAR(15) CHECK (transmission IN ('MANUAL', 'AUTOMATIC', 'CVT', 'DCT')),
    transmission_code       VARCHAR(50) CHECK (btrim(transmission_code) <> ''),
    transmission_scope_note TEXT,
    drivetrain_scope        VARCHAR(9) NOT NULL CHECK (drivetrain_scope IN ('SPECIFIED', 'ANY', 'UNKNOWN')),
    drivetrain              VARCHAR(10) CHECK (drivetrain IN ('FWD', 'RWD', 'AWD', 'FOUR_WD')),
    drivetrain_scope_note   TEXT,
    proposed_score          INTEGER CHECK (proposed_score BETWEEN 1 AND 100),   -- from research; never published
    final_score             INTEGER CHECK (final_score BETWEEN 1 AND 100),      -- the owner's decision
    confidence              VARCHAR(10) CHECK (confidence IN ('LOW', 'MEDIUM', 'HIGH')),   -- kept until PR 3b
    confidence_reasoning    TEXT,
    summary                 TEXT NOT NULL CHECK (btrim(summary) <> ''),
    methodology_version     VARCHAR(20) NOT NULL CHECK (btrim(methodology_version) <> ''),
    status                  VARCHAR(10) NOT NULL DEFAULT 'DRAFT'
                            CHECK (status IN ('DRAFT', 'PROPOSED', 'APPROVED', 'REJECTED', 'RETURNED',
                                              'SUPERSEDED', 'WITHDRAWN')),
    -- A revision is a copy of a RETURNED assessment (revise_assessment); each can be revised only once.
    revision_of             INTEGER UNIQUE REFERENCES assessments(id),
    revision                INTEGER NOT NULL DEFAULT 1 CHECK (revision >= 1),
    created_at              TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT assessments_years CHECK (year_from <= year_to),
    CONSTRAINT assessments_engine_scope CHECK (
        (engine_scope = 'SPECIFIED') = (engine_id IS NOT NULL)
        AND (engine_scope <> 'ANY' OR btrim(coalesce(engine_scope_note, '')) <> '')),
    CONSTRAINT assessments_transmission_scope CHECK (
        (transmission_scope = 'SPECIFIED') = (transmission IS NOT NULL)
        AND (transmission_scope = 'SPECIFIED' OR transmission_code IS NULL)
        AND (transmission_scope <> 'ANY' OR btrim(coalesce(transmission_scope_note, '')) <> '')),
    CONSTRAINT assessments_drivetrain_scope CHECK (
        (drivetrain_scope = 'SPECIFIED') = (drivetrain IS NOT NULL)
        AND (drivetrain_scope <> 'ANY' OR btrim(coalesce(drivetrain_scope_note, '')) <> '')),
    -- The owner's score exists exactly when the assessment is or was approved.
    CONSTRAINT assessments_decision CHECK (
        (status IN ('APPROVED', 'SUPERSEDED', 'WITHDRAWN')) = (final_score IS NOT NULL)
        AND (final_score IS NULL OR confidence IS NOT NULL)),
    CONSTRAINT assessments_revision CHECK ((revision_of IS NULL) = (revision = 1)),
    -- Lets research_areas carry the dimension in a foreign key, so an area can't belong to the wrong dimension.
    CONSTRAINT assessments_id_dimension UNIQUE (id, dimension)
);

-- 3. Which catalogue configurations an assessment covers.
CREATE TABLE assessment_configurations (
    assessment_id       INTEGER NOT NULL REFERENCES assessments(id),
    configuration_id    INTEGER NOT NULL REFERENCES configurations(id),
    PRIMARY KEY (assessment_id, configuration_id)
);
CREATE INDEX idx_assessment_configurations_configuration ON assessment_configurations(configuration_id);

-- 4. Research areas. Reliability: the four areas. Aftermarket: the eight categories of CURATION.md, one overall
--    score (option A). No weights. An area not assessed has no conclusion; no findings are invented to fill one.
CREATE TABLE research_areas (
    id              SERIAL PRIMARY KEY,
    assessment_id   INTEGER NOT NULL,
    dimension       VARCHAR(20) NOT NULL,
    area            VARCHAR(30) NOT NULL,
    status          VARCHAR(12) NOT NULL
                    CHECK (status IN ('SUPPORTED', 'LIMITED', 'NOT_ASSESSED', 'INCONCLUSIVE')),
    conclusion      VARCHAR(12) CHECK (conclusion IN ('POSITIVE', 'NEGATIVE', 'MIXED', 'INCONCLUSIVE')),
    summary         TEXT NOT NULL CHECK (btrim(summary) <> ''),
    FOREIGN KEY (assessment_id, dimension) REFERENCES assessments(id, dimension),
    UNIQUE (assessment_id, area),
    CONSTRAINT research_areas_area CHECK (
        (dimension = 'RELIABILITY' AND area IN ('RECURRING_PROBLEMS', 'SEVERITY_AND_REPAIR_COST',
                                                'AFFECTED_SCOPE_AND_FIXES', 'LONG_TERM_OWNERSHIP'))
        OR (dimension = 'AFTERMARKET' AND area IN ('PERFORMANCE_PARTS', 'COSMETIC_PARTS', 'FUNCTIONAL_PARTS',
                                                   'INDEPENDENT_MANUFACTURERS', 'REPLACEMENT_PARTS', 'COMMUNITY',
                                                   'DOCUMENTATION', 'TUNING_SUPPORT'))),
    CONSTRAINT research_areas_conclusion CHECK ((status = 'NOT_ASSESSED') = (conclusion IS NULL))
);

-- 5. Findings: what the research found in one area, in our own words (never copied text).
CREATE TABLE findings (
    id                  SERIAL PRIMARY KEY,
    research_area_id    INTEGER NOT NULL REFERENCES research_areas(id),
    statement           TEXT NOT NULL CHECK (btrim(statement) <> '')
);
CREATE INDEX idx_findings_research_area ON findings(research_area_id);

-- 6. Sources, shared between assessments (a revision reuses its original's sources instead of copying them).
CREATE TABLE sources (
    id              SERIAL PRIMARY KEY,
    url             TEXT NOT NULL CHECK (url ~ '^https?://'),
    title           TEXT,
    source_kind     VARCHAR(30) NOT NULL CHECK (btrim(source_kind) <> ''),   -- e.g. RECALL, TSB, FORUM, REPAIR_DATA
    accessed_on     DATE NOT NULL
);

-- 7. Evidence links: one finding, one source, one configuration.
--    relation: DIRECT = about this configuration; RELATED = about a similar one (never authorizes publication).
--    direction: whether the source SUPPORTS or CONTRADICTS the finding.
--    basis: REPORTED = the source states it; SEARCHED = the result of a deliberate search (e.g. a complaint
--    count). A search with no hits is never positive evidence.
CREATE TABLE finding_evidence (
    id                  SERIAL PRIMARY KEY,
    finding_id          INTEGER NOT NULL REFERENCES findings(id),
    source_id           INTEGER NOT NULL REFERENCES sources(id),
    configuration_id    INTEGER NOT NULL REFERENCES configurations(id),
    relation            VARCHAR(7) NOT NULL CHECK (relation IN ('DIRECT', 'RELATED')),
    direction           VARCHAR(11) NOT NULL CHECK (direction IN ('SUPPORTS', 'CONTRADICTS')),
    evidence_kind       VARCHAR(25) NOT NULL
                        CHECK (evidence_kind IN ('VERIFIED_TECHNICAL', 'REPEATED_INDEPENDENT', 'ISOLATED',
                                                 'SPECULATION', 'DUPLICATE')),
    basis               VARCHAR(8) NOT NULL CHECK (basis IN ('REPORTED', 'SEARCHED')),
    note                TEXT,
    UNIQUE (finding_id, source_id, configuration_id)
);
CREATE INDEX idx_finding_evidence_source ON finding_evidence(source_id);
CREATE INDEX idx_finding_evidence_configuration ON finding_evidence(configuration_id);

-- 8. Confidence: six written factors, each SUPPORTS, LIMITS or UNKNOWN, with a note. No numeric thresholds.
CREATE TABLE confidence_factors (
    assessment_id   INTEGER NOT NULL REFERENCES assessments(id),
    factor          VARCHAR(13) NOT NULL
                    CHECK (factor IN ('INDEPENDENCE', 'QUALITY', 'RECENCY', 'APPLICABILITY', 'CONFLICTS', 'GAPS')),
    rating          VARCHAR(8) NOT NULL CHECK (rating IN ('SUPPORTS', 'LIMITS', 'UNKNOWN')),
    note            TEXT NOT NULL CHECK (btrim(note) <> ''),
    PRIMARY KEY (assessment_id, factor)
);

-- 9. History: one row per creation (from_status NULL) or status change. Written only by the triggers below.
CREATE TABLE assessment_events (
    id              BIGSERIAL PRIMARY KEY,
    assessment_id   INTEGER NOT NULL REFERENCES assessments(id),
    from_status     VARCHAR(10),
    to_status       VARCHAR(10) NOT NULL,
    actor_role      VARCHAR(10) NOT NULL CHECK (actor_role IN ('OWNER', 'RESEARCHER')),
    actor_name      VARCHAR(100) NOT NULL CHECK (btrim(actor_name) <> ''),
    note            TEXT,
    happened_at     TIMESTAMPTZ NOT NULL DEFAULT now()   -- transaction start; order by id within one transaction
);
CREATE INDEX idx_assessment_events_assessment ON assessment_events(assessment_id);

-- 10. The lifecycle: who may make each status change. NULL = not allowed.
CREATE FUNCTION assessment_transition_role(from_status TEXT, to_status TEXT) RETURNS TEXT
LANGUAGE sql IMMUTABLE AS $$
    SELECT CASE from_status || ' -> ' || to_status
        WHEN 'DRAFT -> PROPOSED'      THEN 'ANY'      -- submitting: OWNER or RESEARCHER
        WHEN 'PROPOSED -> APPROVED'   THEN 'OWNER'
        WHEN 'PROPOSED -> REJECTED'   THEN 'OWNER'
        WHEN 'PROPOSED -> RETURNED'   THEN 'OWNER'
        WHEN 'APPROVED -> SUPERSEDED' THEN 'OWNER'
        WHEN 'APPROVED -> WITHDRAWN'  THEN 'OWNER'
    END
$$;

CREATE FUNCTION assessment_log_event(target_id INTEGER, old_status TEXT, new_status TEXT) RETURNS VOID
LANGUAGE plpgsql AS $$
DECLARE
    actor RECORD;
BEGIN
    SELECT * INTO actor FROM assessment_actor();
    INSERT INTO assessment_events (assessment_id, from_status, to_status, actor_role, actor_name, note)
    VALUES (target_id, old_status, new_status, actor.actor_role, actor.actor_name, actor.note);
END $$;

-- 11. Creating: only in a REAL or TEST catalogue, only as a DRAFT, only with an actor (the creation event, written
--     after the insert, needs one: no actor, no event, no row). A revision must follow a RETURNED assessment of the
--     same dimension, numbered one higher.
CREATE FUNCTION assessment_before_insert() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    original RECORD;
BEGIN
    PERFORM require_catalogue_kind('recording an assessment', 'REAL', 'TEST');
    IF NEW.status <> 'DRAFT' THEN
        RAISE EXCEPTION 'A new assessment starts as DRAFT, not %', NEW.status
            USING HINT = 'Insert it as DRAFT, then change its status: every change is recorded.';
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

CREATE FUNCTION assessment_after_insert() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    PERFORM assessment_log_event(NEW.id, NULL, NEW.status);
    RETURN NULL;
END $$;

-- 12. Changing: content only while DRAFT; a status change only along the lifecycle, by the right role, and
--     changing nothing else, except the owner's final score and confidence on approval.
CREATE FUNCTION assessment_before_update() RETURNS trigger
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
    RETURN NEW;
END $$;

CREATE FUNCTION assessment_after_status_change() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    PERFORM assessment_log_event(NEW.id, OLD.status, NEW.status);
    RETURN NULL;
END $$;

CREATE FUNCTION assessment_records_are_kept() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION '% on % refused: assessment records are kept', TG_OP, TG_TABLE_NAME
        USING HINT = 'Assessments and their history are never deleted. Withdraw or supersede instead.';
END $$;

CREATE TRIGGER assessments_before_insert BEFORE INSERT ON assessments
    FOR EACH ROW EXECUTE FUNCTION assessment_before_insert();
CREATE TRIGGER assessments_after_insert AFTER INSERT ON assessments
    FOR EACH ROW EXECUTE FUNCTION assessment_after_insert();
CREATE TRIGGER assessments_before_update BEFORE UPDATE ON assessments
    FOR EACH ROW EXECUTE FUNCTION assessment_before_update();
CREATE TRIGGER assessments_after_status_change AFTER UPDATE ON assessments
    FOR EACH ROW WHEN (OLD.status IS DISTINCT FROM NEW.status) EXECUTE FUNCTION assessment_after_status_change();
CREATE TRIGGER assessments_no_delete BEFORE DELETE ON assessments
    FOR EACH ROW EXECUTE FUNCTION assessment_records_are_kept();

-- 13. Content under an assessment changes only while it is a DRAFT. Checked for the old row (UPDATE, DELETE) and the
--     new one (INSERT, UPDATE), so nothing can be moved into or out of a submitted assessment. FOR SHARE locks the
--     assessment row until this transaction ends, so a submission made at the same time waits instead of slipping
--     between the check and the write.
CREATE FUNCTION assessment_id_of(table_name TEXT, row_data JSONB) RETURNS INTEGER
LANGUAGE sql STABLE AS $$
    SELECT CASE table_name
        WHEN 'findings' THEN
            (SELECT ra.assessment_id FROM research_areas ra WHERE ra.id = (row_data ->> 'research_area_id')::INTEGER)
        WHEN 'finding_evidence' THEN
            (SELECT ra.assessment_id FROM findings f JOIN research_areas ra ON ra.id = f.research_area_id
             WHERE f.id = (row_data ->> 'finding_id')::INTEGER)
        ELSE (row_data ->> 'assessment_id')::INTEGER
    END
$$;

CREATE FUNCTION assessment_content_only_in_draft() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    ids INTEGER[] := '{}';
    target INTEGER;
    current_status TEXT;
BEGIN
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

CREATE TRIGGER assessment_configurations_draft_only BEFORE INSERT OR UPDATE OR DELETE ON assessment_configurations
    FOR EACH ROW EXECUTE FUNCTION assessment_content_only_in_draft();
CREATE TRIGGER research_areas_draft_only BEFORE INSERT OR UPDATE OR DELETE ON research_areas
    FOR EACH ROW EXECUTE FUNCTION assessment_content_only_in_draft();
CREATE TRIGGER findings_draft_only BEFORE INSERT OR UPDATE OR DELETE ON findings
    FOR EACH ROW EXECUTE FUNCTION assessment_content_only_in_draft();
CREATE TRIGGER finding_evidence_draft_only BEFORE INSERT OR UPDATE OR DELETE ON finding_evidence
    FOR EACH ROW EXECUTE FUNCTION assessment_content_only_in_draft();
CREATE TRIGGER confidence_factors_draft_only BEFORE INSERT OR UPDATE OR DELETE ON confidence_factors
    FOR EACH ROW EXECUTE FUNCTION assessment_content_only_in_draft();

-- 14. A source used by submitted research is frozen too (deleting a used source is already refused by the foreign
--     key). Sources used only by drafts, or by nothing, can still be corrected.
CREATE FUNCTION source_frozen_once_used() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    user_id INTEGER;
BEGIN
    SELECT a.id INTO user_id
    FROM finding_evidence fe
    JOIN findings f ON f.id = fe.finding_id
    JOIN research_areas ra ON ra.id = f.research_area_id
    JOIN assessments a ON a.id = ra.assessment_id
    WHERE fe.source_id = OLD.id AND a.status <> 'DRAFT'
    ORDER BY a.id
    LIMIT 1
    FOR SHARE OF a;
    IF user_id IS NOT NULL THEN
        RAISE EXCEPTION '% on sources refused: source % backs submitted assessment %', TG_OP, OLD.id, user_id
            USING HINT = 'Add a new source row instead.';
    END IF;
    RETURN coalesce(NEW, OLD);
END $$;

CREATE TRIGGER sources_frozen_once_used BEFORE UPDATE OR DELETE ON sources
    FOR EACH ROW EXECUTE FUNCTION source_frozen_once_used();

-- 15. The history is append-only, and written only by the assessment triggers: pg_trigger_depth() is 1 for an
--     INSERT a person makes, and 2 or more when a trigger makes it.
CREATE FUNCTION assessment_event_only_by_trigger() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF pg_trigger_depth() < 2 THEN
        RAISE EXCEPTION 'assessment_events is written by the database itself'
            USING HINT = 'Change the assessment''s status instead; the change is recorded automatically.';
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER assessment_events_by_trigger_only BEFORE INSERT ON assessment_events
    FOR EACH ROW EXECUTE FUNCTION assessment_event_only_by_trigger();
CREATE TRIGGER assessment_events_no_change BEFORE UPDATE OR DELETE ON assessment_events
    FOR EACH ROW EXECUTE FUNCTION assessment_records_are_kept();

-- TRUNCATE skips row triggers, so every record table refuses it separately.
CREATE TRIGGER assessments_no_truncate BEFORE TRUNCATE ON assessments
    FOR EACH STATEMENT EXECUTE FUNCTION assessment_records_are_kept();
CREATE TRIGGER assessment_configurations_no_truncate BEFORE TRUNCATE ON assessment_configurations
    FOR EACH STATEMENT EXECUTE FUNCTION assessment_records_are_kept();
CREATE TRIGGER research_areas_no_truncate BEFORE TRUNCATE ON research_areas
    FOR EACH STATEMENT EXECUTE FUNCTION assessment_records_are_kept();
CREATE TRIGGER findings_no_truncate BEFORE TRUNCATE ON findings
    FOR EACH STATEMENT EXECUTE FUNCTION assessment_records_are_kept();
CREATE TRIGGER finding_evidence_no_truncate BEFORE TRUNCATE ON finding_evidence
    FOR EACH STATEMENT EXECUTE FUNCTION assessment_records_are_kept();
CREATE TRIGGER confidence_factors_no_truncate BEFORE TRUNCATE ON confidence_factors
    FOR EACH STATEMENT EXECUTE FUNCTION assessment_records_are_kept();
CREATE TRIGGER sources_no_truncate BEFORE TRUNCATE ON sources
    FOR EACH STATEMENT EXECUTE FUNCTION assessment_records_are_kept();
CREATE TRIGGER assessment_events_no_truncate BEFORE TRUNCATE ON assessment_events
    FOR EACH STATEMENT EXECUTE FUNCTION assessment_records_are_kept();

-- 16. Revision by copy: a RETURNED assessment stays as it was; its whole tree (scope, coverage, areas, findings,
--     evidence links, confidence factors) is copied into a new DRAFT that points back at it. Sources are shared,
--     not copied. The owner's decision fields are not copied (a returned assessment has none). Needs an actor.
--     Returns the new assessment's id.
CREATE FUNCTION revise_assessment(returned_id INTEGER) RETURNS INTEGER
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

    INSERT INTO assessments (dimension, title, year_from, year_to,
                             engine_scope, engine_id, engine_scope_note,
                             transmission_scope, transmission, transmission_code, transmission_scope_note,
                             drivetrain_scope, drivetrain, drivetrain_scope_note,
                             proposed_score, confidence, confidence_reasoning, summary, methodology_version,
                             revision_of, revision)
    VALUES (src.dimension, src.title, src.year_from, src.year_to,
            src.engine_scope, src.engine_id, src.engine_scope_note,
            src.transmission_scope, src.transmission, src.transmission_code, src.transmission_scope_note,
            src.drivetrain_scope, src.drivetrain, src.drivetrain_scope_note,
            src.proposed_score, src.confidence, src.confidence_reasoning, src.summary, src.methodology_version,
            src.id, src.revision + 1)
    RETURNING id INTO copy_id;

    INSERT INTO assessment_configurations (assessment_id, configuration_id)
    SELECT copy_id, configuration_id FROM assessment_configurations WHERE assessment_id = returned_id;

    INSERT INTO confidence_factors (assessment_id, factor, rating, note)
    SELECT copy_id, factor, rating, note FROM confidence_factors WHERE assessment_id = returned_id;

    FOR area_row IN SELECT * FROM research_areas WHERE assessment_id = returned_id ORDER BY id LOOP
        INSERT INTO research_areas (assessment_id, dimension, area, status, conclusion, summary)
        VALUES (copy_id, area_row.dimension, area_row.area, area_row.status, area_row.conclusion, area_row.summary)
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
