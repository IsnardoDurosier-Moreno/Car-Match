package com.dealership.etl;

import com.dealership.repository.TestDatabase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.List;

import static com.dealership.etl.EtlTestData.CIVIC;
import static com.dealership.etl.EtlTestData.CIVIC_HATCH;
import static com.dealership.etl.EtlTestData.cars;
import static com.dealership.etl.EtlTestData.execute;
import static com.dealership.etl.EtlTestData.query;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Assessment records (CURATION.md) and publishing them. All scores here are made-up test values. */
class AssessmentPublisherTest {

    private DataSource db;
    private AssessmentPublisher publisher;

    @BeforeEach
    void setUp() throws Exception {
        db = EtlTestData.freshDatabase();
        new CatalogueLoader(db).load(cars(CIVIC, CIVIC_HATCH));
        publisher = new AssessmentPublisher(db);
    }

    /** Inserts an assessment covering the given configurations and returns its id. */
    private int assessment(String dimension, String status, Integer finalScore, String... publicIds) throws Exception {
        String reviewed = "APPROVED".equals(status) ? "'2026-12-27'" : "NULL";
        String confidence = finalScore == null ? "NULL" : "'MEDIUM'";
        int id = Integer.parseInt(query(db, "INSERT INTO assessments (dimension, configuration, proposed_score, "
                + "final_score, confidence, summary, status, methodology_version, prepared_by, reviewed_at) VALUES ('"
                + dimension + "', 'test configuration', 70, " + finalScore + ", " + confidence + ", 'test summary', '"
                + status + "', 'test-v0', 'test', " + reviewed + ") RETURNING id"));
        for (String publicId : publicIds) {
            execute(db, "INSERT INTO assessment_configurations SELECT " + id + ", id FROM configurations "
                    + "WHERE public_id = '" + publicId + "'");
        }
        return id;
    }

    private String scores() throws Exception {
        return query(db, "SELECT string_agg(c.public_id || '=' || coalesce(cs.reliability_score::text, 'null') || '/'"
                + " || coalesce(cs.aftermarket_support::text, 'null'), '; ' ORDER BY c.public_id) "
                + "FROM configurations c JOIN car_specs cs ON cs.configuration_id = c.id");
    }

    // --- Rules the database enforces ---

    @Test
    void databaseRefusesAnApprovalWithoutADecision() {
        SQLException e = assertThrows(SQLException.class, () -> execute(db, "INSERT INTO assessments (dimension, "
                + "configuration, summary, status, methodology_version, prepared_by) "
                + "VALUES ('RELIABILITY', 'x', 'x', 'APPROVED', 'v0', 'test')"));
        assertEquals("23514", e.getSQLState());   // check_violation
    }

    @Test
    void databaseRefusesScoresOutsideOneToHundred() {
        SQLException zero = assertThrows(SQLException.class,
                () -> execute(db, "UPDATE car_specs SET reliability_score = 0"));
        assertEquals("23514", zero.getSQLState());
        assertThrows(SQLException.class, () -> assessment("RELIABILITY", "PROPOSED", 101, "t-civic-sport-2024"));
    }

    @Test
    void databaseRefusesAnUnknownEvidenceKind() throws Exception {
        int id = assessment("RELIABILITY", "PROPOSED", null, "t-civic-sport-2024");
        SQLException e = assertThrows(SQLException.class, () -> execute(db, "INSERT INTO assessment_sources "
                + "(assessment_id, url, source_kind, evidence_kind, accessed_on, finding) VALUES (" + id
                + ", 'https://example.org', 'FORUM', 'RUMOUR', '2026-12-27', 'x')"));
        assertEquals("23514", e.getSQLState());
    }

    // --- Publishing ---

    @Test
    void publishingCopiesTheFinalScoreToEveryCoveredConfiguration() throws Exception {
        int id = assessment("RELIABILITY", "APPROVED", 82, "t-civic-sport-2024", "t-civic-hatch-2024");

        AssessmentPublisher.Published p = publisher.publish(id);

        assertEquals(2, p.configurationsUpdated());
        assertEquals("t-civic-hatch-2024=82/null; t-civic-sport-2024=82/null", scores());
    }

    @Test
    void aProposedScoreIsNeverPublished() throws Exception {
        int id = assessment("RELIABILITY", "PROPOSED", null, "t-civic-sport-2024");

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> publisher.publish(id));
        assertTrue(e.getMessage().contains("is PROPOSED; only an APPROVED assessment can be published"));
        assertEquals("t-civic-hatch-2024=null/null; t-civic-sport-2024=null/null", scores());
    }

    @Test
    void anAssessmentWithoutConfigurationsIsRefused() throws Exception {
        int id = assessment("AFTERMARKET", "APPROVED", 75);

        assertThrows(IllegalStateException.class, () -> publisher.publish(id));
    }

    @Test
    void aNewApprovalSupersedesTheOldOneItFullyCovers() throws Exception {
        int old = assessment("AFTERMARKET", "APPROVED", 60, "t-civic-sport-2024");
        publisher.publish(old);
        int replacement = assessment("AFTERMARKET", "APPROVED", 72, "t-civic-sport-2024", "t-civic-hatch-2024");

        assertEquals(List.of(old), publisher.publish(replacement).superseded());
        assertEquals("SUPERSEDED", query(db, "SELECT status FROM assessments WHERE id = " + old));
        assertEquals("t-civic-hatch-2024=null/72; t-civic-sport-2024=null/72", scores());
    }

    @Test
    void aPartialOverlapIsRefusedAndNothingChanges() throws Exception {
        int wide = assessment("RELIABILITY", "APPROVED", 80, "t-civic-sport-2024", "t-civic-hatch-2024");
        publisher.publish(wide);
        int narrow = assessment("RELIABILITY", "APPROVED", 65, "t-civic-sport-2024");

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> publisher.publish(narrow));
        assertTrue(e.getMessage().contains("also covers configurations [t-civic-hatch-2024]"), e.getMessage());
        assertEquals("APPROVED", query(db, "SELECT status FROM assessments WHERE id = " + wide));
        assertEquals("t-civic-hatch-2024=80/null; t-civic-sport-2024=80/null", scores());
    }

    @Test
    void dimensionsAreIndependent() throws Exception {
        publisher.publish(assessment("RELIABILITY", "APPROVED", 90, "t-civic-sport-2024"));
        AssessmentPublisher.Published p = publisher.publish(assessment("AFTERMARKET", "APPROVED", 55, "t-civic-sport-2024"));

        assertEquals(List.of(), p.superseded());
        assertEquals("t-civic-hatch-2024=null/null; t-civic-sport-2024=90/55", scores());
    }

    // --- Catalogue kind ---

    @Test
    void publishingIsRefusedOnTheDemoFixtures() throws Exception {
        DataSource demo = TestDatabase.migratedDatabase("car_dealership_publish_demo_test");
        execute(demo, "INSERT INTO catalogue_info (kind) VALUES ('DEMO')");   // as recreate-demo would

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> new AssessmentPublisher(demo).publish(1));
        assertEquals("Refused publishing an assessment: this is a DEMO catalogue; allowed only in REAL or TEST",
                e.getMessage());
    }
}
