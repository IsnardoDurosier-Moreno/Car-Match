package com.dealership.etl;

import com.dealership.model.Car;
import com.dealership.model.FuelEconomyProvenance;
import com.dealership.model.MpgSource;
import com.dealership.model.Powertrain;
import com.dealership.preference.UserPreferences;
import com.dealership.preference.VehicleUseCase;
import com.dealership.repository.JdbcCarRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

import static com.dealership.etl.AssessmentFixtures.transaction;
import static com.dealership.etl.EtlTestData.CIVIC;
import static com.dealership.etl.EtlTestData.CIVIC_HATCH;
import static com.dealership.etl.EtlTestData.cars;
import static com.dealership.etl.FuelEconomyFixtures.FE_GOV;
import static com.dealership.etl.FuelEconomyFixtures.OWNER;
import static com.dealership.etl.FuelEconomyFixtures.SPORT;
import static com.dealership.etl.FuelEconomyFixtures.TRENDS;
import static com.dealership.etl.FuelEconomyFixtures.approvedMapping;
import static com.dealership.etl.FuelEconomyFixtures.claim;
import static com.dealership.etl.FuelEconomyFixtures.config;
import static com.dealership.etl.FuelEconomyFixtures.gasolineMpg;
import static com.dealership.etl.FuelEconomyFixtures.gasolineRecord;
import static com.dealership.etl.FuelEconomyFixtures.record;
import static com.dealership.etl.FuelEconomyFixtures.select;
import static com.dealership.etl.FuelEconomyFixtures.source;
import static com.dealership.etl.FuelEconomyFixtures.value;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** What the application reads (JdbcCarRepository) once a fuel-economy record is selected, and what SQL filters. */
class FuelEconomyReadTest {

    private static final String HATCH = "t-civic-hatch-2024";
    private static final int YEAR = 2026;

    private DataSource db;

    @BeforeEach
    void setUp() throws Exception {
        db = EtlTestData.freshDatabase();
        new CatalogueLoader(db).load(cars(CIVIC, CIVIC_HATCH));
    }

    private Car read(String publicId) {
        return new JdbcCarRepository(db).findById(publicId).orElseThrow();
    }

    @Test
    void aSelectedRecordGivesItsMpgOfficialCombinedPowertrainAndProvenance() throws Exception {
        claim(db, SPORT, "GASOLINE");
        select(db, approvedMapping(db, SPORT, gasolineRecord(db, FE_GOV, "PRELIMINARY", 30, 38, 33)));

        Car car = read(SPORT);
        assertEquals(30, car.getMpgCity());
        assertEquals(38, car.getMpgHighway());
        assertEquals(34, car.getMpgAverage());
        assertEquals(33, car.getMpgCombinedOfficial());
        assertEquals(Powertrain.GASOLINE, car.getPowertrain());
        assertEquals(MpgSource.SOURCE_RECORD, car.getMpgSource());
        assertEquals(new FuelEconomyProvenance("FUELECONOMY_GOV_LIVE", "AS_PUBLISHED", "PRELIMINARY", null,
                OffsetDateTime.parse("2026-12-28T12:00:00Z"), null), normalise(car.getFuelEconomyProvenance()));
    }

    @Test
    void aTrendsRecordIsShownAsOriginalSticker() throws Exception {
        claim(db, SPORT, "GASOLINE");
        select(db, approvedMapping(db, SPORT, gasolineRecord(db, TRENDS, "FINAL", 29, 37, 32)));
        Car car = read(SPORT);
        assertEquals("ORIGINAL_STICKER", car.getFuelEconomyProvenance().valueKind());
        assertEquals("FINAL", car.getFuelEconomyProvenance().yearStatus());
    }

    @Test
    void aPhevsGasolineModeIsNeverReadAsItsMpgOrItsOfficialCombined() throws Exception {
        transaction(db, OWNER, "SELECT set_powertrain_claim(" + config(SPORT) + ", 'PHEV', 'test brochure', "
                + "'Powertrain: \"plug-in hybrid\"', 'MY2024 sport')");
        int phev = record(db, source(db, FE_GOV, "FINAL"), "PHEV");
        gasolineMpg(db, phev, 41, 38, 40);
        value(db, phev, "COMPOSITE_MPGE", "COMBINED", "75", "MPGe");
        select(db, approvedMapping(db, SPORT, phev));

        Car car = read(SPORT);
        assertNull(car.getMpgCity());
        assertNull(car.getMpgAverage());
        assertNull(car.getMpgCombinedOfficial());
        assertEquals(Powertrain.PHEV, car.getPowertrain());
        assertNull(car.getMpgSource());
    }

    @Test
    void aBevHasNoGasolineMpg() throws Exception {
        claim(db, SPORT, "BEV");
        int bev = record(db, source(db, FE_GOV, "FINAL"), "BEV", "'FWD'", "'CVT'", "NULL");
        value(db, bev, "ELECTRIC_MPGE", "COMBINED", "132", "MPGe");
        select(db, approvedMapping(db, SPORT, bev));

        Car car = read(SPORT);
        assertNull(car.getMpgAverage());
        assertNull(car.getMpgCombinedOfficial());
        assertEquals(Powertrain.BEV, car.getPowertrain());
    }

    @Test
    void fixtureMpgHasNoProvenance() {
        Car car = read(HATCH);
        assertEquals(35, car.getMpgAverage());
        assertEquals(MpgSource.FIXTURE, car.getMpgSource());
        assertNull(car.getFuelEconomyProvenance());
        assertNull(car.getPowertrain());
        assertNull(car.getMpgCombinedOfficial());
    }

    @Test
    void sqlFailsUnknownMpgOnARequiredMinimumAndListsItSeparately() throws Exception {
        claim(db, SPORT, "BEV");
        int bev = record(db, source(db, FE_GOV, "FINAL"), "BEV", "'FWD'", "'CVT'", "NULL");
        select(db, approvedMapping(db, SPORT, bev));
        JdbcCarRepository repository = new JdbcCarRepository(db);
        UserPreferences.Builder prefs = UserPreferences.builder().budgetMax(BigDecimal.valueOf(80000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING);

        assertEquals(List.of(HATCH), ids(repository.findMatching(prefs.requiredMinMpg(25).build(), YEAR)));
        assertEquals(List.of(SPORT), ids(repository.findUnverifiedMpg(prefs.requiredMinMpg(25).build(), YEAR)));
        assertEquals(List.of(), ids(repository.findMatching(prefs.requiredMinMpg(36).build(), YEAR)));
        assertEquals(List.of(HATCH, SPORT),
                ids(repository.findMatching(prefs.requiredMinMpg(null).build(), YEAR)));
    }

    private static List<String> ids(List<Car> cars) {
        return cars.stream().map(Car::getId).sorted().toList();
    }

    /** The same instant in UTC, so equality doesn't depend on the session's time zone. */
    private static FuelEconomyProvenance normalise(FuelEconomyProvenance p) {
        return new FuelEconomyProvenance(p.sourceKind(), p.valueKind(), p.yearStatus(), p.sourceStatedDate(),
                p.retrievedAt().withOffsetSameInstant(java.time.ZoneOffset.UTC),
                p.snapshotAt() == null ? null : p.snapshotAt().withOffsetSameInstant(java.time.ZoneOffset.UTC));
    }
}
