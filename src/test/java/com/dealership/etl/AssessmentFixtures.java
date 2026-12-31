package com.dealership.etl;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Builds assessment records the way a person would (V3, V4, V6): inside one transaction, name the actor, insert a
 * DRAFT, then change its status. All values are made up for tests.
 * <p>
 * {@link #draft} is complete and valid under rubric version 1 (it can be submitted and approved as it is): every area
 * LIMITED with a MIXED conclusion, the same proposed score and one finding backed by an isolated, direct, reported
 * source for each covered configuration; all six confidence factors; a confidence label with reasoning; a band.
 * Reliability drafts specify the test engine and transmission code, so call {@link #givePowertrainCodes} first.
 * {@link #bareDraft} is only the assessment row and its coverage.
 */
final class AssessmentFixtures {

    static final String RESEARCHER = "SELECT assessment_act_as('RESEARCHER', 'test researcher')";
    static final String OWNER = "SELECT assessment_act_as('OWNER', 'test owner')";

    static final String[] RELIABILITY_AREAS = {"ENGINE", "TRANSMISSION", "COOLING_SYSTEM", "ELECTRICAL_ARCHITECTURE",
            "CHASSIS_AND_SUSPENSION", "BRAKES", "MAINTENANCE_DEMANDS"};
    static final String[] AFTERMARKET_AREAS = {"PERFORMANCE_PARTS", "COSMETIC_PARTS", "FUNCTIONAL_PARTS",
            "INDEPENDENT_MANUFACTURERS", "REPLACEMENT_PARTS", "COMMUNITY", "DOCUMENTATION", "TUNING_SUPPORT"};
    static final String[] FACTORS = {"INDEPENDENCE", "QUALITY", "RECENCY", "APPLICABILITY", "CONFLICTS", "GAPS"};

    /** The test engine's code and the test transmission code every configuration gets. */
    static final String ENGINE_CODE = "TEST1";
    static final String TRANSMISSION_CODE = "TEST-CVT";

    private AssessmentFixtures() {
    }

    /**
     * Runs the statements in one transaction (all or nothing) and returns the first value of the last statement that
     * returned rows, or null.
     */
    static String transaction(DataSource db, String... statements) throws SQLException {
        try (Connection c = db.getConnection()) {
            c.setAutoCommit(false);
            try (Statement stmt = c.createStatement()) {
                String last = null;
                for (String sql : statements) {
                    if (stmt.execute(sql)) {
                        try (ResultSet rs = stmt.getResultSet()) {
                            last = rs.next() ? rs.getString(1) : null;
                        }
                    }
                }
                c.commit();
                return last;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        }
    }

    /**
     * Gives every configuration the engine (Test, TEST1) and the transmission code TEST-CVT, so a reliability scope
     * can specify both codes (rubric version 1 requires them).
     */
    static void givePowertrainCodes(DataSource db) throws SQLException {
        transaction(db, "INSERT INTO engines (builder, engine_code) VALUES ('Test', '" + ENGINE_CODE
                        + "') ON CONFLICT DO NOTHING",
                "UPDATE configurations SET engine_id = (SELECT id FROM engines WHERE engine_code = '" + ENGINE_CODE
                        + "'), transmission_code = '" + TRANSMISSION_CODE + "'");
    }

    /**
     * An INSERT for a DRAFT model-year-2024 assessment with a complete scope for aftermarket (engine ANY, CVT, FWD,
     * one generation); a reliability draft still needs its engine and code ({@link #draft} adds them).
     */
    static String insertDraft(String dimension) {
        String generation = "AFTERMARKET".equals(dimension) ? "'test: one generation'" : "NULL";
        return "INSERT INTO assessments (dimension, title, year_from, year_to, generation_note, engine_scope, "
                + "engine_scope_note, transmission_scope, transmission, drivetrain_scope, drivetrain, confidence, "
                + "confidence_reasoning, summary, methodology_version) VALUES ('" + dimension
                + "', 'test configuration', 2024, 2024, " + generation + ", 'ANY', 'test: every engine', "
                + "'SPECIFIED', 'CVT', 'SPECIFIED', 'FWD', 'MEDIUM', 'test reasoning', 'test summary', '1') "
                + "RETURNING id";
    }

    /** Only the assessment row and its coverage, created by the test researcher; returns its id. */
    static int bareDraft(DataSource db, String dimension, String... publicIds) throws SQLException {
        int id = Integer.parseInt(transaction(db, RESEARCHER, insertDraft(dimension)));
        for (String publicId : publicIds) {
            transaction(db, "INSERT INTO assessment_configurations SELECT " + id + ", id FROM configurations "
                    + "WHERE public_id = '" + publicId + "'");
        }
        return id;
    }

    /** The band a score falls into, by its lowest score: the band a careful reviewer would choose. */
    static int bandFor(double score) {
        for (int band : new int[] {90, 75, 60, 40, 20}) {
            if (score >= band) {
                return band;
            }
        }
        return 1;
    }

    /** A complete, valid DRAFT whose every area has the proposed score 70. */
    static int draft(DataSource db, String dimension, String... publicIds) throws SQLException {
        return draft(db, dimension, 70, publicIds);
    }

    /**
     * A complete, valid DRAFT whose every area has the given proposed score (so the calculated score is that score).
     * Reliability: the test engine and transmission code SPECIFIED, CVT, FWD. Aftermarket: any engine (justified),
     * CVT, FWD. A score of 90 or more gets the HIGH label (the cap); anything lower, MEDIUM.
     */
    static int draft(DataSource db, String dimension, int areaScore, String... publicIds) throws SQLException {
        int id = bareDraft(db, dimension, publicIds);
        String where = " WHERE id = " + id;
        if ("RELIABILITY".equals(dimension)) {
            transaction(db, "UPDATE assessments SET engine_scope = 'SPECIFIED', engine_scope_note = NULL, "
                    + "engine_id = (SELECT id FROM engines WHERE engine_code = '" + ENGINE_CODE + "'), "
                    + "transmission_code = '" + TRANSMISSION_CODE + "'" + where);
        }
        transaction(db, "UPDATE assessments SET band = " + bandFor(areaScore)
                + (areaScore >= 90 ? ", confidence = 'HIGH'" : "") + where);
        transaction(db, "INSERT INTO sources (url, title, source_kind, accessed_on) VALUES ('https://example.org/"
                + "assessment-" + id + "', 'test source', 'FORUM', '2026-12-31')");
        String[] areas = "RELIABILITY".equals(dimension) ? RELIABILITY_AREAS : AFTERMARKET_AREAS;
        for (String area : areas) {
            transaction(db,
                    "INSERT INTO research_areas (assessment_id, dimension, area, status, conclusion, summary, "
                            + "proposed_score) VALUES (" + id + ", '" + dimension + "', '" + area + "', 'LIMITED', "
                            + "'MIXED', 'test: researched', " + areaScore + ")",
                    "INSERT INTO findings (research_area_id, statement) SELECT id, 'test finding' FROM research_areas "
                            + "WHERE assessment_id = " + id + " AND area = '" + area + "'",
                    "INSERT INTO finding_evidence (finding_id, source_id, configuration_id, relation, direction, "
                            + "evidence_kind, basis) SELECT (SELECT max(id) FROM findings), "
                            + "(SELECT id FROM sources WHERE url = 'https://example.org/assessment-" + id + "'), "
                            + "ac.configuration_id, 'DIRECT', 'SUPPORTS', 'ISOLATED', 'REPORTED' "
                            + "FROM assessment_configurations ac WHERE ac.assessment_id = " + id);
        }
        for (String factor : FACTORS) {
            transaction(db, "INSERT INTO confidence_factors VALUES (" + id + ", '" + factor
                    + "', 'UNKNOWN', 'test note')");
        }
        return id;
    }

    static void submit(DataSource db, int id) throws SQLException {
        transaction(db, RESEARCHER, "UPDATE assessments SET status = 'PROPOSED' WHERE id = " + id);
    }

    /** The owner's decision on a PROPOSED assessment: REJECTED or RETURNED. */
    static void decide(DataSource db, int id, String status) throws SQLException {
        transaction(db, OWNER, "UPDATE assessments SET status = '" + status + "' WHERE id = " + id);
    }

    /** The owner approves the proposed area scores as they are; returns the calculated final score. */
    static String approve(DataSource db, int id) throws SQLException {
        return transaction(db, OWNER, "SELECT approve_assessment(" + id + ")");
    }

    /** Created complete with every area scored {@code areaScore}, submitted, and approved; returns its id. */
    static int approved(DataSource db, String dimension, int areaScore, String... publicIds) throws SQLException {
        int id = draft(db, dimension, areaScore, publicIds);
        submit(db, id);
        approve(db, id);
        return id;
    }
}
