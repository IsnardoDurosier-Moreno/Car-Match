package com.dealership.config;

import com.dealership.config.DatabaseConfig.DbSettings;
import org.postgresql.copy.CopyManager;
import org.postgresql.core.BaseConnection;
import org.postgresql.ds.PGSimpleDataSource;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Optional;

/**
 * The demo catalogue: the made-up fixtures in {@code db/cars.csv} (made-up prices and scores, no assessments), kept in
 * {@code car_dealership_demo} so they never mix with the real catalogue (decision D6).
 * <ul>
 *   <li>{@link #loadFixtures} loads them the same way {@code load_seed.sql} does in psql: staging table, COPY,
 *       normalize. {@code seed_cars.sql} itself refuses to run unless the database is a DEMO or TEST catalogue.</li>
 *   <li>{@link #recreate} rebuilds a demo database from nothing: drop, create, migrate, mark DEMO, load. It refuses
 *       to drop a database that is not already a DEMO catalogue (or completely empty), and, unless forced, one that
 *       holds fuel-economy mappings: proposals and approvals are human work that re-importing can't recreate
 *       (owner, 2026-12-30).</li>
 * </ul>
 */
public final class DemoCatalogue {

    private DemoCatalogue() {
    }

    /**
     * Loads the fixtures into a migrated DEMO or TEST database, in the caller's transaction if one is open, otherwise
     * in a transaction of its own, so a failure in any step leaves nothing half-loaded. {@code seed_cars.sql} allows the
     * made-up fixture scores only until its transaction ends ({@code allow_fixture_scores}, V4); the script is sent as
     * one statement, which PostgreSQL runs as one implicit transaction anyway, and the explicit transaction here keeps
     * that true without depending on the driver.
     * psql's {@code \copy} isn't available over JDBC, so the CSV goes through the driver's COPY API.
     */
    public static void loadFixtures(Connection conn) throws SQLException {
        if (!conn.getAutoCommit()) {
            loadFixturesInTransaction(conn);
            return;
        }
        conn.setAutoCommit(false);
        try {
            loadFixturesInTransaction(conn);
            conn.commit();
        } catch (SQLException | RuntimeException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(true);
        }
    }

    private static void loadFixturesInTransaction(Connection conn) throws SQLException {
        execute(conn, "db/seed_staging.sql");
        try (Reader csv = new InputStreamReader(resource("db/cars.csv"), StandardCharsets.UTF_8)) {
            new CopyManager(conn.unwrap(BaseConnection.class))
                    .copyIn("COPY car_seed FROM STDIN WITH (FORMAT csv, HEADER true)", csv);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read db/cars.csv", e);
        }
        execute(conn, "db/seed_cars.sql");
    }

    /**
     * Drops and rebuilds the database named in {@code target}: create, migrate, set its kind to DEMO, load the
     * fixtures. Nothing is dropped unless the existing database is a DEMO catalogue or has no tables at all.
     *
     * @return how many cars (configurations) the rebuilt database holds
     * @throws IllegalStateException if the existing database is anything else, or holds fuel-economy mappings (it is
     *                               left untouched)
     */
    public static int recreate(DbSettings target) throws SQLException {
        return recreate(target, false);
    }

    /**
     * Like {@link #recreate(DbSettings)}; with {@code force}, a DEMO catalogue that holds fuel-economy mappings is
     * dropped too (they are lost). Never anything that is not a DEMO catalogue.
     */
    public static int recreate(DbSettings target, boolean force) throws SQLException {
        String name = target.database();
        if (name.equals(DatabaseConfig.REAL_DATABASE)) {
            throw new IllegalStateException("recreate-demo never touches " + name + ", the real catalogue");
        }
        DbSettings server = target.withDatabase("postgres");
        try (Connection admin = DriverManager.getConnection(server.jdbcUrl(), server.username(), server.password());
             Statement stmt = admin.createStatement()) {
            if (exists(admin, name)) {
                requireDroppable(target, force);
                stmt.execute("DROP DATABASE " + name + " WITH (FORCE)");   // name checked: [a-z_]+ (DbSettings)
            }
            stmt.execute("CREATE DATABASE " + name);
        }

        DataSource demo = dataSource(target);
        new DatabaseMigrations(demo).migrate();
        CatalogueInfo.init(demo, CatalogueInfo.Kind.DEMO);
        try (Connection conn = demo.getConnection()) {
            conn.setAutoCommit(false);
            try {
                loadFixtures(conn);
                conn.commit();
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            }
            try (Statement stmt = conn.createStatement();
                 ResultSet rs = stmt.executeQuery("SELECT count(*) FROM configurations")) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    /**
     * Refuses unless the database is a DEMO catalogue or has no tables at all; and, unless forced, if it holds
     * fuel-economy mappings (V5).
     */
    private static void requireDroppable(DbSettings target, boolean force) throws SQLException {
        DataSource existing = dataSource(target);
        try (Connection conn = existing.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(
                     "SELECT count(*) FROM information_schema.tables WHERE table_schema = 'public'")) {
            rs.next();
            if (rs.getInt(1) == 0) {
                return;
            }
        }
        Optional<CatalogueInfo.Kind> kind;
        try {
            kind = CatalogueInfo.read(existing);
        } catch (IllegalStateException e) {
            kind = Optional.empty();            // tables, but no catalogue_info: built before V2, or not by us
        }
        if (kind.orElse(null) != CatalogueInfo.Kind.DEMO) {
            throw new IllegalStateException(target.database() + " exists and is "
                    + kind.map(k -> "a " + k + " catalogue").orElse("not marked as a DEMO catalogue")
                    + "; refusing to drop it. Check what it holds and drop it yourself if it is disposable.");
        }
        int mappings = fuelEconomyMappings(existing);
        if (mappings > 0 && !force) {
            throw new IllegalStateException(target.database() + " holds " + mappings + " fuel-economy mapping(s) "
                    + "(proposals or decisions), which a rebuild would lose and re-importing can't recreate; "
                    + "refusing to drop it. Run recreate-demo --force to drop them anyway.");
        }
    }

    /** How many fuel-economy mappings the database holds; 0 before V5 (no such table). */
    private static int fuelEconomyMappings(DataSource existing) throws SQLException {
        try (Connection conn = existing.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT CASE WHEN to_regclass('public.fuel_economy_mappings') IS NULL "
                     + "THEN 0 ELSE (SELECT count(*) FROM fuel_economy_mappings) END")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private static boolean exists(Connection admin, String name) throws SQLException {
        try (PreparedStatement stmt = admin.prepareStatement("SELECT 1 FROM pg_database WHERE datname = ?")) {
            stmt.setString(1, name);
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static DataSource dataSource(DbSettings settings) {
        PGSimpleDataSource dataSource = new PGSimpleDataSource();
        dataSource.setURL(settings.jdbcUrl());
        dataSource.setUser(settings.username());
        dataSource.setPassword(settings.password());
        return dataSource;
    }

    /** Sends a classpath SQL file to PostgreSQL whole; the driver handles multiple statements and comments. */
    private static void execute(Connection conn, String path) throws SQLException {
        try (InputStream in = resource(path); Statement stmt = conn.createStatement()) {
            stmt.execute(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + path, e);
        }
    }

    private static InputStream resource(String path) {
        InputStream in = DemoCatalogue.class.getClassLoader().getResourceAsStream(path);
        if (in == null) {
            throw new IllegalStateException("Missing classpath resource " + path);
        }
        return in;
    }
}
