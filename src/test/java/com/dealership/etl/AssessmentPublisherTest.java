package com.dealership.etl;

import com.dealership.repository.TestDatabase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.List;

import static com.dealership.etl.AssessmentFixtures.approved;
import static com.dealership.etl.AssessmentFixtures.draft;
import static com.dealership.etl.AssessmentFixtures.submit;
import static com.dealership.etl.EtlTestData.CIVIC;
import static com.dealership.etl.EtlTestData.CIVIC_HATCH;
import static com.dealership.etl.EtlTestData.cars;
import static com.dealership.etl.EtlTestData.execute;
import static com.dealership.etl.EtlTestData.query;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Publishing approved assessments. The record rules themselves are in AssessmentRecordsTest. All scores here are
 * made-up test values.
 */
class AssessmentPublisherTest {

    private static final String OWNER = "test owner";

    private DataSource db;
    private AssessmentPublisher publisher;

    @BeforeEach
    void setUp() throws Exception {
        db = EtlTestData.freshDatabase();
        new CatalogueLoader(db).load(cars(CIVIC, CIVIC_HATCH));
        publisher = new AssessmentPublisher(db);
    }

    private String scores() throws Exception {
        return query(db, "SELECT string_agg(c.public_id || '=' || coalesce(cs.reliability_score::text, 'null') || '/'"
                + " || coalesce(cs.aftermarket_support::text, 'null'), '; ' ORDER BY c.public_id) "
                + "FROM configurations c JOIN car_specs cs ON cs.configuration_id = c.id");
    }

    @Test
    void databaseRefusesScoresOutsideOneToHundred() {
        SQLException zero = assertThrows(SQLException.class,
                () -> execute(db, "UPDATE car_specs SET reliability_score = 0"));
        assertEquals("23514", zero.getSQLState());   // check_violation
    }

    @Test
    void publishingCopiesTheFinalScoreToEveryCoveredConfiguration() throws Exception {
        int id = approved(db, "RELIABILITY", 82, "t-civic-sport-2024", "t-civic-hatch-2024");

        AssessmentPublisher.Published p = publisher.publish(id, OWNER);

        assertEquals(2, p.configurationsUpdated());
        assertEquals("t-civic-hatch-2024=82/null; t-civic-sport-2024=82/null", scores());
    }

    @Test
    void aProposedScoreIsNeverPublished() throws Exception {
        int id = draft(db, "RELIABILITY", "t-civic-sport-2024");
        submit(db, id);

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> publisher.publish(id, OWNER));
        assertTrue(e.getMessage().contains("is PROPOSED; only an APPROVED assessment can be published"));
        assertEquals("t-civic-hatch-2024=null/null; t-civic-sport-2024=null/null", scores());
    }

    @Test
    void anAssessmentWithoutConfigurationsIsRefused() throws Exception {
        int id = approved(db, "AFTERMARKET", 75);

        assertThrows(IllegalStateException.class, () -> publisher.publish(id, OWNER));
    }

    @Test
    void aNewApprovalSupersedesTheOldOneItFullyCoversAndRecordsWhoDidIt() throws Exception {
        int old = approved(db, "AFTERMARKET", 60, "t-civic-sport-2024");
        publisher.publish(old, OWNER);
        int replacement = approved(db, "AFTERMARKET", 72, "t-civic-sport-2024", "t-civic-hatch-2024");

        assertEquals(List.of(old), publisher.publish(replacement, OWNER).superseded());
        assertEquals("SUPERSEDED", query(db, "SELECT status FROM assessments WHERE id = " + old));
        assertEquals("t-civic-hatch-2024=null/72; t-civic-sport-2024=null/72", scores());
        assertEquals("APPROVED>SUPERSEDED OWNER test owner: superseded by assessment " + replacement,
                query(db, "SELECT from_status || '>' || to_status || ' ' || actor_role || ' ' || actor_name || ': ' "
                        + "|| note FROM assessment_events WHERE assessment_id = " + old + " ORDER BY id DESC LIMIT 1"));
        // The superseded record keeps its score and content.
        assertEquals("60", query(db, "SELECT final_score FROM assessments WHERE id = " + old));
    }

    @Test
    void aPartialOverlapIsRefusedAndNothingChanges() throws Exception {
        int wide = approved(db, "RELIABILITY", 80, "t-civic-sport-2024", "t-civic-hatch-2024");
        publisher.publish(wide, OWNER);
        int narrow = approved(db, "RELIABILITY", 65, "t-civic-sport-2024");

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> publisher.publish(narrow, OWNER));
        assertTrue(e.getMessage().contains("also covers configurations [t-civic-hatch-2024]"), e.getMessage());
        assertEquals("APPROVED", query(db, "SELECT status FROM assessments WHERE id = " + wide));
        assertEquals("t-civic-hatch-2024=80/null; t-civic-sport-2024=80/null", scores());
    }

    @Test
    void dimensionsAreIndependent() throws Exception {
        publisher.publish(approved(db, "RELIABILITY", 90, "t-civic-sport-2024"), OWNER);
        AssessmentPublisher.Published p =
                publisher.publish(approved(db, "AFTERMARKET", 55, "t-civic-sport-2024"), OWNER);

        assertEquals(List.of(), p.superseded());
        assertEquals("t-civic-hatch-2024=null/null; t-civic-sport-2024=90/55", scores());
    }

    @Test
    void publishingIsRefusedOnTheDemoFixtures() throws Exception {
        DataSource demo = TestDatabase.migratedDatabase("car_dealership_publish_demo_test");
        execute(demo, "INSERT INTO catalogue_info (kind) VALUES ('DEMO')");   // as recreate-demo would

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> new AssessmentPublisher(demo).publish(1, OWNER));
        assertEquals("Refused publishing an assessment: this is a DEMO catalogue; allowed only in REAL or TEST",
                e.getMessage());
    }
}
