-- DEVELOPMENT ONLY: drops every CarMatch table and all its data.
-- Use it to rebuild a local database after schema.sql changes:
--   psql -U postgres -h localhost -d car_dealership -f src/main/resources/db/reset.sql
--   then run schema.sql (and load_seed.sql for the test catalogue) again.
-- Children first; CASCADE also removes indexes and foreign keys that point at each table.

DROP TABLE IF EXISTS assessment_sources CASCADE;
DROP TABLE IF EXISTS assessment_trims CASCADE;
DROP TABLE IF EXISTS assessments CASCADE;
DROP TABLE IF EXISTS nhtsa_counts CASCADE;
DROP TABLE IF EXISTS pricing CASCADE;
DROP TABLE IF EXISTS car_specs CASCADE;
DROP TABLE IF EXISTS trims CASCADE;
DROP TABLE IF EXISTS model_years CASCADE;
DROP TABLE IF EXISTS models CASCADE;
DROP TABLE IF EXISTS makes CASCADE;
