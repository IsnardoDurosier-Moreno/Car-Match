package com.dealership.config;

import com.dealership.config.CatalogueInfo.Kind;
import com.dealership.config.DatabaseConfig.DbSettings;
import com.dealership.repository.JdbcCarRepository;
import com.dealership.repository.TestDatabase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Separate REAL, DEMO and TEST catalogues (decision D6): the kind is set once, the fixtures never enter a REAL
 * catalogue, and recreate-demo only ever drops a DEMO catalogue. On throwaway {@code _test} databases; skipped
 * without PostgreSQL.
 */
class CatalogueKindTest {

    private static final String NAME = "car_dealership_kind_test";

    @BeforeEach
    void requireServer() throws Exception {
        String skipReason = TestDatabase.skipReason();
        assumeTrue(skipReason == null, () -> skipReason);
    }

    // --- Setting the kind ---

    @Test
    void theKindIsSetOnceAndThenRefusedEvenToTheSameKind() throws Exception {
        DataSource db = TestDatabase.migratedDatabase(NAME);
        assertEquals(Optional.empty(), CatalogueInfo.read(db));

        CatalogueInfo.init(db, Kind.TEST);

        assertEquals(Optional.of(Kind.TEST), CatalogueInfo.read(db));
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> CatalogueInfo.init(db, Kind.TEST));
        assertEquals("This database is already a TEST catalogue; a database keeps its kind for life", e.getMessage());
    }

    @Test
    void aTestDatabaseCanNeverBeMarkedReal() throws Exception {
        DataSource db = TestDatabase.migratedDatabase(NAME);

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> CatalogueInfo.init(db, Kind.REAL));
        assertTrue(e.getMessage().startsWith("Refused: " + NAME + " can't be a REAL catalogue"), e.getMessage());
        assertEquals(Optional.empty(), CatalogueInfo.read(db));
    }

    @Test
    void eachKindFitsOnlyItsOwnDatabaseNames() {
        assertTrue(CatalogueInfo.fitsName(Kind.REAL, "car_dealership"));
        assertTrue(CatalogueInfo.fitsName(Kind.DEMO, "car_dealership_demo"));
        assertTrue(CatalogueInfo.fitsName(Kind.TEST, "car_dealership_test"));
        assertTrue(CatalogueInfo.fitsName(Kind.DEMO, "car_dealership_kind_test"), "tests rebuild demos of their own");

        assertFalse(CatalogueInfo.fitsName(Kind.TEST, "car_dealership"), "TEST only on _test names");
        assertFalse(CatalogueInfo.fitsName(Kind.TEST, "car_dealership_demo"));
        assertFalse(CatalogueInfo.fitsName(Kind.REAL, "car_dealership_demo"));
        assertFalse(CatalogueInfo.fitsName(Kind.REAL, "car_dealership_test"));
        assertFalse(CatalogueInfo.fitsName(Kind.DEMO, "car_dealership"));
    }

    @Test
    void writersRefuseADatabaseWhoseKindIsNotSet() throws Exception {
        DataSource db = TestDatabase.migratedDatabase(NAME);

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> CatalogueInfo.require(db, "testing", Kind.values()));
        assertEquals("Refused testing: this database's catalogue kind is not set "
                + "(Run DatabaseMain init REAL, DEMO or TEST first.)", e.getMessage());
    }

    @Test
    void theAppRefusesToStartWithoutAKind() throws Exception {
        TestDatabase.migratedDatabase(NAME);

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> new AppConfig()
                .carRepository("jdbc", TestDatabase.urlOf(NAME), TestDatabase.user(), TestDatabase.password()));
        assertTrue(e.getMessage().startsWith("Refused starting the app: this database's catalogue kind is not set"),
                e.getMessage());
    }

    // --- Fixtures stay out of the real catalogue ---

    @Test
    void theFixturesAreRefusedInARealCatalogueAndNothingIsWritten() throws Exception {
        DataSource db = TestDatabase.migratedDatabase(NAME);
        execute(db, "INSERT INTO catalogue_info (kind) VALUES ('REAL')");   // init refuses REAL on a _test name

        try (Connection c = db.getConnection()) {
            SQLException e = assertThrows(SQLException.class, () -> DemoCatalogue.loadFixtures(c));
            assertTrue(e.getMessage().contains("Refused loading the demo fixtures: this is a REAL catalogue; "
                    + "allowed only in DEMO or TEST"), e.getMessage());
        }
        assertEquals(0, count(db, "makes"));
    }

    @Test
    void thePsqlLoaderRunsTheSameGuard() throws Exception {
        // load_seed.sql uses \copy and \ir, which only psql understands; it must pull in seed_cars.sql, whose first
        // statement is the guard, so the psql route is refused exactly like the Java one. Since V4 the same block also
        // allows the fixture scores, after the guard, for that transaction only.
        String loader = Files.readString(Path.of("src/main/resources/db/load_seed.sql"), StandardCharsets.UTF_8);
        String seed = Files.readString(Path.of("src/main/resources/db/seed_cars.sql"), StandardCharsets.UTF_8);
        assertTrue(loader.contains("\\ir seed_cars.sql"));
        String code = String.join(" ", seed.lines().filter(l -> !l.isBlank() && !l.startsWith("--"))
                .map(String::strip).toList());
        String firstStatement = code.substring(0, code.indexOf("END $$;") + "END $$;".length());
        assertEquals("DO $$ BEGIN PERFORM require_catalogue_kind('loading the demo fixtures', 'DEMO', 'TEST'); "
                + "PERFORM allow_fixture_scores(); END $$;", firstStatement);
    }

    // --- recreate-demo ---

    @Test
    void recreateDemoBuildsTheFixturesFromNothingAndCanRunAgain() throws Exception {
        DbSettings target = settings(NAME);
        TestDatabase.emptyDatabase(NAME);

        assertEquals(44, DemoCatalogue.recreate(target));
        assertEquals(44, DemoCatalogue.recreate(target), "an existing DEMO catalogue is dropped and rebuilt");

        DataSource demo = TestDatabase.existing(NAME);
        assertEquals(Optional.of(Kind.DEMO), CatalogueInfo.read(demo));
        assertEquals(44, new JdbcCarRepository(demo).findAll().size());
    }

    @Test
    void recreateDemoNeverDropsADatabaseThatIsNotADemoCatalogue() throws Exception {
        DataSource testKind = TestDatabase.freshDatabase(NAME);
        execute(testKind, "INSERT INTO makes (name) VALUES ('Kept')");

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> DemoCatalogue.recreate(settings(NAME)));
        assertTrue(e.getMessage().startsWith(NAME + " exists and is a TEST catalogue; refusing to drop it"),
                e.getMessage());
        assertEquals(1, count(testKind, "makes"), "left untouched");
    }

    @Test
    void recreateDemoNeverDropsADatabaseBuiltBeforeCatalogueKinds() throws Exception {
        DataSource old = TestDatabase.emptyDatabase(NAME);
        execute(old, "CREATE TABLE trims (id INTEGER)");

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> DemoCatalogue.recreate(settings(NAME)));
        assertTrue(e.getMessage().contains("not marked as a DEMO catalogue"), e.getMessage());
    }

    @Test
    void recreateDemoKeepsADemoWithFuelEconomyMappingsUnlessForced() throws Exception {
        DbSettings target = settings(NAME);
        TestDatabase.emptyDatabase(NAME);
        DemoCatalogue.recreate(target);
        DataSource demo = TestDatabase.existing(NAME);
        proposeAMadeUpMapping(demo);

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> DemoCatalogue.recreate(target));
        assertEquals(NAME + " holds 1 fuel-economy mapping(s) (proposals or decisions), which a rebuild would lose "
                + "and re-importing can't recreate; refusing to drop it. Run recreate-demo --force to drop them "
                + "anyway.", e.getMessage());
        assertEquals(1, count(demo, "fuel_economy_mappings"), "left untouched");

        assertEquals(44, DemoCatalogue.recreate(target, true));
        assertEquals(0, count(TestDatabase.existing(NAME), "fuel_economy_mappings"), "forced: rebuilt from nothing");
    }

    @Test
    void forceNeverDropsADatabaseThatIsNotADemoCatalogue() throws Exception {
        DataSource testKind = TestDatabase.freshDatabase(NAME);
        execute(testKind, "INSERT INTO makes (name) VALUES ('Kept')");

        assertThrows(IllegalStateException.class, () -> DemoCatalogue.recreate(settings(NAME), true));
        assertEquals(1, count(testKind, "makes"), "left untouched");
    }

    /** A made-up source, record and PROPOSED mapping for the demo's c001, written as psql would. */
    private static void proposeAMadeUpMapping(DataSource db) throws SQLException {
        try (Connection c = db.getConnection(); Statement stmt = c.createStatement()) {
            c.setAutoCommit(false);
            stmt.execute("INSERT INTO fuel_economy_sources (source_kind, original_url, retrieved_at, sha256, "
                    + "size_bytes, approved_use, limitations, notes) VALUES ('FUELECONOMY_GOV_LIVE', "
                    + "'https://example.org/test.csv', now(), repeat('a', 64), 1, 'DEVELOPMENT_ONLY', 'test', 'test')");
            stmt.execute("INSERT INTO fuel_economy_source_years (source_id, model_year, year_status, status_evidence, "
                    + "checked_at) VALUES (currval('fuel_economy_sources_id_seq'), 2024, 'NOT_STATED', 'test', now())");
            stmt.execute("INSERT INTO fuel_economy_records (source_id, model_year, make_text, model_text, powertrain, "
                    + "powertrain_evidence, value_kind, raw_row) VALUES (currval('fuel_economy_sources_id_seq'), "
                    + "2024, 'Example', 'Sedan', 'GASOLINE', 'test', 'AS_PUBLISHED', '{}')");
            stmt.execute("SELECT assessment_act_as('RESEARCHER', 'Test Researcher', 'test')");
            stmt.execute("SELECT propose_fuel_economy_mapping((SELECT id FROM configurations WHERE public_id = "
                    + "'c001'), currval('fuel_economy_records_id_seq')::int, 'trims', 'engine')");
            c.commit();
        }
    }

    @Test
    void recreateDemoRefusesTheRealCatalogueByName() {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> DemoCatalogue.recreate(settings(DatabaseConfig.REAL_DATABASE)));
        assertEquals("recreate-demo never touches car_dealership, the real catalogue", e.getMessage());
    }

    // --- Helpers ---

    private static DbSettings settings(String database) {
        return new DbSettings(TestDatabase.urlOf(database), TestDatabase.user(), TestDatabase.password());
    }

    private static void execute(DataSource db, String sql) throws SQLException {
        try (Connection c = db.getConnection(); Statement stmt = c.createStatement()) {
            stmt.execute(sql);
        }
    }

    private static int count(DataSource db, String table) throws SQLException {
        try (Connection c = db.getConnection(); Statement stmt = c.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT count(*) FROM " + table)) {
            rs.next();
            return rs.getInt(1);
        }
    }
}
