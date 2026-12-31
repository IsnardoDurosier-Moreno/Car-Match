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
import static com.dealership.etl.AssessmentFixtures.givePowertrainCodes;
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
 * Validation (assessment_problems, V4 rewritten by V6 for rubric version 1): submitting and approving are refused,
 * with every problem listed at once, unless the scope, the coverage, the research areas and their scores, the
 * evidence, the confidence and the band meet the approved rules. Each test starts from a complete, valid draft and
 * breaks one thing.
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
        givePowertrainCodes(db);
        records = new AssessmentPublisher(db);
    }

    private void edit(int id, String set) throws SQLException {
        transaction(db, "UPDATE assessments SET " + set + " WHERE id = " + id);
    }

    private void area(int id, String area, String set) throws SQLException {
        transaction(db, "UPDATE research_areas SET " + set + " WHERE assessment_id = " + id + " AND area = '"
                + area + "'");
    }

    private void area(int id, String area, String status, String conclusion) throws SQLException {
        area(id, area, "status = '" + status + "', conclusion = "
                + (conclusion == null ? "NULL" : "'" + conclusion + "'"));
    }

    /** A WHERE condition for the evidence links of one area. */
    private String evidenceOf(int id, String area) {
        return " finding_id IN (SELECT f.id FROM findings f JOIN research_areas ra ON ra.id = f.research_area_id "
                + "WHERE ra.assessment_id = " + id + " AND ra.area = '" + area + "')";
    }

    /** Adds a finding to the area with one evidence link about the configuration. */
    private void evidence(int id, String area, String publicId, String relation, String direction, String kind,
                          String basis) throws SQLException {
        transaction(db,
                "INSERT INTO findings (research_area_id, statement) SELECT id, 'test finding' FROM research_areas "
                        + "WHERE assessment_id = " + id + " AND area = '" + area + "' RETURNING id",
                "INSERT INTO sources (url, source_kind, accessed_on) VALUES ('https://example.org/' || "
                        + "(SELECT count(*) FROM sources), 'FORUM', '2026-12-31')",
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
        assertEquals("70", approve(db, id));
        assertEquals("APPROVED", query(db, "SELECT status FROM assessments WHERE id = " + id));
    }

    @Test
    void everyProblemIsReportedAtOnce() throws Exception {
        int id = bareDraft(db, "RELIABILITY");

        submitRefused(id,
                "it covers no configurations (add rows to assessment_configurations)",
                "engine scope is ANY; reliability needs a SPECIFIED engine",
                "transmission: reliability needs the transmission code (transmission_code), not only the type",
                "research areas not recorded: ENGINE, TRANSMISSION, COOLING_SYSTEM, ELECTRICAL_ARCHITECTURE, "
                        + "CHASSIS_AND_SUSPENSION, BRAKES, MAINTENANCE_DEMANDS",
                "confidence factors not recorded: INDEPENDENCE, QUALITY, RECENCY, APPLICABILITY, CONFLICTS, GAPS",
                "no band: choose the band description the score falls into (band: 90, 75, 60, 40, 20 or 1)");
    }

    @Test
    void approvalIsValidatedToo() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT);
        submit(db, id);
        execute(db, "UPDATE configurations SET transmission = 'DCT' WHERE public_id = '" + SPORT + "'");

        SQLException e = assertThrows(SQLException.class, () -> approve(db, id));
        assertTrue(e.getMessage().contains("can't be APPROVED: configuration " + SPORT
                + " has a DCT transmission, not CVT"), e.getMessage());
        assertEquals("PROPOSED", query(db, "SELECT status FROM assessments WHERE id = " + id));
        assertEquals("0", query(db, "SELECT count(final_score) FROM research_areas WHERE assessment_id = " + id),
                "the refused approval left no final area scores");
    }

    // --- Scope: one model year, every facet specified, both codes (rubric version 1) ---

    @Test
    void anUnknownFacetIsNeverApproved() throws Exception {
        int id = draft(db, "AFTERMARKET", SPORT);
        edit(id, "drivetrain_scope = 'UNKNOWN', drivetrain = NULL");

        submitRefused(id, "drivetrain scope is UNKNOWN; an unknown facet is never approved");
    }

    @Test
    void reliabilitySpecifiesEveryFacetButAftermarketMayUseAny() throws Exception {
        int reliability = draft(db, "RELIABILITY", SPORT);
        edit(reliability, "drivetrain_scope = 'ANY', drivetrain = NULL, drivetrain_scope_note = 'all of them'");
        submitRefused(reliability, "drivetrain scope is ANY; reliability needs a SPECIFIED drivetrain");
        edit(reliability, "drivetrain_scope = 'SPECIFIED', drivetrain = 'FWD', drivetrain_scope_note = NULL, "
                + "transmission_scope = 'ANY', transmission = NULL, transmission_code = NULL, "
                + "transmission_scope_note = 'all of them'");
        submitRefused(reliability, "transmission scope is ANY; reliability needs a SPECIFIED transmission");

        int aftermarket = draft(db, "AFTERMARKET", SPORT);
        edit(aftermarket, "transmission_scope = 'ANY', transmission = NULL, transmission_scope_note = 'parts fit all',"
                + " drivetrain_scope = 'ANY', drivetrain = NULL, drivetrain_scope_note = 'parts fit all'");
        submit(db, aftermarket);
    }

    @Test
    void reliabilityNeedsBothPowertrainCodes() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT);
        edit(id, "transmission_code = NULL, transmission_scope_note = 'the CVT type identifies the only variant'");
        submitRefused(id, "transmission: reliability needs the transmission code (transmission_code), not only the "
                + "type");

        edit(id, "transmission_code = 'TEST-CVT'");
        execute(db, "UPDATE configurations SET transmission_code = NULL WHERE public_id = '" + SPORT + "'");
        submitRefused(id, "configuration " + SPORT + " has transmission code unknown, not TEST-CVT");
    }

    @Test
    void anUnknownValueNeverMatchesASpecifiedOne() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT, HATCH);
        execute(db, "UPDATE configurations SET engine_id = NULL, transmission_code = NULL WHERE public_id = '"
                + HATCH + "'");

        submitRefused(id,
                "configuration " + HATCH + " has an unknown engine, not the specified engine",
                "configuration " + HATCH + " has transmission code unknown, not TEST-CVT");
    }

    @Test
    void reliabilityCoversOneModelYearAndEveryConfigurationMatchesIt() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT);
        SQLException e = assertThrows(SQLException.class, () -> edit(id, "year_from = 2023"));
        assertTrue(e.getMessage().contains("assessments_one_model_year"), e.getMessage());

        edit(id, "year_from = 2023, year_to = 2023, drivetrain = 'AWD'");
        submitRefused(id,
                "configuration " + SPORT + " is model year 2024, outside 2023",
                "configuration " + SPORT + " is FWD, not AWD");
    }

    @Test
    void aftermarketCoversAGenerationWithAJustification() throws Exception {
        int id = draft(db, "AFTERMARKET", SPORT);
        SQLException e = assertThrows(SQLException.class, () -> edit(id, "generation_note = NULL"));
        assertTrue(e.getMessage().contains("assessments_generation_note"), e.getMessage());
        e = assertThrows(SQLException.class, () -> edit(id, "year_from = 2025"));
        assertTrue(e.getMessage().contains("assessments_years"), e.getMessage());

        edit(id, "year_from = 2022, generation_note = 'test: the 2022-2024 generation shares its parts'");
        submit(db, id);
    }

    // --- Research areas and evidence ---

    @Test
    void everyAreaIsAssessedAndScoredBeforeSubmission() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT);
        area(id, "ENGINE", "LIMITED", "INCONCLUSIVE");
        area(id, "TRANSMISSION", "proposed_score = NULL");
        area(id, "COOLING_SYSTEM", "INCONCLUSIVE", "INCONCLUSIVE");
        area(id, "BRAKES", "NOT_ASSESSED", null);

        submitRefused(id,
                "ENGINE concludes INCONCLUSIVE; every area reaches a conclusion before submission",
                "TRANSMISSION has no score (proposed_score, 1-100)",
                "COOLING_SYSTEM is INCONCLUSIVE; every area is assessed (SUPPORTED or LIMITED) and scored before "
                        + "submission",
                "BRAKES is NOT_ASSESSED; every area is assessed (SUPPORTED or LIMITED) and scored before submission");
    }

    @Test
    void everyAreaAndFactorIsRecorded() throws Exception {
        int id = draft(db, "AFTERMARKET", SPORT);
        transaction(db, "DELETE FROM finding_evidence WHERE " + evidenceOf(id, "TUNING_SUPPORT"),
                "DELETE FROM findings WHERE research_area_id = (SELECT id FROM research_areas WHERE assessment_id = "
                        + id + " AND area = 'TUNING_SUPPORT')",
                "DELETE FROM research_areas WHERE assessment_id = " + id + " AND area = 'TUNING_SUPPORT'",
                "DELETE FROM confidence_factors WHERE assessment_id = " + id + " AND factor = 'RECENCY'");

        submitRefused(id, "research areas not recorded: TUNING_SUPPORT", "confidence factors not recorded: RECENCY");
    }

    @Test
    void areaScoresAreWholeNumbersFrom1To100() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT);

        for (String score : List.of("70.5", "0", "101")) {
            SQLException e = assertThrows(SQLException.class, () -> area(id, "ENGINE", "proposed_score = " + score));
            assertTrue(e.getMessage().contains("research_areas_proposed_score"), e.getMessage());
        }
        assertEquals("70", query(db, "SELECT proposed_score FROM research_areas WHERE assessment_id = " + id
                + " AND area = 'ENGINE'"), "never rounded into the column");
    }

    @Test
    void supportedNeedsStrongDirectEvidenceForEveryConfiguration() throws Exception {
        int id = draft(db, "AFTERMARKET", SPORT, HATCH);   // the fixture: one isolated report per configuration
        area(id, "COMMUNITY", "SUPPORTED", "NEGATIVE");
        evidence(id, "COMMUNITY", SPORT, "DIRECT", "SUPPORTS", "VERIFIED_TECHNICAL", "REPORTED");
        evidence(id, "COMMUNITY", HATCH, "RELATED", "SUPPORTS", "VERIFIED_TECHNICAL", "REPORTED");   // related
        evidence(id, "COMMUNITY", HATCH, "DIRECT", "SUPPORTS", "SPECULATION", "REPORTED");
        evidence(id, "COMMUNITY", HATCH, "DIRECT", "SUPPORTS", "DUPLICATE", "REPORTED");
        evidence(id, "COMMUNITY", HATCH, "DIRECT", "CONTRADICTS", "VERIFIED_TECHNICAL", "REPORTED");

        submitRefused(id, "COMMUNITY is SUPPORTED but has no verified technical or repeated independent DIRECT "
                + "supporting evidence for " + HATCH);

        evidence(id, "COMMUNITY", HATCH, "DIRECT", "SUPPORTS", "REPEATED_INDEPENDENT", "REPORTED");
        submit(db, id);
    }

    @Test
    void limitedAlsoAcceptsIsolatedReports() throws Exception {
        int id = draft(db, "AFTERMARKET", SPORT);
        transaction(db, "DELETE FROM finding_evidence WHERE " + evidenceOf(id, "COMMUNITY"));
        submitRefused(id, "COMMUNITY is LIMITED but has no verified technical, repeated independent or isolated DIRECT "
                + "supporting evidence for " + SPORT);

        evidence(id, "COMMUNITY", SPORT, "DIRECT", "SUPPORTS", "ISOLATED", "REPORTED");
        submit(db, id);
    }

    @Test
    void searchesAloneNeverMakeAPositiveConclusion() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT);
        area(id, "ENGINE", "LIMITED", "POSITIVE");
        transaction(db, "UPDATE finding_evidence SET basis = 'SEARCHED' WHERE " + evidenceOf(id, "ENGINE"));

        submitRefused(id, "ENGINE concludes POSITIVE for " + SPORT + " from searches only; an absence of reported "
                + "problems is never positive evidence");

        area(id, "ENGINE", "LIMITED", "NEGATIVE");   // a search that found problems is evidence of them
        submit(db, id);
    }

    @Test
    void anAreaWithNoReportedEvidenceIsFlaggedButNotRefused() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT, HATCH);
        assertEquals("0", query(db, "SELECT count(*) FROM assessment_research_flags(" + id + ")"));

        transaction(db, "UPDATE finding_evidence SET basis = 'SEARCHED' WHERE " + evidenceOf(id, "BRAKES"));

        assertEquals("BRAKES: no REPORTED evidence for " + HATCH + " yet: research it further (AI-assisted); until "
                        + "reported evidence turns up, the area can't be concluded POSITIVE; "
                        + "BRAKES: no REPORTED evidence for " + SPORT + " yet: research it further (AI-assisted); "
                        + "until reported evidence turns up, the area can't be concluded POSITIVE",
                query(db, "SELECT string_agg(area || ': ' || flag, '; ') FROM assessment_research_flags(" + id + ")"));
        assertEquals(List.of(), records.problems(id), "a flag is not a problem (the conclusion is MIXED)");
        submit(db, id);
    }

    @Test
    void evidenceAboutTheSameEngineAndTransmissionCodesIsDirectForReliability() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT);   // the hatchback is not covered, but has the same codes
        area(id, "ENGINE", "SUPPORTED", "NEGATIVE");
        evidence(id, "ENGINE", HATCH, "DIRECT", "SUPPORTS", "VERIFIED_TECHNICAL", "REPORTED");
        assertEquals(List.of(), records.problems(id), "the hatchback's evidence supports the sport's engine area");

        execute(db, "UPDATE configurations SET transmission_code = 'OTHER-CVT' WHERE public_id = '" + HATCH + "'");
        submitRefused(id,
                "DIRECT evidence is about " + HATCH + ", which this assessment does not cover and whose engine and "
                        + "transmission codes differ (cover it, or mark the evidence RELATED)",
                "ENGINE is SUPPORTED but has no verified technical or repeated independent DIRECT supporting "
                        + "evidence for " + SPORT);
    }

    @Test
    void aftermarketDirectEvidenceIsAboutACoveredConfiguration() throws Exception {
        int id = draft(db, "AFTERMARKET", SPORT);
        evidence(id, "COMMUNITY", HATCH, "DIRECT", "SUPPORTS", "ISOLATED", "REPORTED");

        submitRefused(id, "DIRECT evidence is about " + HATCH + ", which this assessment does not cover (cover it, or "
                + "mark the evidence RELATED)");
    }

    // --- Confidence, band and the cap (rubric version 1) ---

    @Test
    void theConfidenceLabelNeedsItsReasoning() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT);

        SQLException e = assertThrows(SQLException.class, () -> edit(id, "confidence_reasoning = '  '"));
        assertTrue(e.getMessage().contains("assessments_confidence_reasoning"), e.getMessage());
        edit(id, "confidence = NULL, confidence_reasoning = NULL");
        submitRefused(id, "no overall confidence (LOW, MEDIUM or HIGH, with its reasoning)");
    }

    @Test
    void aScoreOf90OrMoreNeedsTheHighConfidenceLabel() throws Exception {
        int id = draft(db, "RELIABILITY", 92, SPORT);   // the fixture: HIGH, band 90
        edit(id, "confidence = 'MEDIUM', band = 75");
        submitRefused(id, "the score is 92; a score of 90 or more needs the HIGH confidence label (confidence is "
                + "MEDIUM)");

        edit(id, "band = 90");
        submitRefused(id, "the 90-100 band needs the HIGH confidence label (confidence is MEDIUM)",
                "the score is 92; a score of 90 or more needs the HIGH confidence label (confidence is MEDIUM)");

        edit(id, "confidence = 'HIGH'");
        submit(db, id);
    }

    @Test
    void theCapAppliesToTheOwnersFinalScoreToo() throws Exception {
        int id = draft(db, "RELIABILITY", 85, SPORT);   // MEDIUM, band 75
        submit(db, id);

        SQLException e = assertThrows(SQLException.class, () -> transaction(db, OWNER, "SELECT approve_assessment("
                + id + ", '{\"ENGINE\": 95, \"TRANSMISSION\": 95, \"COOLING_SYSTEM\": 95, "
                + "\"ELECTRICAL_ARCHITECTURE\": 95, \"CHASSIS_AND_SUSPENSION\": 95, \"BRAKES\": 95, "
                + "\"MAINTENANCE_DEMANDS\": 95}')"));
        assertTrue(e.getMessage().contains("can't be APPROVED: the score is 95; a score of 90 or more needs the HIGH "
                + "confidence label (confidence is MEDIUM)"), e.getMessage());
        assertEquals("PROPOSED", query(db, "SELECT status FROM assessments WHERE id = " + id));
    }

    @Test
    void anOwnerWhoChangesTheConfidenceOnApprovalWritesWhy() throws Exception {
        int id = draft(db, "RELIABILITY", SPORT);
        submit(db, id);

        SQLException e = assertThrows(SQLException.class, () -> transaction(db, OWNER,
                "SELECT approve_assessment(" + id + ", '{}', 'LOW')"));
        assertTrue(e.getMessage().contains("changing the confidence from MEDIUM to LOW needs a written reason"),
                e.getMessage());

        transaction(db, "SELECT assessment_act_as('OWNER', 'test owner', 'test: one source is a duplicate')",
                "SELECT approve_assessment(" + id + ", '{}', 'LOW')");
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
