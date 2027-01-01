package com.dealership.etl;

import com.dealership.repository.TestDatabase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;

import static com.dealership.etl.AssessmentFixtures.OWNER;
import static com.dealership.etl.AssessmentFixtures.RESEARCHER;
import static com.dealership.etl.AssessmentFixtures.approve;
import static com.dealership.etl.AssessmentFixtures.approved;
import static com.dealership.etl.AssessmentFixtures.draft;
import static com.dealership.etl.AssessmentFixtures.givePowertrainCodes;
import static com.dealership.etl.AssessmentFixtures.submit;
import static com.dealership.etl.AssessmentFixtures.transaction;
import static com.dealership.etl.EtlTestData.CIVIC;
import static com.dealership.etl.EtlTestData.CIVIC_HATCH;
import static com.dealership.etl.EtlTestData.cars;
import static com.dealership.etl.EtlTestData.execute;
import static com.dealership.etl.EtlTestData.query;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Publishing, superseding and withdrawing (V4 SQL functions, through AssessmentPublisher), the rule that a published
 * score always matches its approved assessment, and the consistency check. Made-up scores only.
 */
class AssessmentPublisherTest {

    private static final String OWNER_NAME = "test owner";
    private static final String SPORT = "t-civic-sport-2024";
    private static final String HATCH = "t-civic-hatch-2024";

    private DataSource db;
    private AssessmentPublisher publisher;

    @BeforeEach
    void setUp() throws Exception {
        db = EtlTestData.freshDatabase();
        new CatalogueLoader(db).load(cars(CIVIC, CIVIC_HATCH));
        givePowertrainCodes(db);
        publisher = new AssessmentPublisher(db);
    }

    /** Each configuration's reliability/aftermarket score and the assessment it came from. */
    private String scores() throws Exception {
        return query(db, "SELECT string_agg(c.public_id || '=' || coalesce(cs.reliability_score::text, 'null') || '#'"
                + " || coalesce(cs.reliability_assessment_id::text, '-') || '/'"
                + " || coalesce(cs.aftermarket_support::text, 'null') || '#'"
                + " || coalesce(cs.aftermarket_assessment_id::text, '-'), '; ' ORDER BY c.public_id) "
                + "FROM configurations c JOIN car_specs cs ON cs.configuration_id = c.id");
    }

    private SQLException refused(String expected, String... statements) {
        SQLException e = assertThrows(SQLException.class, () -> transaction(db, statements));
        assertTrue(e.getMessage().contains(expected), () -> "expected '" + expected + "' in: " + e.getMessage());
        return e;
    }

    // --- Publishing ---

    @Test
    void publishingCopiesTheScoreAndItsAssessmentToEveryCoveredConfiguration() throws Exception {
        int id = approved(db, "RELIABILITY", 82, SPORT, HATCH);

        AssessmentPublisher.Published p = publisher.publish(id, OWNER_NAME);

        assertEquals(new AssessmentPublisher.Published(id, "RELIABILITY", BigDecimal.valueOf(82), 2, List.of()), p);
        assertEquals(HATCH + "=82#" + id + "/null#-; " + SPORT + "=82#" + id + "/null#-", scores());
        assertEquals(List.of(), publisher.checkPublishedScores());
    }

    @Test
    void aCalculatedScoreIsPublishedWithItsDecimals() throws Exception {
        int id = draft(db, "RELIABILITY", 90, SPORT);   // the owner's example: one area at 25, six at 90
        transaction(db, "UPDATE research_areas SET proposed_score = 25 WHERE assessment_id = " + id
                + " AND area = 'ENGINE'", "UPDATE assessments SET confidence = 'MEDIUM', band = 60 WHERE id = " + id);
        submit(db, id);
        approve(db, id);

        assertEquals(new BigDecimal("65.625"), publisher.publish(id, OWNER_NAME).finalScore());
        assertEquals(HATCH + "=null#-/null#-; " + SPORT + "=65.625#" + id + "/null#-", scores());
        assertEquals(List.of(), publisher.checkPublishedScores());
    }

    @Test
    void onlyAnApprovedAssessmentIsPublished() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT);
        submit(db, id);

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> publisher.publish(id, OWNER_NAME));
        assertEquals("Assessment " + id + " is PROPOSED; only an APPROVED assessment can be published", e.getMessage());
        assertEquals(HATCH + "=null#-/null#-; " + SPORT + "=null#-/null#-", scores());
    }

    @Test
    void onlyTheOwnerPublishes() throws Exception {
        int id = approved(db, "RELIABILITY", 82, SPORT);

        refused("Only the OWNER publishes an assessment (actor is RESEARCHER)", RESEARCHER,
                "SELECT * FROM publish_assessment(" + id + ")");
        refused("No actor for this change", "SELECT * FROM publish_assessment(" + id + ")");
    }

    @Test
    void publishingRechecksTheAssessmentAgainstTheCatalogue() throws Exception {
        int id = approved(db, "RELIABILITY", 82, SPORT);
        execute(db, "UPDATE configurations SET engine_id = NULL WHERE public_id = '" + SPORT + "'");   // corrected

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> publisher.publish(id, OWNER_NAME));
        assertTrue(e.getMessage().contains("configuration " + SPORT + " has an unknown engine, not the specified "
                + "engine"), e.getMessage());
        assertEquals(List.of("configuration " + SPORT + " has an unknown engine, not the specified engine"),
                publisher.problems(id));
    }

    @Test
    void aReplacementSupersedesTheOriginalWhoseRecordStaysAccessible() throws Exception {
        int original = draft(db, "AFTERMARKET", 60, SPORT);
        transaction(db, "UPDATE research_areas SET summary = 'original research' WHERE assessment_id = " + original);
        submit(db, original);
        approve(db, original);
        publisher.publish(original, OWNER_NAME);
        String originalEvents = query(db, "SELECT count(*) FROM assessment_events WHERE assessment_id = " + original);
        int replacement = approved(db, "AFTERMARKET", 72, SPORT, HATCH);

        assertEquals(List.of(original), publisher.publish(replacement, OWNER_NAME).superseded());

        assertEquals(HATCH + "=null#-/72#" + replacement + "; " + SPORT + "=null#-/72#" + replacement, scores());
        assertEquals("SUPERSEDED 60", query(db, "SELECT status || ' ' || final_score FROM assessments WHERE id = "
                + original));
        assertEquals("8 original research", query(db, "SELECT count(*) || ' ' || min(summary) FROM research_areas "
                + "WHERE assessment_id = " + original), "the original's research is kept");
        assertEquals("6", query(db, "SELECT count(*) FROM confidence_factors WHERE assessment_id = " + original));
        assertEquals(String.valueOf(Integer.parseInt(originalEvents) + 1),
                query(db, "SELECT count(*) FROM assessment_events WHERE assessment_id = " + original));
        assertEquals("APPROVED>SUPERSEDED OWNER test owner: superseded by assessment " + replacement,
                query(db, "SELECT from_status || '>' || to_status || ' ' || actor_role || ' ' || actor_name || ': ' "
                        + "|| note FROM assessment_events WHERE assessment_id = " + original
                        + " ORDER BY id DESC LIMIT 1"));
        assertEquals(List.of(), publisher.checkPublishedScores());
    }

    @Test
    void aPartialOverlapIsRefusedAndNothingChanges() throws Exception {
        int wide = approved(db, "RELIABILITY", 80, SPORT, HATCH);
        publisher.publish(wide, OWNER_NAME);
        int narrow = approved(db, "RELIABILITY", 65, SPORT);

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> publisher.publish(narrow, OWNER_NAME));
        assertEquals("Approved assessment " + wide + " also covers configurations [" + HATCH + "] that assessment "
                + narrow + " does not; replace or split it explicitly", e.getMessage());
        assertEquals("APPROVED", query(db, "SELECT status FROM assessments WHERE id = " + wide));
        assertEquals(HATCH + "=80#" + wide + "/null#-; " + SPORT + "=80#" + wide + "/null#-", scores());
    }

    @Test
    void dimensionsAreIndependent() throws Exception {
        int reliability = approved(db, "RELIABILITY", 90, SPORT);
        publisher.publish(reliability, OWNER_NAME);
        int aftermarket = approved(db, "AFTERMARKET", 55, SPORT);

        assertEquals(List.of(), publisher.publish(aftermarket, OWNER_NAME).superseded());
        assertEquals(HATCH + "=null#-/null#-; " + SPORT + "=90#" + reliability + "/55#" + aftermarket, scores());
    }

    // --- Withdrawing ---

    @Test
    void withdrawingClearsTheScoresAndKeepsTheRecord() throws Exception {
        int id = approved(db, "RELIABILITY", 82, SPORT, HATCH);
        publisher.publish(id, OWNER_NAME);

        assertEquals(2, publisher.withdraw(id, OWNER_NAME, "test: new evidence"));

        assertEquals(HATCH + "=null#-/null#-; " + SPORT + "=null#-/null#-", scores());
        assertEquals("WITHDRAWN 82", query(db, "SELECT status || ' ' || final_score FROM assessments WHERE id = " + id));
        assertEquals("APPROVED>WITHDRAWN test: new evidence", query(db, "SELECT from_status || '>' || to_status "
                + "|| ' ' || note FROM assessment_events WHERE assessment_id = " + id + " ORDER BY id DESC LIMIT 1"));
    }

    @Test
    void withdrawingNeedsTheOwnerAReasonAndAnApprovedAssessment() throws Exception {
        int id = approved(db, "RELIABILITY", 82, SPORT);
        publisher.publish(id, OWNER_NAME);
        int proposed = draft(db, "RELIABILITY", HATCH);
        submit(db, proposed);

        assertAll(
                () -> assertEquals("Withdrawing assessment " + id + " needs a written reason",
                        assertThrows(IllegalStateException.class, () -> publisher.withdraw(id, OWNER_NAME, " "))
                                .getMessage()),
                () -> refused("Only the OWNER withdraws an assessment", RESEARCHER,
                        "SELECT withdraw_assessment(" + id + ", 'reason')"),
                () -> assertEquals("Assessment " + proposed + " is PROPOSED; only an APPROVED assessment can be "
                        + "withdrawn", assertThrows(IllegalStateException.class,
                        () -> publisher.withdraw(proposed, OWNER_NAME, "reason")).getMessage()));
        assertEquals("82", query(db, "SELECT reliability_score FROM car_specs cs JOIN configurations c "
                + "ON c.id = cs.configuration_id WHERE c.public_id = '" + SPORT + "'"));
    }

    @Test
    void aPublishedAssessmentCantBeRetiredBehindItsScoresBack() throws Exception {
        int id = approved(db, "RELIABILITY", 82, SPORT);
        publisher.publish(id, OWNER_NAME);

        refused("its score is still published", OWNER, "UPDATE assessments SET status = 'WITHDRAWN' WHERE id = " + id);
        refused("its score is still published", OWNER, "UPDATE assessments SET status = 'SUPERSEDED' WHERE id = " + id);
        int unpublished = approved(db, "RELIABILITY", 70, HATCH);
        transaction(db, OWNER, "UPDATE assessments SET status = 'WITHDRAWN' WHERE id = " + unpublished);
    }

    // --- Scores always match their assessment ---

    @Test
    void scoresCantBeWrittenDirectly() throws Exception {
        int id = approved(db, "RELIABILITY", 82, SPORT);
        int other = approved(db, "AFTERMARKET", 60, SPORT);
        int proposed = draft(db, "RELIABILITY", SPORT);
        submit(db, proposed);
        String sport = " WHERE configuration_id = (SELECT id FROM configurations WHERE public_id = '" + SPORT + "')";
        String hatch = " WHERE configuration_id = (SELECT id FROM configurations WHERE public_id = '" + HATCH + "')";

        assertAll(
                () -> refused("A reliability score needs the approved assessment it comes from",
                        "UPDATE car_specs SET reliability_score = 82" + sport),
                () -> refused("can't come from assessment " + id,
                        "UPDATE car_specs SET reliability_score = 81, reliability_assessment_id = " + id + sport),
                () -> refused("can't come from assessment " + proposed + " (PROPOSED",
                        "UPDATE car_specs SET reliability_score = 70, reliability_assessment_id = " + proposed + sport),
                () -> refused("can't come from assessment " + other,
                        "UPDATE car_specs SET reliability_score = 60, reliability_assessment_id = " + other + sport),
                () -> refused("does not cover this configuration",
                        "UPDATE car_specs SET reliability_score = 82, reliability_assessment_id = " + id + hatch),
                () -> refused("car_specs_reliability_has_score", "SELECT set_config('session_replication_role', "
                        + "'replica', true)", "UPDATE car_specs SET reliability_assessment_id = " + id + sport));
        assertEquals(HATCH + "=null#-/null#-; " + SPORT + "=null#-/null#-", scores());
    }

    @Test
    void fixtureScoresNeedTheFixtureLoaderAndNeverEnterTheRealCatalogue() throws Exception {
        refused("needs the approved assessment", "UPDATE car_specs SET reliability_score = 50");
        transaction(db, "SELECT allow_fixture_scores()", "UPDATE car_specs SET reliability_score = 50");
        assertEquals(List.of(HATCH + " RELIABILITY: score 50 has no assessment",
                SPORT + " RELIABILITY: score 50 has no assessment"),
                publisher.checkPublishedScores().stream().map(Object::toString).toList());

        DataSource real = TestDatabase.migratedDatabase("car_dealership_publish_real_test");
        execute(real, "INSERT INTO catalogue_info (kind) VALUES ('REAL')");   // a test can't use init REAL
        SQLException e = assertThrows(SQLException.class, () -> transaction(real, "SELECT allow_fixture_scores()"));
        assertTrue(e.getMessage().contains("Refused loading fixture scores: this is a REAL catalogue"),
                e.getMessage());
    }

    // --- Consistency check ---

    @Test
    void theCheckFindsStaleAndMismatchedScores() throws Exception {
        int published = approved(db, "RELIABILITY", 82, SPORT, HATCH);
        publisher.publish(published, OWNER_NAME);
        int waiting = approved(db, "AFTERMARKET", 64, SPORT);
        assertEquals(List.of(), publisher.checkPublishedScores(), "an unpublished approval is not a problem");
        publisher.publish(waiting, OWNER_NAME);

        // The catalogue changes after publishing: the hatchback's engine turns out to be unknown.
        execute(db, "UPDATE configurations SET engine_id = NULL WHERE public_id = '" + HATCH + "'");
        // And a score written with the triggers switched off (only a superuser can).
        transaction(db, "SELECT set_config('session_replication_role', 'replica', true)",
                "UPDATE car_specs SET aftermarket_support = 99 WHERE configuration_id = "
                        + "(SELECT id FROM configurations WHERE public_id = '" + SPORT + "')");

        assertEquals(List.of(
                        HATCH + " RELIABILITY: assessment " + published + " is no longer valid: configuration " + HATCH
                                + " has an unknown engine, not the specified engine",
                        SPORT + " RELIABILITY: assessment " + published + " is no longer valid: configuration " + HATCH
                                + " has an unknown engine, not the specified engine",
                        SPORT + " AFTERMARKET: score 99, but assessment " + waiting + " says 64"),
                publisher.checkPublishedScores().stream().map(Object::toString).toList());
    }

    @Test
    void anApprovalNotYetPublishedIsWaitingNotAProblem() throws Exception {
        int waiting = approved(db, "AFTERMARKET", 64, SPORT);

        assertEquals(List.of(), publisher.checkPublishedScores());
        assertEquals(List.of(new AssessmentPublisher.Waiting(SPORT, "AFTERMARKET", waiting,
                        "assessment " + waiting + " is approved but not published here")),
                publisher.waitingToPublish());

        publisher.publish(waiting, OWNER_NAME);
        assertEquals(List.of(), publisher.waitingToPublish(), "published: nothing waiting");
    }

    @Test
    void aReplacementApprovedOverAnOlderPublishedScoreIsWaitingUntilPublished() throws Exception {
        int original = approved(db, "RELIABILITY", 82, SPORT, HATCH);
        publisher.publish(original, OWNER_NAME);
        int replacement = approved(db, "RELIABILITY", 60, SPORT, HATCH);

        assertEquals(List.of(), publisher.checkPublishedScores(), "the older approved score is still right to show");
        assertEquals(List.of(HATCH + " RELIABILITY: assessment " + replacement + " is approved but not published here",
                        SPORT + " RELIABILITY: assessment " + replacement + " is approved but not published here"),
                publisher.waitingToPublish().stream().map(Object::toString).toList());

        publisher.publish(replacement, OWNER_NAME);
        assertEquals(List.of(), publisher.waitingToPublish());
        assertEquals(List.of(), publisher.checkPublishedScores());
    }

    @Test
    void aWaitingApprovalThatCantBePublishedSaysWhy() throws Exception {
        int waiting = approved(db, "RELIABILITY", 82, SPORT, HATCH);
        // The catalogue changes after the approval: the hatchback's engine turns out to be unknown.
        execute(db, "UPDATE configurations SET engine_id = NULL WHERE public_id = '" + HATCH + "'");

        String reason = "assessment " + waiting + " is approved but not published here; it can't be published as it"
                + " stands: configuration " + HATCH + " has an unknown engine, not the specified engine";
        assertEquals(List.of(HATCH + " RELIABILITY: " + reason, SPORT + " RELIABILITY: " + reason),
                publisher.waitingToPublish().stream().map(Object::toString).toList());
        assertEquals(List.of(), publisher.checkPublishedScores(), "nothing wrong is shown, so still not a problem");
    }

    @Test
    void problemsAndWaitingAreReportedTogether() throws Exception {
        int published = approved(db, "RELIABILITY", 82, SPORT);
        publisher.publish(published, OWNER_NAME);
        int waiting = approved(db, "AFTERMARKET", 64, HATCH);
        transaction(db, "SELECT set_config('session_replication_role', 'replica', true)",
                "UPDATE car_specs SET reliability_score = 99 WHERE configuration_id = "
                        + "(SELECT id FROM configurations WHERE public_id = '" + SPORT + "')");

        assertEquals(List.of(SPORT + " RELIABILITY: score 99, but assessment " + published + " says 82"),
                publisher.checkPublishedScores().stream().map(Object::toString).toList());
        assertEquals(List.of(HATCH + " AFTERMARKET: assessment " + waiting + " is approved but not published here"),
                publisher.waitingToPublish().stream().map(Object::toString).toList());
    }

    // --- Catalogue kind ---

    @Test
    void publishingIsRefusedOnTheDemoFixtures() throws Exception {
        DataSource demo = TestDatabase.migratedDatabase("car_dealership_publish_demo_test");
        execute(demo, "INSERT INTO catalogue_info (kind) VALUES ('DEMO')");   // as recreate-demo would

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> new AssessmentPublisher(demo).publish(1, OWNER_NAME));
        assertEquals("Refused publishing an assessment: this is a DEMO catalogue; allowed only in REAL or TEST",
                e.getMessage());
    }
}
