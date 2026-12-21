-- Seed data: models, years, trims, specs, and pricing
-- Uses subqueries to resolve foreign keys by name

-- Honda Civic 2024
INSERT INTO models (make_id, name) SELECT id, 'Civic' FROM makes WHERE name = 'Honda' ON CONFLICT DO NOTHING;
INSERT INTO model_years (model_id, year) SELECT m.id, 2024 FROM models m JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Honda' AND m.name = 'Civic' ON CONFLICT DO NOTHING;
INSERT INTO trims (model_year_id, trim_name, body_style) SELECT my.id, 'Sport', 'SEDAN' FROM model_years my JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Honda' AND m.name = 'Civic' AND my.year = 2024 ON CONFLICT DO NOTHING;
INSERT INTO car_specs (trim_id, horsepower, mpg_city, mpg_highway, reliability_score, drivetrain, engine_cylinders, transmission, aftermarket_support, seating_capacity, cargo_capacity_lbs)
SELECT t.id, 158, 32, 42, 88, 'FWD', 4, 'CVT', 72, 5, 500 FROM trims t JOIN model_years my ON t.model_year_id = my.id JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Honda' AND m.name = 'Civic' AND my.year = 2024 AND t.trim_name = 'Sport' ON CONFLICT DO NOTHING;
INSERT INTO pricing (trim_id, msrp, used_market_value)
SELECT t.id, 24500, 22000 FROM trims t JOIN model_years my ON t.model_year_id = my.id JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Honda' AND m.name = 'Civic' AND my.year = 2024 AND t.trim_name = 'Sport' ON CONFLICT DO NOTHING;

-- Toyota Corolla 2023
INSERT INTO models (make_id, name) SELECT id, 'Corolla' FROM makes WHERE name = 'Toyota' ON CONFLICT DO NOTHING;
INSERT INTO model_years (model_id, year) SELECT m.id, 2023 FROM models m JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Toyota' AND m.name = 'Corolla' ON CONFLICT DO NOTHING;
INSERT INTO trims (model_year_id, trim_name, body_style) SELECT my.id, 'LE', 'SEDAN' FROM model_years my JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Toyota' AND m.name = 'Corolla' AND my.year = 2023 ON CONFLICT DO NOTHING;
INSERT INTO car_specs (trim_id, horsepower, mpg_city, mpg_highway, reliability_score, drivetrain, engine_cylinders, transmission, aftermarket_support, seating_capacity, cargo_capacity_lbs)
SELECT t.id, 169, 32, 41, 92, 'FWD', 4, 'CVT', 65, 5, 450 FROM trims t JOIN model_years my ON t.model_year_id = my.id JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Toyota' AND m.name = 'Corolla' AND my.year = 2023 AND t.trim_name = 'LE' ON CONFLICT DO NOTHING;
INSERT INTO pricing (trim_id, msrp, used_market_value)
SELECT t.id, 22000, 19500 FROM trims t JOIN model_years my ON t.model_year_id = my.id JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Toyota' AND m.name = 'Corolla' AND my.year = 2023 AND t.trim_name = 'LE' ON CONFLICT DO NOTHING;

-- Toyota RAV4 2024
INSERT INTO models (make_id, name) SELECT id, 'RAV4' FROM makes WHERE name = 'Toyota' ON CONFLICT DO NOTHING;
INSERT INTO model_years (model_id, year) SELECT m.id, 2024 FROM models m JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Toyota' AND m.name = 'RAV4' ON CONFLICT DO NOTHING;
INSERT INTO trims (model_year_id, trim_name, body_style) SELECT my.id, 'XLE', 'SUV' FROM model_years my JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Toyota' AND m.name = 'RAV4' AND my.year = 2024 ON CONFLICT DO NOTHING;
INSERT INTO car_specs (trim_id, horsepower, mpg_city, mpg_highway, reliability_score, drivetrain, engine_cylinders, transmission, aftermarket_support, seating_capacity, cargo_capacity_lbs)
SELECT t.id, 203, 27, 35, 90, 'AWD', 4, 'AUTOMATIC', 75, 5, 1500 FROM trims t JOIN model_years my ON t.model_year_id = my.id JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Toyota' AND m.name = 'RAV4' AND my.year = 2024 AND t.trim_name = 'XLE' ON CONFLICT DO NOTHING;
INSERT INTO pricing (trim_id, msrp, used_market_value)
SELECT t.id, 32000, 28000 FROM trims t JOIN model_years my ON t.model_year_id = my.id JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Toyota' AND m.name = 'RAV4' AND my.year = 2024 AND t.trim_name = 'XLE' ON CONFLICT DO NOTHING;

-- Ford F-150 2024
INSERT INTO models (make_id, name) SELECT id, 'F-150' FROM makes WHERE name = 'Ford' ON CONFLICT DO NOTHING;
INSERT INTO model_years (model_id, year) SELECT m.id, 2024 FROM models m JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Ford' AND m.name = 'F-150' ON CONFLICT DO NOTHING;
INSERT INTO trims (model_year_id, trim_name, body_style) SELECT my.id, 'XLT', 'TRUCK' FROM model_years my JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Ford' AND m.name = 'F-150' AND my.year = 2024 ON CONFLICT DO NOTHING;
INSERT INTO car_specs (trim_id, horsepower, mpg_city, mpg_highway, reliability_score, drivetrain, engine_cylinders, transmission, aftermarket_support, seating_capacity, cargo_capacity_lbs)
SELECT t.id, 400, 18, 24, 75, 'FOUR_WD', 6, 'AUTOMATIC', 85, 6, 13000 FROM trims t JOIN model_years my ON t.model_year_id = my.id JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Ford' AND m.name = 'F-150' AND my.year = 2024 AND t.trim_name = 'XLT' ON CONFLICT DO NOTHING;
INSERT INTO pricing (trim_id, msrp, used_market_value)
SELECT t.id, 45000, 40000 FROM trims t JOIN model_years my ON t.model_year_id = my.id JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Ford' AND m.name = 'F-150' AND my.year = 2024 AND t.trim_name = 'XLT' ON CONFLICT DO NOTHING;

-- Ford Mustang GT 2024
INSERT INTO models (make_id, name) SELECT id, 'Mustang GT' FROM makes WHERE name = 'Ford' ON CONFLICT DO NOTHING;
INSERT INTO model_years (model_id, year) SELECT m.id, 2024 FROM models m JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Ford' AND m.name = 'Mustang GT' ON CONFLICT DO NOTHING;
INSERT INTO trims (model_year_id, trim_name, body_style) SELECT my.id, 'Premium', 'COUPE' FROM model_years my JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Ford' AND m.name = 'Mustang GT' AND my.year = 2024 ON CONFLICT DO NOTHING;
INSERT INTO car_specs (trim_id, horsepower, mpg_city, mpg_highway, reliability_score, drivetrain, engine_cylinders, transmission, aftermarket_support, seating_capacity, cargo_capacity_lbs)
SELECT t.id, 480, 15, 24, 72, 'RWD', 8, 'MANUAL', 95, 4, 300 FROM trims t JOIN model_years my ON t.model_year_id = my.id JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Ford' AND m.name = 'Mustang GT' AND my.year = 2024 AND t.trim_name = 'Premium' ON CONFLICT DO NOTHING;
INSERT INTO pricing (trim_id, msrp, used_market_value)
SELECT t.id, 45000, 40000 FROM trims t JOIN model_years my ON t.model_year_id = my.id JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Ford' AND m.name = 'Mustang GT' AND my.year = 2024 AND t.trim_name = 'Premium' ON CONFLICT DO NOTHING;

-- Mazda MX-5 Miata 2024
INSERT INTO models (make_id, name) SELECT id, 'MX-5 Miata' FROM makes WHERE name = 'Mazda' ON CONFLICT DO NOTHING;
INSERT INTO model_years (model_id, year) SELECT m.id, 2024 FROM models m JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Mazda' AND m.name = 'MX-5 Miata' ON CONFLICT DO NOTHING;
INSERT INTO trims (model_year_id, trim_name, body_style) SELECT my.id, 'Club', 'CONVERTIBLE' FROM model_years my JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Mazda' AND m.name = 'MX-5 Miata' AND my.year = 2024 ON CONFLICT DO NOTHING;
INSERT INTO car_specs (trim_id, horsepower, mpg_city, mpg_highway, reliability_score, drivetrain, engine_cylinders, transmission, aftermarket_support, seating_capacity, cargo_capacity_lbs)
SELECT t.id, 181, 26, 34, 78, 'RWD', 4, 'MANUAL', 80, 2, 150 FROM trims t JOIN model_years my ON t.model_year_id = my.id JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Mazda' AND m.name = 'MX-5 Miata' AND my.year = 2024 AND t.trim_name = 'Club' ON CONFLICT DO NOTHING;
INSERT INTO pricing (trim_id, msrp, used_market_value)
SELECT t.id, 29000, 26000 FROM trims t JOIN model_years my ON t.model_year_id = my.id JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Mazda' AND m.name = 'MX-5 Miata' AND my.year = 2024 AND t.trim_name = 'Club' ON CONFLICT DO NOTHING;

-- Pontiac G8 GT 2009 (discontinued make)
INSERT INTO models (make_id, name) SELECT id, 'G8 GT' FROM makes WHERE name = 'Pontiac' ON CONFLICT DO NOTHING;
INSERT INTO model_years (model_id, year) SELECT m.id, 2009 FROM models m JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Pontiac' AND m.name = 'G8 GT' ON CONFLICT DO NOTHING;
INSERT INTO trims (model_year_id, trim_name, body_style) SELECT my.id, 'Base', 'SEDAN' FROM model_years my JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Pontiac' AND m.name = 'G8 GT' AND my.year = 2009 ON CONFLICT DO NOTHING;
INSERT INTO car_specs (trim_id, horsepower, mpg_city, mpg_highway, reliability_score, drivetrain, engine_cylinders, transmission, aftermarket_support, seating_capacity, cargo_capacity_lbs)
SELECT t.id, 361, 15, 24, 60, 'RWD', 8, 'AUTOMATIC', 70, 5, 450 FROM trims t JOIN model_years my ON t.model_year_id = my.id JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Pontiac' AND m.name = 'G8 GT' AND my.year = 2009 AND t.trim_name = 'Base' ON CONFLICT DO NOTHING;
INSERT INTO pricing (trim_id, msrp, used_market_value)
SELECT t.id, 32000, 15000 FROM trims t JOIN model_years my ON t.model_year_id = my.id JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Pontiac' AND m.name = 'G8 GT' AND my.year = 2009 AND t.trim_name = 'Base' ON CONFLICT DO NOTHING;

-- Toyota Camry 1998 (budget/storage)
INSERT INTO models (make_id, name) SELECT id, 'Camry' FROM makes WHERE name = 'Toyota' ON CONFLICT DO NOTHING;
INSERT INTO model_years (model_id, year) SELECT m.id, 1998 FROM models m JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Toyota' AND m.name = 'Camry' ON CONFLICT DO NOTHING;
INSERT INTO trims (model_year_id, trim_name, body_style) SELECT my.id, 'LE', 'SEDAN' FROM model_years my JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Toyota' AND m.name = 'Camry' AND my.year = 1998 ON CONFLICT DO NOTHING;
INSERT INTO car_specs (trim_id, horsepower, mpg_city, mpg_highway, reliability_score, drivetrain, engine_cylinders, transmission, aftermarket_support, seating_capacity, cargo_capacity_lbs)
SELECT t.id, 133, 23, 31, 82, 'FWD', 4, 'AUTOMATIC', 50, 5, 400 FROM trims t JOIN model_years my ON t.model_year_id = my.id JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Toyota' AND m.name = 'Camry' AND my.year = 1998 AND t.trim_name = 'LE' ON CONFLICT DO NOTHING;
INSERT INTO pricing (trim_id, msrp, used_market_value)
SELECT t.id, 20000, 3500 FROM trims t JOIN model_years my ON t.model_year_id = my.id JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Toyota' AND m.name = 'Camry' AND my.year = 1998 AND t.trim_name = 'LE' ON CONFLICT DO NOTHING;

-- Tesla Model 3 2024
INSERT INTO models (make_id, name) SELECT id, 'Model 3' FROM makes WHERE name = 'Tesla' ON CONFLICT DO NOTHING;
INSERT INTO model_years (model_id, year) SELECT m.id, 2024 FROM models m JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Tesla' AND m.name = 'Model 3' ON CONFLICT DO NOTHING;
INSERT INTO trims (model_year_id, trim_name, body_style) SELECT my.id, 'Long Range', 'SEDAN' FROM model_years my JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Tesla' AND m.name = 'Model 3' AND my.year = 2024 ON CONFLICT DO NOTHING;
INSERT INTO car_specs (trim_id, horsepower, mpg_city, mpg_highway, reliability_score, drivetrain, engine_cylinders, transmission, aftermarket_support, seating_capacity, cargo_capacity_lbs)
SELECT t.id, 283, 132, 132, 78, 'RWD', 0, 'AUTOMATIC', 70, 5, 400 FROM trims t JOIN model_years my ON t.model_year_id = my.id JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Tesla' AND m.name = 'Model 3' AND my.year = 2024 AND t.trim_name = 'Long Range' ON CONFLICT DO NOTHING;
INSERT INTO pricing (trim_id, msrp, used_market_value)
SELECT t.id, 42990, 35000 FROM trims t JOIN model_years my ON t.model_year_id = my.id JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Tesla' AND m.name = 'Model 3' AND my.year = 2024 AND t.trim_name = 'Long Range' ON CONFLICT DO NOTHING;

-- Honda Odyssey 2024 (hauling)
INSERT INTO models (make_id, name) SELECT id, 'Odyssey' FROM makes WHERE name = 'Honda' ON CONFLICT DO NOTHING;
INSERT INTO model_years (model_id, year) SELECT m.id, 2024 FROM models m JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Honda' AND m.name = 'Odyssey' ON CONFLICT DO NOTHING;
INSERT INTO trims (model_year_id, trim_name, body_style) SELECT my.id, 'EX-L', 'MINIVAN' FROM model_years my JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Honda' AND m.name = 'Odyssey' AND my.year = 2024 ON CONFLICT DO NOTHING;
INSERT INTO car_specs (trim_id, horsepower, mpg_city, mpg_highway, reliability_score, drivetrain, engine_cylinders, transmission, aftermarket_support, seating_capacity, cargo_capacity_lbs)
SELECT t.id, 280, 19, 28, 86, 'FWD', 6, 'AUTOMATIC', 50, 8, 3500 FROM trims t JOIN model_years my ON t.model_year_id = my.id JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Honda' AND m.name = 'Odyssey' AND my.year = 2024 AND t.trim_name = 'EX-L' ON CONFLICT DO NOTHING;
INSERT INTO pricing (trim_id, msrp, used_market_value)
SELECT t.id, 38000, 34000 FROM trims t JOIN model_years my ON t.model_year_id = my.id JOIN models m ON my.model_id = m.id JOIN makes mk ON m.make_id = mk.id WHERE mk.name = 'Honda' AND m.name = 'Odyssey' AND my.year = 2024 AND t.trim_name = 'EX-L' ON CONFLICT DO NOTHING;
