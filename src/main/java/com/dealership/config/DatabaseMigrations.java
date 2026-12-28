package com.dealership.config;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationInfoService;
import org.flywaydb.core.api.output.ValidateResult;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * The database schema's version history (Flyway). Every schema change is a numbered file in
 * {@code src/main/resources/db/migration}: {@code V1__stage5_baseline.sql} is the schema as it stood before
 * migrations were introduced, unchanged; every later change is a new version and an applied file is never edited.
 * <p>
 * Rules, the same for every database:
 * <ul>
 *   <li>Only {@code DatabaseMain migrate} (and the tests, on their throwaway databases) changes a schema. The app and
 *       the other commands only check it with {@link #requireUpToDate} and refuse to run on a database that is not
 *       exactly at the latest version.</li>
 *   <li>A database is built from V1 by migrations, so its history always starts at V1. A database that has tables
 *       but no history is refused: it was not built this way, and nothing is "baselined" to paper over that.</li>
 *   <li>Flyway's {@code clean} (drop everything) is disabled; migrations run in order only.</li>
 * </ul>
 */
public final class DatabaseMigrations {

    /** Where the migration files are, on the classpath. */
    public static final String LOCATION = "classpath:db/migration";

    private final Flyway flyway;
    private final DataSource dataSource;

    public DatabaseMigrations(DataSource dataSource) {
        this(dataSource, LOCATION);
    }

    /** Tests can add a location with extra migrations to simulate a database that is behind. */
    DatabaseMigrations(DataSource dataSource, String... locations) {
        this.dataSource = dataSource;
        this.flyway = Flyway.configure()
                .dataSource(dataSource)
                .locations(locations)
                .baselineOnMigrate(false)
                .cleanDisabled(true)
                .outOfOrder(false)
                .validateOnMigrate(true)
                .failOnMissingLocations(true)
                .load();
    }

    /**
     * Applies every pending migration, in order, each in its own transaction.
     *
     * @return how many migrations were applied (0 if the database was already up to date)
     * @throws org.flywaydb.core.api.FlywayException if the database has tables but no history, or a migration fails
     */
    public int migrate() {
        return flyway.migrate().migrationsExecuted;
    }

    /** The version history: every known migration and whether it has been applied. */
    public MigrationInfo[] history() {
        return flyway.info().all();
    }

    /**
     * Checks that the schema is exactly at the latest version, without changing anything.
     *
     * @throws IllegalStateException explaining what is wrong and what to do
     */
    public void requireUpToDate() {
        List<String> problems = problems();
        if (!problems.isEmpty()) {
            throw new IllegalStateException("Database schema is not ready: " + String.join("; ", problems));
        }
    }

    /** What is wrong with the schema's version, or an empty list if it is up to date. */
    public List<String> problems() {
        List<String> problems = new ArrayList<>();
        MigrationInfoService info = flyway.info();
        if (info.applied().length == 0) {
            if (hasTables()) {
                problems.add("it has tables but no migration history, so it was not built by migrations; "
                        + "rebuild it with DatabaseMain migrate on an empty database");
            } else {
                problems.add("it is empty; run DatabaseMain migrate");
            }
            return problems;
        }
        if (info.pending().length > 0) {
            problems.add(info.pending().length + " migration(s) not applied yet, starting at version "
                    + info.pending()[0].getVersion() + "; run DatabaseMain migrate");
        }
        ValidateResult validation = flyway.validateWithResult();
        if (!validation.validationSuccessful && info.pending().length == 0) {
            validation.invalidMigrations.forEach(m -> problems.add(
                    "version " + m.version + " does not match its file (" + m.errorDetails.errorMessage + ")"));
            if (validation.invalidMigrations.isEmpty() && validation.errorDetails != null) {
                problems.add(validation.errorDetails.errorMessage);
            }
        }
        return problems;
    }

    /** Flyway's own drop-everything command; always refused here (see the class comment). */
    public void clean() {
        flyway.clean();
    }

    private boolean hasTables() {
        try (Connection c = dataSource.getConnection();
             Statement stmt = c.createStatement();
             ResultSet rs = stmt.executeQuery(
                     "SELECT count(*) FROM information_schema.tables WHERE table_schema = 'public'")) {
            rs.next();
            return rs.getInt(1) > 0;
        } catch (SQLException e) {
            throw new IllegalStateException("Could not read the database's tables", e);
        }
    }
}
