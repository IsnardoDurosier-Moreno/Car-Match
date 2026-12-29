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
 * Migration V3 (assessment records) on a database at V2: it replaces the old assessment tables, and refuses (changing
 * nothing) when old assessment rows exist, since converting them would invent scope and research. Skipped without
 * PostgreSQL.
 */
class AssessmentRecordsUpgradeTest {

    private static final String NAME = "car_dealership_records_upgrade_test";

    private DataSource db;

    @BeforeEach
    void buildAtV2() throws Exception {
        String skipReason = TestDatabase.skipReason();
        assumeTrue(skipReason == null, () -> skipReason);
        db = TestDatabase.emptyDatabase(NAME);
        Flyway.configure().dataSource(db).locations(DatabaseMigrations.LOCATION).target("2").load().migrate();
    }

    @Test
    void withNoOldAssessmentsV3ReplacesTheTables() throws Exception {
        assertEquals(2, Flyway.configure().dataSource(db).locations(DatabaseMigrations.LOCATION).target("4").load()
                .migrate().migrationsExecuted, "V3 and V4 applied");

        assertEquals("4", value("SELECT max(version) FROM flyway_schema_history WHERE success"));
        assertEquals("f", value("SELECT to_regclass('public.assessment_sources') IS NOT NULL"));
        for (String table : new String[] {"assessments", "assessment_configurations", "research_areas", "findings",
                "sources", "finding_evidence", "confidence_factors", "assessment_events"}) {
            assertEquals("t", value("SELECT to_regclass('public." + table + "') IS NOT NULL"), table);
        }
        assertEquals("0", value("SELECT count(*) FROM information_schema.columns "
                + "WHERE table_name = 'assessments' AND column_name = 'configuration'"), "old free-text column gone");
    }

    @Test
    void oldAssessmentRowsStopV3AndNothingChanges() throws Exception {
        execute("""
                INSERT INTO assessments (dimension, configuration, summary, status, methodology_version, prepared_by)
                VALUES ('RELIABILITY', 'old record', 'old summary', 'PROPOSED', 'v0', 'test')""");

        RuntimeException e = assertThrows(RuntimeException.class, () -> new DatabaseMigrations(db).migrate());
        assertTrue(e.getMessage().contains("V3 refused: 1 old assessment row(s) exist"), e.getMessage());

        assertEquals("2", value("SELECT max(version) FROM flyway_schema_history WHERE success"), "still V2");
        assertEquals("old record", value("SELECT configuration FROM assessments"), "old row untouched");
        assertEquals("t", value("SELECT to_regclass('public.assessment_sources') IS NOT NULL"));
        assertEquals("f", value("SELECT to_regclass('public.research_areas') IS NOT NULL"));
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
