package com.dealership.repository;

import com.dealership.config.DatabaseMigrations;
import com.dealership.model.Car;
import com.dealership.model.MpgSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Migration V5 (powertrain and fuel-economy provenance) on databases at V4: a DEMO with the 44 fixture cars keeps every
 * value; an empty REAL catalogue migrates; a REAL catalogue with MPG is refused and left at V4; and a failure at the
 * end of V5's DDL leaves the schema exactly as it was at V4. A fresh database (every other test) covers the empty
 * case. Skipped without PostgreSQL.
 */
class FuelEconomyUpgradeTest {

    private static final String NAME = "car_dealership_fe_upgrade_test";

    /** Every pre-V5 column of every car, as JSON, in public id order. V5's new columns are left out. */
    private static final String CARS = "SELECT c.public_id || ' ' || (to_jsonb(c) - 'powertrain_claim' "
            + "- 'powertrain_claim_document' - 'powertrain_claim_field' - 'powertrain_claim_applicability')::text "
            + "|| ' ' || (to_jsonb(cs) - 'fuel_economy_mapping_id')::text || ' ' || to_jsonb(t)::text || ' ' "
            + "|| to_jsonb(p)::text FROM configurations c JOIN car_specs cs ON cs.configuration_id = c.id "
            + "JOIN trims t ON t.id = c.trim_id JOIN pricing p ON p.configuration_id = c.id ORDER BY c.public_id COLLATE \"C\"";

    private DataSource db;

    @BeforeEach
    void buildAtV4WithTheFixtures() throws Exception {
        String skipReason = TestDatabase.skipReason();
        assumeTrue(skipReason == null, () -> skipReason);
        db = TestDatabase.emptyDatabase(NAME);
        migrateTo("1");
        try (Connection c = db.getConnection()) {
            CatalogueUpgradeTest.loadV1Fixtures(c);   // the fixture file as it was, Tesla 132/132 included
        }
        migrateTo("4");
    }

    @Test
    void theDemoKeepsEveryCarAndEveryValue() throws Exception {
        execute("INSERT INTO catalogue_info (kind) VALUES ('DEMO')");
        List<String> before = rows(CARS);
        assertEquals(44, before.size());

        assertEquals(1, migrateTo("5"), "V5 applied");

        assertEquals(before, rows(CARS));
        assertEquals(List.of("0"), rows("SELECT count(*) FROM car_specs WHERE fuel_economy_mapping_id IS NOT NULL"));
        assertEquals(List.of("0"), rows("SELECT count(*) FROM configurations "
                + "WHERE cardinality(fuel_economy_problems(id)) > 0"));
        // The Tesla's fixture correction reaches a demo database only when it is rebuilt (DatabaseMain
        // recreate-demo): V5 never edits existing values.
        assertEquals(List.of("132/132"), rows("SELECT cs.mpg_city || '/' || cs.mpg_highway FROM car_specs cs "
                + "JOIN configurations c ON c.id = cs.configuration_id WHERE c.public_id = 'c039'"));

        // The repository reads the current schema (the app validates it at start-up), so the later migrations first.
        migrateTo("latest");
        List<Car> cars = new JdbcCarRepository(db).findAll();
        assertEquals(44, cars.size());
        assertTrue(cars.stream().allMatch(car -> car.getMpgSource() == MpgSource.FIXTURE
                && car.getMpgCombinedOfficial() == null && car.getPowertrain() == null
                && car.getFuelEconomyProvenance() == null));
    }

    @Test
    void anEmptyRealCatalogueMigrates() throws Exception {
        TestDatabase.emptyDatabase(NAME);
        migrateTo("4");
        execute("INSERT INTO catalogue_info (kind) VALUES ('REAL')");

        assertEquals(1, migrateTo("5"));
        assertEquals(List.of("5"), rows("SELECT max(version::int) FROM flyway_schema_history WHERE success"));
    }

    @Test
    void aRealCatalogueWithMpgIsRefusedAndLeftAtV4() throws Exception {
        execute("INSERT INTO catalogue_info (kind) VALUES ('REAL')");   // as if the fixtures were real
        List<String> before = rows(CARS);
        List<String> schemaBefore = schema();

        RuntimeException e = assertThrows(RuntimeException.class, () -> migrateTo("5"));
        assertTrue(e.getMessage().contains("V5 refused: 44 REAL configuration(s) have MPG without a fuel-economy "
                + "source record"), e.getMessage());

        assertUnchangedAtV4(before, schemaBefore);
    }

    /**
     * Flyway runs V5 in one transaction: a failure at its last DDL statement, after every V5 table, column, constraint,
     * function and trigger was created and MPG was made nullable, still leaves nothing of V5 behind.
     */
    @Test
    void aFailureAfterAllOfV5sDdlLeavesTheDatabaseExactlyAtV4() throws Exception {
        String v5 = Files.readString(V5, StandardCharsets.UTF_8);
        int failurePoint = v5.indexOf("CREATE VIEW fuel_economy_differences");
        assertTrue(failurePoint > 0, "the view V5 fails on");
        // Only the application role's section (CREATE ROLE, GRANT, REVOKE, default privileges) comes after it.
        for (String ddl : List.of("CREATE TABLE ", "ALTER TABLE ", "CREATE INDEX ", "CREATE UNIQUE INDEX ",
                "CREATE FUNCTION ", "CREATE TRIGGER ", "CREATE CONSTRAINT TRIGGER ")) {
            assertTrue(v5.lastIndexOf(ddl) < failurePoint, ddl + "comes after the failure point");
        }
        assertTrue(v5.indexOf("ALTER TABLE car_specs ALTER COLUMN mpg_city DROP NOT NULL") < failurePoint);

        execute("INSERT INTO catalogue_info (kind) VALUES ('DEMO')");
        execute("CREATE TABLE fuel_economy_differences (id INTEGER)");   // V5's CREATE VIEW now fails
        List<String> before = rows(CARS);
        List<String> schemaBefore = schema();

        RuntimeException e = assertThrows(RuntimeException.class, () -> migrateTo("5"));
        assertTrue(e.getMessage().contains("relation \"fuel_economy_differences\" already exists"), e.getMessage());

        assertUnchangedAtV4(before, schemaBefore);
        assertTrue(tableExists("fuel_economy_differences"), "the conflicting table is the test's own and stays");
    }

    /**
     * Every object of the public schema and its definition: tables, views, sequences and indexes with their
     * privileges; columns with type, nullability and default; constraints; functions; triggers; default privileges.
     */
    private List<String> schema() throws SQLException {
        List<String> all = new ArrayList<>();
        all.addAll(sorted(rows("SELECT 'relation ' || c.relname || ' ' || c.relkind::text || ' ' "
                + "|| coalesce(c.relacl::text, '') FROM pg_class c WHERE c.relnamespace = 'public'::regnamespace")));
        all.addAll(sorted(rows("SELECT 'column ' || table_name || '.' || column_name || ' ' || data_type || ' ' "
                + "|| is_nullable || ' ' || coalesce(column_default, '') FROM information_schema.columns "
                + "WHERE table_schema = 'public'")));
        all.addAll(sorted(rows("SELECT 'constraint ' || conrelid::regclass || '.' || conname || ' ' "
                + "|| pg_get_constraintdef(oid) FROM pg_constraint WHERE connamespace = 'public'::regnamespace")));
        all.addAll(sorted(rows("SELECT 'function ' || oid::regprocedure FROM pg_proc "
                + "WHERE pronamespace = 'public'::regnamespace")));
        all.addAll(sorted(rows("SELECT 'trigger ' || tgrelid::regclass || '.' || tgname FROM pg_trigger "
                + "WHERE NOT tgisinternal")));
        all.addAll(sorted(rows("SELECT 'default acl ' || count(*) FROM pg_default_acl")));
        return all;
    }

    @Test
    void theApplicationRoleCanReadButNotWriteTheHistory() throws Exception {
        execute("INSERT INTO catalogue_info (kind) VALUES ('DEMO')");
        migrateTo("5");
        assertEquals(List.of("t f f f f"), rows("SELECT concat_ws(' ', "
                + "has_table_privilege('carmatch_app', 'fuel_economy_events', 'SELECT'), "
                + "has_table_privilege('carmatch_app', 'fuel_economy_events', 'INSERT'), "
                + "has_table_privilege('carmatch_app', 'fuel_economy_events', 'UPDATE'), "
                + "has_table_privilege('carmatch_app', 'fuel_economy_events', 'DELETE'), "
                + "has_table_privilege('carmatch_app', 'fuel_economy_events', 'TRUNCATE'))"));
        assertEquals(List.of("t t f"), rows("SELECT concat_ws(' ', "
                + "has_table_privilege('carmatch_app', 'car_specs', 'UPDATE'), "
                + "has_table_privilege('carmatch_app', 'fuel_economy_mappings', 'INSERT'), "
                + "has_table_privilege('carmatch_app', 'catalogue_info', 'INSERT'))"));
        assertEquals(List.of("false false"), rows("SELECT rolcanlogin::text || ' ' || rolsuper::text FROM pg_roles "
                + "WHERE rolname = 'carmatch_app'"));
    }

    private void assertUnchangedAtV4(List<String> before, List<String> schemaBefore) throws Exception {
        assertEquals(before, rows(CARS), "every car, every pre-V5 value");
        assertEquals(schemaBefore, schema(), "the schema is exactly as it was");
        assertEquals(List.of("4"), rows("SELECT max(version::int) FROM flyway_schema_history WHERE success"));
        assertEquals(List.of("0"), rows("SELECT count(*) FROM flyway_schema_history WHERE version = '5'"),
                "no V5 row, not even a failed one");
        assertEquals(List.of("NO NO"), rows("SELECT string_agg(is_nullable, ' ' ORDER BY column_name) "
                + "FROM information_schema.columns WHERE table_name = 'car_specs' "
                + "AND column_name IN ('mpg_city', 'mpg_highway')"), "MPG is still required, as at V4");
        // The V5 objects by name, so a mistake in schema() can't hide them.
        for (String table : V5_TABLES) {
            assertFalse(tableExists(table), table);
        }
        assertEquals(List.of("0"), rows("SELECT count(*) FROM information_schema.columns WHERE table_schema = 'public' "
                + "AND (column_name LIKE 'powertrain_claim%' OR column_name = 'fuel_economy_mapping_id')"),
                "V5's columns on configurations and car_specs");
        assertEquals(List.of("0"), rows("SELECT count(*) FROM pg_constraint WHERE conname IN "
                + "('car_specs_mpg_both_or_neither', 'car_specs_fuel_economy_mapping_is_own', "
                + "'configurations_powertrain_claim_has_evidence')"), "V5's constraints");
        for (String function : V5_FUNCTIONS) {
            assertNull(rows("SELECT to_regproc('" + function + "')").get(0), function);
        }
        assertEquals(List.of("0"), rows("SELECT count(*) FROM pg_trigger WHERE NOT tgisinternal AND (tgname LIKE "
                + "'fuel_economy%' OR tgname LIKE 'car_specs_selection%' OR tgname LIKE 'car_specs_fuel_economy%' "
                + "OR tgname LIKE 'configurations_%' OR tgname IN ('trims_fuel_economy_check', "
                + "'model_years_fuel_economy_check'))"), "V5's triggers");
    }

    /** Sorted in Java, so the order never depends on the database's collation. */
    private static List<String> sorted(List<String> rows) {
        return rows.stream().sorted().toList();
    }

    private static final Path V5 = Path.of("src/main/resources/db/migration/V5__powertrain_fuel_economy.sql");
    private static final List<String> V5_TABLES = List.of("fuel_economy_sources", "fuel_economy_source_years",
            "fuel_economy_records", "fuel_economy_values", "fuel_economy_mappings", "fuel_economy_suspensions",
            "fuel_economy_events");
    private static final List<String> V5_FUNCTIONS = List.of("fuel_economy_actor", "fuel_economy_problems",
            "fuel_economy_mapping_ineligibility", "fuel_economy_mapping_fact_problems", "fuel_economy_deferred_check",
            "fuel_economy_log_selection", "select_fuel_economy_mapping", "clear_fuel_economy_selection",
            "suspend_fuel_economy", "lift_fuel_economy_suspension", "set_powertrain_claim",
            "propose_fuel_economy_mapping", "withdraw_fuel_economy_mapping");

    private int migrateTo(String version) {
        return Flyway.configure().dataSource(db).locations(DatabaseMigrations.LOCATION).target(version).load()
                .migrate().migrationsExecuted;
    }

    private boolean tableExists(String table) throws SQLException {
        return rows("SELECT to_regclass('" + table + "') IS NOT NULL").get(0).equals("t");
    }

    private void execute(String sql) throws SQLException {
        try (Connection c = db.getConnection(); Statement s = c.createStatement()) {
            s.execute(sql);
        }
    }

    private List<String> rows(String sql) throws SQLException {
        List<String> rows = new ArrayList<>();
        try (Connection c = db.getConnection(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            while (rs.next()) {
                rows.add(rs.getString(1));
            }
        }
        return rows;
    }
}
