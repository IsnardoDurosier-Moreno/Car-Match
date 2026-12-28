-- Normalizes the staging table car_seed (one flat row per car) into the catalogue tables (schema V2; V4 for scores).
-- Expects car_seed to be loaded already (see load_seed.sql). Order matters: parents before children,
-- because each step looks up the ids created by the step before it.
--
-- These are the made-up DEMO fixtures (made-up prices and scores), never real catalogue data: step 0 refuses to run
-- unless this database's catalogue kind is DEMO or TEST (catalogue_info, set by DatabaseMain init).
--
-- Rerunnable and an upsert: rows that already exist are matched by their natural (unique) key and
-- updated from the CSV, so editing a value in cars.csv and reloading updates the database.
-- Rows removed from cars.csv are NOT deleted; for a clean rebuild use DatabaseMain recreate-demo (README).
-- EXCLUDED is PostgreSQL's name for "the row we tried to insert" inside ON CONFLICT ... DO UPDATE.

-- 0. Never into the real catalogue. PERFORM runs the check and discards its result (DO = an anonymous block).
--    The fixture scores are made up and have no assessments; allow_fixture_scores() (V4) lets them in for the rest
--    of this transaction only, and only in DEMO or TEST. So the whole script runs in one transaction
--    (load_seed.sql: BEGIN ... COMMIT; DemoCatalogue.loadFixtures opens one).
DO $$ BEGIN
    PERFORM require_catalogue_kind('loading the demo fixtures', 'DEMO', 'TEST');
    PERFORM allow_fixture_scores();
END $$;

-- 1. Makes: one row per distinct make. A discontinued year implies discontinued = TRUE.
INSERT INTO makes (name, discontinued, discontinued_year)
SELECT DISTINCT s.make, s.make_discontinued_year IS NOT NULL, s.make_discontinued_year
FROM car_seed s
ON CONFLICT (name) DO UPDATE
    SET discontinued = EXCLUDED.discontinued,
        discontinued_year = EXCLUDED.discontinued_year;

-- 2. Models: one row per distinct (make, model). JOIN turns the make's name into its id.
INSERT INTO models (make_id, name)
SELECT DISTINCT mk.id, s.model
FROM car_seed s
JOIN makes mk ON mk.name = s.make
ON CONFLICT (make_id, name) DO NOTHING;

-- 3. Model years: one row per distinct (make, model, year).
INSERT INTO model_years (model_id, year)
SELECT DISTINCT m.id, s.year
FROM car_seed s
JOIN makes mk  ON mk.name = s.make
JOIN models m  ON m.make_id = mk.id AND m.name = s.model
ON CONFLICT (model_id, year) DO NOTHING;

-- 4. Trims: one row per (make, model, year, trim name).
INSERT INTO trims (model_year_id, trim_name, body_style)
SELECT DISTINCT my.id, s.trim, s.body_style
FROM car_seed s
JOIN makes mk        ON mk.name = s.make
JOIN models m        ON m.make_id = mk.id AND m.name = s.model
JOIN model_years my  ON my.model_id = m.id AND my.year = s.year
ON CONFLICT (model_year_id, trim_name) DO UPDATE
    SET body_style = EXCLUDED.body_style;

-- 5. Configurations: one per car, carrying the car's stable public id. Each fixture car has one powertrain, and
-- its engine is not recorded (NULL = unknown, never guessed).
INSERT INTO configurations (trim_id, public_id, transmission, drivetrain)
SELECT t.id, s.id, s.transmission, s.drivetrain
FROM car_seed s
JOIN makes mk        ON mk.name = s.make
JOIN models m        ON m.make_id = mk.id AND m.name = s.model
JOIN model_years my  ON my.model_id = m.id AND my.year = s.year
JOIN trims t         ON t.model_year_id = my.id AND t.trim_name = s.trim
ON CONFLICT (public_id) DO UPDATE
    SET trim_id = EXCLUDED.trim_id,
        transmission = EXCLUDED.transmission,
        drivetrain = EXCLUDED.drivetrain;

-- 6. Specs: 1:1 with configurations (configuration_id is the primary key).
INSERT INTO car_specs (configuration_id, horsepower, mpg_city, mpg_highway, reliability_score,
                       engine_cylinders, aftermarket_support, seating_capacity, cargo_capacity_lbs)
SELECT c.id, s.horsepower, s.mpg_city, s.mpg_highway, s.reliability_score,
       s.engine_cylinders, s.aftermarket_support, s.seating_capacity, s.cargo_capacity_lbs
FROM car_seed s
JOIN configurations c ON c.public_id = s.id
ON CONFLICT (configuration_id) DO UPDATE
    SET horsepower = EXCLUDED.horsepower,
        mpg_city = EXCLUDED.mpg_city,
        mpg_highway = EXCLUDED.mpg_highway,
        reliability_score = EXCLUDED.reliability_score,
        engine_cylinders = EXCLUDED.engine_cylinders,
        aftermarket_support = EXCLUDED.aftermarket_support,
        seating_capacity = EXCLUDED.seating_capacity,
        cargo_capacity_lbs = EXCLUDED.cargo_capacity_lbs;

-- 7. Pricing: 1:1 with configurations.
INSERT INTO pricing (configuration_id, msrp, used_market_value)
SELECT c.id, s.msrp, s.used_market_value
FROM car_seed s
JOIN configurations c ON c.public_id = s.id
ON CONFLICT (configuration_id) DO UPDATE
    SET msrp = EXCLUDED.msrp,
        used_market_value = EXCLUDED.used_market_value;
