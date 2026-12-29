-- Staging table for seed data: one flat row per catalogue entry, exactly the columns of cars.csv.
-- TEMP: it exists only for this database session and disappears when the session ends.
-- Loaded by \copy (load_seed.sql) or by the JDBC COPY API (tests), then normalized by seed_cars.sql.

CREATE TEMP TABLE IF NOT EXISTS car_seed (
    id                      TEXT NOT NULL,
    make                    TEXT NOT NULL,
    make_discontinued_year  INTEGER,            -- empty in the CSV = active make
    model                   TEXT NOT NULL,
    year                    INTEGER NOT NULL,
    trim                    TEXT NOT NULL,
    body_style              TEXT NOT NULL,
    msrp                    DECIMAL(12, 2) NOT NULL,
    used_market_value       DECIMAL(12, 2) NOT NULL,
    horsepower              INTEGER NOT NULL,
    mpg_city                INTEGER,            -- empty in the CSV = not assessed (V5)
    mpg_highway             INTEGER,
    reliability_score       INTEGER NOT NULL,
    drivetrain              TEXT NOT NULL,
    engine_cylinders        INTEGER NOT NULL,
    transmission            TEXT NOT NULL,
    aftermarket_support     INTEGER NOT NULL,
    cargo_capacity_lbs      INTEGER NOT NULL,
    seating_capacity        INTEGER NOT NULL
);

-- Start empty, so loading twice in one session doesn't double the staging rows.
TRUNCATE car_seed;
