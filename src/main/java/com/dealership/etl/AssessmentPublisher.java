package com.dealership.etl;

import com.dealership.repository.RepositoryException;
import org.postgresql.util.PSQLException;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Array;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Publishes, withdraws and checks human-reviewed assessments (CURATION.md). The rules live in PostgreSQL (V3, V4):
 * {@code publish_assessment}, {@code withdraw_assessment}, {@code assessment_problems} and
 * {@code published_score_problems} do the work, each in one transaction; this class only names the owner
 * ({@code assessment_act_as}) in that same transaction and turns the database's refusals into
 * {@link IllegalStateException}s with its message.
 * <p>
 * Publishing copies an APPROVED assessment's final score, with its id, into {@code car_specs} for every configuration
 * it covers, and supersedes the earlier approved assessments it fully covers. Withdrawing clears the scores it
 * published (those cars become "not assessed", never 0). Both are refused outside a REAL or TEST catalogue.
 */
public class AssessmentPublisher {

    /** What was published. */
    public record Published(int assessmentId, String dimension, BigDecimal finalScore, int configurationsUpdated,
                            List<Integer> superseded) {}

    /** One inconsistency between the catalogue's scores and the assessment records. */
    public record ScoreProblem(String publicId, String dimension, String problem) {
        @Override
        public String toString() {
            return publicId + " " + dimension + ": " + problem;
        }
    }

    /**
     * An approved assessment that a configuration it covers doesn't show yet. Not an error: the shopper sees "not
     * assessed" or the earlier approved score. The reason says when it can't be published as it stands.
     */
    public record Waiting(String publicId, String dimension, int assessmentId, String reason) {
        @Override
        public String toString() {
            return publicId + " " + dimension + ": " + reason;
        }
    }

    /** PostgreSQL's SQLSTATE for RAISE EXCEPTION without its own code: a rule refused the change. */
    private static final String RAISED = "P0001";

    private final DataSource dataSource;

    public AssessmentPublisher(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * @param ownerName who is publishing, recorded with role OWNER on every status change it makes
     * @throws IllegalStateException if the database refuses (not approved, not valid, a partial overlap, the demo)
     */
    public Published publish(int assessmentId, String ownerName) {
        return asOwner(ownerName, null, "publish assessment " + assessmentId, conn -> {
            try (PreparedStatement stmt = conn.prepareStatement("SELECT * FROM publish_assessment(?)")) {
                stmt.setInt(1, assessmentId);
                try (ResultSet rs = stmt.executeQuery()) {
                    rs.next();
                    Array superseded = rs.getArray("superseded_ids");
                    return new Published(assessmentId, rs.getString("published_dimension"),
                            rs.getBigDecimal("published_score"), rs.getInt("configurations_updated"),
                            Arrays.asList((Integer[]) superseded.getArray()));
                }
            }
        });
    }

    /**
     * @return how many configurations' scores were cleared
     * @throws IllegalStateException if the database refuses (not approved, no reason, the demo)
     */
    public int withdraw(int assessmentId, String ownerName, String reason) {
        return asOwner(ownerName, reason, "withdraw assessment " + assessmentId, conn -> {
            try (PreparedStatement stmt = conn.prepareStatement("SELECT withdraw_assessment(?, ?)")) {
                stmt.setInt(1, assessmentId);
                stmt.setString(2, reason);
                try (ResultSet rs = stmt.executeQuery()) {
                    rs.next();
                    return rs.getInt(1);
                }
            }
        });
    }

    /** Why an assessment can't be submitted, approved or published; empty if nothing stands in the way. */
    public List<String> problems(int assessmentId) {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement("SELECT * FROM assessment_problems(?)")) {
            stmt.setInt(1, assessmentId);
            try (ResultSet rs = stmt.executeQuery()) {
                List<String> problems = new ArrayList<>();
                while (rs.next()) {
                    problems.add(rs.getString(1));
                }
                return problems;
            }
        } catch (SQLException e) {
            throw new RepositoryException("Failed to check assessment " + assessmentId, e);
        }
    }

    /** The consistency check: every published score a shopper could see that is wrong or unsupported. */
    public List<ScoreProblem> checkPublishedScores() {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement("SELECT * FROM published_score_problems()");
             ResultSet rs = stmt.executeQuery()) {
            List<ScoreProblem> problems = new ArrayList<>();
            while (rs.next()) {
                problems.add(new ScoreProblem(rs.getString("public_id"), rs.getString("dimension"),
                        rs.getString("problem")));
            }
            return problems;
        } catch (SQLException e) {
            throw new RepositoryException("Failed to check the published scores", e);
        }
    }

    /** Approved assessments not yet published for a configuration they cover (listed; not problems). */
    public List<Waiting> waitingToPublish() {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement("SELECT * FROM assessments_waiting_to_publish()");
             ResultSet rs = stmt.executeQuery()) {
            List<Waiting> waiting = new ArrayList<>();
            while (rs.next()) {
                waiting.add(new Waiting(rs.getString("public_id"), rs.getString("dimension"),
                        rs.getInt("assessment_id"), rs.getString("reason")));
            }
            return waiting;
        } catch (SQLException e) {
            throw new RepositoryException("Failed to list the assessments waiting to publish", e);
        }
    }

    private interface Work<T> {
        T run(Connection conn) throws SQLException;
    }

    /** Runs the work in one transaction with the owner named as the actor; a refusal changes nothing. */
    private <T> T asOwner(String ownerName, String note, String action, Work<T> work) {
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement stmt = conn.prepareStatement("SELECT assessment_act_as('OWNER', ?, ?)")) {
                    stmt.setString(1, ownerName);
                    stmt.setString(2, note);
                    stmt.execute();
                }
                T result = work.run(conn);
                conn.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            }
        } catch (PSQLException e) {
            if (RAISED.equals(e.getSQLState()) && e.getServerErrorMessage() != null) {
                throw new IllegalStateException(e.getServerErrorMessage().getMessage(), e);
            }
            throw new RepositoryException("Failed to " + action + " (nothing changed)", e);
        } catch (SQLException e) {
            throw new RepositoryException("Failed to " + action + " (nothing changed)", e);
        }
    }
}
