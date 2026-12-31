package com.dealership.etl;

import com.dealership.repository.TestDatabase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import static com.dealership.etl.AssessmentFixtures.OWNER;
import static com.dealership.etl.AssessmentFixtures.RESEARCHER;
import static com.dealership.etl.AssessmentFixtures.approve;
import static com.dealership.etl.AssessmentFixtures.approved;
import static com.dealership.etl.AssessmentFixtures.bareDraft;
import static com.dealership.etl.AssessmentFixtures.decide;
import static com.dealership.etl.AssessmentFixtures.draft;
import static com.dealership.etl.AssessmentFixtures.givePowertrainCodes;
import static com.dealership.etl.AssessmentFixtures.insertDraft;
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
 * Assessment records (V3, with V6's rubric version 1): lifecycle, actors, frozen content, append-only history, scope
 * and area rules, calculated scores, approval and revision by copy, all enforced by PostgreSQL. Every write goes
 * through plain SQL, as psql would, so the rules hold whoever writes. Made-up values only.
 */
class AssessmentRecordsTest {

    private static final String SPORT = "t-civic-sport-2024";

    private DataSource db;

    @BeforeEach
    void setUp() throws Exception {
        db = EtlTestData.freshDatabase();
        new CatalogueLoader(db).load(cars(CIVIC, CIVIC_HATCH));
        givePowertrainCodes(db);
    }

    /** Expects the transaction to be refused with a message containing {@code expected}; returns the error. */
    private SQLException refused(String expected, String... statements) {
        SQLException e = assertThrows(SQLException.class, () -> transaction(db, statements));
        assertTrue(e.getMessage().contains(expected), () -> "expected '" + expected + "' in: " + e.getMessage());
        return e;
    }

    /**
     * A complete, valid reliability draft with something in every kind of record: its ENGINE area scored 60 with a
     * shopper note and a second finding from its own source, a "worth knowing" paint note, and a GAPS factor that
     * limits the confidence.
     */
    private int fullDraft() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT);
        String area = "(SELECT id FROM research_areas WHERE assessment_id = " + id + " AND area = 'ENGINE')";
        transaction(db,
                "UPDATE research_areas SET summary = 'test area', proposed_score = 60, "
                        + "shopper_note = 'test: oil consumption is worth checking' WHERE id = " + area,
                "INSERT INTO findings (research_area_id, statement) SELECT " + area + ", 'second test finding'",
                "INSERT INTO sources (url, title, source_kind, accessed_on) "
                        + "VALUES ('https://example.org/" + id + "', 'second source', 'FORUM', '2026-12-31')",
                "INSERT INTO finding_evidence (finding_id, source_id, configuration_id, relation, direction, "
                        + "evidence_kind, basis, note) SELECT (SELECT max(id) FROM findings), "
                        + "(SELECT max(id) FROM sources), c.id, 'DIRECT', 'SUPPORTS', 'ISOLATED', 'REPORTED', "
                        + "'test note' FROM configurations c WHERE c.public_id = '" + SPORT + "'",
                "INSERT INTO assessment_notes (assessment_id, dimension, topic, note) VALUES (" + id
                        + ", 'RELIABILITY', 'PAINT', 'test: peeling paint on the hood is reported')",
                "UPDATE confidence_factors SET rating = 'LIMITS', note = 'test gap' WHERE assessment_id = " + id
                        + " AND factor = 'GAPS'");
        return id;
    }

    private String events(int id) throws Exception {
        return query(db, "SELECT string_agg(coalesce(from_status, '-') || '>' || to_status || ' ' || actor_role || ' '"
                + " || actor_name || coalesce(' (' || note || ')', ''), '; ' ORDER BY id) "
                + "FROM assessment_events WHERE assessment_id = " + id);
    }

    /** Everything an assessment holds, without ids, so a revision can be compared with its original. */
    private String content(int id) throws Exception {
        return query(db, "SELECT concat_ws(' | ', a.dimension, a.title, a.year_from, a.year_to, a.generation_note, "
                + "a.engine_scope, a.engine_scope_note, a.transmission_scope, a.transmission, a.transmission_code, "
                + "a.drivetrain_scope, a.drivetrain, a.confidence, a.band, a.summary, a.methodology_version, "
                + "(SELECT string_agg(c.public_id, ',') FROM assessment_configurations ac "
                + "   JOIN configurations c ON c.id = ac.configuration_id WHERE ac.assessment_id = a.id), "
                + "(SELECT string_agg(concat_ws('/', ra.area, ra.status, ra.conclusion, ra.summary, ra.proposed_score, "
                + "   ra.final_score, ra.shopper_note, f.statement, fe.source_id, fe.relation, fe.direction, "
                + "   fe.evidence_kind, fe.basis, fe.note), ',' ORDER BY ra.area, f.statement) "
                + "   FROM research_areas ra LEFT JOIN findings f ON f.research_area_id = ra.id "
                + "   LEFT JOIN finding_evidence fe ON fe.finding_id = f.id WHERE ra.assessment_id = a.id), "
                + "(SELECT string_agg(concat_ws('/', topic, note), ',') FROM assessment_notes "
                + "   WHERE assessment_id = a.id), "
                + "(SELECT string_agg(concat_ws('/', factor, rating, note), ',' ORDER BY factor) "
                + "   FROM confidence_factors WHERE assessment_id = a.id)) FROM assessments a WHERE a.id = " + id);
    }

    // --- Creating, and who is acting ---

    @Test
    void aNewAssessmentStartsAsADraftAndRecordsWhoCreatedIt() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT);

        assertEquals("DRAFT", query(db, "SELECT status FROM assessments WHERE id = " + id));
        assertEquals("->DRAFT RESEARCHER test researcher", events(id));
    }

    @Test
    void nothingIsRecordedWithoutAnActor() {
        refused("No actor for this change", insertDraft("RELIABILITY"));
    }

    @Test
    void anActorLastsOnlyUntilTheEndOfItsTransaction() throws Exception {
        try (Connection c = db.getConnection(); Statement stmt = c.createStatement()) {
            c.setAutoCommit(false);
            stmt.execute(RESEARCHER);
            c.commit();
            SQLException e = assertThrows(SQLException.class, () -> stmt.execute(insertDraft("RELIABILITY")));
            assertTrue(e.getMessage().contains("No actor for this change"), e.getMessage());
            c.rollback();
        }
    }

    @Test
    void actorsNeedAKnownRoleAndAName() {
        refused("Unknown actor role ADMIN", "SELECT assessment_act_as('ADMIN', 'x')");
        refused("An actor needs a name", "SELECT assessment_act_as('OWNER', '  ')");
    }

    @Test
    void aNewAssessmentMustBeADraft() {
        refused("A new assessment starts as DRAFT, not APPROVED", OWNER,
                insertDraft("RELIABILITY").replace("'1') RETURNING", "'1', 'APPROVED') RETURNING")
                        .replace("methodology_version)", "methodology_version, status)"));
    }

    @Test
    void theRubricVersionIs1() {
        refused("assessments_rubric_version", RESEARCHER,
                insertDraft("RELIABILITY").replace("'1') RETURNING", "'2') RETURNING"));
    }

    @Test
    void assessmentsAreRefusedInTheDemoCatalogue() throws Exception {
        DataSource demo = TestDatabase.migratedDatabase("car_dealership_records_demo_test");
        execute(demo, "INSERT INTO catalogue_info (kind) VALUES ('DEMO')");

        SQLException e = assertThrows(SQLException.class,
                () -> transaction(demo, RESEARCHER, insertDraft("RELIABILITY")));
        assertTrue(e.getMessage().contains("Refused recording an assessment: this is a DEMO catalogue"),
                e.getMessage());
    }

    // --- Lifecycle ---

    @Test
    void everyStatusChangeIsRecordedWithItsActorAndNote() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT);
        submit(db, id);
        transaction(db, "SELECT assessment_act_as('OWNER', 'test owner', 'looks right')",
                "SELECT approve_assessment(" + id + ")");
        transaction(db, "SELECT assessment_act_as('OWNER', 'test owner', 'new evidence')",
                "UPDATE assessments SET status = 'WITHDRAWN' WHERE id = " + id);

        assertEquals("->DRAFT RESEARCHER test researcher; DRAFT>PROPOSED RESEARCHER test researcher; "
                + "PROPOSED>APPROVED OWNER test owner (looks right); APPROVED>WITHDRAWN OWNER test owner (new evidence)",
                events(id));
    }

    @Test
    void aResearcherCanSubmitButOnlyTheOwnerDecides() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT);
        submit(db, id);

        for (String status : List.of("REJECTED", "RETURNED", "APPROVED")) {
            refused("only the OWNER can change PROPOSED to " + status, RESEARCHER,
                    "UPDATE assessments SET status = '" + status + "' WHERE id = " + id);
        }
        refused("Only the OWNER approves an assessment (actor is RESEARCHER)", RESEARCHER,
                "SELECT approve_assessment(" + id + ")");
        int approvedId = approved(db, "RELIABILITY", 80, SPORT);
        refused("only the OWNER can change APPROVED to WITHDRAWN", RESEARCHER,
                "UPDATE assessments SET status = 'WITHDRAWN' WHERE id = " + approvedId);
    }

    @Test
    void onlyTheLifecycleStatusChangesAreAllowed() throws Exception {
        int fresh = draft(db, "RELIABILITY", SPORT);
        int rejected = draft(db, "RELIABILITY", SPORT);
        submit(db, rejected);
        decide(db, rejected, "REJECTED");
        int done = approved(db, "RELIABILITY", 70, SPORT);

        assertAll(
                () -> refused("DRAFT -> APPROVED is not an allowed status change", OWNER,
                        "UPDATE assessments SET status = 'APPROVED' WHERE id = " + fresh),
                () -> refused("REJECTED -> PROPOSED is not an allowed status change", OWNER,
                        "UPDATE assessments SET status = 'PROPOSED' WHERE id = " + rejected),
                () -> refused("APPROVED -> DRAFT is not an allowed status change", OWNER,
                        "UPDATE assessments SET status = 'DRAFT' WHERE id = " + done),
                () -> refused("is not an allowed status change", OWNER,
                        "UPDATE assessments SET status = 'ARCHIVED' WHERE id = " + fresh),
                () -> refused("only a PROPOSED assessment is approved", OWNER,
                        "SELECT approve_assessment(" + fresh + ")"));
    }

    // --- Calculated scores and approval (rubric version 1) ---

    @Test
    void theScoresAreCalculatedNeverTyped() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT);
        String typed = "proposed and final scores are calculated by the database, never typed";
        refused(typed, RESEARCHER, "UPDATE assessments SET proposed_score = 70 WHERE id = " + id);
        refused(typed, RESEARCHER, "UPDATE assessments SET final_score = 70 WHERE id = " + id);
        refused(typed, RESEARCHER, insertDraft("RELIABILITY").replace("confidence, confidence_reasoning",
                "proposed_score, confidence, confidence_reasoning").replace("'MEDIUM', 'test reasoning'",
                "70, 'MEDIUM', 'test reasoning'"));
        submit(db, id);
        assertEquals("PROPOSED 70 -", query(db, "SELECT status || ' ' || proposed_score || ' ' || "
                + "coalesce(final_score::text, '-') FROM assessments WHERE id = " + id));

        refused("approve it with approve_assessment(id, area scores, confidence, band)", OWNER,
                "UPDATE assessments SET status = 'APPROVED' WHERE id = " + id);
        refused(typed, OWNER, "UPDATE assessments SET status = 'APPROVED', final_score = 80 WHERE id = " + id);
        refused("a status change can't also change its content", "SELECT set_config('carmatch.approving', '"
                + id + "', true)", OWNER, "UPDATE assessments SET status = 'APPROVED', summary = 'edited' WHERE id = "
                + id);
        assertEquals("70", approve(db, id));

        refused(typed, OWNER, "UPDATE assessments SET status = 'WITHDRAWN', final_score = 81 WHERE id = " + id);
        refused(typed, OWNER, "UPDATE assessments SET final_score = 81 WHERE id = " + id);
    }

    @Test
    void reliabilityIsTheHarmonicMeanOfItsSevenAreas() throws Exception {
        // The owner's example (CURATION.md): one area at 25 and six at 90 give 65.625, not the average 80.7.
        int id = draft(db, "RELIABILITY", 90, SPORT);
        transaction(db, "UPDATE research_areas SET proposed_score = 25 WHERE assessment_id = " + id
                + " AND area = 'BRAKES'", "UPDATE assessments SET confidence = 'MEDIUM', band = 60 WHERE id = " + id);
        submit(db, id);

        assertEquals("65.625", query(db, "SELECT proposed_score FROM assessments WHERE id = " + id));
    }

    @Test
    void aftermarketIsTheAverageHeldToReplacementPartsPlus25() throws Exception {
        int scarce = draft(db, "AFTERMARKET", 80, SPORT);
        transaction(db, "UPDATE research_areas SET proposed_score = 30 WHERE assessment_id = " + scarce
                + " AND area = 'REPLACEMENT_PARTS'", "UPDATE assessments SET band = 40 WHERE id = " + scarce);
        submit(db, scarce);
        int weakTuning = draft(db, "AFTERMARKET", 80, SPORT);
        transaction(db, "UPDATE research_areas SET proposed_score = 20 WHERE assessment_id = " + weakTuning
                + " AND area = 'TUNING_SUPPORT'", "UPDATE assessments SET band = 60 WHERE id = " + weakTuning);
        submit(db, weakTuning);

        // (7 x 80 + 30) / 8 = 73.75, held to 30 + 25 = 55. (7 x 80 + 20) / 8 = 72.5: tuning only moves the average.
        assertEquals("55 72.5", query(db, "SELECT string_agg(proposed_score::text, ' ' ORDER BY id) FROM assessments "
                + "WHERE id IN (" + scarce + ", " + weakTuning + ")"));
    }

    @Test
    void theOwnerMayChangeAreaScoresOnApprovalAndTheFinalScoreIsRecalculated() throws Exception {
        int id = draft(db, "RELIABILITY", 90, SPORT);   // HIGH, band 90
        submit(db, id);

        String finalScore = transaction(db, "SELECT assessment_act_as('OWNER', 'test owner', 'brakes are worse')",
                "SELECT approve_assessment(" + id + ", '{\"BRAKES\": 50}', NULL, 75)");

        // 7 / (1/50 + 6/90) = 31500 / 390 = 80.769...
        assertEquals(31500.0 / 390, Double.parseDouble(finalScore), 1e-12);
        assertEquals("APPROVED 90 75", query(db, "SELECT status || ' ' || proposed_score || ' ' || band "
                + "FROM assessments WHERE id = " + id), "the proposed score is kept beside the owner's");
        assertEquals("BRAKES 90>50; ENGINE 90>90", query(db, "SELECT string_agg(area || ' ' || proposed_score || '>' "
                + "|| final_score, '; ' ORDER BY area) FROM research_areas WHERE assessment_id = " + id
                + " AND area IN ('BRAKES', 'ENGINE')"));
    }

    @Test
    void approvalAreaScoresAreCheckedFirst() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT);
        submit(db, id);

        assertAll(
                () -> refused("has no area PAINT", OWNER, "SELECT approve_assessment(" + id + ", '{\"PAINT\": 50}')"),
                () -> refused("must be a whole number from 1 to 100, not 50.5", OWNER,
                        "SELECT approve_assessment(" + id + ", '{\"ENGINE\": 50.5}')"),
                () -> refused("must be a whole number from 1 to 100, not 0", OWNER,
                        "SELECT approve_assessment(" + id + ", '{\"ENGINE\": 0}')"),
                () -> refused("Area scores are a JSON object", OWNER,
                        "SELECT approve_assessment(" + id + ", '[50]')"));
        assertEquals("PROPOSED", query(db, "SELECT status FROM assessments WHERE id = " + id));
    }

    @Test
    void finalAreaScoresAreWrittenOnlyByAnApproval() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT);
        refused("a final area score is the owner's, set only by approve_assessment",
                "UPDATE research_areas SET final_score = 70 WHERE assessment_id = " + id);
        submit(db, id);

        refused("set only by approve_assessment", OWNER,
                "UPDATE research_areas SET final_score = 70 WHERE assessment_id = " + id);
        // Even with approve_assessment's setting forged, nothing else in the area can change...
        refused("set only by approve_assessment", OWNER,
                "SELECT set_config('carmatch.approving', '" + id + "', true)",
                "UPDATE research_areas SET final_score = 70, summary = 'edited' WHERE assessment_id = " + id);
        // ...and an assessment holding final area scores can only be approved, never returned or rejected.
        refused("final area scores are set only by an approval", OWNER,
                "SELECT set_config('carmatch.approving', '" + id + "', true)",
                "UPDATE research_areas SET final_score = 70 WHERE assessment_id = " + id,
                "UPDATE assessments SET status = 'RETURNED' WHERE id = " + id);
    }

    // --- Frozen content ---

    @Test
    void aDraftCanBeEditedAndRearranged() throws Exception {
        int id = fullDraft();

        transaction(db, "UPDATE assessments SET summary = 'better summary' WHERE id = " + id,
                "UPDATE research_areas SET status = 'SUPPORTED', conclusion = 'NEGATIVE' WHERE assessment_id = " + id,
                "UPDATE findings SET statement = 'clearer finding'",
                "UPDATE finding_evidence SET evidence_kind = 'REPEATED_INDEPENDENT'",
                "UPDATE confidence_factors SET rating = 'UNKNOWN'",
                "UPDATE assessment_notes SET topic = 'RUST'",
                "DELETE FROM assessment_configurations WHERE assessment_id = " + id);

        assertTrue(content(id).startsWith("RELIABILITY | test configuration | 2024 | 2024 | SPECIFIED"), content(id));
        assertTrue(content(id).contains("better summary"), content(id));
    }

    @Test
    void fromSubmissionOnNothingUnderAnAssessmentCanChange() throws Exception {
        int id = fullDraft();
        String before = content(id);
        submit(db, id);

        String frozen = "assessment " + id + " is PROPOSED, and its content is frozen";
        assertAll(
                () -> refused("Assessment " + id + " is PROPOSED: its content is frozen",
                        "UPDATE assessments SET summary = 'edited' WHERE id = " + id),
                () -> refused(frozen, "INSERT INTO assessment_configurations SELECT " + id
                        + ", id FROM configurations WHERE public_id = 't-civic-hatch-2024'"),
                () -> refused(frozen, "DELETE FROM assessment_configurations WHERE assessment_id = " + id),
                () -> refused(frozen, "INSERT INTO research_areas (assessment_id, dimension, area, status, summary) "
                        + "VALUES (" + id + ", 'RELIABILITY', 'ENGINE', 'NOT_ASSESSED', 'x')"),
                () -> refused(frozen, "UPDATE research_areas SET summary = 'x' WHERE assessment_id = " + id),
                () -> refused(frozen, "UPDATE research_areas SET proposed_score = 99 WHERE assessment_id = " + id),
                () -> refused(frozen, "UPDATE research_areas SET shopper_note = 'x' WHERE assessment_id = " + id),
                () -> refused(frozen, "INSERT INTO findings (research_area_id, statement) SELECT id, 'x' "
                        + "FROM research_areas WHERE assessment_id = " + id),
                () -> refused(frozen, "UPDATE findings SET statement = 'x'"),
                () -> refused(frozen, "DELETE FROM finding_evidence"),
                () -> refused(frozen, "UPDATE finding_evidence SET direction = 'CONTRADICTS'"),
                () -> refused(frozen, "UPDATE confidence_factors SET note = 'x'"),
                () -> refused(frozen, "DELETE FROM confidence_factors"),
                () -> refused(frozen, "INSERT INTO assessment_notes (assessment_id, dimension, topic, note) VALUES ("
                        + id + ", 'RELIABILITY', 'RUST', 'x')"),
                () -> refused(frozen, "DELETE FROM assessment_notes"));
        assertEquals(before, content(id));
    }

    @Test
    void contentCannotBeMovedIntoOrOutOfASubmittedAssessment() throws Exception {
        int submitted = fullDraft();
        submit(db, submitted);
        int open = fullDraft();

        String area = " AND area = 'ENGINE')";
        refused("assessment " + submitted + " is PROPOSED", "UPDATE findings SET research_area_id = "
                + "(SELECT id FROM research_areas WHERE assessment_id = " + submitted + area
                + " WHERE research_area_id = (SELECT id FROM research_areas WHERE assessment_id = " + open + area);
        refused("assessment " + submitted + " is PROPOSED", "UPDATE findings SET research_area_id = "
                + "(SELECT id FROM research_areas WHERE assessment_id = " + open + area
                + " WHERE research_area_id = (SELECT id FROM research_areas WHERE assessment_id = " + submitted + area);
    }

    @Test
    void aSourceIsFrozenOnceSubmittedResearchUsesIt() throws Exception {
        int id = fullDraft();
        String source = "(SELECT id FROM sources WHERE url = 'https://example.org/" + id + "')";
        transaction(db, "UPDATE sources SET title = 'corrected while draft' WHERE id = " + source);
        transaction(db, "INSERT INTO sources (url, source_kind, accessed_on) "
                + "VALUES ('https://example.org/unused', 'FORUM', '2026-12-28')");
        submit(db, id);

        refused("backs submitted assessment " + id, "UPDATE sources SET title = 'edited' WHERE id = " + source);
        transaction(db, "UPDATE sources SET title = 'still editable' WHERE url = 'https://example.org/unused'");
        transaction(db, "DELETE FROM sources WHERE url = 'https://example.org/unused'");
    }

    @Test
    void aSubmissionWaitsForAnEditInProgress() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT);
        try (Connection editor = db.getConnection(); Statement edit = editor.createStatement()) {
            editor.setAutoCommit(false);
            edit.execute("UPDATE confidence_factors SET note = 'in progress' WHERE assessment_id = " + id
                    + " AND factor = 'RECENCY'");

            // While the edit is open, the assessment row is locked FOR SHARE: the submission can't slip in between.
            SQLException e = refused("lock timeout", "SET LOCAL lock_timeout = '300ms'", RESEARCHER,
                    "UPDATE assessments SET status = 'PROPOSED' WHERE id = " + id);
            assertEquals("55P03", e.getSQLState());   // lock_not_available

            editor.commit();
        }
        submit(db, id);
        assertEquals("in progress", query(db, "SELECT note FROM confidence_factors WHERE assessment_id = " + id
                + " AND factor = 'RECENCY'"));
    }

    // --- History is kept ---

    @Test
    void theHistoryCannotBeWrittenByHandChangedOrDeleted() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT);

        assertAll(
                () -> refused("assessment_events is written by the database itself", OWNER,
                        "INSERT INTO assessment_events (assessment_id, to_status, actor_role, actor_name) VALUES ("
                                + id + ", 'APPROVED', 'OWNER', 'forger')"),
                () -> refused("UPDATE on assessment_events refused: assessment records are kept",
                        "UPDATE assessment_events SET actor_name = 'someone else'"),
                () -> refused("DELETE on assessment_events refused", "DELETE FROM assessment_events"),
                () -> refused("TRUNCATE on assessment_events refused", "TRUNCATE assessment_events"));
        assertEquals("->DRAFT RESEARCHER test researcher", events(id));
    }

    @Test
    void assessmentsAreNeverDeleted() throws Exception {
        int open = draft(db, "RELIABILITY", SPORT);
        int done = approved(db, "RELIABILITY", 70, SPORT);

        refused("DELETE on assessments refused", "DELETE FROM assessments WHERE id = " + open);
        refused("DELETE on assessments refused", "DELETE FROM assessments WHERE id = " + done);
        refused("TRUNCATE on finding_evidence refused", "TRUNCATE finding_evidence");
        refused("TRUNCATE on confidence_factors refused", "TRUNCATE confidence_factors");
        refused("TRUNCATE on assessment_notes refused", "TRUNCATE assessment_notes");
        assertEquals("2", query(db, "SELECT count(*) FROM assessments"));
    }

    // --- Scope, areas, notes, evidence values ---

    @Test
    void eachScopeFacetIsSpecifiedWithAValueAnyWithAReasonOrUnknown() throws Exception {
        int id = bareDraft(db, "RELIABILITY", SPORT);
        String update = "UPDATE assessments SET ";
        String where = " WHERE id = " + id;

        assertAll(
                () -> refused("assessments_engine_scope", update + "engine_scope = 'SPECIFIED'" + where),
                () -> refused("assessments_engine_scope", update + "engine_scope_note = NULL" + where),   // ANY
                () -> refused("assessments_transmission_scope", update + "transmission_scope = 'UNKNOWN'" + where),
                () -> refused("assessments_transmission_scope",
                        update + "transmission_scope = 'ANY', transmission = NULL, transmission_code = 'X1',"
                                + " transmission_scope_note = 'all'" + where),
                () -> refused("assessments_drivetrain_scope", update + "drivetrain = NULL" + where),
                () -> refused("assessments_one_model_year", update + "year_to = 2025" + where),
                () -> refused("assessments_generation_note", update + "generation_note = 'x'" + where));

        transaction(db, "INSERT INTO engines (builder, engine_code) VALUES ('Honda', 'TEST1')",
                update + "engine_scope = 'SPECIFIED', engine_id = (SELECT id FROM engines WHERE builder = 'Honda'), "
                        + "engine_scope_note = NULL,"
                        + " transmission_code = 'TEST-CVT', drivetrain_scope = 'UNKNOWN', drivetrain = NULL" + where);
        assertEquals("SPECIFIED SPECIFIED UNKNOWN", query(db, "SELECT engine_scope || ' ' || transmission_scope "
                + "|| ' ' || drivetrain_scope FROM assessments" + where));
    }

    @Test
    void researchAreasBelongToTheirDimension() throws Exception {
        int reliability = bareDraft(db, "RELIABILITY", SPORT);
        int aftermarket = bareDraft(db, "AFTERMARKET", SPORT);
        String insert = "INSERT INTO research_areas (assessment_id, dimension, area, status, summary) VALUES (";

        for (String area : AssessmentFixtures.RELIABILITY_AREAS) {
            transaction(db, insert + reliability + ", 'RELIABILITY', '" + area + "', 'NOT_ASSESSED', 'x')");
        }
        for (String area : AssessmentFixtures.AFTERMARKET_AREAS) {
            transaction(db, insert + aftermarket + ", 'AFTERMARKET', '" + area + "', 'NOT_ASSESSED', 'x')");
        }

        assertAll(
                () -> refused("research_areas_area",
                        insert + reliability + ", 'RELIABILITY', 'COMMUNITY', 'NOT_ASSESSED', 'x')"),
                () -> refused("research_areas_area",   // the old draft rubric's areas are gone
                        insert + reliability + ", 'RELIABILITY', 'RECURRING_PROBLEMS', 'NOT_ASSESSED', 'x')"),
                () -> refused("research_areas_area",   // body, rust and paint are notes, never scored areas
                        insert + reliability + ", 'RELIABILITY', 'BODY', 'NOT_ASSESSED', 'x')"),
                () -> refused("foreign key",
                        insert + reliability + ", 'AFTERMARKET', 'COMMUNITY', 'NOT_ASSESSED', 'x')"),
                () -> refused("duplicate key", insert + reliability
                        + ", 'RELIABILITY', 'ENGINE', 'NOT_ASSESSED', 'x')"),
                () -> refused("foreign key", "UPDATE assessments SET dimension = 'AFTERMARKET', "
                        + "generation_note = 'x' WHERE id = " + reliability));
        assertEquals("15", query(db, "SELECT count(*) FROM research_areas"));
    }

    @Test
    void anAreaHasAConclusionExactlyWhenItWasAssessed() throws Exception {
        int id = bareDraft(db, "RELIABILITY", SPORT);
        String insert = "INSERT INTO research_areas (assessment_id, dimension, area, status, conclusion, summary) "
                + "VALUES (" + id + ", 'RELIABILITY', 'ENGINE', ";

        refused("research_areas_conclusion", insert + "'NOT_ASSESSED', 'POSITIVE', 'x')");
        refused("research_areas_conclusion", insert + "'SUPPORTED', NULL, 'x')");
        transaction(db, insert + "'INCONCLUSIVE', 'INCONCLUSIVE', 'x')");
    }

    @Test
    void shopperNotesAreOneLineAndWorthKnowingNotesAreBodyRustOrPaintForReliability() throws Exception {
        int reliability = draft(db, "RELIABILITY", SPORT);
        int aftermarket = draft(db, "AFTERMARKET", SPORT);
        String note = "INSERT INTO assessment_notes (assessment_id, dimension, topic, note) VALUES (";

        assertAll(
                () -> refused("research_areas_shopper_note_check", "UPDATE research_areas SET shopper_note = "
                        + "E'two\\nlines' WHERE assessment_id = " + reliability),
                () -> refused("research_areas_shopper_note_check", "UPDATE research_areas SET shopper_note = ' ' "
                        + "WHERE assessment_id = " + reliability),
                () -> refused("assessment_notes_topic_check", note + reliability + ", 'RELIABILITY', 'ENGINE', 'x')"),
                () -> refused("assessment_notes_note_check",
                        note + reliability + ", 'RELIABILITY', 'RUST', E'two\\nlines')"),
                () -> refused("assessment_notes_dimension_check",
                        note + aftermarket + ", 'AFTERMARKET', 'PAINT', 'x')"));

        transaction(db, "UPDATE research_areas SET shopper_note = 'test: brake pads wear early' WHERE assessment_id = "
                + reliability + " AND area = 'BRAKES'", note + reliability + ", 'RELIABILITY', 'RUST', "
                + "'test: check the rear arches for rust')");
        submit(db, reliability);
    }

    @Test
    void evidenceValuesAreLimitedToTheApprovedOnes() throws Exception {
        int id = fullDraft();
        String update = "UPDATE finding_evidence SET ";
        String where = " WHERE finding_id IN (SELECT f.id FROM findings f JOIN research_areas ra "
                + "ON ra.id = f.research_area_id WHERE ra.assessment_id = " + id + ")";

        assertAll(
                () -> refused("evidence_kind_check", update + "evidence_kind = 'RUMOUR'" + where),
                () -> refused("basis_check", update + "basis = 'ASSUMED'" + where),
                () -> refused("relation_check", update + "relation = 'SIMILAR'" + where),
                () -> refused("direction_check", update + "direction = 'NEUTRAL'" + where),
                () -> refused("rating_check", "UPDATE confidence_factors SET rating = 'HIGH'"),
                () -> refused("factor_check", "INSERT INTO confidence_factors VALUES (" + id
                        + ", 'POPULARITY', 'SUPPORTS', 'x')"),
                () -> refused("url_check", "INSERT INTO sources (url, source_kind, accessed_on) "
                        + "VALUES ('example.org', 'FORUM', '2026-12-28')"));
    }

    // --- Revision by copy ---

    @Test
    void aReturnedAssessmentIsCorrectedByACopyAndStaysAsItWas() throws Exception {
        int original = fullDraft();
        submit(db, original);
        decide(db, original, "RETURNED");
        String before = content(original);

        int revision = Integer.parseInt(transaction(db,
                "SELECT assessment_act_as('RESEARCHER', 'test researcher', 'revision for the owner''s notes')",
                "SELECT revise_assessment(" + original + ")"));

        assertEquals(before, content(revision), "everything copied");
        assertEquals("DRAFT 2 " + original + " -", query(db, "SELECT status || ' ' || revision || ' ' || revision_of "
                + "|| ' ' || coalesce(proposed_score::text, '-') FROM assessments WHERE id = " + revision),
                "the proposed score is recalculated when the copy is submitted");
        assertEquals("->DRAFT RESEARCHER test researcher (revision for the owner's notes)", events(revision));
        assertEquals("2", query(db, "SELECT count(DISTINCT source_id) FROM finding_evidence"), "sources shared");

        transaction(db, "UPDATE assessments SET summary = 'corrected' WHERE id = " + revision);
        assertEquals(before, content(original), "the returned original is unchanged");
        assertEquals("RETURNED", query(db, "SELECT status FROM assessments WHERE id = " + original));
        submit(db, revision);
        assertEquals(29400.0 / 430, Double.parseDouble(query(db, "SELECT proposed_score FROM assessments WHERE id = "
                + revision)), 1e-12, "7 / (1/60 + 6/70), recalculated");
    }

    @Test
    void onlyAReturnedAssessmentIsRevisedAndOnlyOnce() throws Exception {
        int open = draft(db, "RELIABILITY", SPORT);
        int done = approved(db, "RELIABILITY", 70, SPORT);
        int returned = draft(db, "RELIABILITY", SPORT);
        submit(db, returned);
        decide(db, returned, "RETURNED");

        refused("is DRAFT; only a RETURNED assessment is revised", RESEARCHER, "SELECT revise_assessment(" + open + ")");
        refused("is APPROVED; only a RETURNED assessment is revised", RESEARCHER,
                "SELECT revise_assessment(" + done + ")");
        refused("No actor for this change", "SELECT revise_assessment(" + returned + ")");
        transaction(db, RESEARCHER, "SELECT revise_assessment(" + returned + ")");
        refused("duplicate key", RESEARCHER, "SELECT revise_assessment(" + returned + ")");
        refused("can't be revised this way", RESEARCHER, insertDraft("RELIABILITY")
                .replace("methodology_version)", "methodology_version, revision_of, revision)")
                .replace("'1') RETURNING", "'1', " + done + ", 2) RETURNING"));
    }
}
