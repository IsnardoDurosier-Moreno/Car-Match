package com.dealership.etl;

import com.dealership.etl.FuelEconomyGovVehicles.Vehicle;
import com.dealership.etl.FuelEconomySourceManifest.Source;
import com.dealership.etl.VehiclesCsvFixture.Row;
import com.dealership.repository.TestDatabase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.List;
import java.util.Set;

import static com.dealership.etl.EtlTestData.execute;
import static com.dealership.etl.EtlTestData.query;
import static com.dealership.etl.VehiclesCsvFixture.bev;
import static com.dealership.etl.VehiclesCsvFixture.gasoline;
import static com.dealership.etl.VehiclesCsvFixture.hybrid;
import static com.dealership.etl.VehiclesCsvFixture.phev;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Loading made-up vehicles.csv rows into the V5 tables: exactness, re-runs, all-or-nothing, catalogue kinds. */
class FuelEconomyImporterTest {

    private static final String NAME = "car_dealership_fe_import_test";

    @TempDir
    Path dir;

    private DataSource db;

    @BeforeEach
    void setUp() throws Exception {
        String skip = TestDatabase.skipReason();
        assumeTrue(skip == null, () -> skip);
        db = TestDatabase.freshDatabase(NAME);
    }

    private static final Row[] FILE = {
            gasoline("101", 2024), hybrid("102", 2024).with("eng_dscr", "SIDI; Mild Hybrid"), bev("103", 2024),
            phev("104", 2024), gasoline("105", 2024).with("atvType", "Diesel").with("fuelType1", "Diesel"),
            gasoline("201", 2023).with("drive", "4-Wheel or All-Wheel Drive").with("trany", "Automatic (AM-S7)"),
            gasoline("301", 2027)};

    private Source source;
    private List<Vehicle> vehicles;

    private FuelEconomyImporter.Result load(Integer... years) throws Exception {
        List<String> lines = VehiclesCsvFixture.lines(FILE);
        Path zip = VehiclesCsvFixture.zip(dir, lines);
        source = VehiclesCsvFixture.source(zip, lines);
        vehicles = FuelEconomyGovVehicles.parse(FuelEconomySourceFile.readVerified(source, zip));
        return new FuelEconomyImporter(db).load(source, vehicles, Set.of(years));
    }

    private String counts() throws Exception {
        return query(db, "SELECT (SELECT count(*) FROM fuel_economy_sources) || ' sources, '"
                + " || (SELECT count(*) FROM fuel_economy_source_years) || ' years, '"
                + " || (SELECT count(*) FROM fuel_economy_records) || ' records, '"
                + " || (SELECT count(*) FROM fuel_economy_values) || ' values'");
    }

    @Test
    void theNamedYearsAreLoadedExactlyAsTheFileGivesThem() throws Exception {
        FuelEconomyImporter.Result r = load(2024, 2027);

        assertEquals(List.of(2024, 2027), r.yearsLoaded());
        assertTrue(r.newSource());
        // 101: 3, 102: 3, 103: 7, 104: 10, 105 (diesel): 0, 301: 3
        assertEquals("1 sources, 2 years, 6 records, 26 values", counts());
        assertEquals(26, r.valuesWritten());
        assertEquals("FUELECONOMY_GOV_ARCHIVED|https://example.org/archive/vehicles.csv.zip|2026-11-29 15:58:02+00|"
                        + source.sha256() + "|DEVELOPMENT_ONLY|2026-11-20",
                query(db, "SELECT source_kind || '|' || archived_url || '|' || (snapshot_at AT TIME ZONE 'UTC') "
                        + "|| '+00|' || sha256 || '|' || approved_use || '|' || source_stated_date "
                        + "FROM fuel_economy_sources"));
        assertEquals("2024 NOT_STATED; 2027 PRELIMINARY", query(db, "SELECT string_agg(model_year || ' ' "
                + "|| year_status, '; ' ORDER BY model_year) FROM fuel_economy_source_years"));
        assertEquals("101 GASOLINE; 102 CONVENTIONAL_HYBRID; 103 BEV; 104 PHEV; 105 -; 301 GASOLINE",
                query(db, "SELECT string_agg(external_id || ' ' || coalesce(powertrain, '-'), '; ' "
                        + "ORDER BY external_id) FROM fuel_economy_records"));
        assertEquals("28.5000 kWh/100 mi", query(db, "SELECT value::text || ' ' || source_unit FROM fuel_economy_values"
                + " v JOIN fuel_economy_records r ON r.id = v.record_id WHERE r.external_id = '103' "
                + "AND v.measure = 'ELECTRIC_KWH_PER_100MI' AND v.cycle = 'CITY'"), "exact text, unrounded");
        assertEquals("0", query(db, "SELECT count(*) FROM fuel_economy_values v JOIN fuel_economy_records r "
                + "ON r.id = v.record_id WHERE v.value::text <> r.raw_row->>v.source_field"));
        assertEquals("84", query(db, "SELECT min((SELECT count(*) FROM jsonb_object_keys(raw_row))) "
                + "FROM fuel_economy_records"));
        assertEquals("AS_PUBLISHED|EXM|2025-09-15|atvType='Hybrid'; fuelType1='Regular Gasoline'; fuelType2=''; "
                        + "fuelType='Regular'; eng_dscr='SIDI; Mild Hybrid'",
                query(db, "SELECT value_kind || '|' || mfr_code || '|' || source_modified_on || '|' "
                        + "|| powertrain_evidence FROM fuel_economy_records WHERE external_id = '102'"));
    }

    @Test
    void importingTheSameFileAgainChangesNothing() throws Exception {
        load(2024, 2027);
        String before = counts();

        FuelEconomyImporter.Result again = load(2024, 2027);

        assertEquals(before, counts());
        assertFalse(again.newSource());
        assertEquals(List.of(2024, 2027), again.yearsAlreadyLoaded());
        assertTrue(again.yearsLoaded().isEmpty());
        assertTrue(again.loaded().isEmpty());
    }

    @Test
    void moreYearsCanBeAddedToTheSameSourceLater() throws Exception {
        load(2024);
        FuelEconomyImporter.Result later = load(2023, 2024, 2030);

        assertEquals(List.of(2023), later.yearsLoaded());
        assertEquals(List.of(2024), later.yearsAlreadyLoaded());
        assertEquals(List.of(2030), later.yearsWithoutRows(), "a year the file doesn't have gets no source-year row");
        assertEquals("1 sources, 2 years, 6 records, 26 values", counts());
        assertEquals("NULL|NULL", query(db, "SELECT coalesce(drivetrain, 'NULL') || '|' || coalesce(transmission, "
                + "'NULL') FROM fuel_economy_records WHERE external_id = '201'"));
    }

    @Test
    void aRowTheDatabaseRefusesLeavesNothingWritten() throws Exception {
        FILE[6].with("mfrCode", "WAY-TOO-LONG-CODE");     // mfr_code is VARCHAR(10)
        try {
            IllegalStateException e = assertThrows(IllegalStateException.class, () -> load(2024, 2027));
            assertTrue(e.getMessage().startsWith("Fuel economy not imported, nothing was written"), e.getMessage());
            assertEquals("0 sources, 0 years, 0 records, 0 values", counts(), "not even the 2024 rows or the source");
        } finally {
            FILE[6].with("mfrCode", "EXM");
        }
    }

    @Test
    void theRealCatalogueIsRefusedBeforeAnythingIsWritten() throws Exception {
        db = TestDatabase.migratedDatabase(NAME);
        execute(db, "INSERT INTO catalogue_info (kind) VALUES ('REAL')");   // a test can't use init REAL

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> load(2024));
        assertTrue(e.getMessage().contains("importing a development-only fuel-economy source")
                && e.getMessage().contains("REAL"), "the importer's own check, before V5's trigger: " + e.getMessage());
        assertEquals("0 sources, 0 years, 0 records, 0 values", counts());
    }

    @Test
    void aDemoCatalogueIsAllowed() throws Exception {
        db = TestDatabase.migratedDatabase(NAME);
        execute(db, "INSERT INTO catalogue_info (kind) VALUES ('DEMO')");

        assertEquals(List.of(2024), load(2024).yearsLoaded());
    }

    @Test
    void withoutNamedYearsTheCataloguesOwnYearsAreLoaded() throws Exception {
        try (Connection c = db.getConnection()) {
            TestDatabase.loadSeed(c);           // the 44 demo fixtures, MY1998-2024
        }
        FuelEconomyImporter.Result r = load();

        assertEquals(List.of(2023, 2024), r.yearsLoaded(), "2027 isn't in the catalogue");
        assertTrue(r.yearsWithoutRows().containsAll(List.of(1998, 2001, 2008, 2022)), r.yearsWithoutRows().toString());
    }

    @Test
    void withoutNamedYearsAnEmptyCatalogueIsRefused() {
        IllegalStateException e = assertThrows(IllegalStateException.class, this::load);
        assertTrue(e.getMessage().contains("name them with --years"), e.getMessage());
    }

    @Test
    void aRecordedFileWhoseManifestEntryChangedIsRefused() throws Exception {
        load(2024);
        execute(db, "ALTER TABLE fuel_economy_sources DISABLE TRIGGER fuel_economy_sources_kept");
        execute(db, "UPDATE fuel_economy_sources SET original_url = 'https://example.org/elsewhere'");
        execute(db, "ALTER TABLE fuel_economy_sources ENABLE TRIGGER fuel_economy_sources_kept");

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> load(2023));
        assertTrue(e.getMessage().contains("different provenance"), e.getMessage());
    }

    @Test
    void theReportCountsWhatWasLoaded() throws Exception {
        FuelEconomyImporter.Result r = load(2023, 2024);
        String text = FuelEconomyImportReport.toText(source, NAME, r);

        assertTrue(text.contains("model years loaded: [2023, 2024]"), text);
        assertTrue(text.contains("MY2024: {BEV=1, CONVENTIONAL_HYBRID=1, GASOLINE=1, PHEV=1, unclassified=1}"), text);
        assertTrue(text.contains("1  Diesel | Diesel | "), text);
        assertTrue(text.contains("mild hybrids (classed CONVENTIONAL_HYBRID, as EPA's atvType): 1"), text);
        assertTrue(text.contains("1  '4-Wheel or All-Wheel Drive'"), text);
        assertTrue(text.contains("1  'Automatic (AM-S7)'"), text);
        assertTrue(text.contains("1  'Automatic (A1)'"), text);
        assertTrue(text.contains("1  BEV"), "the BEV's blank cylinders: " + text);
    }
}
