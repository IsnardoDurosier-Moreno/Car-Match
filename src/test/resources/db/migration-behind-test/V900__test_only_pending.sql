-- Test only (DatabaseMigrationsTest): a migration the database has not applied yet, to simulate a database that is
-- behind the code. Never on the app's classpath location, so it is never applied to a real database.
CREATE TABLE test_only_pending (id INTEGER);
