package com.dealership.etl;

import com.dealership.config.CatalogueInfo;
import com.dealership.config.CatalogueInfo.Kind;
import com.dealership.repository.RepositoryException;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * Publishes an owner-approved assessment (CURATION.md): copies its final score into {@code car_specs} for every
 * configuration it covers ({@code assessment_configurations}), and marks any earlier approved assessment it replaces as
 * SUPERSEDED. All in one transaction, with the assessment row locked, so a half-published assessment can't exist.
 * <p>
 * Publishing is the owner's act: the owner's name is recorded (as {@code assessment_act_as('OWNER', name, note)},
 * V3) on every status change it makes, and the database refuses a supersession without it.
 * <p>
 * Refused (nothing changes) when the database is not a REAL or TEST catalogue (the demo's scores are made up and
 * have no assessments), when the assessment is not APPROVED, covers no configurations, or would replace an earlier
 * approved assessment that also covers configurations this one doesn't: that earlier assessment must be split or
 * replaced explicitly, otherwise some cars would keep a score whose record was superseded.
 */
public class AssessmentPublisher {

    /** What was published. */
    public record Published(int assessmentId, String dimension, int finalScore, int configurationsUpdated,
                            List<Integer> superseded) {}

    private final DataSource dataSource;

    public AssessmentPublisher(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * @param ownerName who is publishing, recorded with role OWNER in {@code assessment_events}
     */
    public Published publish(int assessmentId, String ownerName) {
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                Published result = publish(conn, assessmentId, ownerName);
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

    private Published publish(Connection conn, int id, String ownerName) throws SQLException {
        CatalogueInfo.require(conn, "publishing an assessment", Kind.REAL, Kind.TEST);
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

        List<Integer> covered = ints(conn,
                "SELECT configuration_id FROM assessment_configurations WHERE assessment_id = ?", id);
        if (covered.isEmpty()) {
            throw new IllegalStateException("Assessment " + id
                    + " covers no configurations (add rows to assessment_configurations)");
        }

        // Earlier approved assessments of the same dimension that share a configuration with this one.
        List<Integer> overlapping = ints(conn, """
                SELECT DISTINCT a.id FROM assessments a JOIN assessment_configurations ac ON ac.assessment_id = a.id
                WHERE a.status = 'APPROVED' AND a.dimension = ? AND a.id <> ?
                  AND ac.configuration_id IN
                      (SELECT configuration_id FROM assessment_configurations WHERE assessment_id = ?)
                ORDER BY a.id""", dimension, id, id);
        for (int other : overlapping) {
            List<String> notCovered = strings(conn, """
                    SELECT c.public_id FROM configurations c WHERE c.id IN (
                        SELECT configuration_id FROM assessment_configurations WHERE assessment_id = ?
                        EXCEPT SELECT configuration_id FROM assessment_configurations WHERE assessment_id = ?)
                    ORDER BY c.public_id COLLATE "C\"""", other, id);
            if (!notCovered.isEmpty()) {
                throw new IllegalStateException("Approved assessment " + other + " also covers configurations "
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
                + "WHERE configuration_id IN "
                + "(SELECT configuration_id FROM assessment_configurations WHERE assessment_id = ?)")) {
            stmt.setInt(1, finalScore);
            stmt.setInt(2, id);
            updated = stmt.executeUpdate();
        }
        for (int other : overlapping) {
            // The actor lasts until this transaction ends; the database logs the change with it (V3).
            try (PreparedStatement stmt = conn.prepareStatement("SELECT assessment_act_as('OWNER', ?, ?)")) {
                stmt.setString(1, ownerName);
                stmt.setString(2, "superseded by assessment " + id);
                stmt.execute();
            }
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

    private static List<String> strings(Connection conn, String sql, Object... values) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                stmt.setObject(i + 1, values[i]);
            }
            try (ResultSet rs = stmt.executeQuery()) {
                List<String> result = new ArrayList<>();
                while (rs.next()) {
                    result.add(rs.getString(1));
                }
                return result;
            }
        }
    }
}
