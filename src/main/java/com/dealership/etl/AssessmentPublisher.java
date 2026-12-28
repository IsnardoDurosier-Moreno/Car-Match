package com.dealership.etl;

import com.dealership.repository.RepositoryException;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * Publishes an owner-approved assessment (CURATION.md): copies its final score into {@code car_specs} for every trim
 * it covers, and marks any earlier approved assessment it replaces as SUPERSEDED. All in one transaction, with the
 * assessment row locked, so a half-published assessment can't exist.
 * <p>
 * Refused (nothing changes) when the assessment is not APPROVED, covers no trims, or would replace an earlier
 * approved assessment that also covers trims this one doesn't: that earlier assessment must be split or replaced
 * explicitly, otherwise some cars would keep a score whose record was superseded.
 */
public class AssessmentPublisher {

    /** What was published. */
    public record Published(int assessmentId, String dimension, int finalScore, int trimsUpdated,
                            List<Integer> superseded) {}

    private final DataSource dataSource;

    public AssessmentPublisher(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public Published publish(int assessmentId) {
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                Published result = publish(conn, assessmentId);
                conn.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new RepositoryException("Failed to publish assessment " + assessmentId + " (nothing changed)", e);
        }
    }

    private Published publish(Connection conn, int id) throws SQLException {
        String dimension;
        String status;
        Integer finalScore;
        // FOR UPDATE locks the row until commit, so two people can't publish or change it at the same time.
        try (PreparedStatement stmt = conn.prepareStatement(
                "SELECT dimension, status, final_score FROM assessments WHERE id = ? FOR UPDATE")) {
            stmt.setInt(1, id);
            try (ResultSet rs = stmt.executeQuery()) {
                if (!rs.next()) {
                    throw new IllegalStateException("No assessment with id " + id);
                }
                dimension = rs.getString("dimension");
                status = rs.getString("status");
                finalScore = rs.getObject("final_score", Integer.class);
            }
        }
        if (!"APPROVED".equals(status)) {
            throw new IllegalStateException("Assessment " + id + " is " + status
                    + "; only an APPROVED assessment can be published");
        }

        List<Integer> trims = ints(conn, "SELECT trim_id FROM assessment_trims WHERE assessment_id = ?", id);
        if (trims.isEmpty()) {
            throw new IllegalStateException("Assessment " + id + " covers no trims (add rows to assessment_trims)");
        }

        // Earlier approved assessments of the same dimension that share a trim with this one.
        List<Integer> overlapping = ints(conn, """
                SELECT DISTINCT a.id FROM assessments a JOIN assessment_trims at ON at.assessment_id = a.id
                WHERE a.status = 'APPROVED' AND a.dimension = ? AND a.id <> ?
                  AND at.trim_id IN (SELECT trim_id FROM assessment_trims WHERE assessment_id = ?)
                ORDER BY a.id""", dimension, id, id);
        for (int other : overlapping) {
            List<Integer> notCovered = ints(conn, """
                    SELECT trim_id FROM assessment_trims WHERE assessment_id = ?
                    EXCEPT SELECT trim_id FROM assessment_trims WHERE assessment_id = ?""", other, id);
            if (!notCovered.isEmpty()) {
                throw new IllegalStateException("Approved assessment " + other + " also covers trims "
                        + notCovered + " that assessment " + id + " does not; replace or split it explicitly");
            }
        }

        // The column comes from the dimension, which a CHECK constraint limits to two values; never from input.
        String column = switch (dimension) {
            case "RELIABILITY" -> "reliability_score";
            case "AFTERMARKET" -> "aftermarket_support";
            default -> throw new IllegalStateException("Unknown dimension " + dimension);
        };
        int updated;
        try (PreparedStatement stmt = conn.prepareStatement("UPDATE car_specs SET " + column + " = ? "
                + "WHERE trim_id IN (SELECT trim_id FROM assessment_trims WHERE assessment_id = ?)")) {
            stmt.setInt(1, finalScore);
            stmt.setInt(2, id);
            updated = stmt.executeUpdate();
        }
        for (int other : overlapping) {
            try (PreparedStatement stmt = conn.prepareStatement(
                    "UPDATE assessments SET status = 'SUPERSEDED' WHERE id = ?")) {
                stmt.setInt(1, other);
                stmt.executeUpdate();
            }
        }
        return new Published(id, dimension, finalScore, updated, overlapping);
    }

    private static List<Integer> ints(Connection conn, String sql, Object... values) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                stmt.setObject(i + 1, values[i]);
            }
            try (ResultSet rs = stmt.executeQuery()) {
                List<Integer> result = new ArrayList<>();
                while (rs.next()) {
                    result.add(rs.getInt(1));
                }
                return result;
            }
        }
    }
}
