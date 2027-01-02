package com.dealership.repository;

import com.dealership.config.DatabaseMigrations;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Migration V8 (user data) on a database at V7 that holds the 44 fixture cars and an assessment: every table that
 * existed keeps every row exactly, and V8 only adds its eight tables. Skipped without PostgreSQL.
 */
class UserDataUpgradeTest {

    private static final String NAME = "car_dealership_user_upgrade_test";
    private static final List<String> V8_TABLES = List.of("preference_profiles", "profile_drivetrains",
            "profile_importance", "profile_secondary_use_cases", "profile_transmissions", "profile_vehicle_types",
            "saved_vehicles", "users");

    private DataSource db;

    @BeforeEach
    void buildAtV7WithTheFixturesAndAnAssessment() throws Exception {
        String skipReason = TestDatabase.skipReason();
        assumeTrue(skipReason == null, () -> skipReason);
        db = TestDatabase.emptyDatabase(NAME);
        migrateTo("1");
        try (Connection c = db.getConnection()) {
            CatalogueUpgradeTest.loadV1Fixtures(c);
        }
        migrateTo("7");
        execute("INSERT INTO catalogue_info (kind) VALUES ('TEST')");
        execute("""
                BEGIN;
                SELECT assessment_act_as('RESEARCHER', 'test researcher');
                INSERT INTO assessments (dimension, title, year_from, year_to, generation_note, engine_scope,
                                         engine_scope_note, transmission_scope, transmission, drivetrain_scope,
                                         drivetrain, confidence, confidence_reasoning, summary, methodology_version)
                VALUES ('AFTERMARKET', 'test configuration', 2024, 2024, 'test: one generation', 'ANY',
                        'test: every engine', 'SPECIFIED', 'CVT', 'SPECIFIED', 'FWD', 'MEDIUM', 'test reasoning',
                        'test summary', '1');
                COMMIT;""");
    }

    @Test
    void everyExistingRowIsKeptAndOnlyTheUserTablesAreAdded() throws Exception {
        Map<String, String> before = snapshot();
        assertTrue(before.get("configurations").startsWith("44 "), before.get("configurations"));
        assertTrue(before.get("assessments").startsWith("1 "), before.get("assessments"));
        assertTrue(before.keySet().stream().noneMatch(V8_TABLES::contains), "no user tables before V8");

        assertEquals(1, migrateTo("8"), "V8 applied");

        Map<String, String> after = snapshot();
        for (String table : V8_TABLES) {
            assertEquals("0 ", after.remove(table), table + " is new and empty");
        }
        assertEquals(before, after, "every other table, row for row");
    }

    /** For each table in the schema: its row count and an MD5 of all its rows as text, in a fixed order. */
    private Map<String, String> snapshot() throws SQLException {
        List<String> tables = new ArrayList<>();
        try (Connection c = db.getConnection(); Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT table_name FROM information_schema.tables WHERE table_schema = "
                     + "'public' AND table_type = 'BASE TABLE' AND table_name <> 'flyway_schema_history' "
                     + "ORDER BY table_name")) {
            while (rs.next()) {
                tables.add(rs.getString(1));
            }
        }
        Map<String, String> result = new LinkedHashMap<>();
        for (String table : tables) {
            result.put(table, value("SELECT count(*) || ' ' || coalesce(md5(string_agg(t::text, '|' "
                    + "ORDER BY t::text)), '') FROM " + table + " t"));
        }
        return result;
    }

    private int migrateTo(String version) {
        return Flyway.configure().dataSource(db).locations(DatabaseMigrations.LOCATION).target(version).load()
                .migrate().migrationsExecuted;
    }

    private String value(String sql) throws SQLException {
        try (Connection c = db.getConnection(); Statement stmt = c.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }

    private void execute(String sql) throws SQLException {
        try (Connection c = db.getConnection(); Statement stmt = c.createStatement()) {
            stmt.execute(sql);
        }
    }
}
