package com.dealership.config;

import com.dealership.repository.TestDatabase;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The schema's version history (Flyway), on throwaway {@code _test} databases. Skipped without PostgreSQL.
 */
class DatabaseMigrationsTest {

    private static final String NAME = "car_dealership_migrations_test";
    private static final Path V1 = Path.of("src/main/resources/db/migration/V1__stage5_baseline.sql");

    @BeforeEach
    void requireServer() throws Exception {
        String skipReason = TestDatabase.skipReason();
        assumeTrue(skipReason == null, () -> skipReason);
    }

    @Test
    void aNewDatabaseIsBuiltFromV1AndItsHistoryStartsThere() throws Exception {
        DatabaseMigrations migrations = new DatabaseMigrations(TestDatabase.freshDatabase(NAME));

        MigrationInfo[] history = migrations.history();
        assertEquals("1", history[0].getVersion().toString());
        assertEquals("stage5 baseline", history[0].getDescription());
        assertEquals(MigrationState.SUCCESS, history[0].getState());
        assertEquals("2 catalogue configurations", history[1].getVersion() + " " + history[1].getDescription());
        assertEquals(MigrationState.SUCCESS, history[1].getState());
        assertTrue(migrations.problems().isEmpty(), migrations.problems().toString());
    }

    @Test
    void migratingAnUpToDateDatabaseAppliesNothing() throws Exception {
        DatabaseMigrations migrations = new DatabaseMigrations(TestDatabase.freshDatabase(NAME));

        assertEquals(0, migrations.migrate());
    }

    @Test
    void anEmptyDatabaseIsRefusedUntilMigrated() throws Exception {
        DatabaseMigrations migrations = new DatabaseMigrations(TestDatabase.emptyDatabase(NAME));

        IllegalStateException e = assertThrows(IllegalStateException.class, migrations::requireUpToDate);
        assertTrue(e.getMessage().contains("it is empty; run DatabaseMain migrate"), e.getMessage());
        assertEquals(3, migrations.migrate(), "V1, V2 and V3");
        migrations.requireUpToDate();
    }

    @Test
    void tablesWithoutMigrationHistoryAreRefusedAndNeverBaselined() throws Exception {
        // A database built the old way: the same schema, run directly, with no history.
        DataSource db = TestDatabase.emptyDatabase(NAME);
        execute(db, Files.readString(V1, StandardCharsets.UTF_8));
        DatabaseMigrations migrations = new DatabaseMigrations(db);

        IllegalStateException e = assertThrows(IllegalStateException.class, migrations::requireUpToDate);
        assertTrue(e.getMessage().contains("has tables but no migration history"), e.getMessage());
        assertThrows(FlywayException.class, migrations::migrate, "migrate must refuse, not adopt the tables");
        assertFalse(tableExists(db, "flyway_schema_history"), "no history was invented for it");
    }

    @Test
    void aDatabaseBehindTheCodeIsRefused() throws Exception {
        DataSource db = TestDatabase.freshDatabase(NAME);
        DatabaseMigrations newerCode = new DatabaseMigrations(db,
                DatabaseMigrations.LOCATION, "classpath:db/migration-behind-test");

        IllegalStateException e = assertThrows(IllegalStateException.class, newerCode::requireUpToDate);
        assertTrue(e.getMessage().contains("1 migration(s) not applied yet, starting at version 900"), e.getMessage());
        assertFalse(tableExists(db, "test_only_pending"), "checking never migrates");
    }

    @Test
    void anAppliedMigrationThatWasEditedIsRefused() throws Exception {
        DataSource db = TestDatabase.freshDatabase(NAME);
        execute(db, "UPDATE flyway_schema_history SET checksum = checksum + 1 WHERE version = '1'");

        List<String> problems = new DatabaseMigrations(db).problems();

        assertEquals(1, problems.size(), problems.toString());
        assertTrue(problems.get(0).startsWith("version 1 does not match its file"), problems.get(0));
    }

    @Test
    void flywaysCleanIsDisabled() throws Exception {
        DataSource db = TestDatabase.freshDatabase(NAME);

        assertThrows(FlywayException.class, new DatabaseMigrations(db)::clean);
        assertTrue(tableExists(db, "trims"), "nothing was dropped");
    }

    @Test
    void onlyDatabasesNamedTestCanBeCreatedOrDropped() {
        assertThrows(IllegalArgumentException.class, () -> TestDatabase.emptyDatabase("car_dealership"));
        assertThrows(IllegalArgumentException.class, () -> TestDatabase.freshDatabase("car_dealership_demo"));
    }

    @Test
    void theAppRefusesToStartOnADatabaseThatIsNotMigrated() throws Exception {
        PGSimpleDataSource empty = (PGSimpleDataSource) TestDatabase.emptyDatabase(NAME);

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> new AppConfig()
                .carRepository("jdbc", empty.getURL(), empty.getUser(), empty.getPassword()));
        assertTrue(e.getMessage().startsWith("Database schema is not ready"), e.getMessage());
        assertFalse(tableExists(empty, "flyway_schema_history"), "starting the app never migrates");
    }

    private static void execute(DataSource db, String sql) throws SQLException {
        try (Connection c = db.getConnection(); Statement stmt = c.createStatement()) {
            stmt.execute(sql);
        }
    }

    private static boolean tableExists(DataSource db, String table) throws SQLException {
        try (Connection c = db.getConnection(); Statement stmt = c.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT to_regclass('public." + table + "') IS NOT NULL")) {
            rs.next();
            return rs.getBoolean(1);
        }
    }
}
