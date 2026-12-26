package com.dealership.repository;

import com.dealership.model.BodyStyle;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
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
 * Checks the constraints in schema.sql against a real PostgreSQL server.
 * <p>
 * Connection settings come from the same environment variables as the app
 * (DB_URL, DB_USER, DB_PASSWORD, with the same defaults). The test never touches the database
 * named in DB_URL: it drops and recreates its own database, {@value #TEST_DB}, on every run.
 * If no server is reachable, every test is <b>skipped</b> (not failed), so the build still works
 * on a machine without PostgreSQL.
 * <p>
 * Each test runs in a transaction that is rolled back afterwards, so tests can't affect each other.
 * Rejections are checked by PostgreSQL error code (SQLSTATE), not by message text.
 */
class SchemaTest {

    private static final String TEST_DB = "car_dealership_test";
    private static final String UNIQUE_VIOLATION = "23505";
    private static final String CHECK_VIOLATION = "23514";

    private static final List<String> SCRIPTS = List.of(
            "src/main/resources/db/schema.sql",
            "src/main/resources/db/seed_makes.sql",
            "src/main/resources/db/seed_cars.sql");

    private static final List<String> TABLES = List.of(
            "makes", "models", "model_years", "trims", "car_specs", "pricing");

    private static String testDbUrl;
    private static String user;
    private static String password;
    private static String skipReason;

    private Connection conn;

    @BeforeAll
    static void createTestDatabase() throws Exception {
        String appUrl = env("DB_URL", "jdbc:postgresql://localhost:5432/car_dealership");
        user = env("DB_USER", "postgres");
        password = env("DB_PASSWORD", "postgres");

        // Same server, different database: swap the last path segment of the JDBC URL.
        String serverUrl = appUrl.replaceAll("/[^/?]*(\\?.*)?$", "/");
        testDbUrl = serverUrl + TEST_DB;

        try (Connection admin = DriverManager.getConnection(serverUrl + "postgres", user, password);
             Statement stmt = admin.createStatement()) {
            stmt.execute("DROP DATABASE IF EXISTS " + TEST_DB + " WITH (FORCE)");
            stmt.execute("CREATE DATABASE " + TEST_DB);
        } catch (SQLException e) {
            skipReason = "No PostgreSQL available at " + serverUrl + " (" + e.getMessage() + ")";
            return;
        }

        try (Connection c = DriverManager.getConnection(testDbUrl, user, password)) {
            runScripts(c);
        }
    }

    @BeforeEach
    void openTransaction() throws SQLException {
        assumeTrue(skipReason == null, () -> skipReason);
        conn = DriverManager.getConnection(testDbUrl, user, password);
        conn.setAutoCommit(false);
    }

    @AfterEach
    void rollBack() throws SQLException {
        if (conn != null) {
            conn.rollback();
            conn.close();
        }
    }

    // ---- Items 2 and 3: rerunnable schema and seeds, unique trims ----

    @Test
    void runningSchemaAndSeedsAgainChangesNothing() throws Exception {
        Map<String, Integer> before = rowCounts();
        assertTrue(before.get("trims") > 0, "seed data should have loaded");

        assertDoesNotThrow(() -> runScripts(conn));

        assertEquals(before, rowCounts());
    }

    @Test
    void duplicateTrimIsRejected() {
        // The seed data already has a 2024 Honda Civic "Sport".
        assertRejected(UNIQUE_VIOLATION, insertTrimSql("Sport", "SEDAN"));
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
                INSERT INTO trims (model_year_id, trim_name, body_style)
                SELECT my.id, '%s', '%s'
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

    /** Sends each file to PostgreSQL whole; the driver handles multiple statements and comments. */
    private static void runScripts(Connection c) throws SQLException, IOException {
        try (Statement stmt = c.createStatement()) {
            for (String script : SCRIPTS) {
                stmt.execute(Files.readString(Path.of(script), StandardCharsets.UTF_8));
            }
        }
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }
}
