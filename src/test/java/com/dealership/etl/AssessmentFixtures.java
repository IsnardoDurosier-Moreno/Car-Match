package com.dealership.etl;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Builds assessment records the way a person would (V3, V4): inside one transaction, name the actor, insert a DRAFT,
 * then change its status. All values are made up for tests.
 * <p>
 * {@link #draft} is complete and valid (it can be submitted and approved as it is): all research areas recorded as
 * NOT_ASSESSED, all six confidence factors, a confidence label with reasoning. Reliability drafts specify the test
 * engine, so call {@link #giveTestEngine} first. {@link #bareDraft} is only the assessment row and its coverage.
 */
final class AssessmentFixtures {

    static final String RESEARCHER = "SELECT assessment_act_as('RESEARCHER', 'test researcher')";
    static final String OWNER = "SELECT assessment_act_as('OWNER', 'test owner')";

    static final String[] RELIABILITY_AREAS = {"RECURRING_PROBLEMS", "SEVERITY_AND_REPAIR_COST",
            "AFFECTED_SCOPE_AND_FIXES", "LONG_TERM_OWNERSHIP"};
    static final String[] AFTERMARKET_AREAS = {"PERFORMANCE_PARTS", "COSMETIC_PARTS", "FUNCTIONAL_PARTS",
            "INDEPENDENT_MANUFACTURERS", "REPLACEMENT_PARTS", "COMMUNITY", "DOCUMENTATION", "TUNING_SUPPORT"};
    static final String[] FACTORS = {"INDEPENDENCE", "QUALITY", "RECENCY", "APPLICABILITY", "CONFLICTS", "GAPS"};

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

    /** Gives every configuration the engine (Test, TEST1), so a reliability scope can specify it. */
    static void giveTestEngine(DataSource db) throws SQLException {
        transaction(db, "INSERT INTO engines (builder, engine_code) VALUES ('Test', 'TEST1') ON CONFLICT DO NOTHING",
                "UPDATE configurations SET engine_id = (SELECT id FROM engines WHERE engine_code = 'TEST1')");
    }

    /** An INSERT for a DRAFT assessment with a complete scope (engine ANY, transmission CVT, drivetrain FWD). */
    static String insertDraft(String dimension) {
        return "INSERT INTO assessments (dimension, title, year_from, year_to, engine_scope, engine_scope_note, "
                + "transmission_scope, transmission, drivetrain_scope, drivetrain, proposed_score, confidence, "
                + "confidence_reasoning, summary, methodology_version) VALUES ('" + dimension
                + "', 'test configuration', 2024, 2024, 'ANY', 'test: every engine', 'SPECIFIED', 'CVT', "
                + "'SPECIFIED', 'FWD', 70, 'MEDIUM', 'test reasoning', 'test summary', 'test-v0') RETURNING id";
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

    /**
     * A complete, valid DRAFT. Reliability: the test engine SPECIFIED, CVT without a code (with the written
     * justification), FWD. Aftermarket: any engine (justified), CVT, FWD.
     */
    static int draft(DataSource db, String dimension, String... publicIds) throws SQLException {
        int id = bareDraft(db, dimension, publicIds);
        String where = " WHERE id = " + id;
        if ("RELIABILITY".equals(dimension)) {
            transaction(db, "UPDATE assessments SET engine_scope = 'SPECIFIED', engine_scope_note = NULL, "
                    + "engine_id = (SELECT id FROM engines WHERE engine_code = 'TEST1'), "
                    + "transmission_scope_note = 'test: the CVT type identifies the only variant'" + where);
        }
        String[] areas = "RELIABILITY".equals(dimension) ? RELIABILITY_AREAS : AFTERMARKET_AREAS;
        for (String area : areas) {
            transaction(db, "INSERT INTO research_areas (assessment_id, dimension, area, status, summary) VALUES ("
                    + id + ", '" + dimension + "', '" + area + "', 'NOT_ASSESSED', 'test: not researched')");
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

    static void approve(DataSource db, int id, int finalScore) throws SQLException {
        transaction(db, OWNER, "UPDATE assessments SET status = 'APPROVED', final_score = " + finalScore
                + " WHERE id = " + id);
    }

    /** Created complete, submitted, and approved by the owner with the given score; returns its id. */
    static int approved(DataSource db, String dimension, int finalScore, String... publicIds) throws SQLException {
        int id = draft(db, dimension, publicIds);
        submit(db, id);
        approve(db, id, finalScore);
        return id;
    }
}
