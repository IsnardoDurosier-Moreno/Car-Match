package com.dealership.etl;

import com.dealership.model.Car;
import com.dealership.repository.JdbcCarRepository;
import com.dealership.repository.RepositoryException;
import com.dealership.repository.TestDatabase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.util.List;

import static com.dealership.etl.EtlTestData.CIVIC;
import static com.dealership.etl.EtlTestData.CIVIC_HATCH;
import static com.dealership.etl.EtlTestData.cars;
import static com.dealership.etl.EtlTestData.execute;
import static com.dealership.etl.EtlTestData.query;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CatalogueLoaderTest {

    private DataSource db;
    private CatalogueLoader loader;

    @BeforeEach
    void setUp() throws Exception {
        db = EtlTestData.freshDatabase();
        loader = new CatalogueLoader(db);
    }

    /** makes/models/model_years/trims/configurations/car_specs/pricing/engines */
    private String tableCounts() throws Exception {
        return query(db, "SELECT (SELECT count(*) FROM makes) || '/' || (SELECT count(*) FROM models) || '/' "
                + "|| (SELECT count(*) FROM model_years) || '/' || (SELECT count(*) FROM trims) || '/' "
                + "|| (SELECT count(*) FROM configurations) || '/' "
                + "|| (SELECT count(*) FROM car_specs) || '/' || (SELECT count(*) FROM pricing) || '/' "
                + "|| (SELECT count(*) FROM engines)");
    }

    private static final String CIVIC_MANUAL = CIVIC.replace("t-civic-sport-2024", "t-civic-sport-mt")
            .replace(",CVT,", ",MANUAL,");

    private static String withEngine(String row, String builder, String code) {
        return row.replace(",FWD,,,4,", ",FWD," + builder + "," + code + ",4,");
    }

    @Test
    void loadsCarsIntoTheCatalogueTables() throws Exception {
        assertEquals(new CatalogueLoader.LoadResult(2, 0), loader.load(cars(CIVIC, CIVIC_HATCH)));

        // one make, one model, one model year shared by both trims; engines unknown, so no engine rows
        assertEquals("1/1/1/2/2/2/2/0", tableCounts());
        assertEquals("CIVIC SEDAN", query(db,
                "SELECT nhtsa_complaints_model FROM configurations WHERE public_id = 't-civic-sport-2024'"));
        assertEquals("msrp, hp: test fixture", query(db,
                "SELECT curation_sources FROM configurations WHERE public_id = 't-civic-sport-2024'"));
        assertEquals("null", query(db, "SELECT coalesce(engine_id::text, 'null') FROM configurations "
                + "WHERE public_id = 't-civic-sport-2024'"), "engine not known: NULL, never a placeholder");
    }

    @Test
    void twoPowertrainsOfOneTrimShareTheTrim() throws Exception {
        loader.load(cars(CIVIC, CIVIC_MANUAL));

        assertEquals("1/1/1/1/2/2/2/0", tableCounts());
        assertEquals("CVT, MANUAL", query(db, "SELECT string_agg(transmission, ', ' ORDER BY transmission) "
                + "FROM configurations"));
        assertEquals(List.of("t-civic-sport-2024", "t-civic-sport-mt"),
                new JdbcCarRepository(db).findAll().stream().map(Car::getId).toList());
    }

    @Test
    void aKnownEngineIsOneRowSharedByEveryConfigurationThatUsesIt() throws Exception {
        loader.load(cars(withEngine(CIVIC, "Honda", "L15B7"), withEngine(CIVIC_HATCH, "Honda", "L15B7"),
                withEngine(CIVIC_MANUAL, "Honda", "K20C2")));

        assertEquals("Honda K20C2; Honda L15B7", query(db,
                "SELECT string_agg(builder || ' ' || engine_code, '; ' ORDER BY engine_code) FROM engines"));
        assertEquals("2", query(db, "SELECT count(*) FROM configurations c JOIN engines e ON e.id = c.engine_id "
                + "WHERE e.engine_code = 'L15B7'"));
    }

    @Test
    void refusedOnTheDemoFixturesAndOnADatabaseWithoutAKind() throws Exception {
        DataSource unmarked = TestDatabase.migratedDatabase("car_dealership_unmarked_test");
        IllegalStateException none = assertThrows(IllegalStateException.class,
                () -> new CatalogueLoader(unmarked).load(cars(CIVIC)));
        assertTrue(none.getMessage().contains("catalogue kind is not set"), none.getMessage());

        execute(unmarked, "INSERT INTO catalogue_info (kind) VALUES ('DEMO')");   // as recreate-demo would
        IllegalStateException demo = assertThrows(IllegalStateException.class,
                () -> new CatalogueLoader(unmarked).load(cars(CIVIC)));
        assertEquals("Refused loading the curated catalogue: this is a DEMO catalogue; allowed only in REAL or TEST",
                demo.getMessage());
        assertEquals("0", query(unmarked, "SELECT count(*) FROM makes"), "nothing written");
    }

    @Test
    void loadingTwiceGivesTheSameDatabase() throws Exception {
        loader.load(cars(CIVIC, CIVIC_HATCH));
        String once = tableCounts();

        assertEquals(new CatalogueLoader.LoadResult(0, 2), loader.load(cars(CIVIC, CIVIC_HATCH)));
        assertEquals(once, tableCounts());
    }

    @Test
    void aChangedValueIsUpdatedInPlace() throws Exception {
        loader.load(cars(CIVIC));
        loader.load(cars(CIVIC.replace(",24500,", ",24999,")));

        assertEquals("24999.00", query(db, "SELECT msrp FROM pricing"));
        assertEquals("1", query(db, "SELECT count(*) FROM configurations"));
    }

    @Test
    void newCarsHaveNoScoresAndTheRepositoryReadsThemAsNull() throws Exception {
        loader.load(cars(CIVIC));

        Car car = new JdbcCarRepository(db).findById("t-civic-sport-2024").orElseThrow();
        assertNull(car.getReliabilityScore(), "not assessed: null, not 0");
        assertNull(car.getAftermarketSupport());
        assertEquals(List.of("t-civic-sport-2024 (not assessed: reliability, aftermarket support)"),
                loader.unassessedIds());
    }

    @Test
    void reloadingNeverOverwritesPublishedScores() throws Exception {
        loader.load(cars(CIVIC));
        AssessmentFixtures.givePowertrainCodes(db);
        AssessmentPublisher publisher = new AssessmentPublisher(db);
        int reliability = AssessmentFixtures.approved(db, "RELIABILITY", 88, "t-civic-sport-2024");
        int aftermarket = AssessmentFixtures.approved(db, "AFTERMARKET", 70, "t-civic-sport-2024");
        publisher.publish(reliability, "test owner");
        publisher.publish(aftermarket, "test owner");

        loader.load(cars(CIVIC.replace(",158,", ",160,")));

        assertEquals("88/70/160/" + reliability + "/" + aftermarket, query(db,
                "SELECT reliability_score || '/' || aftermarket_support || '/' || horsepower || '/' "
                        + "|| reliability_assessment_id || '/' || aftermarket_assessment_id FROM car_specs"));
        assertEquals(List.of(), loader.unassessedIds());
    }

    @Test
    void aFailureWritesNothing() throws Exception {
        // Same trim and same powertrain as CIVIC (both engines unknown) but a different id: the database's
        // configurations_powertrain_unique rejects the second car, so the first must be rolled back too.
        List<CuratedCar> conflicting = List.of(cars(CIVIC).get(0),
                cars(CIVIC.replace("t-civic-sport-2024", "t-other-id")).get(0));

        RepositoryException e = assertThrows(RepositoryException.class, () -> loader.load(conflicting));
        assertTrue(e.getCause().getMessage().contains("configurations_powertrain_unique"), e.getCause().getMessage());
        assertEquals("0/0/0/0/0/0/0/0", tableCounts());
    }
}
