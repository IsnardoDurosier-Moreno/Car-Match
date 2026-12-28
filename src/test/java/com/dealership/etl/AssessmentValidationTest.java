package com.dealership.etl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.List;

import static com.dealership.etl.AssessmentFixtures.OWNER;
import static com.dealership.etl.AssessmentFixtures.RESEARCHER;
import static com.dealership.etl.AssessmentFixtures.approve;
import static com.dealership.etl.AssessmentFixtures.bareDraft;
import static com.dealership.etl.AssessmentFixtures.draft;
import static com.dealership.etl.AssessmentFixtures.giveTestEngine;
import static com.dealership.etl.AssessmentFixtures.submit;
import static com.dealership.etl.AssessmentFixtures.transaction;
import static com.dealership.etl.EtlTestData.CIVIC;
import static com.dealership.etl.EtlTestData.CIVIC_HATCH;
import static com.dealership.etl.EtlTestData.cars;
import static com.dealership.etl.EtlTestData.execute;
import static com.dealership.etl.EtlTestData.query;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Validation (V4, assessment_problems): submitting and approving are refused, with every problem listed at once,
 * unless the scope, the coverage, the research areas, the evidence and the confidence meet the approved rules
 * (D3, D4, the owner's PR 3b decisions). Each test starts from a complete, valid draft and breaks one thing.
 */
class AssessmentValidationTest {

    private static final String SPORT = "t-civic-sport-2024";
    private static final String HATCH = "t-civic-hatch-2024";

    private DataSource db;
    private AssessmentPublisher records;

    @BeforeEach
    void setUp() throws Exception {
        db = EtlTestData.freshDatabase();
        new CatalogueLoader(db).load(cars(CIVIC, CIVIC_HATCH));
        giveTestEngine(db);
        records = new AssessmentPublisher(db);
    }

    private void edit(int id, String set) throws SQLException {
        transaction(db, "UPDATE assessments SET " + set + " WHERE id = " + id);
    }

    private void area(int id, String area, String status, String conclusion) throws SQLException {
        transaction(db, "UPDATE research_areas SET status = '" + status + "', conclusion = "
                + (conclusion == null ? "NULL" : "'" + conclusion + "'")
                + " WHERE assessment_id = " + id + " AND area = '" + area + "'");
    }

    /** Adds a finding to the area with one evidence link about the configuration. */
    private void evidence(int id, String area, String publicId, String relation, String direction, String kind,
                          String basis) throws SQLException {
        transaction(db,
                "INSERT INTO findings (research_area_id, statement) SELECT id, 'test finding' FROM research_areas "
                        + "WHERE assessment_id = " + id + " AND area = '" + area + "' RETURNING id",
                "INSERT INTO sources (url, source_kind, accessed_on) VALUES ('https://example.org/' || "
                        + "(SELECT count(*) FROM sources), 'FORUM', '2026-12-28')",
                "INSERT INTO finding_evidence (finding_id, source_id, configuration_id, relation, direction, "
                        + "evidence_kind, basis) SELECT (SELECT max(id) FROM findings), (SELECT max(id) FROM sources), "
                        + "id, '" + relation + "', '" + direction + "', '" + kind + "', '" + basis + "' "
                        + "FROM configurations WHERE public_id = '" + publicId + "'");
    }

    /** Submitting is refused and the message lists exactly these problems; the draft stays a DRAFT. */
    private void submitRefused(int id, String... problems) throws Exception {
        SQLException e = assertThrows(SQLException.class, () -> submit(db, id));
        assertTrue(e.getMessage().contains("Assessment " + id + " can't be PROPOSED: " + String.join("; ", problems)),
                e.getMessage());
        assertEquals(List.of(problems), records.problems(id));
        assertEquals("DRAFT", query(db, "SELECT status FROM assessments WHERE id = " + id));
    }

    @Test
    void aCompleteAssessmentIsSubmittedAndApproved() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT, HATCH);

        assertEquals(List.of(), records.problems(id));
        submit(db, id);
        approve(db, id, 75);
        assertEquals("APPROVED", query(db, "SELECT status FROM assessments WHERE id = " + id));
    }

    @Test
    void everyProblemIsReportedAtOnce() throws Exception {
        int id = bareDraft(db, "RELIABILITY");

        submitRefused(id,
                "it covers no configurations (add rows to assessment_configurations)",
                "engine scope is ANY; reliability needs a SPECIFIED engine",
                "transmission: the type CVT is given without a code and without a justification of why the type "
                        + "identifies the variant (transmission_scope_note)",
                "research areas not recorded: RECURRING_PROBLEMS, SEVERITY_AND_REPAIR_COST, AFFECTED_SCOPE_AND_FIXES, "
                        + "LONG_TERM_OWNERSHIP",
                "confidence factors not recorded: INDEPENDENCE, QUALITY, RECENCY, APPLICABILITY, CONFLICTS, GAPS");
    }

    @Test
    void approvalIsValidatedToo() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT);
        submit(db, id);
        execute(db, "UPDATE configurations SET transmission = 'DCT' WHERE public_id = '" + SPORT + "'");

        SQLException e = assertThrows(SQLException.class, () -> approve(db, id, 75));
        assertTrue(e.getMessage().contains("can't be APPROVED: configuration " + SPORT
                + " has a DCT transmission, not CVT"), e.getMessage());
        assertEquals("PROPOSED", query(db, "SELECT status FROM assessments WHERE id = " + id));
    }

    // --- Scope (D3) and transmission identity (owner, PR 3b) ---

    @Test
    void anUnknownFacetIsNeverApproved() throws Exception {
        int id = draft(db, "AFTERMARKET", SPORT);
        edit(id, "drivetrain_scope = 'UNKNOWN', drivetrain = NULL");

        submitRefused(id, "drivetrain scope is UNKNOWN; an unknown facet is never approved");
    }

    @Test
    void reliabilityNeedsASpecifiedEngineAndTransmissionButAftermarketMayUseAny() throws Exception {
        int reliability = draft(db, "RELIABILITY", SPORT);
        edit(reliability, "transmission_scope = 'ANY', transmission = NULL, transmission_scope_note = 'all of them'");
        submitRefused(reliability, "transmission scope is ANY; reliability needs a SPECIFIED transmission");

        int aftermarket = draft(db, "AFTERMARKET", SPORT);
        edit(aftermarket, "transmission_scope = 'ANY', transmission = NULL, transmission_scope_note = 'parts fit all',"
                + " drivetrain_scope = 'ANY', drivetrain = NULL, drivetrain_scope_note = 'parts fit all'");
        submit(db, aftermarket);
    }

    @Test
    void aTransmissionTypeWithoutACodeNeedsAJustification() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT);
        edit(id, "transmission_scope_note = NULL");
        submitRefused(id, "transmission: the type CVT is given without a code and without a justification of why the "
                + "type identifies the variant (transmission_scope_note)");

        execute(db, "UPDATE configurations SET transmission_code = 'TC-1' WHERE public_id = '" + SPORT + "'");
        edit(id, "transmission_code = 'TC-1'");   // the exact code: preferred, no justification needed
        submit(db, id);
    }

    @Test
    void severalTransmissionVariantsNeedAJustificationOfWhyTheEvidenceApplies() throws Exception {
        execute(db, "UPDATE configurations SET transmission_code = 'TC-1' WHERE public_id = '" + SPORT + "'");
        int id = draft(db, "RELIABILITY", SPORT, HATCH);   // the hatchback's code is unknown: a second variant
        edit(id, "transmission_scope_note = NULL");

        submitRefused(id, "transmission: the covered configurations have 2 transmission variants (TC-1, unknown code)"
                + " and no justification says why the evidence applies across them (transmission_scope_note)");
    }

    @Test
    void anUnknownValueNeverMatchesASpecifiedOne() throws Exception {
        execute(db, "UPDATE configurations SET transmission_code = 'TC-1' WHERE public_id = '" + SPORT + "'");
        int id = draft(db, "RELIABILITY", SPORT, HATCH);
        edit(id, "transmission_code = 'TC-1'");
        execute(db, "UPDATE configurations SET engine_id = NULL WHERE public_id = '" + HATCH + "'");

        submitRefused(id,
                "configuration " + HATCH + " has an unknown engine, not the specified engine",
                "configuration " + HATCH + " has transmission code unknown, not TC-1");
    }

    @Test
    void everyCoveredConfigurationMatchesTheYearsAndDrivetrain() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT);
        edit(id, "year_from = 2020, year_to = 2023, drivetrain = 'AWD'");

        submitRefused(id,
                "configuration " + SPORT + " is model year 2024, outside 2020-2023",
                "configuration " + SPORT + " is FWD, not AWD");
    }

    // --- Research areas and evidence (D4) ---

    @Test
    void supportedNeedsStrongDirectEvidenceForEveryConfiguration() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT, HATCH);
        area(id, "RECURRING_PROBLEMS", "SUPPORTED", "NEGATIVE");
        evidence(id, "RECURRING_PROBLEMS", SPORT, "DIRECT", "SUPPORTS", "VERIFIED_TECHNICAL", "REPORTED");
        evidence(id, "RECURRING_PROBLEMS", HATCH, "DIRECT", "SUPPORTS", "ISOLATED", "REPORTED");          // too weak
        evidence(id, "RECURRING_PROBLEMS", HATCH, "RELATED", "SUPPORTS", "VERIFIED_TECHNICAL", "REPORTED"); // related
        evidence(id, "RECURRING_PROBLEMS", HATCH, "DIRECT", "SUPPORTS", "SPECULATION", "REPORTED");
        evidence(id, "RECURRING_PROBLEMS", HATCH, "DIRECT", "SUPPORTS", "DUPLICATE", "REPORTED");
        evidence(id, "RECURRING_PROBLEMS", HATCH, "DIRECT", "CONTRADICTS", "VERIFIED_TECHNICAL", "REPORTED");

        submitRefused(id, "RECURRING_PROBLEMS is SUPPORTED but has no verified technical or repeated independent "
                + "DIRECT supporting evidence for " + HATCH);

        evidence(id, "RECURRING_PROBLEMS", HATCH, "DIRECT", "SUPPORTS", "REPEATED_INDEPENDENT", "REPORTED");
        submit(db, id);
    }

    @Test
    void limitedAlsoAcceptsIsolatedReports() throws Exception {
        int id = draft(db, "AFTERMARKET", SPORT);
        area(id, "COMMUNITY", "LIMITED", "MIXED");
        submitRefused(id, "COMMUNITY is LIMITED but has no verified technical, repeated independent or isolated DIRECT "
                + "supporting evidence for " + SPORT);

        evidence(id, "COMMUNITY", SPORT, "DIRECT", "SUPPORTS", "ISOLATED", "REPORTED");
        submit(db, id);
    }

    @Test
    void searchesAloneNeverMakeAPositiveConclusion() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT);
        area(id, "RECURRING_PROBLEMS", "LIMITED", "POSITIVE");
        evidence(id, "RECURRING_PROBLEMS", SPORT, "DIRECT", "SUPPORTS", "VERIFIED_TECHNICAL", "SEARCHED");

        submitRefused(id, "RECURRING_PROBLEMS concludes POSITIVE for " + SPORT + " from searches only; an absence of "
                + "reported problems is never positive evidence");

        area(id, "RECURRING_PROBLEMS", "LIMITED", "NEGATIVE");   // a search that found problems is evidence of them
        submit(db, id);
    }

    @Test
    void directEvidenceIsAboutACoveredConfiguration() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT);
        area(id, "RECURRING_PROBLEMS", "INCONCLUSIVE", "INCONCLUSIVE");
        evidence(id, "RECURRING_PROBLEMS", HATCH, "DIRECT", "SUPPORTS", "ISOLATED", "REPORTED");

        submitRefused(id, "DIRECT evidence is about " + HATCH + ", which this assessment does not cover (cover it, or "
                + "mark the evidence RELATED)");
    }

    @Test
    void everyAreaAndFactorIsRecordedEvenIfNotAssessed() throws Exception {
        int id = draft(db, "AFTERMARKET", SPORT);
        transaction(db, "DELETE FROM research_areas WHERE assessment_id = " + id + " AND area = 'TUNING_SUPPORT'",
                "DELETE FROM confidence_factors WHERE assessment_id = " + id + " AND factor = 'RECENCY'");

        submitRefused(id, "research areas not recorded: TUNING_SUPPORT", "confidence factors not recorded: RECENCY");
    }

    // --- Overall confidence (owner, PR 3b): kept, assigned by hand, with written reasoning ---

    @Test
    void theConfidenceLabelNeedsItsReasoning() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT);

        SQLException e = assertThrows(SQLException.class, () -> edit(id, "confidence_reasoning = '  '"));
        assertTrue(e.getMessage().contains("assessments_confidence_reasoning"), e.getMessage());
        edit(id, "confidence = NULL, confidence_reasoning = NULL");
        submitRefused(id, "no overall confidence (LOW, MEDIUM or HIGH, with its reasoning)");
    }

    @Test
    void anOwnerWhoChangesTheConfidenceOnApprovalWritesWhy() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT);
        submit(db, id);

        SQLException e = assertThrows(SQLException.class, () -> transaction(db, OWNER,
                "UPDATE assessments SET status = 'APPROVED', final_score = 75, confidence = 'LOW' WHERE id = " + id));
        assertTrue(e.getMessage().contains("changing the confidence from MEDIUM to LOW needs a written reason"),
                e.getMessage());

        transaction(db, "SELECT assessment_act_as('OWNER', 'test owner', 'test: one source is a duplicate')",
                "UPDATE assessments SET status = 'APPROVED', final_score = 75, confidence = 'LOW' WHERE id = " + id);
        assertEquals("LOW test: one source is a duplicate", query(db, "SELECT a.confidence || ' ' || e.note "
                + "FROM assessments a JOIN assessment_events e ON e.assessment_id = a.id AND e.to_status = 'APPROVED' "
                + "WHERE a.id = " + id));
    }

    @Test
    void validationIsAvailableForDraftsAndNeedsNoActor() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT);
        edit(id, "engine_scope = 'UNKNOWN', engine_id = NULL");

        assertEquals("engine scope is UNKNOWN; an unknown facet is never approved",
                query(db, "SELECT * FROM assessment_problems(" + id + ")"));
        assertEquals(List.of("no assessment with id 999"), records.problems(999));
        assertThrows(SQLException.class, () -> transaction(db, RESEARCHER,
                "UPDATE assessments SET status = 'PROPOSED' WHERE id = " + id));
    }
}
