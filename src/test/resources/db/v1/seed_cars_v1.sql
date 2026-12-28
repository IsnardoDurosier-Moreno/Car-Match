-- FROZEN COPY of src/main/resources/db/seed_cars.sql as it was at schema V1 (master ffe0ee1). Test only:
-- CatalogueUpgradeTest loads the fixtures into a V1 database with it, then migrates to V2. Never edit.

-- Normalizes the staging table car_seed (one flat row per car) into the six catalogue tables.
-- Expects car_seed to be loaded already (see load_seed.sql). Order matters: parents before children,
-- because each step looks up the ids created by the step before it.
--
-- Rerunnable and an upsert: rows that already exist are matched by their natural (unique) key and
-- updated from the CSV, so editing a value in cars.csv and reloading updates the database.
-- Rows removed from cars.csv are NOT deleted; for a clean rebuild, recreate the database and migrate it (README).
-- EXCLUDED is PostgreSQL's name for "the row we tried to insert" inside ON CONFLICT ... DO UPDATE.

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

-- 4. Trims: one row per car (make, model, year, trim), carrying the car's stable public id.
-- A public id reused for a different car violates trims.public_id UNIQUE and stops the load.
INSERT INTO trims (model_year_id, public_id, trim_name, body_style)
SELECT my.id, s.id, s.trim, s.body_style
FROM car_seed s
JOIN makes mk        ON mk.name = s.make
JOIN models m        ON m.make_id = mk.id AND m.name = s.model
JOIN model_years my  ON my.model_id = m.id AND my.year = s.year
ON CONFLICT (model_year_id, trim_name) DO UPDATE
    SET public_id = EXCLUDED.public_id,
        body_style = EXCLUDED.body_style;

-- 5. Specs: 1:1 with trims (trim_id is the primary key).
INSERT INTO car_specs (trim_id, horsepower, mpg_city, mpg_highway, reliability_score, drivetrain,
                       engine_cylinders, transmission, aftermarket_support, seating_capacity, cargo_capacity_lbs)
SELECT t.id, s.horsepower, s.mpg_city, s.mpg_highway, s.reliability_score, s.drivetrain,
       s.engine_cylinders, s.transmission, s.aftermarket_support, s.seating_capacity, s.cargo_capacity_lbs
FROM car_seed s
JOIN makes mk        ON mk.name = s.make
JOIN models m        ON m.make_id = mk.id AND m.name = s.model
JOIN model_years my  ON my.model_id = m.id AND my.year = s.year
JOIN trims t         ON t.model_year_id = my.id AND t.trim_name = s.trim
ON CONFLICT (trim_id) DO UPDATE
    SET horsepower = EXCLUDED.horsepower,
        mpg_city = EXCLUDED.mpg_city,
        mpg_highway = EXCLUDED.mpg_highway,
        reliability_score = EXCLUDED.reliability_score,
        drivetrain = EXCLUDED.drivetrain,
        engine_cylinders = EXCLUDED.engine_cylinders,
        transmission = EXCLUDED.transmission,
        aftermarket_support = EXCLUDED.aftermarket_support,
        seating_capacity = EXCLUDED.seating_capacity,
        cargo_capacity_lbs = EXCLUDED.cargo_capacity_lbs;

-- 6. Pricing: 1:1 with trims.
INSERT INTO pricing (trim_id, msrp, used_market_value)
SELECT t.id, s.msrp, s.used_market_value
FROM car_seed s
JOIN makes mk        ON mk.name = s.make
JOIN models m        ON m.make_id = mk.id AND m.name = s.model
JOIN model_years my  ON my.model_id = m.id AND my.year = s.year
JOIN trims t         ON t.model_year_id = my.id AND t.trim_name = s.trim
ON CONFLICT (trim_id) DO UPDATE
    SET msrp = EXCLUDED.msrp,
        used_market_value = EXCLUDED.used_market_value;
