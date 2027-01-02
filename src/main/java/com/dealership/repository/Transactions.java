package com.dealership.repository;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;

/**
 * Runs a piece of work as one transaction, by hand (owner, 2027-01-02: Stage 7 item 3; ARCHITECTURE.md,
 * transactions walkthrough, section 7). The pattern of {@code CatalogueLoader.load}, written once:
 * <ol>
 *   <li>borrow one {@link Connection} and turn autocommit off, so nothing is visible until the commit;</li>
 *   <li>run the work, which passes that same connection to every repository call (a transaction belongs to one
 *       connection: a second {@code getConnection()} would be a second transaction);</li>
 *   <li>commit if the work returned; roll back if it threw anything, then rethrow.</li>
 * </ol>
 * <pre>{@code
 * StoredProfile saved = transactions.inTransaction(conn -> profiles.create(conn, user, "Weekend car", prefs));
 * }</pre>
 * An {@link SQLException} reaches the caller as a {@link RepositoryException} (a database failure); any other
 * exception, such as {@link ProfileNameTakenException}, reaches it unchanged. Either way nothing the work wrote is
 * kept. Plain Java, no Spring (ARCHITECTURE.md, design decision 1).
 */
public class Transactions {

    /** What runs inside the transaction. It may throw SQLException; the runner rolls back and wraps it. */
    @FunctionalInterface
    public interface Work<T> {
        T run(Connection conn) throws SQLException;
    }

    private final DataSource dataSource;

    public Transactions(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * @return what the work returned, once committed
     * @throws RepositoryException if the database failed (nothing was written)
     */
    public <T> T inTransaction(Work<T> work) {
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                T result = work.run(conn);
                conn.commit();
                return result;
            } catch (Throwable failure) {
                // Anything at all: an SQL error, a refusal, a Java bug, even an Error. "Precise rethrow": the
                // compiler knows only SQLException and unchecked exceptions can arrive here.
                rollBack(conn, failure);
                throw failure;
            }
        } catch (SQLException e) {
            throw new RepositoryException("A database transaction failed and was rolled back (nothing was written)", e);
        }
    }

    /** A rollback that fails itself is attached to the first failure, which stays the one reported. */
    private static void rollBack(Connection conn, Throwable failure) {
        try {
            conn.rollback();
        } catch (SQLException rollbackFailure) {
            failure.addSuppressed(rollbackFailure);
        }
    }
}
