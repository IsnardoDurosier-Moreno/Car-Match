-- V5: powertrain and fuel-economy provenance (PR A of the fuel-economy work; design approved 2026-12-29).
--
-- What this adds:
--   * Where fuel-economy figures come from: fuel_economy_sources (one row per file), fuel_economy_source_years (the
--     source's own statement of each model year's status), fuel_economy_records (one vehicle row as the source gave
--     it) and fuel_economy_values (one row per measure and cycle). All four are permanent: never updated or deleted.
--   * fuel_economy_mappings: a configuration linked to a record. RESEARCHER or OWNER proposes; only the OWNER
--     approves, rejects or withdraws. Research notes are evidence, never approval.
--   * fuel_economy_suspensions: takes a source, record or mapping out of publication without touching it.
--   * fuel_economy_events: the history, append-only, written only by triggers.
--   * configurations.powertrain_claim: the curated, evidenced statement of what the configuration is. It is never
--     published or scored; the selected record's classification is the authority. A mapping is approved only when the
--     two agree.
--   * car_specs: MPG becomes nullable (NULL = not assessed, never 0), and fuel_economy_mapping_id names the approved
--     mapping the MPG was copied from.
--   * fuel_economy_problems(configuration): the one definition of mapping consistency and publication eligibility.
--     The deferred constraint triggers, the selection function and the application's repository guard all use it.
--   * carmatch_app: the application's database role (NOLOGIN; the app's pool runs SET ROLE carmatch_app). It has
--     no write privileges on fuel_economy_events or flyway_schema_history.
--
-- Rules carried from the owner's decisions (FUEL_ECONOMY_DATA_SOURCES.md, 2026-12-28 and 2026-12-29):
--   * Four powertrain classes only: GASOLINE, CONVENTIONAL_HYBRID, BEV, PHEV. Anything else stays unclassified
--     (NULL) and gets no measure rows. Classification comes from source fields, never from names.
--   * Sources are DEVELOPMENT_ONLY and allowed only in DEMO and TEST catalogues, until licensing is resolved. A REAL
--     catalogue therefore holds no source, and its MPG stays NULL (not assessed) under V5.
--   * EPA Trends is a fallback: its records must be FINAL and ORIGINAL_STICKER, and it can't be selected while an
--     eligible fueleconomy.gov mapping exists.
--   * MPGe is never stored as MPG; a PHEV's gasoline-mode MPG is never published as its MPG.
--
-- Flyway runs this file in one transaction: a failure anywhere leaves the database at V4, unchanged. There is no undo
-- migration; recovery after a successful V5 is restoring the pg_dump backup (ARCHITECTURE.md, Migrations).
--
-- Who is acting: the existing assessment_act_as(role, name, note) sets the actor for the transaction. Every rule
-- below re-checks the role and name itself (fuel_economy_actor), so a value set directly with set_config is no way
-- around it. The actor is a recorded claim, not proof: there is no login, and a superuser can still disable triggers.

-- 0. Refuse what can't be carried over. Until V5 every car_specs row had MPG; in a REAL catalogue that MPG would
--    now need a source record, and none can exist. car_dealership was empty when V5 was written.
DO $$
DECLARE
    with_mpg BIGINT;
BEGIN
    IF (SELECT kind FROM catalogue_info) = 'REAL' THEN
        SELECT count(*) INTO with_mpg FROM car_specs WHERE mpg_city IS NOT NULL OR mpg_highway IS NOT NULL;
        IF with_mpg > 0 THEN
            RAISE EXCEPTION 'V5 refused: % REAL configuration(s) have MPG without a fuel-economy source record',
                with_mpg
                USING HINT = 'Back up (pg_dump), decide with the owner what to do with that MPG, then migrate. '
                          || 'Nothing was changed.';
        END IF;
    END IF;
END $$;

-- 1. Sources: one row per imported file.
CREATE TABLE fuel_economy_sources (
    id                  SERIAL PRIMARY KEY,
    source_kind         VARCHAR(30) NOT NULL
                        CHECK (source_kind IN ('FUELECONOMY_GOV_LIVE', 'FUELECONOMY_GOV_ARCHIVED', 'EPA_TRENDS')),
    original_url        TEXT NOT NULL CHECK (btrim(original_url) <> ''),
    archived_url        TEXT CHECK (btrim(archived_url) <> ''),
    snapshot_at         TIMESTAMPTZ,
    CONSTRAINT fuel_economy_sources_archived_has_snapshot
        CHECK ((source_kind = 'FUELECONOMY_GOV_ARCHIVED') = (archived_url IS NOT NULL AND snapshot_at IS NOT NULL)),
    retrieved_at        TIMESTAMPTZ NOT NULL,
    sha256              CHAR(64) NOT NULL UNIQUE CHECK (sha256 ~ '^[0-9a-f]{64}$'),
    size_bytes          BIGINT NOT NULL CHECK (size_bytes > 0),
    source_stated_date  DATE,
    -- Only DEVELOPMENT_ONLY exists until licensing and redistribution are resolved. A later migration may add
    -- PRODUCTION, tied to a licence record and to files retrieved under it; a row's approved use never changes.
    approved_use        VARCHAR(20) NOT NULL CHECK (approved_use = 'DEVELOPMENT_ONLY'),
    limitations         TEXT NOT NULL CHECK (btrim(limitations) <> ''),
    notes               TEXT NOT NULL CHECK (btrim(notes) <> '')
);

-- 2. The source's own statement of each model year's status, with where it was read. Never inferred, never edited:
--    a PRELIMINARY year stays PRELIMINARY in this file's records; a later FINAL file is a new source.
CREATE TABLE fuel_economy_source_years (
    source_id           INTEGER NOT NULL REFERENCES fuel_economy_sources(id),
    model_year          INTEGER NOT NULL CHECK (model_year BETWEEN 1984 AND 2100),
    year_status         VARCHAR(15) NOT NULL CHECK (year_status IN ('FINAL', 'PRELIMINARY', 'NOT_STATED')),
    status_evidence     TEXT NOT NULL CHECK (btrim(status_evidence) <> ''),   -- quotation and where it was read
    checked_at          TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (source_id, model_year)
);

-- 3. One vehicle row as the source gave it.
CREATE TABLE fuel_economy_records (
    id                  SERIAL PRIMARY KEY,
    source_id           INTEGER NOT NULL,
    model_year          INTEGER NOT NULL,
    FOREIGN KEY (source_id, model_year) REFERENCES fuel_economy_source_years (source_id, model_year),
    external_id         VARCHAR(30) CHECK (btrim(external_id) <> ''),   -- fueleconomy.gov id; Trends has none
    mfr_code            VARCHAR(10),
    model_type_index    VARCHAR(10),
    make_text           TEXT NOT NULL,      -- as the source spells it; shown only, never used to match
    model_text          TEXT NOT NULL,
    -- NULL = unclassified (diesel, flex-fuel, natural gas, fuel cell, or not determinable from the source fields).
    powertrain          VARCHAR(20) CHECK (powertrain IN ('GASOLINE', 'CONVENTIONAL_HYBRID', 'BEV', 'PHEV')),
    powertrain_evidence TEXT NOT NULL CHECK (btrim(powertrain_evidence) <> ''),   -- the raw source fields
    -- The source's drivetrain, transmission type and cylinder count, normalised by the importer. NULL = the source
    -- is ambiguous or silent (e.g. '4-Wheel or All-Wheel Drive', 'Automatic (AM-S7)'); never guessed.
    drivetrain          VARCHAR(10) CHECK (drivetrain IN ('FWD', 'RWD', 'AWD', 'FOUR_WD')),
    transmission        VARCHAR(15) CHECK (transmission IN ('MANUAL', 'AUTOMATIC', 'CVT', 'DCT')),
    cylinders           INTEGER CHECK (cylinders >= 0),
    value_kind          VARCHAR(20) NOT NULL CHECK (value_kind IN ('AS_PUBLISHED', 'ORIGINAL_STICKER')),
    source_modified_on  DATE,
    raw_row             JSONB NOT NULL,
    UNIQUE (source_id, external_id)
);
CREATE INDEX idx_fuel_economy_records_source ON fuel_economy_records(source_id);

-- 4. Measurements, one row per measure and cycle. NUMERIC without precision stores the value exactly as given:
--    NUMERIC(8,2) would round a third decimal silently. Label MPG and MPGe are whole numbers; a fraction is refused,
--    never rounded.
CREATE TABLE fuel_economy_values (
    record_id           INTEGER NOT NULL REFERENCES fuel_economy_records(id),
    measure             VARCHAR(25) NOT NULL CHECK (measure IN ('GASOLINE_MPG', 'ELECTRIC_MPGE',
                        'ELECTRIC_KWH_PER_100MI', 'COMPOSITE_MPGE', 'ELECTRIC_RANGE_MI', 'TOTAL_RANGE_MI')),
    cycle               VARCHAR(10) NOT NULL CHECK (cycle IN ('CITY', 'HIGHWAY', 'COMBINED')),
    value               NUMERIC NOT NULL CHECK (value > 0),
    CONSTRAINT fuel_economy_values_label_figures_are_whole
        CHECK (measure NOT IN ('GASOLINE_MPG', 'ELECTRIC_MPGE', 'COMPOSITE_MPGE') OR value = trunc(value)),
    CONSTRAINT fuel_economy_values_total_range_is_combined CHECK (measure <> 'TOTAL_RANGE_MI' OR cycle = 'COMBINED'),
    source_field        TEXT NOT NULL CHECK (btrim(source_field) <> ''),   -- e.g. 'city08', 'MFR_CITY_FE_LABEL'
    source_unit         TEXT NOT NULL CHECK (btrim(source_unit) <> ''),    -- as the source states it
    PRIMARY KEY (record_id, measure, cycle)
);

-- 5. The configuration's curated powertrain claim, from manufacturer documentation (owner, 2026-12-29): the
--    document (title and URL or identifiable reference), the exact specification field with its quoted value, and
--    the model year and configuration it applies to. Never a model or trim name. OWNER only.
ALTER TABLE configurations
    ADD COLUMN powertrain_claim VARCHAR(20)
        CHECK (powertrain_claim IN ('GASOLINE', 'CONVENTIONAL_HYBRID', 'BEV', 'PHEV')),
    ADD COLUMN powertrain_claim_document TEXT CHECK (btrim(powertrain_claim_document) <> ''),
    ADD COLUMN powertrain_claim_field TEXT CHECK (btrim(powertrain_claim_field) <> ''),
    ADD COLUMN powertrain_claim_applicability TEXT CHECK (btrim(powertrain_claim_applicability) <> ''),
    ADD CONSTRAINT configurations_powertrain_claim_has_evidence CHECK (
        num_nonnulls(powertrain_claim, powertrain_claim_document, powertrain_claim_field,
                     powertrain_claim_applicability) IN (0, 4));

-- 6. Mappings: PROPOSED -> APPROVED or REJECTED; APPROVED -> WITHDRAWN. Never deleted.
CREATE TABLE fuel_economy_mappings (
    id                      SERIAL PRIMARY KEY,
    configuration_id        INTEGER NOT NULL REFERENCES configurations(id),
    record_id               INTEGER NOT NULL REFERENCES fuel_economy_records(id),
    status                  VARCHAR(10) NOT NULL DEFAULT 'PROPOSED'
                            CHECK (status IN ('PROPOSED', 'APPROVED', 'REJECTED', 'WITHDRAWN')),
    -- Research evidence written by the proposer: supporting evidence, never approval.
    trim_coverage_note      TEXT NOT NULL CHECK (btrim(trim_coverage_note) <> ''),
    engine_note             TEXT NOT NULL CHECK (btrim(engine_note) <> ''),
    drivetrain_resolution   TEXT CHECK (btrim(drivetrain_resolution) <> ''),     -- iff the record's drivetrain is NULL
    transmission_resolution TEXT CHECK (btrim(transmission_resolution) <> ''),   -- iff its transmission is NULL
    proposed_by             VARCHAR(100) NOT NULL CHECK (btrim(proposed_by) <> ''),
    proposed_by_role        VARCHAR(10) NOT NULL CHECK (proposed_by_role IN ('OWNER', 'RESEARCHER')),
    proposed_at             TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- The OWNER's own decision.
    decided_by              VARCHAR(100) CHECK (btrim(decided_by) <> ''),
    decided_at              TIMESTAMPTZ,
    decision_note           TEXT CHECK (btrim(decision_note) <> ''),
    withdrawn_by            VARCHAR(100) CHECK (btrim(withdrawn_by) <> ''),
    withdrawn_at            TIMESTAMPTZ,
    withdrawn_reason        TEXT CHECK (btrim(withdrawn_reason) <> ''),
    CONSTRAINT fuel_economy_mappings_decision_recorded CHECK (
        (status = 'PROPOSED') = (decided_by IS NULL AND decided_at IS NULL AND decision_note IS NULL)),
    CONSTRAINT fuel_economy_mappings_decision_complete CHECK (num_nonnulls(decided_by, decided_at, decision_note)
                                                               IN (0, 3)),
    CONSTRAINT fuel_economy_mappings_withdrawal_recorded CHECK (
        (status = 'WITHDRAWN') = (withdrawn_by IS NOT NULL AND withdrawn_at IS NOT NULL
                                  AND withdrawn_reason IS NOT NULL)),
    UNIQUE (id, configuration_id)           -- the target of car_specs' foreign key
);
-- At most one open mapping per pair; after a rejection or withdrawal the pair can be proposed again as a new row.
CREATE UNIQUE INDEX fuel_economy_mappings_one_open ON fuel_economy_mappings (configuration_id, record_id)
    WHERE status IN ('PROPOSED', 'APPROVED');
CREATE INDEX idx_fuel_economy_mappings_record ON fuel_economy_mappings(record_id);

-- 7. Suspensions: a source, a record or one mapping taken out of publication. Lifted once, never deleted.
CREATE TABLE fuel_economy_suspensions (
    id              SERIAL PRIMARY KEY,
    source_id       INTEGER REFERENCES fuel_economy_sources(id),
    record_id       INTEGER REFERENCES fuel_economy_records(id),
    mapping_id      INTEGER REFERENCES fuel_economy_mappings(id),
    CONSTRAINT fuel_economy_suspensions_one_target CHECK (num_nonnulls(source_id, record_id, mapping_id) = 1),
    reason_kind     VARCHAR(25) NOT NULL
                    CHECK (reason_kind IN ('SOURCE_CORRECTION', 'CONFIGURATION_MISMATCH', 'RELIABILITY_CONCERN')),
    reason          TEXT NOT NULL CHECK (btrim(reason) <> ''),
    suspended_by    VARCHAR(100) NOT NULL CHECK (btrim(suspended_by) <> ''),
    suspended_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    lifted_by       VARCHAR(100) CHECK (btrim(lifted_by) <> ''),
    lifted_at       TIMESTAMPTZ,
    lift_reason     TEXT CHECK (btrim(lift_reason) <> ''),
    CONSTRAINT fuel_economy_suspensions_lift_complete CHECK (num_nonnulls(lifted_by, lifted_at, lift_reason) IN (0, 3))
);

-- 8. History. Written only by the triggers below; the application role can only read it.
CREATE TABLE fuel_economy_events (
    id                  SERIAL PRIMARY KEY,
    occurred_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    event               VARCHAR(25) NOT NULL CHECK (event IN ('MAPPING_PROPOSED', 'MAPPING_APPROVED',
                        'MAPPING_REJECTED', 'MAPPING_WITHDRAWN', 'SUSPENDED', 'SUSPENSION_LIFTED', 'SELECTED',
                        'SELECTION_CLEARED', 'CLAIM_SET')),
    configuration_id    INTEGER REFERENCES configurations(id),
    mapping_id          INTEGER REFERENCES fuel_economy_mappings(id),
    suspension_id       INTEGER REFERENCES fuel_economy_suspensions(id),
    mpg_city            INTEGER,            -- the published MPG at a selection
    mpg_highway         INTEGER,
    actor_name          VARCHAR(100) NOT NULL CHECK (btrim(actor_name) <> ''),
    actor_role          VARCHAR(10) NOT NULL CHECK (actor_role IN ('OWNER', 'RESEARCHER')),
    note                TEXT
);

-- 9. car_specs: MPG can be missing (not assessed), both or neither, and names the mapping it came from.
ALTER TABLE car_specs ALTER COLUMN mpg_city DROP NOT NULL;
ALTER TABLE car_specs ALTER COLUMN mpg_highway DROP NOT NULL;
ALTER TABLE car_specs ADD CONSTRAINT car_specs_mpg_both_or_neither CHECK ((mpg_city IS NULL) = (mpg_highway IS NULL));
ALTER TABLE car_specs ADD COLUMN fuel_economy_mapping_id INTEGER;
ALTER TABLE car_specs ADD CONSTRAINT car_specs_fuel_economy_mapping_is_own
    FOREIGN KEY (fuel_economy_mapping_id, configuration_id) REFERENCES fuel_economy_mappings (id, configuration_id);
CREATE INDEX idx_car_specs_fuel_economy_mapping ON car_specs(fuel_economy_mapping_id);

-- 10. The actor, validated by every rule that needs one: a recognized role among those allowed, and a name.
CREATE FUNCTION fuel_economy_actor(action TEXT, allowed TEXT[],
                                   OUT actor_role TEXT, OUT actor_name TEXT, OUT note TEXT)
LANGUAGE plpgsql STABLE AS $$
BEGIN
    actor_role := nullif(btrim(coalesce(current_setting('carmatch.actor_role', true), '')), '');
    actor_name := nullif(btrim(coalesce(current_setting('carmatch.actor_name', true), '')), '');
    note := nullif(btrim(coalesce(current_setting('carmatch.actor_note', true), '')), '');
    IF actor_role IS NULL OR actor_name IS NULL THEN
        RAISE EXCEPTION 'Refused %: no actor for this change', action
            USING HINT = 'Call assessment_act_as(''OWNER'' or ''RESEARCHER'', name, note) first, '
                      || 'in the same transaction (BEGIN ... COMMIT).';
    END IF;
    IF actor_role NOT IN ('OWNER', 'RESEARCHER') THEN
        RAISE EXCEPTION 'Refused %: % is not a recognized actor role', action, actor_role;
    END IF;
    IF NOT actor_role = ANY (allowed) THEN
        RAISE EXCEPTION 'Refused %: a % may not do this (allowed: %)', action, actor_role,
            array_to_string(allowed, ', ');
    END IF;
END $$;

-- 11. Source data is permanent.
CREATE FUNCTION fuel_economy_data_is_kept() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION '% on % refused: fuel-economy source data and history are kept', TG_OP, TG_TABLE_NAME
        USING HINT = 'Import a new source instead, or suspend this one (suspend_fuel_economy).';
END $$;

CREATE FUNCTION fuel_economy_source_before_insert() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    PERFORM require_catalogue_kind('recording a development-only fuel economy source', 'DEMO', 'TEST');
    RETURN NEW;
END $$;

CREATE FUNCTION fuel_economy_record_before_insert() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    kind TEXT;
    status TEXT;
BEGIN
    SELECT s.source_kind, y.year_status INTO kind, status
    FROM fuel_economy_sources s
    JOIN fuel_economy_source_years y ON y.source_id = s.id AND y.model_year = NEW.model_year
    WHERE s.id = NEW.source_id;
    IF kind IS NULL THEN
        RETURN NEW;                         -- the foreign key reports the missing source year
    END IF;
    IF (kind = 'EPA_TRENDS') <> (NEW.value_kind = 'ORIGINAL_STICKER') THEN
        RAISE EXCEPTION 'A record from a % source is %, not %', kind,
            CASE WHEN kind = 'EPA_TRENDS' THEN 'ORIGINAL_STICKER' ELSE 'AS_PUBLISHED' END, NEW.value_kind;
    END IF;
    IF kind = 'EPA_TRENDS' AND status <> 'FINAL' THEN
        RAISE EXCEPTION 'EPA Trends records must be from a FINAL model year; MY% is %', NEW.model_year, status
            USING HINT = 'The Trends fallback is approved only for model years EPA marks final.';
    END IF;
    RETURN NEW;
END $$;

CREATE FUNCTION fuel_economy_value_before_insert() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    r RECORD;
    allowed TEXT[];
    trends_unit TEXT;
BEGIN
    SELECT fr.powertrain, s.source_kind INTO r
    FROM fuel_economy_records fr JOIN fuel_economy_sources s ON s.id = fr.source_id
    WHERE fr.id = NEW.record_id;
    IF NOT FOUND THEN
        RETURN NEW;                         -- the foreign key reports the missing record
    END IF;
    IF r.powertrain IS NULL THEN
        RAISE EXCEPTION 'Record % is unclassified: it keeps its raw row but no measure rows until classified',
            NEW.record_id;
    END IF;
    allowed := CASE
        WHEN r.powertrain IN ('GASOLINE', 'CONVENTIONAL_HYBRID') THEN ARRAY['GASOLINE_MPG']
        WHEN r.powertrain = 'BEV' AND r.source_kind = 'EPA_TRENDS'
            THEN ARRAY['ELECTRIC_MPGE', 'ELECTRIC_KWH_PER_100MI']
        WHEN r.powertrain = 'BEV' THEN ARRAY['ELECTRIC_MPGE', 'ELECTRIC_KWH_PER_100MI', 'ELECTRIC_RANGE_MI']
        WHEN r.source_kind = 'EPA_TRENDS' THEN ARRAY['GASOLINE_MPG']    -- Trends has no PHEV electric values
        ELSE ARRAY['GASOLINE_MPG', 'ELECTRIC_MPGE', 'ELECTRIC_KWH_PER_100MI', 'COMPOSITE_MPGE',
                   'ELECTRIC_RANGE_MI', 'TOTAL_RANGE_MI']
    END;
    IF NOT NEW.measure = ANY (allowed) THEN
        RAISE EXCEPTION 'A % record from % can''t hold %; allowed: %', r.powertrain, r.source_kind, NEW.measure,
            array_to_string(allowed, ', ');
    END IF;
    -- (A CASE inside IF ... THEN would end the condition at its own THEN, so the unit is worked out first.)
    trends_unit := CASE WHEN NEW.measure = 'ELECTRIC_KWH_PER_100MI' THEN 'KW-HR/100Miles' ELSE 'MPG' END;
    IF r.source_kind = 'EPA_TRENDS' AND NEW.source_unit <> trends_unit THEN
        RAISE EXCEPTION 'EPA Trends unit % does not fit %', NEW.source_unit, NEW.measure;
    END IF;
    IF EXISTS (SELECT 1 FROM fuel_economy_mappings WHERE record_id = NEW.record_id AND status = 'APPROVED') THEN
        RAISE EXCEPTION 'Record % has an approved mapping: its values can''t grow', NEW.record_id
            USING HINT = 'Import a new source with the complete record instead.';
    END IF;
    RETURN NEW;
END $$;

-- 12. Consistency and eligibility: the one definition. Each function returns every problem it finds.

-- The facts a mapping can be checked against (L1-L5). Cylinders are an engine-identity check only: they never
-- establish a powertrain. The powertrain is checked only against the configuration's evidenced claim.
CREATE FUNCTION fuel_economy_mapping_fact_problems(target_mapping INTEGER) RETURNS TEXT[]
LANGUAGE plpgsql STABLE AS $$
DECLARE
    m RECORD;
    problems TEXT[] := '{}';
BEGIN
    SELECT fm.drivetrain_resolution, fm.transmission_resolution,
           fr.model_year AS record_year, fr.drivetrain AS record_drivetrain,
           fr.transmission AS record_transmission, fr.cylinders AS record_cylinders,
           fr.powertrain AS record_powertrain,
           my.year AS configuration_year, c.drivetrain AS configuration_drivetrain,
           c.transmission AS configuration_transmission, c.powertrain_claim, cs.engine_cylinders
    INTO m
    FROM fuel_economy_mappings fm
    JOIN fuel_economy_records fr ON fr.id = fm.record_id
    JOIN configurations c        ON c.id = fm.configuration_id
    JOIN trims t                 ON t.id = c.trim_id
    JOIN model_years my          ON my.id = t.model_year_id
    LEFT JOIN car_specs cs       ON cs.configuration_id = c.id
    WHERE fm.id = target_mapping;
    IF NOT FOUND THEN
        RETURN ARRAY['mapping ' || target_mapping || ' does not exist'];
    END IF;

    IF m.record_year <> m.configuration_year THEN
        problems := array_append(problems, format('model year: the record is MY%s, the configuration MY%s',
                                                  m.record_year, m.configuration_year));
    END IF;
    IF m.record_drivetrain IS NOT NULL THEN
        IF m.record_drivetrain <> m.configuration_drivetrain THEN
            problems := array_append(problems, format('drivetrain: the record states %s, the configuration is %s',
                                                      m.record_drivetrain, m.configuration_drivetrain));
        END IF;
        IF m.drivetrain_resolution IS NOT NULL THEN
            problems := array_append(problems,
                'drivetrain: a resolution is given although the record states its drivetrain');
        END IF;
    ELSIF m.drivetrain_resolution IS NULL THEN
        problems := array_append(problems,
            'drivetrain: the record does not state it unambiguously; a drivetrain resolution is required');
    END IF;
    IF m.record_transmission IS NOT NULL THEN
        IF m.record_transmission <> m.configuration_transmission THEN
            problems := array_append(problems, format('transmission: the record states %s, the configuration is %s',
                                                      m.record_transmission, m.configuration_transmission));
        END IF;
        IF m.transmission_resolution IS NOT NULL THEN
            problems := array_append(problems,
                'transmission: a resolution is given although the record states its transmission');
        END IF;
    ELSIF m.transmission_resolution IS NULL THEN
        problems := array_append(problems,
            'transmission: the record does not state it unambiguously; a transmission resolution is required');
    END IF;
    IF m.record_cylinders IS NOT NULL AND m.engine_cylinders IS NOT NULL
       AND m.record_cylinders <> m.engine_cylinders THEN
        problems := array_append(problems, format('cylinders: the record states %s, the catalogue has %s',
                                                  m.record_cylinders, m.engine_cylinders));
    END IF;
    IF m.record_powertrain IS NULL THEN
        problems := array_append(problems, 'powertrain: the record is unclassified');
    END IF;
    IF m.powertrain_claim IS NULL THEN
        problems := array_append(problems, 'powertrain: the configuration has no evidenced powertrain claim');
    END IF;
    IF m.record_powertrain <> m.powertrain_claim THEN
        problems := array_append(problems, format('powertrain: the record is %s, the configuration''s claim is %s',
                                                  m.record_powertrain, m.powertrain_claim));
    END IF;
    RETURN problems;
END $$;

-- Why a mapping can't be published (empty = eligible): approved, not suspended, consistent with the facts, able to
-- publish what its powertrain needs, and (in REAL) from a production source, which V5 makes impossible.
CREATE FUNCTION fuel_economy_mapping_ineligibility(target_mapping INTEGER) RETURNS TEXT[]
LANGUAGE plpgsql STABLE AS $$
DECLARE
    m RECORD;
    problems TEXT[] := '{}';
    suspensions TEXT;
BEGIN
    SELECT fm.status, fm.record_id, fr.source_id, fr.powertrain, s.approved_use INTO m
    FROM fuel_economy_mappings fm
    JOIN fuel_economy_records fr ON fr.id = fm.record_id
    JOIN fuel_economy_sources s  ON s.id = fr.source_id
    WHERE fm.id = target_mapping;
    IF NOT FOUND THEN
        RETURN ARRAY['mapping ' || target_mapping || ' does not exist'];
    END IF;
    IF m.status <> 'APPROVED' THEN
        problems := array_append(problems, 'status is ' || m.status || ', not APPROVED');
    END IF;
    SELECT string_agg(su.id::TEXT, ', ' ORDER BY su.id) INTO suspensions
    FROM fuel_economy_suspensions su
    WHERE su.lifted_at IS NULL
      AND (su.mapping_id = target_mapping OR su.record_id = m.record_id OR su.source_id = m.source_id);
    IF suspensions IS NOT NULL THEN
        problems := array_append(problems, 'suspended (suspension ' || suspensions || ')');
    END IF;
    problems := array_cat(problems, fuel_economy_mapping_fact_problems(target_mapping));
    IF m.powertrain IN ('GASOLINE', 'CONVENTIONAL_HYBRID')
       AND (SELECT count(*) FROM fuel_economy_values v
            WHERE v.record_id = m.record_id AND v.measure = 'GASOLINE_MPG' AND v.cycle IN ('CITY', 'HIGHWAY')) < 2 THEN
        problems := array_append(problems, 'the record has no gasoline MPG for both city and highway');
    END IF;
    IF (SELECT kind FROM catalogue_info) = 'REAL' AND m.approved_use <> 'PRODUCTION' THEN
        problems := array_append(problems,
            'its source is approved for development only; the REAL catalogue can''t publish it');
    END IF;
    RETURN problems;
END $$;

-- Everything wrong with one configuration's fuel economy (empty = consistent). The shared source of truth: the
-- deferred constraint triggers, select_fuel_economy_mapping and the application's repository guard all call it.
CREATE FUNCTION fuel_economy_problems(target_configuration INTEGER) RETURNS TEXT[]
LANGUAGE plpgsql STABLE AS $$
DECLARE
    kind TEXT := (SELECT ci.kind FROM catalogue_info ci);
    spec RECORD;
    selected RECORD;
    other RECORD;
    problems TEXT[] := '{}';
    issues TEXT[];
    expected_city NUMERIC;
    expected_highway NUMERIC;
BEGIN
    -- Every approved mapping must still fit the configuration's facts (they may have changed since approval).
    FOR other IN SELECT fm.id FROM fuel_economy_mappings fm
                 WHERE fm.configuration_id = target_configuration AND fm.status = 'APPROVED' ORDER BY fm.id LOOP
        issues := fuel_economy_mapping_fact_problems(other.id);
        IF cardinality(issues) > 0 THEN
            problems := array_cat(problems, ARRAY(SELECT 'approved mapping ' || other.id || ': ' || x
                                                  FROM unnest(issues) AS x));
        END IF;
    END LOOP;

    SELECT cs.mpg_city, cs.mpg_highway, cs.fuel_economy_mapping_id INTO spec
    FROM car_specs cs WHERE cs.configuration_id = target_configuration;
    IF NOT FOUND THEN
        RETURN problems;
    END IF;

    IF spec.fuel_economy_mapping_id IS NULL THEN
        IF kind = 'REAL' AND spec.mpg_city IS NOT NULL THEN
            problems := array_append(problems,
                'the REAL catalogue has MPG without a selected, approved fuel-economy source record');
        END IF;
        RETURN problems;
    END IF;

    issues := fuel_economy_mapping_ineligibility(spec.fuel_economy_mapping_id);
    IF cardinality(issues) > 0 THEN
        problems := array_cat(problems, ARRAY(SELECT 'selected mapping ' || spec.fuel_economy_mapping_id
                                                     || ' is not eligible: ' || x FROM unnest(issues) AS x));
    END IF;

    SELECT fm.record_id, fr.powertrain, s.source_kind INTO selected
    FROM fuel_economy_mappings fm
    JOIN fuel_economy_records fr ON fr.id = fm.record_id
    JOIN fuel_economy_sources s  ON s.id = fr.source_id
    WHERE fm.id = spec.fuel_economy_mapping_id;

    -- The published MPG is exactly the selected record's gasoline MPG, or empty.
    IF selected.powertrain IN ('GASOLINE', 'CONVENTIONAL_HYBRID') THEN
        SELECT v.value INTO expected_city FROM fuel_economy_values v
        WHERE v.record_id = selected.record_id AND v.measure = 'GASOLINE_MPG' AND v.cycle = 'CITY';
        SELECT v.value INTO expected_highway FROM fuel_economy_values v
        WHERE v.record_id = selected.record_id AND v.measure = 'GASOLINE_MPG' AND v.cycle = 'HIGHWAY';
        IF expected_city IS NULL OR expected_highway IS NULL THEN
            expected_city := NULL;
            expected_highway := NULL;
        END IF;
        IF spec.mpg_city::NUMERIC IS DISTINCT FROM expected_city
           OR spec.mpg_highway::NUMERIC IS DISTINCT FROM expected_highway THEN
            problems := array_append(problems, format('published MPG %s/%s differs from the selected record''s %s/%s',
                coalesce(spec.mpg_city::TEXT, 'empty'), coalesce(spec.mpg_highway::TEXT, 'empty'),
                coalesce(expected_city::TEXT, 'empty'), coalesce(expected_highway::TEXT, 'empty')));
        END IF;
    ELSIF selected.powertrain IN ('BEV', 'PHEV') AND spec.mpg_city IS NOT NULL THEN
        problems := array_append(problems, format('a %s record publishes no gasoline MPG; MPG must be empty',
                                                  selected.powertrain));
    END IF;

    -- EPA Trends is a fallback: not while an eligible fueleconomy.gov mapping exists.
    IF selected.source_kind = 'EPA_TRENDS' THEN
        FOR other IN SELECT fm.id FROM fuel_economy_mappings fm
                     JOIN fuel_economy_records fr ON fr.id = fm.record_id
                     JOIN fuel_economy_sources s  ON s.id = fr.source_id
                     WHERE fm.configuration_id = target_configuration AND fm.status = 'APPROVED'
                       AND s.source_kind IN ('FUELECONOMY_GOV_LIVE', 'FUELECONOMY_GOV_ARCHIVED')
                     ORDER BY fm.id LOOP
            IF cardinality(fuel_economy_mapping_ineligibility(other.id)) = 0 THEN
                problems := array_append(problems, format('EPA Trends is a fallback: mapping %s to a '
                    || 'fueleconomy.gov record is eligible and must be selected instead', other.id));
            END IF;
        END LOOP;
    END IF;
    RETURN problems;
END $$;

-- 13. Deferred checks: at COMMIT, every configuration a change can affect must have no problems. Deferred, so one
--     transaction can approve a mapping and select it, or lift a suspension and switch away from a fallback.
CREATE FUNCTION fuel_economy_check_configuration(target_configuration INTEGER) RETURNS VOID
LANGUAGE plpgsql AS $$
DECLARE
    issues TEXT[] := fuel_economy_problems(target_configuration);
BEGIN
    IF cardinality(issues) > 0 THEN
        RAISE EXCEPTION 'Fuel economy check failed for configuration %: %',
            (SELECT public_id FROM configurations WHERE id = target_configuration), array_to_string(issues, '; ')
            USING HINT = 'See fuel_economy_problems(configuration id). Nothing in this transaction was saved.';
    END IF;
END $$;

CREATE FUNCTION fuel_economy_deferred_check() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    target INTEGER;
BEGIN
    IF TG_TABLE_NAME IN ('car_specs', 'fuel_economy_mappings') THEN
        PERFORM fuel_economy_check_configuration(NEW.configuration_id);
    ELSIF TG_TABLE_NAME = 'configurations' THEN
        PERFORM fuel_economy_check_configuration(NEW.id);
    ELSIF TG_TABLE_NAME = 'trims' THEN
        FOR target IN SELECT c.id FROM configurations c WHERE c.trim_id = NEW.id LOOP
            PERFORM fuel_economy_check_configuration(target);
        END LOOP;
    ELSIF TG_TABLE_NAME = 'model_years' THEN
        FOR target IN SELECT c.id FROM configurations c JOIN trims t ON t.id = c.trim_id
                      WHERE t.model_year_id = NEW.id LOOP
            PERFORM fuel_economy_check_configuration(target);
        END LOOP;
    END IF;
    RETURN NULL;
END $$;

-- A suspension reaches every configuration mapped to its mapping, record or source.
CREATE FUNCTION fuel_economy_suspension_deferred_check() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    target INTEGER;
BEGIN
    FOR target IN
        SELECT DISTINCT fm.configuration_id FROM fuel_economy_mappings fm
        JOIN fuel_economy_records fr ON fr.id = fm.record_id
        WHERE fm.id = NEW.mapping_id OR fr.id = NEW.record_id OR fr.source_id = NEW.source_id
    LOOP
        PERFORM fuel_economy_check_configuration(target);
    END LOOP;
    RETURN NULL;
END $$;

-- 14. Mappings: who may do what.
CREATE FUNCTION fuel_economy_mapping_before_insert() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    a RECORD;
BEGIN
    SELECT * INTO a FROM fuel_economy_actor('proposing a fuel-economy mapping', ARRAY['OWNER', 'RESEARCHER']);
    IF NEW.status IS DISTINCT FROM 'PROPOSED' THEN
        RAISE EXCEPTION 'A mapping starts as PROPOSED, not %', NEW.status
            USING HINT = 'The OWNER approves it separately (approve_fuel_economy_mapping).';
    END IF;
    IF num_nonnulls(NEW.decided_by, NEW.decided_at, NEW.decision_note,
                    NEW.withdrawn_by, NEW.withdrawn_at, NEW.withdrawn_reason) > 0 THEN
        RAISE EXCEPTION 'A new mapping has no decision or withdrawal';
    END IF;
    NEW.proposed_by := a.actor_name;
    NEW.proposed_by_role := a.actor_role;
    NEW.proposed_at := now();
    RETURN NEW;
END $$;

CREATE FUNCTION fuel_economy_mapping_before_update() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    a RECORD;
BEGIN
    SELECT * INTO a FROM fuel_economy_actor('deciding on or withdrawing a fuel-economy mapping', ARRAY['OWNER']);
    IF (NEW.id, NEW.configuration_id, NEW.record_id, NEW.trim_coverage_note, NEW.engine_note,
        NEW.drivetrain_resolution, NEW.transmission_resolution, NEW.proposed_by, NEW.proposed_by_role,
        NEW.proposed_at)
       IS DISTINCT FROM
       (OLD.id, OLD.configuration_id, OLD.record_id, OLD.trim_coverage_note, OLD.engine_note,
        OLD.drivetrain_resolution, OLD.transmission_resolution, OLD.proposed_by, OLD.proposed_by_role,
        OLD.proposed_at) THEN
        RAISE EXCEPTION 'Mapping %: its content is frozen', OLD.id
            USING HINT = 'Reject it and propose a new mapping instead.';
    END IF;
    IF OLD.status = 'PROPOSED' AND NEW.status IN ('APPROVED', 'REJECTED') THEN
        IF num_nonnulls(NEW.withdrawn_by, NEW.withdrawn_at, NEW.withdrawn_reason) > 0 THEN
            RAISE EXCEPTION 'Mapping %: a decision is not a withdrawal', OLD.id;
        END IF;
        NEW.decided_by := a.actor_name;
        NEW.decided_at := now();
        NEW.decision_note := nullif(btrim(coalesce(NEW.decision_note, a.note, '')), '');
        IF NEW.decision_note IS NULL THEN
            RAISE EXCEPTION 'Mapping %: the OWNER''s % needs a note', OLD.id, lower(NEW.status);
        END IF;
    ELSIF OLD.status = 'APPROVED' AND NEW.status = 'WITHDRAWN' THEN
        IF (NEW.decided_by, NEW.decided_at, NEW.decision_note)
           IS DISTINCT FROM (OLD.decided_by, OLD.decided_at, OLD.decision_note) THEN
            RAISE EXCEPTION 'Mapping %: the approval is kept as it was', OLD.id;
        END IF;
        NEW.withdrawn_by := a.actor_name;
        NEW.withdrawn_at := now();
        NEW.withdrawn_reason := nullif(btrim(coalesce(NEW.withdrawn_reason, a.note, '')), '');
        IF NEW.withdrawn_reason IS NULL THEN
            RAISE EXCEPTION 'Mapping %: withdrawing needs a reason', OLD.id;
        END IF;
    ELSE
        RAISE EXCEPTION 'Mapping % can''t go from % to %', OLD.id, OLD.status, NEW.status
            USING HINT = 'Allowed: PROPOSED -> APPROVED or REJECTED; APPROVED -> WITHDRAWN.';
    END IF;
    RETURN NEW;
END $$;

-- 15. Suspensions: OWNER only; lifted once; the rest frozen.
CREATE FUNCTION fuel_economy_suspension_before_insert() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    a RECORD;
BEGIN
    SELECT * INTO a FROM fuel_economy_actor('suspending fuel-economy data', ARRAY['OWNER']);
    IF num_nonnulls(NEW.lifted_by, NEW.lifted_at, NEW.lift_reason) > 0 THEN
        RAISE EXCEPTION 'A new suspension is not lifted';
    END IF;
    NEW.suspended_by := a.actor_name;
    NEW.suspended_at := now();
    NEW.reason := nullif(btrim(coalesce(NEW.reason, a.note, '')), '');
    IF NEW.reason IS NULL THEN
        RAISE EXCEPTION 'A suspension needs a reason';
    END IF;
    RETURN NEW;
END $$;

CREATE FUNCTION fuel_economy_suspension_before_update() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    a RECORD;
BEGIN
    SELECT * INTO a FROM fuel_economy_actor('lifting a fuel-economy suspension', ARRAY['OWNER']);
    IF OLD.lifted_at IS NOT NULL THEN
        RAISE EXCEPTION 'Suspension % was already lifted', OLD.id;
    END IF;
    IF (NEW.id, NEW.source_id, NEW.record_id, NEW.mapping_id, NEW.reason_kind, NEW.reason, NEW.suspended_by,
        NEW.suspended_at)
       IS DISTINCT FROM
       (OLD.id, OLD.source_id, OLD.record_id, OLD.mapping_id, OLD.reason_kind, OLD.reason, OLD.suspended_by,
        OLD.suspended_at) THEN
        RAISE EXCEPTION 'Suspension %: only lifting it is allowed', OLD.id;
    END IF;
    NEW.lifted_by := a.actor_name;
    NEW.lifted_at := now();
    NEW.lift_reason := nullif(btrim(coalesce(NEW.lift_reason, a.note, '')), '');
    IF NEW.lift_reason IS NULL THEN
        RAISE EXCEPTION 'Lifting suspension % needs a reason', OLD.id;
    END IF;
    RETURN NEW;
END $$;

-- 16. The powertrain claim and the selection: OWNER only. The helpers say whether a row's claim or selection is
--     being set or changed; OLD is NULL for an INSERT.
CREATE FUNCTION configuration_claim_changed(op TEXT, new_row configurations, old_row configurations) RETURNS BOOLEAN
LANGUAGE plpgsql IMMUTABLE AS $$
BEGIN
    IF op = 'INSERT' THEN
        RETURN num_nonnulls(new_row.powertrain_claim, new_row.powertrain_claim_document,
                            new_row.powertrain_claim_field, new_row.powertrain_claim_applicability) > 0;
    END IF;
    RETURN (new_row.powertrain_claim, new_row.powertrain_claim_document, new_row.powertrain_claim_field,
            new_row.powertrain_claim_applicability)
           IS DISTINCT FROM
           (old_row.powertrain_claim, old_row.powertrain_claim_document, old_row.powertrain_claim_field,
            old_row.powertrain_claim_applicability);
END $$;

CREATE FUNCTION selection_changed(op TEXT, new_row car_specs, old_row car_specs) RETURNS BOOLEAN
LANGUAGE plpgsql IMMUTABLE AS $$
BEGIN
    IF op = 'INSERT' THEN
        RETURN new_row.fuel_economy_mapping_id IS NOT NULL;
    END IF;
    RETURN new_row.fuel_economy_mapping_id IS DISTINCT FROM old_row.fuel_economy_mapping_id;
END $$;

CREATE FUNCTION configuration_claim_before_write() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF NOT configuration_claim_changed(TG_OP, NEW, OLD) THEN
        RETURN NEW;
    END IF;
    PERFORM fuel_economy_actor('setting a powertrain claim', ARRAY['OWNER']);
    RETURN NEW;
END $$;

CREATE FUNCTION car_specs_selection_before_write() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF NOT selection_changed(TG_OP, NEW, OLD) THEN
        RETURN NEW;
    END IF;
    PERFORM fuel_economy_actor(CASE WHEN NEW.fuel_economy_mapping_id IS NULL
                                    THEN 'clearing a fuel-economy selection'
                                    ELSE 'selecting a fuel-economy record' END, ARRAY['OWNER']);
    RETURN NEW;
END $$;

-- 17. The history. SECURITY DEFINER: these trigger functions run as the migration's owner, the only role that may
--     insert events (section 20). A trigger function can't be called directly, so nobody can use them to write an
--     event of their own; and the INSERT must come from inside a trigger (pg_trigger_depth() >= 2, below).
CREATE FUNCTION fuel_economy_event_only_by_trigger() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF pg_trigger_depth() < 2 THEN
        RAISE EXCEPTION 'fuel_economy_events is written by the database itself'
            USING HINT = 'Make the change itself; it is recorded automatically.';
    END IF;
    RETURN NEW;
END $$;

CREATE FUNCTION fuel_economy_log_mapping() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public, pg_temp AS $$
DECLARE
    a RECORD;
BEGIN
    SELECT * INTO a FROM fuel_economy_actor('recording a mapping event', ARRAY['OWNER', 'RESEARCHER']);
    INSERT INTO fuel_economy_events (event, configuration_id, mapping_id, actor_name, actor_role, note)
    VALUES (CASE WHEN TG_OP = 'INSERT' THEN 'MAPPING_PROPOSED' ELSE 'MAPPING_' || NEW.status END,
            NEW.configuration_id, NEW.id, a.actor_name, a.actor_role,
            CASE NEW.status WHEN 'PROPOSED' THEN a.note WHEN 'WITHDRAWN' THEN NEW.withdrawn_reason
                            ELSE NEW.decision_note END);
    RETURN NULL;
END $$;

CREATE FUNCTION fuel_economy_log_suspension() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public, pg_temp AS $$
DECLARE
    a RECORD;
BEGIN
    SELECT * INTO a FROM fuel_economy_actor('recording a suspension event', ARRAY['OWNER']);
    INSERT INTO fuel_economy_events (event, suspension_id, mapping_id, actor_name, actor_role, note)
    VALUES (CASE WHEN TG_OP = 'INSERT' THEN 'SUSPENDED' ELSE 'SUSPENSION_LIFTED' END, NEW.id, NEW.mapping_id,
            a.actor_name, a.actor_role, CASE WHEN TG_OP = 'INSERT' THEN NEW.reason ELSE NEW.lift_reason END);
    RETURN NULL;
END $$;

CREATE FUNCTION fuel_economy_log_claim() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public, pg_temp AS $$
DECLARE
    a RECORD;
BEGIN
    IF NOT configuration_claim_changed(TG_OP, NEW, OLD) THEN
        RETURN NULL;
    END IF;
    SELECT * INTO a FROM fuel_economy_actor('recording a powertrain claim', ARRAY['OWNER']);
    INSERT INTO fuel_economy_events (event, configuration_id, actor_name, actor_role, note)
    VALUES ('CLAIM_SET', NEW.id, a.actor_name, a.actor_role,
            coalesce(NEW.powertrain_claim || ': ' || NEW.powertrain_claim_document || ' / '
                     || NEW.powertrain_claim_field || ' / ' || NEW.powertrain_claim_applicability, 'claim cleared'));
    RETURN NULL;
END $$;

CREATE FUNCTION fuel_economy_log_selection() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public, pg_temp AS $$
DECLARE
    a RECORD;
    previous INTEGER;
BEGIN
    IF NOT selection_changed(TG_OP, NEW, OLD) THEN
        RETURN NULL;
    END IF;
    IF TG_OP = 'UPDATE' THEN
        previous := OLD.fuel_economy_mapping_id;
    END IF;
    SELECT * INTO a FROM fuel_economy_actor('recording a selection', ARRAY['OWNER']);
    INSERT INTO fuel_economy_events (event, configuration_id, mapping_id, mpg_city, mpg_highway,
                                     actor_name, actor_role, note)
    VALUES (CASE WHEN NEW.fuel_economy_mapping_id IS NULL THEN 'SELECTION_CLEARED' ELSE 'SELECTED' END,
            NEW.configuration_id, coalesce(NEW.fuel_economy_mapping_id, previous),
            NEW.mpg_city, NEW.mpg_highway, a.actor_name, a.actor_role, a.note);
    RETURN NULL;
END $$;

-- 18. Triggers. TRUNCATE skips row triggers, so each kept table refuses it separately.
CREATE TRIGGER fuel_economy_sources_before_insert BEFORE INSERT ON fuel_economy_sources
    FOR EACH ROW EXECUTE FUNCTION fuel_economy_source_before_insert();
CREATE TRIGGER fuel_economy_records_before_insert BEFORE INSERT ON fuel_economy_records
    FOR EACH ROW EXECUTE FUNCTION fuel_economy_record_before_insert();
CREATE TRIGGER fuel_economy_values_before_insert BEFORE INSERT ON fuel_economy_values
    FOR EACH ROW EXECUTE FUNCTION fuel_economy_value_before_insert();

CREATE TRIGGER fuel_economy_sources_kept BEFORE UPDATE OR DELETE ON fuel_economy_sources
    FOR EACH ROW EXECUTE FUNCTION fuel_economy_data_is_kept();
CREATE TRIGGER fuel_economy_source_years_kept BEFORE UPDATE OR DELETE ON fuel_economy_source_years
    FOR EACH ROW EXECUTE FUNCTION fuel_economy_data_is_kept();
CREATE TRIGGER fuel_economy_records_kept BEFORE UPDATE OR DELETE ON fuel_economy_records
    FOR EACH ROW EXECUTE FUNCTION fuel_economy_data_is_kept();
CREATE TRIGGER fuel_economy_values_kept BEFORE UPDATE OR DELETE ON fuel_economy_values
    FOR EACH ROW EXECUTE FUNCTION fuel_economy_data_is_kept();
CREATE TRIGGER fuel_economy_mappings_kept BEFORE DELETE ON fuel_economy_mappings
    FOR EACH ROW EXECUTE FUNCTION fuel_economy_data_is_kept();
CREATE TRIGGER fuel_economy_suspensions_kept BEFORE DELETE ON fuel_economy_suspensions
    FOR EACH ROW EXECUTE FUNCTION fuel_economy_data_is_kept();
CREATE TRIGGER fuel_economy_events_kept BEFORE UPDATE OR DELETE ON fuel_economy_events
    FOR EACH ROW EXECUTE FUNCTION fuel_economy_data_is_kept();
CREATE TRIGGER fuel_economy_events_by_trigger_only BEFORE INSERT ON fuel_economy_events
    FOR EACH ROW EXECUTE FUNCTION fuel_economy_event_only_by_trigger();

CREATE TRIGGER fuel_economy_sources_no_truncate BEFORE TRUNCATE ON fuel_economy_sources
    FOR EACH STATEMENT EXECUTE FUNCTION fuel_economy_data_is_kept();
CREATE TRIGGER fuel_economy_source_years_no_truncate BEFORE TRUNCATE ON fuel_economy_source_years
    FOR EACH STATEMENT EXECUTE FUNCTION fuel_economy_data_is_kept();
CREATE TRIGGER fuel_economy_records_no_truncate BEFORE TRUNCATE ON fuel_economy_records
    FOR EACH STATEMENT EXECUTE FUNCTION fuel_economy_data_is_kept();
CREATE TRIGGER fuel_economy_values_no_truncate BEFORE TRUNCATE ON fuel_economy_values
    FOR EACH STATEMENT EXECUTE FUNCTION fuel_economy_data_is_kept();
CREATE TRIGGER fuel_economy_mappings_no_truncate BEFORE TRUNCATE ON fuel_economy_mappings
    FOR EACH STATEMENT EXECUTE FUNCTION fuel_economy_data_is_kept();
CREATE TRIGGER fuel_economy_suspensions_no_truncate BEFORE TRUNCATE ON fuel_economy_suspensions
    FOR EACH STATEMENT EXECUTE FUNCTION fuel_economy_data_is_kept();
CREATE TRIGGER fuel_economy_events_no_truncate BEFORE TRUNCATE ON fuel_economy_events
    FOR EACH STATEMENT EXECUTE FUNCTION fuel_economy_data_is_kept();

CREATE TRIGGER fuel_economy_mappings_before_insert BEFORE INSERT ON fuel_economy_mappings
    FOR EACH ROW EXECUTE FUNCTION fuel_economy_mapping_before_insert();
CREATE TRIGGER fuel_economy_mappings_before_update BEFORE UPDATE ON fuel_economy_mappings
    FOR EACH ROW EXECUTE FUNCTION fuel_economy_mapping_before_update();
CREATE TRIGGER fuel_economy_mappings_log AFTER INSERT OR UPDATE ON fuel_economy_mappings
    FOR EACH ROW EXECUTE FUNCTION fuel_economy_log_mapping();

CREATE TRIGGER fuel_economy_suspensions_before_insert BEFORE INSERT ON fuel_economy_suspensions
    FOR EACH ROW EXECUTE FUNCTION fuel_economy_suspension_before_insert();
CREATE TRIGGER fuel_economy_suspensions_before_update BEFORE UPDATE ON fuel_economy_suspensions
    FOR EACH ROW EXECUTE FUNCTION fuel_economy_suspension_before_update();
CREATE TRIGGER fuel_economy_suspensions_log AFTER INSERT OR UPDATE ON fuel_economy_suspensions
    FOR EACH ROW EXECUTE FUNCTION fuel_economy_log_suspension();

CREATE TRIGGER configurations_claim_before_write
    BEFORE INSERT OR UPDATE OF powertrain_claim, powertrain_claim_document, powertrain_claim_field,
                               powertrain_claim_applicability ON configurations
    FOR EACH ROW EXECUTE FUNCTION configuration_claim_before_write();
CREATE TRIGGER configurations_claim_log
    AFTER INSERT OR UPDATE OF powertrain_claim, powertrain_claim_document, powertrain_claim_field,
                              powertrain_claim_applicability ON configurations
    FOR EACH ROW EXECUTE FUNCTION fuel_economy_log_claim();

CREATE TRIGGER car_specs_selection_before_write BEFORE INSERT OR UPDATE OF fuel_economy_mapping_id ON car_specs
    FOR EACH ROW EXECUTE FUNCTION car_specs_selection_before_write();
CREATE TRIGGER car_specs_selection_log AFTER INSERT OR UPDATE OF fuel_economy_mapping_id ON car_specs
    FOR EACH ROW EXECUTE FUNCTION fuel_economy_log_selection();

CREATE CONSTRAINT TRIGGER car_specs_fuel_economy_check AFTER INSERT OR UPDATE ON car_specs
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION fuel_economy_deferred_check();
CREATE CONSTRAINT TRIGGER fuel_economy_mappings_check AFTER INSERT OR UPDATE ON fuel_economy_mappings
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION fuel_economy_deferred_check();
CREATE CONSTRAINT TRIGGER fuel_economy_suspensions_check AFTER INSERT OR UPDATE ON fuel_economy_suspensions
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION fuel_economy_suspension_deferred_check();
CREATE CONSTRAINT TRIGGER configurations_fuel_economy_check
    AFTER UPDATE OF trim_id, drivetrain, transmission, powertrain_claim ON configurations
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION fuel_economy_deferred_check();
CREATE CONSTRAINT TRIGGER trims_fuel_economy_check AFTER UPDATE OF model_year_id ON trims
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION fuel_economy_deferred_check();
CREATE CONSTRAINT TRIGGER model_years_fuel_economy_check AFTER UPDATE OF year ON model_years
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION fuel_economy_deferred_check();

-- 19. OWNER workflow, one call each. Every rule above still applies to direct statements; these only bundle them.

CREATE FUNCTION propose_fuel_economy_mapping(target_configuration INTEGER, target_record INTEGER,
                                             trim_coverage TEXT, engine TEXT,
                                             drivetrain_resolved TEXT DEFAULT NULL,
                                             transmission_resolved TEXT DEFAULT NULL) RETURNS INTEGER
LANGUAGE plpgsql AS $$
DECLARE
    new_id INTEGER;
BEGIN
    INSERT INTO fuel_economy_mappings (configuration_id, record_id, trim_coverage_note, engine_note,
                                       drivetrain_resolution, transmission_resolution)
    VALUES (target_configuration, target_record, trim_coverage, engine, drivetrain_resolved, transmission_resolved)
    RETURNING id INTO new_id;
    RETURN new_id;
END $$;

CREATE FUNCTION decide_fuel_economy_mapping(target_mapping INTEGER, decision TEXT, decision_text TEXT) RETURNS VOID
LANGUAGE plpgsql AS $$
BEGIN
    IF decision NOT IN ('APPROVED', 'REJECTED') THEN
        RAISE EXCEPTION 'A decision is APPROVED or REJECTED, not %', decision;
    END IF;
    UPDATE fuel_economy_mappings SET status = decision, decision_note = decision_text WHERE id = target_mapping;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Mapping % does not exist', target_mapping;
    END IF;
END $$;

CREATE FUNCTION approve_fuel_economy_mapping(target_mapping INTEGER, decision_text TEXT) RETURNS VOID
LANGUAGE sql AS $$ SELECT decide_fuel_economy_mapping(target_mapping, 'APPROVED', decision_text) $$;

CREATE FUNCTION reject_fuel_economy_mapping(target_mapping INTEGER, decision_text TEXT) RETURNS VOID
LANGUAGE sql AS $$ SELECT decide_fuel_economy_mapping(target_mapping, 'REJECTED', decision_text) $$;

-- Copies the selected record's gasoline MPG into car_specs (BEV and PHEV: empty), then checks the configuration
-- with fuel_economy_problems and refuses on any problem. Label MPG is whole by CHECK, so ::INTEGER never rounds;
-- the check below refuses a fraction anyway rather than round it.
CREATE FUNCTION select_fuel_economy_mapping(target_mapping INTEGER) RETURNS TEXT
LANGUAGE plpgsql AS $$
DECLARE
    m RECORD;
    city NUMERIC;
    highway NUMERIC;
    issues TEXT[];
BEGIN
    PERFORM fuel_economy_actor('selecting a fuel-economy record', ARRAY['OWNER']);
    SELECT fm.configuration_id, fm.record_id, fr.powertrain, c.public_id INTO m
    FROM fuel_economy_mappings fm
    JOIN fuel_economy_records fr ON fr.id = fm.record_id
    JOIN configurations c        ON c.id = fm.configuration_id
    WHERE fm.id = target_mapping;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Mapping % does not exist', target_mapping;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM car_specs WHERE configuration_id = m.configuration_id) THEN
        RAISE EXCEPTION 'Configuration % has no car_specs row to publish into', m.public_id;
    END IF;
    IF m.powertrain IN ('GASOLINE', 'CONVENTIONAL_HYBRID') THEN
        SELECT v.value INTO city FROM fuel_economy_values v
        WHERE v.record_id = m.record_id AND v.measure = 'GASOLINE_MPG' AND v.cycle = 'CITY';
        SELECT v.value INTO highway FROM fuel_economy_values v
        WHERE v.record_id = m.record_id AND v.measure = 'GASOLINE_MPG' AND v.cycle = 'HIGHWAY';
        IF city IS NULL OR highway IS NULL THEN
            city := NULL;
            highway := NULL;
        ELSIF city <> trunc(city) OR highway <> trunc(highway) THEN
            RAISE EXCEPTION 'Record % has fractional label MPG (%/%); refusing to round', m.record_id, city, highway;
        END IF;
    END IF;
    UPDATE car_specs SET fuel_economy_mapping_id = target_mapping,
                         mpg_city = city::INTEGER, mpg_highway = highway::INTEGER
    WHERE configuration_id = m.configuration_id;
    issues := fuel_economy_problems(m.configuration_id);
    IF cardinality(issues) > 0 THEN
        RAISE EXCEPTION 'Refused selecting mapping % for %: %', target_mapping, m.public_id,
            array_to_string(issues, '; ');
    END IF;
    RETURN m.public_id;
END $$;

-- Takes a configuration's fuel economy out of publication: MPG becomes empty (not assessed). Nothing else is chosen.
CREATE FUNCTION clear_fuel_economy_selection(target_configuration INTEGER) RETURNS VOID
LANGUAGE plpgsql AS $$
BEGIN
    PERFORM fuel_economy_actor('clearing a fuel-economy selection', ARRAY['OWNER']);
    UPDATE car_specs SET fuel_economy_mapping_id = NULL, mpg_city = NULL, mpg_highway = NULL
    WHERE configuration_id = target_configuration AND fuel_economy_mapping_id IS NOT NULL;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Configuration % has no fuel-economy selection to clear', target_configuration;
    END IF;
END $$;

-- Withdraws an approved mapping; if it is selected, the selection is cleared first (not replaced).
CREATE FUNCTION withdraw_fuel_economy_mapping(target_mapping INTEGER, reason_text TEXT) RETURNS VOID
LANGUAGE plpgsql AS $$
BEGIN
    PERFORM fuel_economy_actor('withdrawing a fuel-economy mapping', ARRAY['OWNER']);
    UPDATE car_specs SET fuel_economy_mapping_id = NULL, mpg_city = NULL, mpg_highway = NULL
    WHERE fuel_economy_mapping_id = target_mapping;
    UPDATE fuel_economy_mappings SET status = 'WITHDRAWN', withdrawn_reason = reason_text WHERE id = target_mapping;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Mapping % does not exist', target_mapping;
    END IF;
END $$;

-- Suspends a SOURCE, RECORD or MAPPING and clears every selection it reaches, so those configurations' fuel economy
-- becomes not assessed. No other source is chosen: the OWNER selects a replacement after investigating (2026-12-29).
-- Returns the public ids whose selection was cleared.
CREATE FUNCTION suspend_fuel_economy(target_kind TEXT, target_id INTEGER, kind_of_reason TEXT, reason_text TEXT)
    RETURNS TEXT[]
LANGUAGE plpgsql AS $$
DECLARE
    cleared TEXT[];
BEGIN
    PERFORM fuel_economy_actor('suspending fuel-economy data', ARRAY['OWNER']);
    IF target_kind NOT IN ('SOURCE', 'RECORD', 'MAPPING') THEN
        RAISE EXCEPTION 'A suspension targets a SOURCE, RECORD or MAPPING, not %', target_kind;
    END IF;
    INSERT INTO fuel_economy_suspensions (source_id, record_id, mapping_id, reason_kind, reason)
    VALUES (CASE WHEN target_kind = 'SOURCE' THEN target_id END, CASE WHEN target_kind = 'RECORD' THEN target_id END,
            CASE WHEN target_kind = 'MAPPING' THEN target_id END, kind_of_reason, reason_text);
    WITH affected AS (
        UPDATE car_specs cs SET fuel_economy_mapping_id = NULL, mpg_city = NULL, mpg_highway = NULL
        FROM fuel_economy_mappings fm
        JOIN fuel_economy_records fr ON fr.id = fm.record_id
        WHERE cs.fuel_economy_mapping_id = fm.id
          AND CASE target_kind WHEN 'SOURCE' THEN fr.source_id = target_id
                               WHEN 'RECORD' THEN fr.id = target_id
                               ELSE fm.id = target_id END
        RETURNING cs.configuration_id)
    SELECT array_agg(c.public_id ORDER BY c.public_id) INTO cleared
    FROM affected JOIN configurations c ON c.id = affected.configuration_id;
    RETURN coalesce(cleared, '{}');
END $$;

-- Lifts a suspension. Republishes nothing: selecting again is a separate, deliberate step.
CREATE FUNCTION lift_fuel_economy_suspension(target_suspension INTEGER, reason_text TEXT) RETURNS VOID
LANGUAGE plpgsql AS $$
BEGIN
    UPDATE fuel_economy_suspensions SET lift_reason = reason_text WHERE id = target_suspension;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Suspension % does not exist', target_suspension;
    END IF;
END $$;

-- Sets (or, with all NULLs, clears) a configuration's evidenced powertrain claim.
CREATE FUNCTION set_powertrain_claim(target_configuration INTEGER, claim TEXT, document TEXT, field_and_value TEXT,
                                     applicability TEXT) RETURNS VOID
LANGUAGE plpgsql AS $$
BEGIN
    UPDATE configurations SET powertrain_claim = claim, powertrain_claim_document = document,
                              powertrain_claim_field = field_and_value,
                              powertrain_claim_applicability = applicability
    WHERE id = target_configuration;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Configuration % does not exist', target_configuration;
    END IF;
END $$;

-- Source disagreements, kept and shown, never resolved: two approved mappings of one configuration whose records
-- give different values for the same measure and cycle.
CREATE VIEW fuel_economy_differences AS
SELECT c.public_id, va.measure, va.cycle,
       ma.id AS mapping_a, sa.source_kind AS source_kind_a, ra.value_kind AS value_kind_a,
       ya.year_status AS year_status_a, va.value AS value_a,
       mb.id AS mapping_b, sb.source_kind AS source_kind_b, rb.value_kind AS value_kind_b,
       yb.year_status AS year_status_b, vb.value AS value_b
FROM fuel_economy_mappings ma
JOIN fuel_economy_mappings mb      ON mb.configuration_id = ma.configuration_id AND mb.id > ma.id
JOIN configurations c              ON c.id = ma.configuration_id
JOIN fuel_economy_records ra       ON ra.id = ma.record_id
JOIN fuel_economy_records rb       ON rb.id = mb.record_id
JOIN fuel_economy_sources sa       ON sa.id = ra.source_id
JOIN fuel_economy_sources sb       ON sb.id = rb.source_id
JOIN fuel_economy_source_years ya  ON ya.source_id = ra.source_id AND ya.model_year = ra.model_year
JOIN fuel_economy_source_years yb  ON yb.source_id = rb.source_id AND yb.model_year = rb.model_year
JOIN fuel_economy_values va        ON va.record_id = ra.id
JOIN fuel_economy_values vb        ON vb.record_id = rb.id AND vb.measure = va.measure AND vb.cycle = va.cycle
WHERE ma.status = 'APPROVED' AND mb.status = 'APPROVED' AND va.value <> vb.value;

-- 20. The application's role (Requirement A, 2026-12-29). Roles belong to the whole server, so it is created once and
--     reused by every database. NOLOGIN: the application logs in as before and runs SET ROLE carmatch_app on each
--     pooled connection (DatabaseConfig), so its statements have only these privileges. Schema changes
--     (DatabaseMain migrate) keep the owner login. It may read and write the catalogue, but only read
--     fuel_economy_events, flyway_schema_history and catalogue_info.
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'carmatch_app') THEN
        CREATE ROLE carmatch_app NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOREPLICATION NOBYPASSRLS;
    END IF;
END $$;

GRANT USAGE ON SCHEMA public TO carmatch_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO carmatch_app;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO carmatch_app;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE ON fuel_economy_events FROM carmatch_app, PUBLIC;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE ON flyway_schema_history FROM carmatch_app, PUBLIC;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE ON catalogue_info FROM carmatch_app, PUBLIC;
-- Tables and sequences later migrations create get the same ordinary privileges; a later event table must revoke
-- them as above.
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO carmatch_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT USAGE, SELECT ON SEQUENCES TO carmatch_app;
