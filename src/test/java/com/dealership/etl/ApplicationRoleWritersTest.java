package com.dealership.etl;

import com.dealership.config.CatalogueInfo;
import com.dealership.config.DatabaseConfig;
import com.dealership.config.DatabaseMigrations;
import com.dealership.repository.TestDatabase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Statement;
import java.util.List;
import java.util.Set;

import static com.dealership.etl.AssessmentFixtures.approved;
import static com.dealership.etl.AssessmentFixtures.givePowertrainCodes;
import static com.dealership.etl.EtlTestData.CIVIC;
import static com.dealership.etl.EtlTestData.CIVIC_HATCH;
import static com.dealership.etl.EtlTestData.cars;
import static com.dealership.etl.EtlTestData.query;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The writers behind ImportMain and PublishAssessmentMain run on the application's pool, as {@code carmatch_app}
 * (V5), and so do the fuel-economy importer and mapping research behind FuelEconomyImportMain. Their legitimate work
 * succeeds with the role's privileges as V5 grants them, unchanged: CatalogueLoader (including a reload),
 * NhtsaImporter, AssessmentPublisher (publish, the checks, withdraw), FuelEconomyImporter and
 * FuelEconomyMappingResearch (candidates, propose).
 * <p>
 * The boundary: creating the schema and setting the catalogue kind ({@code DatabaseMain}) are owner work, and
 * assessment records are written by the OWNER through psql ({@code record_assessment.sql},
 * {@code decide_assessment.sql}) on an owner login; this test sets those up as the owner.
 */
class ApplicationRoleWritersTest {

    private static final String DATABASE = "car_dealership_etl_test";
    private static final String SPORT = "t-civic-sport-2024";
    private static final String HATCH = "t-civic-hatch-2024";

    private DataSource owner;
    private DatabaseConfig app;

    @BeforeEach
    void setUp() throws Exception {
        owner = EtlTestData.freshDatabase();   // migrated, catalogue kind TEST: owner work
        app = new DatabaseConfig(new DatabaseConfig.DbSettings(TestDatabase.urlOf(DATABASE), TestDatabase.user(),
                TestDatabase.password()), true);
    }

    @AfterEach
    void tearDown() {
        if (app != null) {
            app.close();
        }
    }

    private DataSource asApplication() throws Exception {
        try (Connection c = app.getDataSource().getConnection(); Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT current_user, session_user")) {
            rs.next();
            assertEquals("carmatch_app", rs.getString(1), "statements run as the application role");
            assertTrue(!rs.getString(2).equals("carmatch_app"), "the login is not the role itself");
        }
        return app.getDataSource();
    }

    @Test
    void theStartupChecksWork() throws Exception {
        DataSource db = asApplication();
        new DatabaseMigrations(db).requireUpToDate();          // reads flyway_schema_history
        assertEquals(CatalogueInfo.Kind.TEST, CatalogueInfo.require(db, "loading", CatalogueInfo.Kind.TEST));
    }

    @Test
    void catalogueLoaderLoadsAndReloads() throws Exception {
        CatalogueLoader loader = new CatalogueLoader(asApplication());
        loader.load(cars(CIVIC, CIVIC_HATCH));
        loader.load(cars(CIVIC, CIVIC_HATCH));                 // the upsert path: same rows, updated in place

        assertEquals("2", query(owner, "SELECT count(*) FROM configurations"));
        assertEquals("2", query(owner, "SELECT count(*) FROM car_specs"));
        assertEquals("2", query(owner, "SELECT count(*) FROM pricing"));
    }

    @Test
    void nhtsaImporterStoresItsCounts() throws Exception {
        DataSource db = asApplication();
        List<CuratedCar> cars = cars(CIVIC, CIVIC_HATCH);
        new CatalogueLoader(db).load(cars);
        FakeTransport http = new FakeTransport()
                .answer("recallsByVehicle", 200, "recalls-civic-2024.json")
                .answer("products/vehicle/models", 200, "complaint-index-honda-2024.json")
                .answer("complaintsByVehicle", 200, "complaints-with-duplicate.json");
        ImportReport report = new ImportReport();

        new NhtsaImporter(new NhtsaClient(http, null), db).run(cars, report);

        assertTrue(report.nhtsaFailures().isEmpty(), report.nhtsaFailures().toString());
        assertEquals(3, report.nhtsaCountsWritten());
        assertEquals("3", query(owner, "SELECT count(*) FROM nhtsa_counts"));
    }

    @Test
    void assessmentPublisherPublishesChecksAndWithdraws() throws Exception {
        DataSource db = asApplication();
        new CatalogueLoader(db).load(cars(CIVIC, CIVIC_HATCH));
        givePowertrainCodes(owner);
        int id = approved(owner, "RELIABILITY", 82, SPORT, HATCH);   // written by the OWNER on an owner login
        AssessmentPublisher publisher = new AssessmentPublisher(db);

        assertEquals(List.of(), publisher.problems(id));
        assertEquals(new AssessmentPublisher.Published(id, "RELIABILITY", BigDecimal.valueOf(82), 2, List.of()),
                publisher.publish(id, "test owner"));
        assertEquals(List.of(), publisher.checkPublishedScores());
        assertEquals("82 82", query(owner, "SELECT string_agg(reliability_score::text, ' ') FROM car_specs "
                + "WHERE reliability_assessment_id = " + id));

        assertEquals(2, publisher.withdraw(id, "test owner", "test: withdrawn"));
        assertEquals("0", query(owner, "SELECT count(*) FROM car_specs WHERE reliability_score IS NOT NULL"));
        // The status changes made as carmatch_app are still recorded, by the database, with the actor.
        assertEquals("WITHDRAWN test owner OWNER", query(owner, "SELECT to_status || ' ' || actor_name || ' ' "
                + "|| actor_role FROM assessment_events WHERE assessment_id = " + id + " ORDER BY id DESC LIMIT 1"));
    }

    @Test
    void fuelEconomyImporterAndProposalsWork() throws Exception {
        DataSource db = asApplication();
        new CatalogueLoader(db).load(cars(CIVIC, CIVIC_HATCH));
        List<String> lines = VehiclesCsvFixture.lines(VehiclesCsvFixture.gasoline("1", 2024),
                VehiclesCsvFixture.bev("2", 2024));
        Path dir = Files.createTempDirectory("fe-app-role");
        Path zip = VehiclesCsvFixture.zip(dir, lines);
        FuelEconomySourceManifest.Source source = VehiclesCsvFixture.source(zip, lines);

        FuelEconomyImporter.Result result = new FuelEconomyImporter(db).load(source,
                FuelEconomyGovVehicles.parse(FuelEconomySourceFile.readVerified(source, zip)), Set.of());
        FuelEconomyMappingResearch research = new FuelEconomyMappingResearch(db);
        int record = research.candidates(SPORT, null, false, 10).shown().get(0).recordId();
        int mapping = research.propose(SPORT, record, "RESEARCHER", "test researcher", "trims", "engine", null, null);

        assertEquals(List.of(2024), result.yearsLoaded(), "the catalogue's own year");
        assertEquals("2 10", query(owner, "SELECT (SELECT count(*) FROM fuel_economy_records) || ' ' "
                + "|| (SELECT count(*) FROM fuel_economy_values)"));
        // The proposal made as carmatch_app is recorded in the history, which that role can't write itself.
        assertEquals("MAPPING_PROPOSED test researcher", query(owner, "SELECT event || ' ' || actor_name "
                + "FROM fuel_economy_events WHERE mapping_id = " + mapping));
        Files.delete(zip);
        Files.delete(dir);
    }
}
