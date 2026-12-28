package com.dealership.repository;

import com.dealership.config.DatabaseMigrations;
import com.dealership.model.BodyStyle;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Checks the schema's constraints (built by the migrations in db/migration) against a real PostgreSQL server, using the throwaway
 * {@link TestDatabase} (the app's own database is never touched). If no server is reachable,
 * every test is <b>skipped</b> (not failed), so the build still works without PostgreSQL.
 * <p>
 * Each test runs in a transaction that is rolled back afterwards, so tests can't affect each other.
 * Rejections are checked by PostgreSQL error code (SQLSTATE), not by message text.
 */
class SchemaTest {

    private static final String UNIQUE_VIOLATION = "23505";
    private static final String CHECK_VIOLATION = "23514";
    private static final String NOT_NULL_VIOLATION = "23502";

    private static final List<String> TABLES = List.of(
            "makes", "models", "model_years", "trims", "car_specs", "pricing");

    private Connection conn;

    @BeforeEach
    void openTransaction() throws Exception {
        String skipReason = TestDatabase.skipReason();
        assumeTrue(skipReason == null, () -> skipReason);
        conn = TestDatabase.connect();
        conn.setAutoCommit(false);
    }

    @AfterEach
    void rollBack() throws SQLException {
        if (conn != null) {
            conn.rollback();
            conn.close();
        }
    }

    // ---- Items 2 and 3: rerunnable migrations and seeds, unique trims ----

    @Test
    void migratingAndSeedingAgainChangesNothing() throws Exception {
        Map<String, Integer> before = rowCounts();
        assertTrue(before.get("trims") > 0, "seed data should have loaded");

        assertEquals(0, new DatabaseMigrations(TestDatabase.dataSource()).migrate(), "already up to date");
        assertDoesNotThrow(() -> TestDatabase.loadSeed(conn));

        assertEquals(before, rowCounts());
    }

    @Test
    void duplicateTrimIsRejected() {
        // cars.csv already has a 2024 Honda Civic "Sport".
        assertRejected(UNIQUE_VIOLATION, insertTrimSql("Sport", "SEDAN"));
    }

    // ---- Stage 3: stable public ids ----

    @Test
    void duplicatePublicIdIsRejected() {
        // A new trim name, but reusing the Civic Sport's public id "c001".
        assertRejected(UNIQUE_VIOLATION, """
                INSERT INTO trims (model_year_id, public_id, trim_name, body_style)
                SELECT my.id, 'c001', 'Another Trim', 'SEDAN'
                FROM model_years my
                JOIN models m ON my.model_id = m.id
                WHERE m.name = 'Civic' AND my.year = 2024
                """);
    }

    @Test
    void publicIdIsRequired() {
        assertRejected(NOT_NULL_VIOLATION, """
                INSERT INTO trims (model_year_id, trim_name, body_style)
                SELECT my.id, 'No Id', 'SEDAN'
                FROM model_years my
                JOIN models m ON my.model_id = m.id
                WHERE m.name = 'Civic' AND my.year = 2024
                """);
    }

    // ---- Item 4: enum CHECKs match the Java enums ----

    @Test
    void everyBodyStyleIsAcceptedAndATypoIsRejected() throws SQLException {
        for (BodyStyle style : BodyStyle.values()) {
            execute(insertTrimSql("Body-" + style, style.name()));
        }
        assertRejected(CHECK_VIOLATION, insertTrimSql("Typo", "SEDNA"));
        assertRejected(CHECK_VIOLATION, insertTrimSql("Lowercase", "sedan"));
    }

    @Test
    void everyDrivetrainIsAcceptedAndATypoIsRejected() throws SQLException {
        for (Drivetrain drivetrain : Drivetrain.values()) {
            String trim = "Drive-" + drivetrain;
            execute(insertTrimSql(trim, "SEDAN"));
            execute(insertSpecsSql(trim, drivetrain.name(), "CVT"));
        }
        execute(insertTrimSql("Drive-Typo", "SEDAN"));
        assertRejected(CHECK_VIOLATION, insertSpecsSql("Drive-Typo", "4WD", "CVT"));
    }

    @Test
    void everyTransmissionIsAcceptedAndATypoIsRejected() throws SQLException {
        for (Transmission transmission : Transmission.values()) {
            String trim = "Trans-" + transmission;
            execute(insertTrimSql(trim, "SEDAN"));
            execute(insertSpecsSql(trim, "FWD", transmission.name()));
        }
        execute(insertTrimSql("Trans-Typo", "SEDAN"));
        assertRejected(CHECK_VIOLATION, insertSpecsSql("Trans-Typo", "FWD", "AUTO"));
    }

    // ---- Item 5: model-year range that doesn't expire ----

    @Test
    void nextYearsModelIsAcceptedButNotTheYearAfter() throws SQLException {
        int currentYear = queryInt("SELECT EXTRACT(YEAR FROM CURRENT_DATE)::int"); // the server's year

        execute(insertCivicModelYearSql(currentYear + 1));
        assertRejected(CHECK_VIOLATION, insertCivicModelYearSql(currentYear + 2));
    }

    @Test
    void modelYearsBefore1990AreRejected() throws SQLException {
        execute(insertCivicModelYearSql(1990));
        assertRejected(CHECK_VIOLATION, insertCivicModelYearSql(1989));
    }

    // ---- SQL builders (values are fixed test constants, not user input) ----

    /** A new trim on the seeded 2024 Honda Civic. */
    private static String insertTrimSql(String trimName, String bodyStyle) {
        return """
                INSERT INTO trims (model_year_id, public_id, trim_name, body_style)
                SELECT my.id, 'test-%1$s', '%1$s', '%2$s'
                FROM model_years my
                JOIN models m ON my.model_id = m.id
                JOIN makes mk ON m.make_id = mk.id
                WHERE mk.name = 'Honda' AND m.name = 'Civic' AND my.year = 2024
                """.formatted(trimName, bodyStyle);
    }

    /** Specs for a trim created by {@link #insertTrimSql}. */
    private static String insertSpecsSql(String trimName, String drivetrain, String transmission) {
        return """
                INSERT INTO car_specs (trim_id, horsepower, mpg_city, mpg_highway, reliability_score,
                                       drivetrain, engine_cylinders, transmission, aftermarket_support,
                                       seating_capacity, cargo_capacity_lbs)
                SELECT t.id, 158, 32, 42, 88, '%s', 4, '%s', 72, 5, 500
                FROM trims t
                JOIN model_years my ON t.model_year_id = my.id
                JOIN models m ON my.model_id = m.id
                WHERE m.name = 'Civic' AND my.year = 2024 AND t.trim_name = '%s'
                """.formatted(drivetrain, transmission, trimName);
    }

    private static String insertCivicModelYearSql(int year) {
        return """
                INSERT INTO model_years (model_id, year)
                SELECT m.id, %d FROM models m JOIN makes mk ON m.make_id = mk.id
                WHERE mk.name = 'Honda' AND m.name = 'Civic'
                """.formatted(year);
    }

    // ---- Helpers ----

    /** Runs the statement and expects PostgreSQL to reject it with the given SQLSTATE. */
    private void assertRejected(String expectedSqlState, String sql) {
        SQLException e = assertThrows(SQLException.class, () -> {
            // A failed statement aborts the whole transaction; the savepoint lets the test continue.
            Savepoint savepoint = conn.setSavepoint();
            try {
                execute(sql);
            } finally {
                conn.rollback(savepoint);
            }
        }, "expected SQLSTATE " + expectedSqlState + " for: " + sql);
        assertEquals(expectedSqlState, e.getSQLState(), e.getMessage());
    }

    private void execute(String sql) throws SQLException {
        try (Statement stmt = conn.createStatement()) {
            int rows = stmt.executeUpdate(sql);
            assertEquals(1, rows, "expected exactly one row inserted by: " + sql);
        }
    }

    private int queryInt(String sql) throws SQLException {
        try (Statement stmt = conn.createStatement(); ResultSet rs = stmt.executeQuery(sql)) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private Map<String, Integer> rowCounts() throws SQLException {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String table : TABLES) {
            counts.put(table, queryInt("SELECT count(*)::int FROM " + table));
        }
        return counts;
    }
}
