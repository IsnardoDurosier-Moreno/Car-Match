package com.dealership.repository;

import com.dealership.config.DatabaseMigrations;
import org.postgresql.copy.CopyManager;
import org.postgresql.core.BaseConnection;
import org.postgresql.ds.PGSimpleDataSource;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * A throwaway PostgreSQL database for tests, {@value #NAME}, shared by all database tests in one run.
 * <p>
 * Connection settings come from the same environment variables as the app (DB_URL, DB_USER, DB_PASSWORD,
 * with the same defaults). The database named in DB_URL is never touched: on first use this class drops
 * and recreates {@value #NAME}, builds its schema with the real migrations (the same files and the same Flyway
 * settings as {@code DatabaseMain migrate}), and loads the seed data into it. If no server is reachable,
 * {@link #skipReason()} explains why and tests should skip themselves.
 * <p>
 * Only databases whose names end in {@code _test} are ever created or dropped here.
 */
public final class TestDatabase {

    static final String NAME = "car_dealership_test";

    private static final Path DB_DIR = Path.of("src/main/resources/db");

    private static boolean initialized;
    private static String url;
    private static String user;
    private static String password;
    private static String skipReason;

    private TestDatabase() {
    }

    /** Null if the test database is ready; otherwise why database tests should be skipped. */
    public static synchronized String skipReason() throws SQLException, IOException {
        if (!initialized) {
            initialized = true;
            create();
        }
        return skipReason;
    }

    static Connection connect() throws SQLException {
        return DriverManager.getConnection(url, user, password);
    }

    public static DataSource dataSource() {
        PGSimpleDataSource dataSource = new PGSimpleDataSource();
        dataSource.setURL(url);
        dataSource.setUser(user);
        dataSource.setPassword(password);
        return dataSource;
    }

    /**
     * A separate, empty database (schema only, no seed cars), dropped and recreated on every call. For tests that
     * commit their own transactions, such as the importer's, so they never disturb the shared seed catalogue.
     * Call {@link #skipReason()} first.
     */
    public static DataSource freshDatabase(String name) throws SQLException {
        DataSource fresh = emptyDatabase(name);
        new DatabaseMigrations(fresh).migrate();
        return fresh;
    }

    /**
     * A separate database with no tables at all (not even migrated), dropped and recreated on every call.
     * Call {@link #skipReason()} first.
     *
     * @throws IllegalArgumentException unless the name ends in {@code _test}, so a real database can never be dropped
     */
    public static DataSource emptyDatabase(String name) throws SQLException {
        if (!name.matches("[a-z_]+_test")) {
            throw new IllegalArgumentException(
                    "Test database names must be lower-case letters and underscores ending in _test: " + name);
        }
        String serverUrl = url.substring(0, url.length() - NAME.length());
        try (Connection admin = DriverManager.getConnection(serverUrl + "postgres", user, password);
             Statement stmt = admin.createStatement()) {
            stmt.execute("DROP DATABASE IF EXISTS " + name + " WITH (FORCE)");
            stmt.execute("CREATE DATABASE " + name);
        }
        PGSimpleDataSource fresh = new PGSimpleDataSource();
        fresh.setURL(serverUrl + name);
        fresh.setUser(user);
        fresh.setPassword(password);
        return fresh;
    }

    /**
     * Loads cars.csv the same way load_seed.sql does: staging table, COPY, normalize. The schema must already be
     * migrated. psql's {@code \copy} isn't available over JDBC, so the CSV goes through the driver's COPY API.
     */
    static void loadSeed(Connection c) throws SQLException, IOException {
        execute(c, "seed_staging.sql");
        try (Reader csv = Files.newBufferedReader(DB_DIR.resolve("cars.csv"), StandardCharsets.UTF_8)) {
            new CopyManager(c.unwrap(BaseConnection.class))
                    .copyIn("COPY car_seed FROM STDIN WITH (FORMAT csv, HEADER true)", csv);
        }
        execute(c, "seed_cars.sql");
    }

    /** Sends a file to PostgreSQL whole; the driver handles multiple statements and comments. */
    private static void execute(Connection c, String file) throws SQLException, IOException {
        try (Statement stmt = c.createStatement()) {
            stmt.execute(Files.readString(DB_DIR.resolve(file), StandardCharsets.UTF_8));
        }
    }

    private static void create() throws SQLException, IOException {
        String appUrl = env("DB_URL", "jdbc:postgresql://localhost:5432/car_dealership");
        user = env("DB_USER", "postgres");
        password = env("DB_PASSWORD", "postgres");

        // Same server, different database: swap the last path segment of the JDBC URL.
        String serverUrl = appUrl.replaceAll("/[^/?]*(\\?.*)?$", "/");
        url = serverUrl + NAME;

        try (Connection admin = DriverManager.getConnection(serverUrl + "postgres", user, password);
             Statement stmt = admin.createStatement()) {
            stmt.execute("DROP DATABASE IF EXISTS " + NAME + " WITH (FORCE)");
            stmt.execute("CREATE DATABASE " + NAME);
        } catch (SQLException e) {
            skipReason = "No PostgreSQL available at " + serverUrl + " (" + e.getMessage() + ")";
            return;
        }

        new DatabaseMigrations(dataSource()).migrate();
        try (Connection c = connect()) {
            loadSeed(c);
        }
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }
}
