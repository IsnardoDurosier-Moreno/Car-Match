package com.dealership.model;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** MPG on the model (V5): missing stays missing, never 0; the average and EPA's official combined figure differ. */
class CarFuelEconomyTest {

    static final FuelEconomyProvenance FINAL_FE_GOV = new FuelEconomyProvenance("FUELECONOMY_GOV_LIVE",
            "AS_PUBLISHED", "FINAL", null, OffsetDateTime.parse("2026-12-28T12:00:00Z"), null);

    static Car car(Integer city, Integer highway, Powertrain powertrain, Integer official,
                   FuelEconomyProvenance provenance) {
        return new Car("t1", "Make", "Model", "Base", 2024, BodyStyle.SEDAN, BigDecimal.valueOf(30000),
                BigDecimal.valueOf(25000), 200, city, highway, BigDecimal.valueOf(80),
                Drivetrain.FWD, 4, Transmission.CVT, BigDecimal.valueOf(50), false,
                400, 5, powertrain, official, provenance);
    }

    @Test
    void missingMpgHasNoAverageAndIsNeverZero() {
        Car car = car(null, null, null, null, null);
        assertNull(car.getMpgCity());
        assertNull(car.getMpgHighway());
        assertNull(car.getMpgAverage());
        assertNull(car.getMpgSource());
    }

    @Test
    void theAverageIsTheIntegerMeanOfCityAndHighwayAsBefore() {
        assertEquals(35, car(31, 40, null, null, null).getMpgAverage());   // (31 + 40) / 2 = 35.5, truncated
        assertEquals(MpgSource.FIXTURE, car(31, 40, null, null, null).getMpgSource());
    }

    @Test
    void theOfficialCombinedFigureIsKeptApartFromTheAverage() {
        Car car = car(30, 38, Powertrain.GASOLINE, 33, FINAL_FE_GOV);
        assertEquals(34, car.getMpgAverage());
        assertEquals(33, car.getMpgCombinedOfficial());
        assertEquals(MpgSource.SOURCE_RECORD, car.getMpgSource());
        assertFalse(car.getFuelEconomyProvenance().isPreliminary());
    }

    @Test
    void cityAndHighwayGoTogether() {
        assertThrows(IllegalArgumentException.class, () -> car(30, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> car(null, 38, null, null, null));
    }

    @Test
    void anOfficialFigureNeedsItsSourceRecord() {
        assertThrows(IllegalArgumentException.class, () -> car(30, 38, Powertrain.GASOLINE, 33, null));
    }

    /** An official combined figure is a gasoline figure: never for a BEV, a PHEV or an unverified powertrain. */
    @Test
    void anOfficialFigureNeedsAGasolineOrConventionalHybridPowertrain() {
        assertEquals(33, car(30, 38, Powertrain.CONVENTIONAL_HYBRID, 33, FINAL_FE_GOV).getMpgCombinedOfficial());
        // e.g. a PHEV's gasoline-mode combined MPG (40) offered as its official figure
        for (Powertrain electric : new Powertrain[] {Powertrain.BEV, Powertrain.PHEV}) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> car(null, null, electric, 40, FINAL_FE_GOV));
            assertTrue(e.getMessage().contains("not to " + electric), e.getMessage());
        }
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> car(null, null, null, 33, FINAL_FE_GOV));
        assertTrue(e.getMessage().contains("unverified powertrain"), e.getMessage());
        // without an official figure, a BEV or PHEV is represented normally: no MPG, provenance kept
        Car phev = car(null, null, Powertrain.PHEV, null, FINAL_FE_GOV);
        assertNull(phev.getMpgCombinedOfficial());
        assertNull(phev.getMpgAverage());
        assertEquals(FINAL_FE_GOV, phev.getFuelEconomyProvenance());
    }

    @Test
    void onlyGasolineAndConventionalHybridsUseGasolineMpg() {
        assertTrue(Powertrain.GASOLINE.usesGasolineMpg());
        assertTrue(Powertrain.CONVENTIONAL_HYBRID.usesGasolineMpg());
        assertFalse(Powertrain.BEV.usesGasolineMpg());
        assertFalse(Powertrain.PHEV.usesGasolineMpg());
    }
}
