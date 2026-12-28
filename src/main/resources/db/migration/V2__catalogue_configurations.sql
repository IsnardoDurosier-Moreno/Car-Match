-- V2: catalogue configurations (assessment design PR 2; decisions D2 and D6 in PROGRESS.md).
--
-- Before: one trims row was one car, and its drivetrain and transmission sat in car_specs.
-- After:  trims        what is on the window sticker (make, model, year, trim name, body style)
--         engines      a physical engine shared by many trims, identified by (builder, engine_code)
--         configurations  one powertrain of one trim: engine + transmission + drivetrain. This is the car:
--                      it carries the public id ('c001'), and car_specs and pricing hang off it.
--         catalogue_info  what kind of catalogue this database holds: REAL, DEMO or TEST.
--
-- Data-preserving: every existing trim becomes exactly one configuration with the same public id, the same
-- transmission and drivetrain, and an unknown engine (NULL). Nothing is guessed. Flyway runs this whole file in one
-- transaction, so a failure anywhere leaves the database at V1, unchanged.

-- 0. Refuse to migrate a catalogue that can't be carried over without inventing data. In V1 a trim without specs
--    or pricing was not a car (JdbcCarRepository joined all three), and it has no transmission or drivetrain to copy.
DO $$
DECLARE
    incomplete TEXT;
BEGIN
    SELECT string_agg(t.public_id, ', ' ORDER BY t.public_id) INTO incomplete
    FROM trims t
    WHERE NOT EXISTS (SELECT 1 FROM car_specs cs WHERE cs.trim_id = t.id)
       OR NOT EXISTS (SELECT 1 FROM pricing p WHERE p.trim_id = t.id);
    IF incomplete IS NOT NULL THEN
        RAISE EXCEPTION 'V2 refused: trims without car_specs or pricing: %', incomplete
            USING HINT = 'Complete or delete them, then migrate again. Nothing was changed.';
    END IF;
END $$;

-- 1. Engines. builder = who built the engine (not always the car's make). engine_code = the builder's own code,
--    e.g. (Honda, L15B7). An unknown engine is NULL in configurations, never a guessed or shared placeholder row.
CREATE TABLE engines (
    id          SERIAL PRIMARY KEY,
    builder     VARCHAR(100) NOT NULL CHECK (btrim(builder) <> ''),
    engine_code VARCHAR(50)  NOT NULL CHECK (btrim(engine_code) <> ''),
    -- Other names for the same engine (marketing names, other codes). Edited in SQL only, for now.
    aliases     TEXT[] NOT NULL DEFAULT '{}',
    UNIQUE (builder, engine_code)
);

-- 2. Configurations: one powertrain of one trim.
CREATE TABLE configurations (
    id                  SERIAL PRIMARY KEY,
    trim_id             INTEGER NOT NULL REFERENCES trims(id),
    -- Public id (e.g. 'c001'): stable across reloads, used in URLs and as Car.getId(). id above is for joins only.
    public_id           VARCHAR(50) NOT NULL UNIQUE,
    engine_id           INTEGER REFERENCES engines(id),           -- NULL = engine not known
    -- Values must match com.dealership.model.Transmission exactly.
    transmission        VARCHAR(15) NOT NULL
                        CHECK (transmission IN ('MANUAL', 'AUTOMATIC', 'CVT', 'DCT')),
    -- The maker's code for the transmission (e.g. a gearbox code); NULL = not known. A type alone can hide
    -- variants that differ materially, which matters for reliability (PR 3).
    transmission_code   VARCHAR(50) CHECK (btrim(transmission_code) <> ''),
    -- Values must match com.dealership.model.Drivetrain exactly.
    drivetrain          VARCHAR(10) NOT NULL
                        CHECK (drivetrain IN ('FWD', 'RWD', 'AWD', 'FOUR_WD')),
    -- NHTSA's model names for this configuration's year; NULL = not mapped. The recalls and complaints endpoints
    -- accept DIFFERENT names for the same car, so each has its own (DATA_SOURCES.md). Never derived from our names.
    nhtsa_recalls_model    VARCHAR(100),
    nhtsa_complaints_model VARCHAR(100),
    -- Where hand-curated values came from, and when they were checked (option A, DATA_SOURCES.md).
    curation_sources    TEXT,
    curated_as_of       DATE,
    -- One trim can't list the same powertrain twice. NULLS NOT DISTINCT: two rows with an unknown engine (or an
    -- unknown transmission code) and otherwise the same powertrain can't be told apart, so they count as the same.
    CONSTRAINT configurations_powertrain_unique
        UNIQUE NULLS NOT DISTINCT (trim_id, engine_id, transmission, transmission_code, drivetrain)
);

CREATE INDEX idx_configurations_trim ON configurations(trim_id);
CREATE INDEX idx_configurations_engine ON configurations(engine_id);
CREATE INDEX idx_configurations_drivetrain ON configurations(drivetrain);

-- 3. Copy every trim into one configuration: same public id, powertrain from car_specs, the rest from trims.
INSERT INTO configurations (trim_id, public_id, engine_id, transmission, transmission_code, drivetrain,
                            nhtsa_recalls_model, nhtsa_complaints_model, curation_sources, curated_as_of)
SELECT t.id, t.public_id, NULL, cs.transmission, NULL, cs.drivetrain,
       t.nhtsa_recalls_model, t.nhtsa_complaints_model, t.curation_sources, t.curated_as_of
FROM trims t
JOIN car_specs cs ON cs.trim_id = t.id;

-- 4. car_specs: keyed by configuration instead of trim; the powertrain columns now live in configurations.
--    engine_cylinders stays here: the engine is often unknown, and the car still has a cylinder count.
ALTER TABLE car_specs ADD COLUMN configuration_id INTEGER;
UPDATE car_specs cs SET configuration_id = c.id FROM configurations c WHERE c.trim_id = cs.trim_id;
ALTER TABLE car_specs DROP CONSTRAINT car_specs_pkey;
ALTER TABLE car_specs DROP COLUMN trim_id;                 -- also drops its foreign key
ALTER TABLE car_specs DROP COLUMN drivetrain;              -- also drops idx_car_specs_drivetrain
ALTER TABLE car_specs DROP COLUMN transmission;
ALTER TABLE car_specs ADD PRIMARY KEY (configuration_id); -- also makes it NOT NULL
ALTER TABLE car_specs ADD FOREIGN KEY (configuration_id) REFERENCES configurations(id);

-- 5. pricing: the same change.
ALTER TABLE pricing ADD COLUMN configuration_id INTEGER;
UPDATE pricing p SET configuration_id = c.id FROM configurations c WHERE c.trim_id = p.trim_id;
ALTER TABLE pricing DROP CONSTRAINT pricing_pkey;
ALTER TABLE pricing DROP COLUMN trim_id;
ALTER TABLE pricing ADD PRIMARY KEY (configuration_id);
ALTER TABLE pricing ADD FOREIGN KEY (configuration_id) REFERENCES configurations(id);

-- 6. Assessment links: an assessment now covers configurations. Each existing link moves to its trim's single
--    configuration. PR 3 replaces this table with scoped assessments; until then publishing works as before.
CREATE TABLE assessment_configurations (
    assessment_id       INTEGER NOT NULL REFERENCES assessments(id),
    configuration_id    INTEGER NOT NULL REFERENCES configurations(id),
    PRIMARY KEY (assessment_id, configuration_id)
);
INSERT INTO assessment_configurations (assessment_id, configuration_id)
SELECT at.assessment_id, c.id
FROM assessment_trims at
JOIN configurations c ON c.trim_id = at.trim_id;
DROP TABLE assessment_trims;

-- 7. trims keep only what is on the window sticker. UNIQUE (model_year_id, trim_name) stays.
ALTER TABLE trims DROP COLUMN public_id;
ALTER TABLE trims DROP COLUMN nhtsa_recalls_model;
ALTER TABLE trims DROP COLUMN nhtsa_complaints_model;
ALTER TABLE trims DROP COLUMN curation_sources;
ALTER TABLE trims DROP COLUMN curated_as_of;

-- 8. What this database holds (D6): REAL = the real catalogue (car_dealership), DEMO = the made-up fixtures
--    (car_dealership_demo), TEST = a throwaway test database. Set once by DatabaseMain init and never changed: one
--    row at most (the primary key can only be TRUE), and a trigger refuses UPDATE, DELETE and TRUNCATE.
--    Left empty here on purpose: a migration can't know which kind an existing database is.
CREATE TABLE catalogue_info (
    singleton   BOOLEAN PRIMARY KEY DEFAULT TRUE CHECK (singleton),
    kind        VARCHAR(4) NOT NULL CHECK (kind IN ('REAL', 'DEMO', 'TEST')),
    created_at  TIMESTAMP NOT NULL DEFAULT now()
);

CREATE FUNCTION catalogue_info_is_permanent() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'catalogue_info can''t be changed once set (% refused)', TG_OP
        USING HINT = 'A database keeps its kind for life. Build a new database for a different kind.';
END $$;

CREATE TRIGGER catalogue_info_no_change
    BEFORE UPDATE OR DELETE ON catalogue_info
    FOR EACH ROW EXECUTE FUNCTION catalogue_info_is_permanent();
CREATE TRIGGER catalogue_info_no_truncate
    BEFORE TRUNCATE ON catalogue_info
    FOR EACH STATEMENT EXECUTE FUNCTION catalogue_info_is_permanent();

-- The guard every writer calls first, in the same transaction as its writes. For example, the fixture loader
-- (seed_cars.sql) calls require_catalogue_kind('loading the demo fixtures', 'DEMO', 'TEST'), so made-up data can
-- never enter the real catalogue. Refuses a database whose kind is not set yet. Returns the kind.
CREATE FUNCTION require_catalogue_kind(action TEXT, VARIADIC allowed TEXT[]) RETURNS TEXT
LANGUAGE plpgsql STABLE AS $$
DECLARE
    current_kind TEXT;
BEGIN
    SELECT kind INTO current_kind FROM catalogue_info;
    IF current_kind IS NULL THEN
        RAISE EXCEPTION 'Refused %: this database''s catalogue kind is not set', action
            USING HINT = 'Run DatabaseMain init REAL, DEMO or TEST first.';
    END IF;
    IF NOT current_kind = ANY (allowed) THEN
        RAISE EXCEPTION 'Refused %: this is a % catalogue; allowed only in %',
            action, current_kind, array_to_string(allowed, ' or ');
    END IF;
    RETURN current_kind;
END $$;
