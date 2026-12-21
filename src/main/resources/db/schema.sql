-- Car Dealership Database Schema (PostgreSQL)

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
    year            INTEGER NOT NULL CHECK (year >= 1990 AND year <= 2026),
    UNIQUE (model_id, year)
);

CREATE TABLE IF NOT EXISTS trims (
    id              SERIAL PRIMARY KEY,
    model_year_id   INTEGER NOT NULL REFERENCES model_years(id),
    trim_name       VARCHAR(100) NOT NULL DEFAULT 'Base',
    body_style      VARCHAR(30) NOT NULL
);

CREATE TABLE IF NOT EXISTS car_specs (
    trim_id             INTEGER PRIMARY KEY REFERENCES trims(id),
    horsepower          INTEGER NOT NULL,
    mpg_city            INTEGER NOT NULL,
    mpg_highway         INTEGER NOT NULL,
    reliability_score   INTEGER NOT NULL CHECK (reliability_score >= 0 AND reliability_score <= 100),
    drivetrain          VARCHAR(10) NOT NULL,
    engine_cylinders    INTEGER NOT NULL,
    transmission        VARCHAR(15) NOT NULL,
    aftermarket_support INTEGER NOT NULL CHECK (aftermarket_support >= 0 AND aftermarket_support <= 100),
    seating_capacity    INTEGER NOT NULL,
    cargo_capacity_lbs  INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS pricing (
    trim_id             INTEGER PRIMARY KEY REFERENCES trims(id),
    msrp                DECIMAL(12, 2) NOT NULL,
    used_market_value   DECIMAL(12, 2) NOT NULL
);

CREATE INDEX idx_model_years_year ON model_years(year);
CREATE INDEX idx_trims_body_style ON trims(body_style);
CREATE INDEX idx_car_specs_drivetrain ON car_specs(drivetrain);
CREATE INDEX idx_pricing_msrp ON pricing(msrp);
CREATE INDEX idx_pricing_used ON pricing(used_market_value);
