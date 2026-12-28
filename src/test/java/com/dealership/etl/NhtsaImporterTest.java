package com.dealership.etl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.util.List;

import static com.dealership.etl.EtlTestData.CIVIC;
import static com.dealership.etl.EtlTestData.CIVIC_HATCH;
import static com.dealership.etl.EtlTestData.cars;
import static com.dealership.etl.EtlTestData.query;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NhtsaImporterTest {

    private DataSource db;

    @BeforeEach
    void setUp() throws Exception {
        db = EtlTestData.freshDatabase();
    }

    private ImportReport run(FakeTransport http, List<CuratedCar> cars) {
        new CatalogueLoader(db).load(cars);
        ImportReport report = new ImportReport();
        new NhtsaImporter(new NhtsaClient(http, null), db).run(cars, report);
        return report;
    }

    private String counts() throws Exception {
        return query(db, "SELECT string_agg(kind || ' ' || nhtsa_model || ' ' || model_year || '=' || record_count, "
                + "'; ' ORDER BY kind, nhtsa_model) FROM nhtsa_counts");
    }

    @Test
    void successfulCountsAreStoredUnderEachEndpointsOwnName() throws Exception {
        FakeTransport http = new FakeTransport()
                .answer("recallsByVehicle", 200, "recalls-civic-2024.json")
                .answer("products/vehicle/models", 200, "complaint-index-honda-2024.json")
                .answer("complaintsByVehicle", 200, "complaints-with-duplicate.json");

        ImportReport report = run(http, cars(CIVIC, CIVIC_HATCH));

        assertEquals("COMPLAINTS CIVIC HATCHBACK 2024=3; COMPLAINTS CIVIC SEDAN 2024=3; RECALLS CIVIC 2024=3", counts());
        assertEquals(3, report.nhtsaCountsWritten());
        assertTrue(report.nhtsaFailures().isEmpty(), report.nhtsaFailures().toString());
    }

    @Test
    void sharedNamesAreRequestedOnce() throws Exception {
        FakeTransport http = new FakeTransport()
                .answer("recallsByVehicle", 200, "recalls-civic-2024.json")
                .answer("products/vehicle/models", 200, "complaint-index-honda-2024.json")
                .answer("complaintsByVehicle", 200, "complaints-with-duplicate.json");

        run(http, cars(CIVIC, CIVIC_HATCH));

        // both trims use recalls name CIVIC: one recalls request; one index request for Honda 2024; two complaint names
        assertEquals(4, http.requested.size(), http.requested.toString());
    }

    @Test
    void aFailedRequestStoresNothingAndIsReported() throws Exception {
        FakeTransport http = new FakeTransport()
                .answer("recallsByVehicle", 400, "error-400.json")
                .answer("products/vehicle/models", 200, "complaint-index-honda-2024.json")
                .answer("complaintsByVehicle", 503, "error-400.json");

        ImportReport report = run(http, cars(CIVIC));

        assertEquals("0", query(db, "SELECT count(*) FROM nhtsa_counts"), "a failure must never be stored as 0");
        assertEquals(2, report.nhtsaFailures().size(), report.nhtsaFailures().toString());
        assertTrue(report.nhtsaFailures().get(0).startsWith("recalls 2024 Honda CIVIC: HTTP 400"));
        assertTrue(report.nhtsaFailures().get(1).startsWith("complaints 2024 Honda CIVIC SEDAN: HTTP 503"));
    }

    @Test
    void aLaterFailureKeepsTheEarlierCount() throws Exception {
        run(new FakeTransport()
                .answer("recallsByVehicle", 200, "recalls-civic-2024.json")
                .answer("products/vehicle/models", 200, "complaint-index-honda-2024.json")
                .answer("complaintsByVehicle", 200, "complaints-with-duplicate.json"), cars(CIVIC));

        ImportReport second = run(new FakeTransport()
                .answer("recallsByVehicle", 503, "error-400.json")
                .answer("products/vehicle/models", 200, "complaint-index-honda-2024.json")
                .answer("complaintsByVehicle", 200, "complaints-with-duplicate.json"), cars(CIVIC));

        assertEquals("COMPLAINTS CIVIC SEDAN 2024=3; RECALLS CIVIC 2024=3", counts(), "not replaced by 0");
        assertEquals(1, second.nhtsaFailures().size());
    }

    @Test
    void aNameNotInNhtsasIndexIsAMappingProblemNotZero() throws Exception {
        FakeTransport http = new FakeTransport()
                .answer("recallsByVehicle", 200, "recalls-civic-2024.json")
                .answer("products/vehicle/models", 200, "complaint-index-honda-2024.json");

        ImportReport report = run(http, cars(CIVIC.replace(",CIVIC SEDAN,", ",CIVIC,")));

        assertEquals("RECALLS CIVIC 2024=3", counts());
        assertEquals(List.of("complaints 2024 Honda CIVIC: \"CIVIC\" is not in NHTSA's complaint index for that "
                + "make and year (fix nhtsa_complaints_model)"), report.nhtsaFailures());
        assertTrue(http.requested.stream().noneMatch(u -> u.toString().contains("complaintsByVehicle")),
                "an unlisted name must not be queried");
    }

    @Test
    void carsWithoutNhtsaNamesAreReportedAsMissing() throws Exception {
        String unmapped = CIVIC.replace(",CIVIC,CIVIC SEDAN,", ",,,");

        ImportReport report = run(new FakeTransport(), cars(unmapped));

        assertEquals(List.of("t-civic-sport-2024: no nhtsa_recalls_model, recalls not fetched",
                "t-civic-sport-2024: no nhtsa_complaints_model, complaints not fetched"), report.missing());
    }
}
