package com.dealership.etl;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Builds assessment records the way a person would (V3): inside one transaction, name the actor, insert a DRAFT,
 * then change its status. All values are made up for tests.
 */
final class AssessmentFixtures {

    static final String RESEARCHER = "SELECT assessment_act_as('RESEARCHER', 'test researcher')";
    static final String OWNER = "SELECT assessment_act_as('OWNER', 'test owner')";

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

    /** An INSERT for a DRAFT assessment with a complete scope (engine ANY, transmission CVT, drivetrain FWD). */
    static String insertDraft(String dimension) {
        return "INSERT INTO assessments (dimension, title, year_from, year_to, engine_scope, engine_scope_note, "
                + "transmission_scope, transmission, drivetrain_scope, drivetrain, proposed_score, confidence, "
                + "summary, methodology_version) VALUES ('" + dimension + "', 'test configuration', 2024, 2024, "
                + "'ANY', 'test: every engine', 'SPECIFIED', 'CVT', 'SPECIFIED', 'FWD', 70, 'MEDIUM', "
                + "'test summary', 'test-v0') RETURNING id";
    }

    /** A DRAFT covering the given configurations, created by the test researcher; returns its id. */
    static int draft(DataSource db, String dimension, String... publicIds) throws SQLException {
        int id = Integer.parseInt(transaction(db, RESEARCHER, insertDraft(dimension)));
        for (String publicId : publicIds) {
            transaction(db, "INSERT INTO assessment_configurations SELECT " + id + ", id FROM configurations "
                    + "WHERE public_id = '" + publicId + "'");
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

    /** Created, submitted, and approved by the owner with the given score; returns its id. */
    static int approved(DataSource db, String dimension, int finalScore, String... publicIds) throws SQLException {
        int id = draft(db, dimension, publicIds);
        submit(db, id);
        approve(db, id, finalScore);
        return id;
    }
}
