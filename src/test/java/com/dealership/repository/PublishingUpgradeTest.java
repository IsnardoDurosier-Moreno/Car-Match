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
 * Migration V4 (validating and publishing) on a database at V3 that holds the 44 fixture cars with their made-up
 * scores: the demo keeps every score, and V4 refuses, changing nothing, where carrying data over isn't safe.
 * Skipped without PostgreSQL.
 */
class PublishingUpgradeTest {

    private static final String NAME = "car_dealership_publishing_upgrade_test";

    /** Every configuration's two scores and their (new) assessment ids, as one line. */
    private static final String SCORES = "SELECT count(*) || ' cars, ' || sum(coalesce(reliability_score, 0)) || '/' "
            + "|| sum(coalesce(aftermarket_support, 0)) FROM car_specs";

    private DataSource db;

    @BeforeEach
    void buildAtV3WithTheFixtures() throws Exception {
        String skipReason = TestDatabase.skipReason();
        assumeTrue(skipReason == null, () -> skipReason);
        db = TestDatabase.emptyDatabase(NAME);
        Flyway.configure().dataSource(db).locations(DatabaseMigrations.LOCATION).target("1").load().migrate();
        try (Connection c = db.getConnection()) {
            CatalogueUpgradeTest.loadV1Fixtures(c);
        }
        Flyway.configure().dataSource(db).locations(DatabaseMigrations.LOCATION).target("3").load().migrate();
    }

    @Test
    void theDemoKeepsItsFixtureScores() throws Exception {
        execute("INSERT INTO catalogue_info (kind) VALUES ('DEMO')");
        String before = value(SCORES);

        assertEquals(1, migrateToV4(), "V4 applied");

        assertEquals(before, value(SCORES));
        assertTrue(before.startsWith("44 cars"), before);
        assertEquals("0", value("SELECT count(*) FROM car_specs "
                + "WHERE reliability_assessment_id IS NOT NULL OR aftermarket_assessment_id IS NOT NULL"));
        assertEquals("0", value("SELECT count(*) FROM published_score_problems()"), "fixture scores are expected");
    }

    @Test
    void scoresInTheRealCatalogueStopV4AndNothingChanges() throws Exception {
        execute("INSERT INTO catalogue_info (kind) VALUES ('REAL')");   // as if published by the V3 publisher

        RuntimeException e = assertThrows(RuntimeException.class, () -> migrateToV4());
        assertTrue(e.getMessage().contains("V4 refused: 44 real catalogue configuration(s) have scores without an "
                + "assessment id"), e.getMessage());
        assertEquals("3", value("SELECT max(version) FROM flyway_schema_history WHERE success"), "still V3");
        assertEquals("f", value("SELECT EXISTS (SELECT 1 FROM information_schema.columns "
                + "WHERE table_name = 'car_specs' AND column_name = 'reliability_assessment_id')"));
    }

    @Test
    void aConfidenceLabelWithoutReasoningStopsV4() throws Exception {
        execute("INSERT INTO catalogue_info (kind) VALUES ('TEST')");
        execute("""
                BEGIN;
                SELECT assessment_act_as('RESEARCHER', 'test researcher');
                INSERT INTO assessments (dimension, title, year_from, year_to, engine_scope, transmission_scope,
                                         drivetrain_scope, confidence, summary, methodology_version)
                VALUES ('RELIABILITY', 'test', 2024, 2024, 'UNKNOWN', 'UNKNOWN', 'UNKNOWN', 'HIGH', 'test', 'v0');
                COMMIT;""");

        RuntimeException e = assertThrows(RuntimeException.class, () -> migrateToV4());
        assertTrue(e.getMessage().contains("V4 refused: 1 assessment(s) have a confidence label without written "
                + "reasoning"), e.getMessage());
        assertEquals("3", value("SELECT max(version) FROM flyway_schema_history WHERE success"), "still V3");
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

    /** Applies V4 and nothing later; returns how many migrations ran. */
    private int migrateToV4() {
        return Flyway.configure().dataSource(db).locations(DatabaseMigrations.LOCATION).target("4").load().migrate()
                .migrationsExecuted;
    }
}
