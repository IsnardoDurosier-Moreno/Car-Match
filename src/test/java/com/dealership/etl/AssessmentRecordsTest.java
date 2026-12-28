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
import static com.dealership.etl.AssessmentFixtures.giveTestEngine;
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
 * Assessment records (V3): lifecycle, actors, frozen content, append-only history, scope and area rules, and revision
 * by copy, all enforced by PostgreSQL. Every write goes through plain SQL, as psql would, so the rules hold whoever
 * writes. Made-up values only.
 */
class AssessmentRecordsTest {

    private static final String SPORT = "t-civic-sport-2024";

    private DataSource db;

    @BeforeEach
    void setUp() throws Exception {
        db = EtlTestData.freshDatabase();
        new CatalogueLoader(db).load(cars(CIVIC, CIVIC_HATCH));
        giveTestEngine(db);
    }

    /** Expects the transaction to be refused with a message containing {@code expected}; returns the error. */
    private SQLException refused(String expected, String... statements) {
        SQLException e = assertThrows(SQLException.class, () -> transaction(db, statements));
        assertTrue(e.getMessage().contains(expected), () -> "expected '" + expected + "' in: " + e.getMessage());
        return e;
    }

    /**
     * A complete, valid draft whose RECURRING_PROBLEMS area is LIMITED, with one finding backed by one isolated, direct,
     * reported source, and whose GAPS factor limits the confidence.
     */
    private int fullDraft() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT);
        String area = "(SELECT id FROM research_areas WHERE assessment_id = " + id
                + " AND area = 'RECURRING_PROBLEMS')";
        transaction(db,
                "UPDATE research_areas SET status = 'LIMITED', conclusion = 'MIXED', summary = 'test area' "
                        + "WHERE id = " + area,
                "INSERT INTO findings (research_area_id, statement) SELECT " + area + ", 'test finding'",
                "INSERT INTO sources (url, title, source_kind, accessed_on) "
                        + "VALUES ('https://example.org/" + id + "', 'test source', 'FORUM', '2026-12-28')",
                "INSERT INTO finding_evidence (finding_id, source_id, configuration_id, relation, direction, "
                        + "evidence_kind, basis, note) SELECT f.id, (SELECT max(id) FROM sources), c.id, 'DIRECT', "
                        + "'SUPPORTS', 'ISOLATED', 'REPORTED', 'test note' FROM findings f "
                        + "JOIN research_areas ra ON ra.id = f.research_area_id, configurations c "
                        + "WHERE ra.assessment_id = " + id + " AND c.public_id = '" + SPORT + "'",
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
        return query(db, "SELECT concat_ws(' | ', a.dimension, a.title, a.year_from, a.year_to, a.engine_scope, "
                + "a.engine_scope_note, a.transmission_scope, a.transmission, a.drivetrain_scope, a.drivetrain, "
                + "a.proposed_score, a.confidence, a.summary, a.methodology_version, "
                + "(SELECT string_agg(c.public_id, ',') FROM assessment_configurations ac "
                + "   JOIN configurations c ON c.id = ac.configuration_id WHERE ac.assessment_id = a.id), "
                + "(SELECT string_agg(concat_ws('/', ra.area, ra.status, ra.conclusion, ra.summary, f.statement, "
                + "   fe.source_id, fe.relation, fe.direction, fe.evidence_kind, fe.basis, fe.note), ',') "
                + "   FROM research_areas ra LEFT JOIN findings f ON f.research_area_id = ra.id "
                + "   LEFT JOIN finding_evidence fe ON fe.finding_id = f.id WHERE ra.assessment_id = a.id), "
                + "(SELECT string_agg(concat_ws('/', factor, rating, note), ',') FROM confidence_factors "
                + "   WHERE assessment_id = a.id)) FROM assessments a WHERE a.id = " + id);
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
                insertDraft("RELIABILITY").replace("'test-v0')", "'test-v0', 'APPROVED')")
                        .replace("methodology_version)", "methodology_version, status)"));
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
                "UPDATE assessments SET status = 'APPROVED', final_score = 77 WHERE id = " + id);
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

        for (String status : List.of("REJECTED", "RETURNED")) {
            refused("only the OWNER can change PROPOSED to " + status, RESEARCHER,
                    "UPDATE assessments SET status = '" + status + "' WHERE id = " + id);
        }
        refused("only the OWNER can change PROPOSED to APPROVED", RESEARCHER,
                "UPDATE assessments SET status = 'APPROVED', final_score = 80 WHERE id = " + id);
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
                        "UPDATE assessments SET status = 'APPROVED', final_score = 70 WHERE id = " + fresh),
                () -> refused("REJECTED -> PROPOSED is not an allowed status change", OWNER,
                        "UPDATE assessments SET status = 'PROPOSED' WHERE id = " + rejected),
                () -> refused("APPROVED -> DRAFT is not an allowed status change", OWNER,
                        "UPDATE assessments SET status = 'DRAFT', final_score = NULL WHERE id = " + done),
                () -> refused("is not an allowed status change", OWNER,
                        "UPDATE assessments SET status = 'ARCHIVED' WHERE id = " + fresh));
    }

    @Test
    void theFinalScoreIsTheOwnersAndIsSetOnlyOnApproval() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT);
        SQLException inDraft = refused("assessments_decision", RESEARCHER,
                "UPDATE assessments SET final_score = 80 WHERE id = " + id);
        assertEquals("23514", inDraft.getSQLState());   // check_violation
        submit(db, id);

        refused("assessments_decision", OWNER, "UPDATE assessments SET status = 'APPROVED' WHERE id = " + id);
        refused("a status change can't also change its content", OWNER,
                "UPDATE assessments SET status = 'APPROVED', final_score = 80, summary = 'edited' WHERE id = " + id);
        approve(db, id, 80);
        assertEquals("APPROVED 80", query(db, "SELECT status || ' ' || final_score FROM assessments WHERE id = " + id));

        refused("the final score and confidence are set only on approval", OWNER,
                "UPDATE assessments SET status = 'WITHDRAWN', final_score = 81 WHERE id = " + id);
        refused("its content is frozen", OWNER, "UPDATE assessments SET final_score = 81 WHERE id = " + id);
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
                        + "VALUES (" + id + ", 'RELIABILITY', 'LONG_TERM_OWNERSHIP', 'NOT_ASSESSED', 'x')"),
                () -> refused(frozen, "UPDATE research_areas SET summary = 'x' WHERE assessment_id = " + id),
                () -> refused(frozen, "INSERT INTO findings (research_area_id, statement) SELECT id, 'x' "
                        + "FROM research_areas WHERE assessment_id = " + id),
                () -> refused(frozen, "UPDATE findings SET statement = 'x'"),
                () -> refused(frozen, "DELETE FROM finding_evidence"),
                () -> refused(frozen, "UPDATE finding_evidence SET direction = 'CONTRADICTS'"),
                () -> refused(frozen, "UPDATE confidence_factors SET note = 'x'"),
                () -> refused(frozen, "DELETE FROM confidence_factors"));
        assertEquals(before, content(id));
    }

    @Test
    void contentCannotBeMovedIntoOrOutOfASubmittedAssessment() throws Exception {
        int submitted = fullDraft();
        submit(db, submitted);
        int open = fullDraft();

        String area = " AND area = 'RECURRING_PROBLEMS')";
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
        String source = "(SELECT source_id FROM finding_evidence fe JOIN findings f ON f.id = fe.finding_id "
                + "JOIN research_areas ra ON ra.id = f.research_area_id WHERE ra.assessment_id = " + id + ")";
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
        assertEquals("2", query(db, "SELECT count(*) FROM assessments"));
    }

    // --- Scope, areas, evidence values ---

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
                () -> refused("assessments_years", update + "year_from = 2025" + where));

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

        for (String area : List.of("RECURRING_PROBLEMS", "SEVERITY_AND_REPAIR_COST", "AFFECTED_SCOPE_AND_FIXES",
                "LONG_TERM_OWNERSHIP")) {
            transaction(db, insert + reliability + ", 'RELIABILITY', '" + area + "', 'NOT_ASSESSED', 'x')");
        }
        for (String area : List.of("PERFORMANCE_PARTS", "COSMETIC_PARTS", "FUNCTIONAL_PARTS",
                "INDEPENDENT_MANUFACTURERS", "REPLACEMENT_PARTS", "COMMUNITY", "DOCUMENTATION", "TUNING_SUPPORT")) {
            transaction(db, insert + aftermarket + ", 'AFTERMARKET', '" + area + "', 'NOT_ASSESSED', 'x')");
        }

        assertAll(
                () -> refused("research_areas_area",
                        insert + reliability + ", 'RELIABILITY', 'COMMUNITY', 'NOT_ASSESSED', 'x')"),
                () -> refused("foreign key",
                        insert + reliability + ", 'AFTERMARKET', 'COMMUNITY', 'NOT_ASSESSED', 'x')"),
                () -> refused("duplicate key", insert + reliability
                        + ", 'RELIABILITY', 'RECURRING_PROBLEMS', 'NOT_ASSESSED', 'x')"),
                () -> refused("foreign key", "UPDATE assessments SET dimension = 'AFTERMARKET' WHERE id = "
                        + reliability));
        assertEquals("12", query(db, "SELECT count(*) FROM research_areas"));
    }

    @Test
    void anAreaHasAConclusionExactlyWhenItWasAssessed() throws Exception {
        int id = bareDraft(db, "RELIABILITY", SPORT);
        String insert = "INSERT INTO research_areas (assessment_id, dimension, area, status, conclusion, summary) "
                + "VALUES (" + id + ", 'RELIABILITY', 'RECURRING_PROBLEMS', ";

        refused("research_areas_conclusion", insert + "'NOT_ASSESSED', 'POSITIVE', 'x')");
        refused("research_areas_conclusion", insert + "'SUPPORTED', NULL, 'x')");
        transaction(db, insert + "'INCONCLUSIVE', 'INCONCLUSIVE', 'x')");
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
        assertEquals("DRAFT 2 " + original, query(db, "SELECT status || ' ' || revision || ' ' || revision_of "
                + "FROM assessments WHERE id = " + revision));
        assertEquals("->DRAFT RESEARCHER test researcher (revision for the owner's notes)", events(revision));
        assertEquals("1", query(db, "SELECT count(DISTINCT source_id) FROM finding_evidence"), "sources shared");

        transaction(db, "UPDATE assessments SET summary = 'corrected' WHERE id = " + revision);
        assertEquals(before, content(original), "the returned original is unchanged");
        assertEquals("RETURNED", query(db, "SELECT status FROM assessments WHERE id = " + original));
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
                .replace("'test-v0')", "'test-v0', " + done + ", 2)"));
    }
}
