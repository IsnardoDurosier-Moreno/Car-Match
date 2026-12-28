-- Loads the seed catalogue (cars.csv) into the database. psql only (\copy and \ir are psql commands).
-- Run from the project root, after the schema is migrated (DatabaseMain migrate):
--   psql -U postgres -h localhost -d car_dealership -f src/main/resources/db/load_seed.sql
-- All-or-nothing: on any error psql stops and the transaction is rolled back.

\set ON_ERROR_STOP on
BEGIN;
\ir seed_staging.sql
\copy car_seed FROM 'src/main/resources/db/cars.csv' WITH (FORMAT csv, HEADER true)
\ir seed_cars.sql
COMMIT;
