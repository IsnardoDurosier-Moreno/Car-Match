package com.dealership.config;

import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;

import javax.sql.DataSource;
import java.sql.Array;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Optional;

/**
 * What kind of catalogue a database holds (decision D6), stored once in {@code catalogue_info} by
 * {@code DatabaseMain init} and never changed afterwards (a trigger refuses it):
 * <ul>
 *   <li>{@link Kind#REAL}: the real catalogue, {@code car_dealership}. Starts empty; only curated data and approved
 *       assessments go in.</li>
 *   <li>{@link Kind#DEMO}: the made-up fixtures, {@code car_dealership_demo}. Rebuilt by {@code recreate-demo}.</li>
 *   <li>{@link Kind#TEST}: a throwaway test database (name ends in {@code _test}).</li>
 * </ul>
 * The rules themselves live in PostgreSQL ({@code require_catalogue_kind}, migration V2), so a psql script gets the
 * same refusal as Java. Each writer calls {@link #require} inside its own transaction, before writing anything.
 */
public final class CatalogueInfo {

    public enum Kind { REAL, DEMO, TEST }

    private CatalogueInfo() {
    }

    /** The database's kind, or empty if {@code DatabaseMain init} has not been run on it yet. */
    public static Optional<Kind> read(DataSource dataSource) {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement("SELECT kind FROM catalogue_info");
             ResultSet rs = stmt.executeQuery()) {
            return rs.next() ? Optional.of(Kind.valueOf(rs.getString(1))) : Optional.empty();
        } catch (SQLException e) {
            throw new IllegalStateException("Could not read the database's catalogue kind: " + e.getMessage(), e);
        }
    }

    /**
     * Sets the database's kind, once. Refused if it is already set, even to the same kind, and when the kind does not
     * fit the database's name: TEST only on a name ending in {@code _test}; REAL never there and never on
     * {@value DatabaseConfig#DEMO_DATABASE}; DEMO never on {@value DatabaseConfig#REAL_DATABASE} (DEMO is allowed on a
     * {@code _test} name, so the tests can rebuild a demo database of their own).
     *
     * @throws IllegalStateException if the kind is already set or does not fit the name
     */
    public static void init(DataSource dataSource, Kind kind) {
        String name = currentDatabase(dataSource);
        if (!fitsName(kind, name)) {
            throw new IllegalStateException("Refused: " + name + " can't be a " + kind + " catalogue (TEST only on "
                    + "names ending in _test, REAL never there; " + DatabaseConfig.REAL_DATABASE + " is never DEMO, "
                    + DatabaseConfig.DEMO_DATABASE + " is never REAL)");
        }
        Optional<Kind> current = read(dataSource);
        if (current.isPresent()) {
            throw new IllegalStateException("This database is already a " + current.get()
                    + " catalogue; a database keeps its kind for life");
        }
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement("INSERT INTO catalogue_info (kind) VALUES (?)")) {
            stmt.setString(1, kind.name());
            stmt.executeUpdate();
        } catch (SQLException e) {
            // e.g. two inits at the same moment: the primary key lets only one row in
            throw new IllegalStateException("Could not set the catalogue kind: " + e.getMessage(), e);
        }
    }

    /**
     * Refuses {@code action} unless the database's kind is one of {@code allowed}. Call it on the connection that
     * will do the writing, inside its transaction.
     *
     * @return the database's kind
     * @throws IllegalStateException with PostgreSQL's explanation, if refused or the kind is not set
     */
    public static Kind require(Connection conn, String action, Kind... allowed) {
        try (PreparedStatement stmt = conn.prepareStatement("SELECT require_catalogue_kind(?, VARIADIC ?)")) {
            stmt.setString(1, action);
            Array kinds = conn.createArrayOf("text", Arrays.stream(allowed).map(Kind::name).toArray());
            stmt.setArray(2, kinds);
            try (ResultSet rs = stmt.executeQuery()) {
                rs.next();
                return Kind.valueOf(rs.getString(1));
            }
        } catch (SQLException e) {
            throw new IllegalStateException(serverMessage(e), e);
        }
    }

    /** {@link #require} on a connection of its own, for commands that check once at startup. */
    public static Kind require(DataSource dataSource, String action, Kind... allowed) {
        try (Connection conn = dataSource.getConnection()) {
            return require(conn, action, allowed);
        } catch (SQLException e) {
            throw new IllegalStateException("Could not check the catalogue kind: " + e.getMessage(), e);
        }
    }

    /** The naming rules of {@link #init}, on their own so they can be tested without creating such databases. */
    static boolean fitsName(Kind kind, String name) {
        boolean testName = name.endsWith("_test");
        return switch (kind) {
            case TEST -> testName;
            case REAL -> !testName && !name.equals(DatabaseConfig.DEMO_DATABASE);
            case DEMO -> !name.equals(DatabaseConfig.REAL_DATABASE);
        };
    }

    private static String currentDatabase(DataSource dataSource) {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement("SELECT current_database()");
             ResultSet rs = stmt.executeQuery()) {
            rs.next();
            return rs.getString(1);
        } catch (SQLException e) {
            throw new IllegalStateException("Could not read the database's name: " + e.getMessage(), e);
        }
    }

    /** PostgreSQL's own sentence and hint, without the driver's "ERROR:" prefix and "Where:" trace. */
    private static String serverMessage(SQLException e) {
        if (e instanceof PSQLException pg && pg.getServerErrorMessage() != null) {
            ServerErrorMessage server = pg.getServerErrorMessage();
            String hint = server.getHint();
            return server.getMessage() + (hint == null ? "" : " (" + hint + ")");
        }
        return e.getMessage();
    }
}
