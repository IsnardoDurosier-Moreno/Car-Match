-- Car Dealership Database Schema (PostgreSQL)
--
-- Rerunnable: every statement uses IF NOT EXISTS, so running this file twice changes nothing.
-- Note: IF NOT EXISTS skips a table that already exists, so constraints added here later do NOT
-- reach an existing database. For local development, run reset.sql and reload (catalogue data is
-- fully re-seedable). Versioned migrations (e.g. Flyway) are planned for Stage 7, when user data appears.

CREATE TABLE IF NOT EXISTS makes (
    id              SERIAL PRIMARY KEY,
    name            VARCHAR(100) NOT NULL UNIQUE,
    discontinued    BOOLEAN NOT NULL DEFAULT FALSE,
    discontinued_year INTEGER
);

CREATE TABLE IF NOT EXISTS models (
    id              SERIAL PRIMARY KEY,
    make_id         INTEGER NOT NULL REFERENCES makes(id),
    name            VARCHAR(100) NOT NULL,
    UNIQUE (make_id, name)
);

CREATE TABLE IF NOT EXISTS model_years (
    id              SERIAL PRIMARY KEY,
    model_id        INTEGER NOT NULL REFERENCES models(id),
    -- Upper bound: next year's models go on sale this year. The bound only ever grows,
    -- so a row that passes today passes forever (safe despite CURRENT_DATE not being immutable).
    year            INTEGER NOT NULL
                    CHECK (year >= 1990 AND year <= EXTRACT(YEAR FROM CURRENT_DATE) + 1),
    UNIQUE (model_id, year)
);

CREATE TABLE IF NOT EXISTS trims (
    id              SERIAL PRIMARY KEY,
    model_year_id   INTEGER NOT NULL REFERENCES model_years(id),
    -- Public id (e.g. 'c001', from cars.csv): stable across reloads, used in URLs and as Car.getId().
    -- id above is internal, for joins only; SERIAL values change every time the database is rebuilt.
    public_id       VARCHAR(50) NOT NULL UNIQUE,
    trim_name       VARCHAR(100) NOT NULL DEFAULT 'Base',
    -- Values must match com.dealership.model.BodyStyle exactly.
    body_style      VARCHAR(30) NOT NULL
                    CHECK (body_style IN ('SEDAN', 'HATCHBACK', 'COUPE', 'CONVERTIBLE', 'WAGON',
                                          'SUV', 'CROSSOVER', 'TRUCK', 'VAN', 'MINIVAN')),
    -- NHTSA's model names for this trim's year; NULL = not mapped. The recalls and complaints endpoints accept
    -- DIFFERENT names for the same car (2024 Civic: recalls 'CIVIC', complaints 'CIVIC SEDAN'), so each has its own.
    -- Never derived from our model name (DATA_SOURCES.md).
    nhtsa_recalls_model    VARCHAR(100),
    nhtsa_complaints_model VARCHAR(100),
    -- Where hand-curated values came from, and when they were checked (option A, DATA_SOURCES.md).
    curation_sources TEXT,
    curated_as_of   DATE,
    -- One row per trim of a model year, so re-seeding can't duplicate cars.
    UNIQUE (model_year_id, trim_name)
);

CREATE TABLE IF NOT EXISTS car_specs (
    trim_id             INTEGER PRIMARY KEY REFERENCES trims(id),
    horsepower          INTEGER NOT NULL,
    mpg_city            INTEGER NOT NULL,
    mpg_highway         INTEGER NOT NULL,
    -- Published human-reviewed score, 1-100, copied here when an assessment is approved (CURATION.md).
    -- NULL = not assessed yet: the criterion is left out of the match, never replaced by a placeholder.
    reliability_score   INTEGER CHECK (reliability_score BETWEEN 1 AND 100),
    -- Values must match com.dealership.model.Drivetrain exactly.
    drivetrain          VARCHAR(10) NOT NULL
                        CHECK (drivetrain IN ('FWD', 'RWD', 'AWD', 'FOUR_WD')),
    engine_cylinders    INTEGER NOT NULL,
    -- Values must match com.dealership.model.Transmission exactly.
    transmission        VARCHAR(15) NOT NULL
                        CHECK (transmission IN ('MANUAL', 'AUTOMATIC', 'CVT', 'DCT')),
    aftermarket_support INTEGER CHECK (aftermarket_support BETWEEN 1 AND 100),   -- same rules as reliability_score
    seating_capacity    INTEGER NOT NULL,
    cargo_capacity_lbs  INTEGER NOT NULL DEFAULT 0,
    towing_capacity_lbs INTEGER CHECK (towing_capacity_lbs >= 0)     -- curated; NULL = unknown
);

CREATE TABLE IF NOT EXISTS pricing (
    trim_id             INTEGER PRIMARY KEY REFERENCES trims(id),
    msrp                DECIMAL(12, 2) NOT NULL,
    used_market_value   DECIMAL(12, 2) NOT NULL
);

-- NHTSA recall or complaint count for one NHTSA model name and year. Written only from an HTTP 200 response:
-- a failed request leaves the row absent (or unchanged), never zero. Complaint counts for different names overlap
-- and are never added together; complaints are counted by distinct complaint number (DATA_SOURCES.md).
CREATE TABLE IF NOT EXISTS nhtsa_counts (
    make_id         INTEGER NOT NULL REFERENCES makes(id),
    kind            VARCHAR(10) NOT NULL CHECK (kind IN ('RECALLS', 'COMPLAINTS')),
    nhtsa_model     VARCHAR(100) NOT NULL,
    model_year      INTEGER NOT NULL,
    record_count    INTEGER NOT NULL CHECK (record_count >= 0),
    fetched_at      TIMESTAMP NOT NULL,
    PRIMARY KEY (make_id, kind, nhtsa_model, model_year)
);

-- Human-reviewed assessments (CURATION.md). The evidence and history behind a published score; approving one
-- copies final_score into car_specs for the trims it covers (AssessmentPublisher).
CREATE TABLE IF NOT EXISTS assessments (
    id                  SERIAL PRIMARY KEY,
    dimension           VARCHAR(20) NOT NULL CHECK (dimension IN ('RELIABILITY', 'AFTERMARKET')),
    configuration       TEXT NOT NULL,          -- in words, e.g. '2016-2021 Honda Civic, 1.5L turbo, CVT'
    proposed_score      INTEGER CHECK (proposed_score BETWEEN 1 AND 100),   -- from research; never published
    final_score         INTEGER CHECK (final_score BETWEEN 1 AND 100),      -- the owner's decision
    confidence          VARCHAR(10) CHECK (confidence IN ('LOW', 'MEDIUM', 'HIGH')),
    summary             TEXT NOT NULL,
    status              VARCHAR(12) NOT NULL
                        CHECK (status IN ('DRAFT', 'PROPOSED', 'APPROVED', 'REJECTED', 'SUPERSEDED')),
    methodology_version VARCHAR(20) NOT NULL,
    prepared_by         VARCHAR(50) NOT NULL,   -- e.g. 'AI-assisted research', 'owner'
    reviewed_at         DATE,
    created_at          TIMESTAMP NOT NULL DEFAULT now(),
    -- The database itself refuses an approval without a decision.
    CHECK (status <> 'APPROVED'
           OR (final_score IS NOT NULL AND confidence IS NOT NULL AND reviewed_at IS NOT NULL))
);

-- Which catalogue trims an assessment covers: one engine problem can span many trims and years.
CREATE TABLE IF NOT EXISTS assessment_trims (
    assessment_id   INTEGER NOT NULL REFERENCES assessments(id),
    trim_id         INTEGER NOT NULL REFERENCES trims(id),
    PRIMARY KEY (assessment_id, trim_id)
);

CREATE TABLE IF NOT EXISTS assessment_sources (
    id              SERIAL PRIMARY KEY,
    assessment_id   INTEGER NOT NULL REFERENCES assessments(id),
    url             TEXT NOT NULL,
    title           TEXT,
    source_kind     VARCHAR(30) NOT NULL,   -- e.g. RECALL, TSB, FORUM, REDDIT, REPAIR_DATA, PARTS_RETAILER, MANUFACTURER
    evidence_kind   VARCHAR(25) NOT NULL
                    CHECK (evidence_kind IN ('VERIFIED_TECHNICAL', 'REPEATED_INDEPENDENT', 'ISOLATED',
                                             'SPECULATION', 'DUPLICATE')),
    accessed_on     DATE NOT NULL,
    finding         TEXT NOT NULL           -- our own words, never copied text
);

CREATE INDEX IF NOT EXISTS idx_model_years_year ON model_years(year);
CREATE INDEX IF NOT EXISTS idx_trims_body_style ON trims(body_style);
CREATE INDEX IF NOT EXISTS idx_car_specs_drivetrain ON car_specs(drivetrain);
CREATE INDEX IF NOT EXISTS idx_pricing_msrp ON pricing(msrp);
CREATE INDEX IF NOT EXISTS idx_pricing_used ON pricing(used_market_value);
