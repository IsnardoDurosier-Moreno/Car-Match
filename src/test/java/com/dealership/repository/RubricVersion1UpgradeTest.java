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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Migration V6 (rubric version 1) on a database at V5 that holds the 44 fixture cars with their made-up scores: the
 * demo keeps every score exactly (now NUMERIC), and V6 refuses, changing nothing, when an assessment recorded under
 * the old draft rubric exists. Skipped without PostgreSQL.
 */
class RubricVersion1UpgradeTest {

    private static final String NAME = "car_dealership_rubric_upgrade_test";

    /** Every configuration's two scores, each as written, in one line. */
    private static final String SCORES = "SELECT count(*) || ' cars: ' || string_agg(coalesce(reliability_score::text, "
            + "'-') || '/' || coalesce(aftermarket_support::text, '-'), ' ' ORDER BY configuration_id) FROM car_specs";

    private DataSource db;

    @BeforeEach
    void buildAtV5WithTheFixtures() throws Exception {
        String skipReason = TestDatabase.skipReason();
        assumeTrue(skipReason == null, () -> skipReason);
        db = TestDatabase.emptyDatabase(NAME);
        Flyway.configure().dataSource(db).locations(DatabaseMigrations.LOCATION).target("1").load().migrate();
        try (Connection c = db.getConnection()) {
            CatalogueUpgradeTest.loadV1Fixtures(c);
        }
        Flyway.configure().dataSource(db).locations(DatabaseMigrations.LOCATION).target("5").load().migrate();
    }

    @Test
    void theDemoKeepsItsFixtureScoresExactly() throws Exception {
        execute("INSERT INTO catalogue_info (kind) VALUES ('DEMO')");
        String before = value(SCORES);

        assertEquals(1, migrateToV6(), "V6 applied");

        assertEquals(before, value(SCORES), "88 is still 88, not 88.0");
        assertTrue(before.startsWith("44 cars: "), before);
        assertEquals("numeric numeric", value("SELECT string_agg(data_type, ' ' ORDER BY column_name DESC) "
                + "FROM information_schema.columns WHERE table_name = 'car_specs' "
                + "AND column_name IN ('reliability_score', 'aftermarket_support')"));
        assertEquals("0", value("SELECT count(*) FROM published_score_problems()"), "fixture scores are expected");
    }

    @Test
    void anAssessmentUnderTheOldDraftRubricStopsV6AndNothingChanges() throws Exception {
        execute("INSERT INTO catalogue_info (kind) VALUES ('TEST')");
        execute("""
                BEGIN;
                SELECT assessment_act_as('RESEARCHER', 'test researcher');
                INSERT INTO assessments (dimension, title, year_from, year_to, engine_scope, transmission_scope,
                                         drivetrain_scope, summary, methodology_version)
                VALUES ('RELIABILITY', 'test', 2016, 2021, 'UNKNOWN', 'UNKNOWN', 'UNKNOWN', 'test', 'v0');
                COMMIT;""");

        RuntimeException e = assertThrows(RuntimeException.class, () -> migrateToV6());
        assertTrue(e.getMessage().contains("V6 refused: 1 assessment(s) follow the old draft rubric and can't be "
                + "converted without inventing area scores"), e.getMessage());
        assertEquals("5", value("SELECT max(version) FROM flyway_schema_history WHERE success"), "still V5");
        assertEquals("integer", value("SELECT data_type FROM information_schema.columns "
                + "WHERE table_name = 'car_specs' AND column_name = 'reliability_score'"));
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

    /** Applies V6 and nothing later; returns how many migrations ran. */
    private int migrateToV6() {
        return Flyway.configure().dataSource(db).locations(DatabaseMigrations.LOCATION).target("6").load().migrate()
                .migrationsExecuted;
    }
}
