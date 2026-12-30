package com.dealership.etl;

import com.dealership.etl.FuelEconomyMappingResearch.Candidate;
import com.dealership.etl.FuelEconomyMappingResearch.Candidates;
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

import static com.dealership.etl.EtlTestData.query;
import static com.dealership.etl.VehiclesCsvFixture.bev;
import static com.dealership.etl.VehiclesCsvFixture.gasoline;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Candidates and proposals against the demo fixtures' Civic (c001: MY2024 Honda Civic Sport, FWD, CVT, 4 cylinders,
 * no powertrain claim), with made-up records.
 */
class FuelEconomyMappingResearchTest {

    private static final String NAME = "car_dealership_fe_research_test";
    private static final String CIVIC = "c001";

    @TempDir
    Path dir;

    private DataSource db;
    private FuelEconomyMappingResearch research;

    @BeforeEach
    void setUp() throws Exception {
        String skip = TestDatabase.skipReason();
        assumeTrue(skip == null, () -> skip);
        db = TestDatabase.freshDatabase(NAME);
        try (Connection c = db.getConnection()) {
            TestDatabase.loadSeed(c);
        }
        Row[] rows = {
                gasoline("1", 2024).with("model", "Civic 4Dr"),                                  // fits
                gasoline("2", 2024).with("model", "Civic 5Dr").with("drive", "4-Wheel or All-Wheel Drive")
                        .with("trany", "Automatic (AM-S7)"),                                     // needs resolutions
                gasoline("3", 2024).with("model", "Civic Si").with("trany", "Manual 6-spd"),    // conflicts
                gasoline("4", 2024).with("model", "Civic Type R").with("cylinders", "6"),       // conflicts
                gasoline("5", 2024).with("model", "Other_Car 100%"),                            // fits, odd name
                bev("6", 2024).with("model", "Volt-ish")
                        .with("trany", "Automatic (variable gear ratios)"),                      // fits: no claim yet
                gasoline("7", 2023).with("model", "Civic 4Dr")};                                // other year
        List<String> lines = VehiclesCsvFixture.lines(rows);
        Path zip = VehiclesCsvFixture.zip(dir, lines);
        FuelEconomySourceManifest.Source source = VehiclesCsvFixture.source(zip, lines);
        new FuelEconomyImporter(db).load(source,
                FuelEconomyGovVehicles.parse(FuelEconomySourceFile.readVerified(source, zip)), Set.of(2023, 2024));
        research = new FuelEconomyMappingResearch(db);
    }

    private static List<String> ids(Candidates c) {
        return c.shown().stream().map(Candidate::externalId).toList();
    }

    private int recordId(String externalId) throws Exception {
        return Integer.parseInt(query(db, "SELECT id FROM fuel_economy_records WHERE external_id = '" + externalId
                + "'"));
    }

    // --- Candidates ---

    @Test
    void candidatesAreTheConfigurationsYearWithoutConflictingFacts() {
        Candidates c = research.candidates(CIVIC, null, false, 50);

        assertEquals("Honda Civic Sport MY2024 FWD CVT 4", c.configuration().make() + " " + c.configuration().model()
                + " " + c.configuration().trim() + " MY" + c.configuration().modelYear() + " "
                + c.configuration().drivetrain() + " " + c.configuration().transmission() + " "
                + c.configuration().cylinders());
        assertEquals(List.of("1", "2", "5", "6"), ids(c), "record 7 is MY2023");
        assertEquals(4, c.matched());
        assertEquals(2, c.hiddenConflicts());
        Candidate two = c.shown().get(1);
        assertEquals(List.of("drivetrain", "transmission"), two.resolutions());
        assertEquals("Automatic (AM-S7)", two.trany());
        Candidate one = c.shown().get(0);
        assertEquals("35 MPG", one.combined());
        assertEquals("NOT_STATED", one.yearStatus());
    }

    @Test
    void allShowsTheConflictsAndNamesThem() {
        Candidates c = research.candidates(CIVIC, "civic", true, 50);

        assertEquals(List.of("1", "2", "3", "4"), ids(c));
        assertEquals(List.of("transmission MANUAL vs CVT"), c.shown().get(2).conflicts());
        assertEquals(6, c.shown().get(2).gears(), "shown from 'Manual 6-spd', never stored");
        assertEquals(List.of("cylinders 6 vs 4"), c.shown().get(3).conflicts());
    }

    @Test
    void aPowertrainClaimMakesOtherClassesConflict() throws Exception {
        AssessmentFixtures.transaction(db, "SELECT assessment_act_as('OWNER', 'Test Owner', 'claim for the test')",
                "UPDATE configurations SET powertrain_claim = 'GASOLINE', powertrain_claim_document = 'test doc', "
                        + "powertrain_claim_field = 'Fuel: gasoline', powertrain_claim_applicability = 'MY2024 c001' "
                        + "WHERE public_id = 'c001'");

        Candidates c = research.candidates(CIVIC, "volt", true, 50);
        assertEquals(List.of("powertrain BEV vs claim GASOLINE"), c.shown().get(0).conflicts());
    }

    @Test
    void theSearchTextIsALiteralNeverAPattern() {
        assertEquals(List.of("5"), ids(research.candidates(CIVIC, "r_car 100%", false, 50)));
        assertEquals(List.of("5"), ids(research.candidates(CIVIC, "%", false, 50)), "only record 5 contains '%'");
        assertEquals(List.of(), ids(research.candidates(CIVIC, "' OR '1'='1", false, 50)));
    }

    @Test
    void theLimitCutsTheListButNotTheCount() {
        Candidates c = research.candidates(CIVIC, null, false, 2);
        assertEquals(2, c.shown().size());
        assertEquals(4, c.matched());
    }

    @Test
    void anUnknownConfigurationIsRefusedByName() {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> research.candidates("c999", null, false, 50));
        assertEquals("No configuration with public id c999", e.getMessage());
    }

    // --- Proposals ---

    @Test
    void aResearcherProposesAndTheMappingWaitsForTheOwner() throws Exception {
        int id = research.propose(CIVIC, recordId("1"), "RESEARCHER", "Test Researcher",
                "Sport trim only; EPA groups the Civic sedan trims", "2.0 L 4-cylinder, as the catalogue", null, null);

        assertEquals("PROPOSED|Test Researcher|RESEARCHER|c001", query(db, "SELECT m.status || '|' || m.proposed_by "
                + "|| '|' || m.proposed_by_role || '|' || c.public_id FROM fuel_economy_mappings m "
                + "JOIN configurations c ON c.id = m.configuration_id WHERE m.id = " + id));
        assertEquals("MAPPING_PROPOSED|Test Researcher|RESEARCHER", query(db, "SELECT event || '|' || actor_name || "
                + "'|' || actor_role FROM fuel_economy_events WHERE mapping_id = " + id));
        assertEquals("(no row)", query(db, "SELECT fuel_economy_mapping_id FROM car_specs cs JOIN configurations c "
                + "ON c.id = cs.configuration_id WHERE c.public_id = 'c001' AND fuel_economy_mapping_id IS NOT NULL"),
                "nothing published");
    }

    @Test
    void aProposalCarriesTheWrittenResolutionsForNullFacts() throws Exception {
        int id = research.propose(CIVIC, recordId("2"), "OWNER", "Test Owner", "trims note", "engine note",
                "Honda documents FWD for this trim", "Honda documents a CVT for this trim");
        assertEquals("Honda documents FWD for this trim|Honda documents a CVT for this trim", query(db,
                "SELECT drivetrain_resolution || '|' || transmission_resolution FROM fuel_economy_mappings WHERE id = "
                        + id));
    }

    @Test
    void theDatabaseRefusesAProposalWithoutARecognisedActorOrNotesAndNothingIsWritten() throws Exception {
        int record = recordId("1");
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> research.propose(CIVIC, record,
                "INTERN", "Someone", "trims", "engine", null, null));
        assertTrue(e.getMessage().contains("Unknown actor role INTERN"), e.getMessage());

        assertThrows(IllegalStateException.class,
                () -> research.propose(CIVIC, record, "RESEARCHER", "Test Researcher", " ", "engine", null, null));
        assertThrows(IllegalStateException.class,
                () -> research.propose(CIVIC, record, "RESEARCHER", " ", "trims", "engine", null, null));
        assertEquals("0", query(db, "SELECT count(*) FROM fuel_economy_mappings"));
        assertEquals("0", query(db, "SELECT count(*) FROM fuel_economy_events"));
    }
}
