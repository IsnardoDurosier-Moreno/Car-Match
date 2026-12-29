package com.dealership.repository;

import com.dealership.config.DatabaseMigrations;
import com.dealership.model.Car;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.copy.CopyManager;
import org.postgresql.core.BaseConnection;

import javax.sql.DataSource;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Migration V2 (catalogue configurations) on a database that already holds data: built at V1, loaded with the 44
 * fixture cars the way V1 loaded them, then migrated. Every car must come out identical, every stored value in its new
 * place, and every assessment link kept. Stops at V2: V3 refuses the old-format assessment seeded here, which
 * AssessmentRecordsUpgradeTest covers. Skipped without PostgreSQL.
 */
class CatalogueUpgradeTest {

    private static final String NAME = "car_dealership_upgrade_test";
    private static final Path DB_DIR = Path.of("src/main/resources/db");
    private static final Path V1_SEED = Path.of("src/test/resources/db/v1/seed_cars_v1.sql");
    /**
     * The fixture file as it was at V1, frozen like the V1 seed. Since V5 the Tesla (c039) has empty MPG in
     * db/cars.csv: its 132 was MPGe, which V1's NOT NULL MPG columns can't hold as "not assessed".
     */
    static final Path V1_CARS = Path.of("src/test/resources/db/v1/cars_v1.csv");

    /** Every stored value of each car at V1, as text, one line per car in public id order. */
    private static final String V1_SNAPSHOT = """
            SELECT t.public_id, mk.name, mk.discontinued, mk.discontinued_year, m.name, my.year, t.trim_name,
                   t.body_style, p.msrp, p.used_market_value, cs.horsepower, cs.mpg_city, cs.mpg_highway,
                   cs.reliability_score, cs.drivetrain, cs.engine_cylinders, cs.transmission, cs.aftermarket_support,
                   cs.seating_capacity, cs.cargo_capacity_lbs, cs.towing_capacity_lbs,
                   t.nhtsa_recalls_model, t.nhtsa_complaints_model, t.curation_sources, t.curated_as_of,
                   (SELECT string_agg(at.assessment_id::text, ',' ORDER BY at.assessment_id)
                      FROM assessment_trims at WHERE at.trim_id = t.id) AS assessments
            FROM trims t
            JOIN model_years my ON t.model_year_id = my.id
            JOIN models m       ON my.model_id = m.id
            JOIN makes mk       ON m.make_id = mk.id
            JOIN car_specs cs   ON cs.trim_id = t.id
            JOIN pricing p      ON p.trim_id = t.id
            ORDER BY t.public_id COLLATE "C"
            """;

    /** The same values read from where V2 keeps them. */
    private static final String V2_SNAPSHOT = """
            SELECT c.public_id, mk.name, mk.discontinued, mk.discontinued_year, m.name, my.year, t.trim_name,
                   t.body_style, p.msrp, p.used_market_value, cs.horsepower, cs.mpg_city, cs.mpg_highway,
                   cs.reliability_score, c.drivetrain, cs.engine_cylinders, c.transmission, cs.aftermarket_support,
                   cs.seating_capacity, cs.cargo_capacity_lbs, cs.towing_capacity_lbs,
                   c.nhtsa_recalls_model, c.nhtsa_complaints_model, c.curation_sources, c.curated_as_of,
                   (SELECT string_agg(ac.assessment_id::text, ',' ORDER BY ac.assessment_id)
                      FROM assessment_configurations ac WHERE ac.configuration_id = c.id) AS assessments
            FROM configurations c
            JOIN trims t        ON c.trim_id = t.id
            JOIN model_years my ON t.model_year_id = my.id
            JOIN models m       ON my.model_id = m.id
            JOIN makes mk       ON m.make_id = mk.id
            JOIN car_specs cs   ON cs.configuration_id = c.id
            JOIN pricing p      ON p.configuration_id = c.id
            ORDER BY c.public_id COLLATE "C"
            """;

    private DataSource db;

    @BeforeEach
    void buildAtV1WithTheFixtures() throws Exception {
        String skipReason = TestDatabase.skipReason();
        assumeTrue(skipReason == null, () -> skipReason);
        db = TestDatabase.emptyDatabase(NAME);
        Flyway.configure().dataSource(db).locations(DatabaseMigrations.LOCATION).target("1").load().migrate();
        try (Connection c = db.getConnection()) {
            loadV1Fixtures(c);
            // Values the fixtures leave empty, so the test also sees them move: NHTSA names, curation fields,
            // towing, and an assessment covering two cars.
            execute(c, """
                    UPDATE trims SET nhtsa_recalls_model = 'CIVIC', nhtsa_complaints_model = 'CIVIC SEDAN',
                                     curation_sources = 'test: moved by V2', curated_as_of = '2026-12-01'
                    WHERE public_id = 'c001';
                    UPDATE car_specs SET towing_capacity_lbs = 1500
                    WHERE trim_id = (SELECT id FROM trims WHERE public_id = 'c002');
                    INSERT INTO assessments (id, dimension, configuration, proposed_score, final_score, confidence,
                                             summary, status, methodology_version, prepared_by, reviewed_at)
                    VALUES (7, 'RELIABILITY', 'test', 70, 75, 'MEDIUM', 'test', 'APPROVED', 'test-v0', 'test',
                            '2026-12-27');
                    INSERT INTO assessment_trims SELECT 7, id FROM trims WHERE public_id IN ('c001', 'c002');
                    """);
        }
    }

    @Test
    void everyCarAndEveryStoredValueSurvivesTheMigration() throws Exception {
        List<String> before = rows(V1_SNAPSHOT);
        assertEquals(44, before.size(), "all 44 fixture cars loaded at V1");

        assertEquals(1, migrateToV2(), "V2 applied");

        assertEquals(before, rows(V2_SNAPSHOT));
        assertTrue(before.get(0).contains("CIVIC SEDAN") && before.get(0).endsWith("|7"), before.get(0));
    }

    /**
     * The app reads the latest schema only, so this upgrades all the way; every V1 value must survive. The setup's
     * test assessment is removed after V2 because V3 refuses old assessment rows by design (tested in
     * AssessmentRecordsUpgradeTest); it is test data, not part of the V1 fixtures.
     */
    @Test
    void theAppReadsTheSameCarsAsTheV1FixtureFileAfterUpgradingToTheLatestSchema() throws Exception {
        migrateToV2();
        try (Connection c = db.getConnection()) {
            execute(c, "DELETE FROM assessment_configurations WHERE assessment_id = 7; DELETE FROM assessments WHERE id = 7");
        }
        new DatabaseMigrations(db).migrate();

        List<String> expected = CarSeedData.parse(Files.readAllLines(V1_CARS, StandardCharsets.UTF_8)).stream()
                .map(CatalogueUpgradeTest::describe).toList();
        List<String> actual = new JdbcCarRepository(db).findAll().stream().map(CatalogueUpgradeTest::describe)
                .toList();
        assertEquals(expected, actual);
    }

    @Test
    void eachTrimBecomesOneConfigurationWithAnUnknownEngine() throws Exception {
        migrateToV2();

        assertEquals(List.of("44|44|44|0|0"), rows("""
                SELECT (SELECT count(*) FROM trims), (SELECT count(*) FROM configurations),
                       (SELECT count(DISTINCT trim_id) FROM configurations),
                       (SELECT count(*) FROM configurations WHERE engine_id IS NOT NULL OR transmission_code IS NOT NULL),
                       (SELECT count(*) FROM engines)"""));
        assertEquals(List.of("0"), rows("SELECT count(*) FROM catalogue_info"), "the kind is set by init, never guessed");
        assertFalse(columnExists("trims", "public_id"), "moved to configurations");
        assertFalse(columnExists("car_specs", "drivetrain"), "moved to configurations");
        assertFalse(tableExists("assessment_trims"), "replaced by assessment_configurations");
    }

    @Test
    void aTrimWithoutPricingStopsTheMigrationAndNothingChanges() throws Exception {
        try (Connection c = db.getConnection()) {
            execute(c, """
                    INSERT INTO trims (model_year_id, public_id, trim_name, body_style)
                    SELECT model_year_id, 'c999', 'Half Entered', body_style FROM trims WHERE public_id = 'c001'""");
        }
        List<String> before = rows(V1_SNAPSHOT);

        RuntimeException e = assertThrows(RuntimeException.class, () -> migrateToV2());
        assertTrue(e.getMessage().contains("V2 refused: trims without car_specs or pricing: c999"), e.getMessage());

        assertEquals(before, rows(V1_SNAPSHOT), "still V1, data untouched");
        assertTrue(columnExists("trims", "public_id"));
        assertFalse(tableExists("configurations"));
    }

    /** Applies V2 and nothing later; returns how many migrations ran. */
    private int migrateToV2() {
        return Flyway.configure().dataSource(db).locations(DatabaseMigrations.LOCATION).target("2").load().migrate()
                .migrationsExecuted;
    }

    /** The fixtures loaded the way V1 loaded them: staging table, COPY, then the frozen V1 normalization script. */
    static void loadV1Fixtures(Connection c) throws Exception {
        execute(c, Files.readString(DB_DIR.resolve("seed_staging.sql"), StandardCharsets.UTF_8));
        try (Reader csv = Files.newBufferedReader(V1_CARS, StandardCharsets.UTF_8)) {
            new CopyManager(c.unwrap(BaseConnection.class))
                    .copyIn("COPY car_seed FROM STDIN WITH (FORMAT csv, HEADER true)", csv);
        }
        execute(c, Files.readString(V1_SEED, StandardCharsets.UTF_8));
    }

    /** Every field of a Car (Car.equals compares ids only). */
    private static String describe(Car car) {
        return String.join("|", car.getId(), car.getMake(), car.getModel(), car.getTrim(),
                String.valueOf(car.getYear()), String.valueOf(car.getBodyStyle()), money(car.getMsrp()),
                money(car.getUsedMarketValue()), String.valueOf(car.getHorsepower()),
                String.valueOf(car.getMpgCity()), String.valueOf(car.getMpgHighway()),
                String.valueOf(car.getReliabilityScore()), String.valueOf(car.getDrivetrain()),
                String.valueOf(car.getEngineCylinders()), String.valueOf(car.getTransmission()),
                String.valueOf(car.getAftermarketSupport()), String.valueOf(car.isDiscontinuedMake()),
                String.valueOf(car.getCargoCapacityLbs()), String.valueOf(car.getSeatingCapacity()));
    }

    /** By value: the database gives 24500.00 where the CSV gives 24500 (same number, different scale). */
    private static String money(java.math.BigDecimal amount) {
        return amount.stripTrailingZeros().toPlainString();
    }

    private List<String> rows(String sql) throws SQLException {
        try (Connection c = db.getConnection(); Statement stmt = c.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            ResultSetMetaData meta = rs.getMetaData();
            List<String> rows = new ArrayList<>();
            while (rs.next()) {
                List<String> values = new ArrayList<>();
                for (int i = 1; i <= meta.getColumnCount(); i++) {
                    values.add(String.valueOf(rs.getString(i)));
                }
                rows.add(String.join("|", values));
            }
            return rows;
        }
    }

    private boolean columnExists(String table, String column) throws SQLException {
        return rows("SELECT count(*) FROM information_schema.columns WHERE table_schema = 'public' AND table_name = '"
                + table + "' AND column_name = '" + column + "'").equals(List.of("1"));
    }

    private boolean tableExists(String table) throws SQLException {
        return rows("SELECT to_regclass('public." + table + "') IS NOT NULL").equals(List.of("t"));
    }

    private static void execute(Connection c, String sql) throws SQLException {
        try (Statement stmt = c.createStatement()) {
            stmt.execute(sql);
        }
    }
}
