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

    private static final String FOREIGN_KEY_VIOLATION = "23503";
    private static final String RAISED = "P0001";               // RAISE EXCEPTION in a PL/pgSQL function

    private static final List<String> TABLES = List.of(
            "makes", "models", "model_years", "trims", "engines", "configurations", "car_specs", "pricing");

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

    // ---- Stage 3: stable public ids (on configurations since V2) ----

    @Test
    void duplicatePublicIdIsRejected() throws SQLException {
        // A new trim, but reusing the Civic Sport's public id "c001".
        execute(insertTrimSql("Another Trim", "SEDAN"));
        assertRejected(UNIQUE_VIOLATION, insertConfigurationSql("Another Trim", "c001", "NULL", "FWD", "CVT"));
    }

    @Test
    void publicIdIsRequired() throws SQLException {
        execute(insertTrimSql("No Id", "SEDAN"));
        assertRejected(NOT_NULL_VIOLATION, insertConfigurationSql("No Id", null, "NULL", "FWD", "CVT"));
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
        execute(insertTrimSql("Drive", "SEDAN"));
        for (Drivetrain drivetrain : Drivetrain.values()) {
            execute(insertConfigurationSql("Drive", "test-drive-" + drivetrain, "NULL", drivetrain.name(), "CVT"));
        }
        assertRejected(CHECK_VIOLATION, insertConfigurationSql("Drive", "test-drive-typo", "NULL", "4WD", "CVT"));
    }

    @Test
    void everyTransmissionIsAcceptedAndATypoIsRejected() throws SQLException {
        execute(insertTrimSql("Trans", "SEDAN"));
        for (Transmission transmission : Transmission.values()) {
            execute(insertConfigurationSql("Trans", "test-trans-" + transmission, "NULL", "FWD",
                    transmission.name()));
        }
        assertRejected(CHECK_VIOLATION, insertConfigurationSql("Trans", "test-trans-typo", "NULL", "FWD", "AUTO"));
    }

    // ---- V2: trims, engines, configurations ----

    @Test
    void oneTrimCanHaveSeveralPowertrainsButNotTheSameOneTwice() throws SQLException {
        execute(insertTrimSql("Multi", "SEDAN"));
        execute(insertConfigurationSql("Multi", "test-multi-cvt", "NULL", "FWD", "CVT"));
        execute(insertConfigurationSql("Multi", "test-multi-mt", "NULL", "FWD", "MANUAL"));

        // Two unknown engines with the same transmission and drivetrain can't be told apart (NULLS NOT DISTINCT).
        assertRejected(UNIQUE_VIOLATION, insertConfigurationSql("Multi", "test-multi-cvt-2", "NULL", "FWD", "CVT"));

        // A known engine makes it a different powertrain.
        execute("INSERT INTO engines (builder, engine_code) VALUES ('Honda', 'L15B7')");
        execute(insertConfigurationSql("Multi", "test-multi-l15", ENGINE_L15B7, "FWD", "CVT"));
        assertRejected(UNIQUE_VIOLATION, insertConfigurationSql("Multi", "test-multi-l15-2", ENGINE_L15B7, "FWD", "CVT"));
    }

    @Test
    void anEngineIsIdentifiedByBuilderAndCode() throws SQLException {
        execute("INSERT INTO engines (builder, engine_code) VALUES ('Honda', 'L15B7')");
        execute("INSERT INTO engines (builder, engine_code) VALUES ('Toyota', 'L15B7')");   // another builder's code

        assertRejected(UNIQUE_VIOLATION, "INSERT INTO engines (builder, engine_code) VALUES ('Honda', 'L15B7')");
        assertRejected(CHECK_VIOLATION, "INSERT INTO engines (builder, engine_code) VALUES ('Honda', '  ')");
        assertRejected(NOT_NULL_VIOLATION, "INSERT INTO engines (builder) VALUES ('Honda')");
    }

    @Test
    void specsAndPricingBelongToAConfiguration() {
        assertRejected(FOREIGN_KEY_VIOLATION, "INSERT INTO pricing (configuration_id, msrp, used_market_value) "
                + "VALUES (-1, 1, 1)");
        assertRejected(NOT_NULL_VIOLATION, "INSERT INTO pricing (msrp, used_market_value) VALUES (1, 1)");
    }

    @Test
    void theCatalogueKindIsSetOnceAndNeverChanged() {
        // The shared test database is a TEST catalogue (TestDatabase).
        assertRejected(UNIQUE_VIOLATION, "INSERT INTO catalogue_info (kind) VALUES ('TEST')");
        assertRejected(RAISED, "UPDATE catalogue_info SET kind = 'REAL'");
        assertRejected(RAISED, "DELETE FROM catalogue_info");
        assertRejectedStatement(RAISED, "TRUNCATE catalogue_info");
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
                SELECT my.id, '%1$s', '%2$s'
                FROM model_years my
                JOIN models m ON my.model_id = m.id
                JOIN makes mk ON m.make_id = mk.id
                WHERE mk.name = 'Honda' AND m.name = 'Civic' AND my.year = 2024
                """.formatted(trimName, bodyStyle);
    }

    private static final String ENGINE_L15B7 =
            "(SELECT id FROM engines WHERE builder = 'Honda' AND engine_code = 'L15B7')";

    /** A configuration of a trim created by {@link #insertTrimSql}; a null public id leaves the column out. */
    private static String insertConfigurationSql(String trimName, String publicId, String engineIdSql,
                                                 String drivetrain, String transmission) {
        return """
                INSERT INTO configurations (trim_id, %s engine_id, drivetrain, transmission)
                SELECT t.id, %s %s, '%s', '%s'
                FROM trims t
                JOIN model_years my ON t.model_year_id = my.id
                JOIN models m ON my.model_id = m.id
                WHERE m.name = 'Civic' AND my.year = 2024 AND t.trim_name = '%s'
                """.formatted(publicId == null ? "" : "public_id,", publicId == null ? "" : "'" + publicId + "',",
                engineIdSql, drivetrain, transmission, trimName);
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

    /** Like {@link #assertRejected}, for a statement that changes no rows when it succeeds (TRUNCATE). */
    private void assertRejectedStatement(String expectedSqlState, String sql) {
        SQLException e = assertThrows(SQLException.class, () -> {
            Savepoint savepoint = conn.setSavepoint();
            try (Statement stmt = conn.createStatement()) {
                stmt.execute(sql);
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
