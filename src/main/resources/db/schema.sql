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
    -- One row per trim of a model year, so re-seeding can't duplicate cars.
    UNIQUE (model_year_id, trim_name)
);

CREATE TABLE IF NOT EXISTS car_specs (
    trim_id             INTEGER PRIMARY KEY REFERENCES trims(id),
    horsepower          INTEGER NOT NULL,
    mpg_city            INTEGER NOT NULL,
    mpg_highway         INTEGER NOT NULL,
    reliability_score   INTEGER NOT NULL CHECK (reliability_score >= 0 AND reliability_score <= 100),
    -- Values must match com.dealership.model.Drivetrain exactly.
    drivetrain          VARCHAR(10) NOT NULL
                        CHECK (drivetrain IN ('FWD', 'RWD', 'AWD', 'FOUR_WD')),
    engine_cylinders    INTEGER NOT NULL,
    -- Values must match com.dealership.model.Transmission exactly.
    transmission        VARCHAR(15) NOT NULL
                        CHECK (transmission IN ('MANUAL', 'AUTOMATIC', 'CVT', 'DCT')),
    aftermarket_support INTEGER NOT NULL CHECK (aftermarket_support >= 0 AND aftermarket_support <= 100),
    seating_capacity    INTEGER NOT NULL,
    cargo_capacity_lbs  INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS pricing (
    trim_id             INTEGER PRIMARY KEY REFERENCES trims(id),
    msrp                DECIMAL(12, 2) NOT NULL,
    used_market_value   DECIMAL(12, 2) NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_model_years_year ON model_years(year);
CREATE INDEX IF NOT EXISTS idx_trims_body_style ON trims(body_style);
CREATE INDEX IF NOT EXISTS idx_car_specs_drivetrain ON car_specs(drivetrain);
CREATE INDEX IF NOT EXISTS idx_pricing_msrp ON pricing(msrp);
CREATE INDEX IF NOT EXISTS idx_pricing_used ON pricing(used_market_value);
