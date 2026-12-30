package com.dealership.etl;

import com.dealership.etl.FuelEconomyGovVehicles.Value;
import com.dealership.etl.FuelEconomyGovVehicles.Vehicle;
import com.dealership.etl.VehiclesCsvFixture.Row;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static com.dealership.etl.VehiclesCsvFixture.bev;
import static com.dealership.etl.VehiclesCsvFixture.gasoline;
import static com.dealership.etl.VehiclesCsvFixture.hybrid;
import static com.dealership.etl.VehiclesCsvFixture.lines;
import static com.dealership.etl.VehiclesCsvFixture.phev;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The vehicles.csv transform on made-up rows: classification, normalisation, values, and refusals. */
class FuelEconomyGovVehiclesTest {

    private static Vehicle one(Row row) {
        List<Vehicle> v = FuelEconomyGovVehicles.parse(lines(row));
        assertEquals(1, v.size());
        return v.get(0);
    }

    private static String values(Vehicle v) {
        return v.values().stream().map(x -> x.measure() + "/" + x.cycle() + "=" + x.value().toPlainString() + " "
                + x.sourceUnit() + " (" + x.sourceField() + ")").collect(Collectors.joining("; "));
    }

    // --- Powertrain: the approved rule table; everything else unclassified ---

    @ParameterizedTest(name = "[{0}] [{1}] [{2}] -> {3}")
    @CsvSource(nullValues = "null", value = {
            "'', Regular Gasoline, '', GASOLINE",
            "'', Midgrade Gasoline, '', GASOLINE",
            "'', Premium Gasoline, '', GASOLINE",
            "Hybrid, Regular Gasoline, '', CONVENTIONAL_HYBRID",
            "Hybrid, Premium Gasoline, '', CONVENTIONAL_HYBRID",
            "Hybrid, Midgrade Gasoline, '', CONVENTIONAL_HYBRID",
            "EV, Electricity, '', BEV",
            "Plug-in Hybrid, Regular Gasoline, Electricity, PHEV",
            "Plug-in Hybrid, Premium Gasoline, Electricity, PHEV",
            // unclassified: other fuels, and combinations that don't fit one class exactly
            "FFV, Regular Gasoline, E85, null",
            "FFV, Premium Gasoline, E85, null",
            "Diesel, Diesel, '', null",
            "'', Diesel, '', null",
            "CNG, Natural Gas, '', null",
            "'', Natural Gas, '', null",
            "Bifuel (CNG), Regular Gasoline, Natural Gas, null",
            "Bifuel (LPG), Regular Gasoline, Propane, null",
            "FCV, Hydrogen, '', null",
            "eFCV, '', '', null",
            "EV, Regular Gasoline, '', null",
            "Hybrid, Diesel, '', null",
            "Plug-in Hybrid, Regular Gasoline, '', null",
            "'', Regular Gasoline, Electricity, null",
            "Mild Hybrid, Regular Gasoline, '', null"})
    void powertrainComesOnlyFromTheSourcesOwnFields(String atv, String fuel1, String fuel2, String expected) {
        Vehicle v = one(gasoline("1", 2024).with("atvType", atv).with("fuelType1", fuel1).with("fuelType2", fuel2));
        assertEquals(expected, v.powertrain());
        assertTrue(v.powertrainEvidence().startsWith("atvType='" + atv + "'; fuelType1='" + fuel1 + "'; fuelType2='"
                + fuel2 + "'"), v.powertrainEvidence());
    }

    @Test
    void namesNeverDecideThePowertrain() {
        Vehicle v = one(gasoline("1", 2024).with("model", "Hybrid EV Plug-in").with("baseModel", "Hybrid"));
        assertEquals("GASOLINE", v.powertrain());
    }

    @Test
    void mildHybridsFollowEpasAtvTypeAndKeepEngDscrInTheEvidence() {
        Vehicle mild = one(hybrid("1", 2024).with("eng_dscr", "SIDI; Mild Hybrid"));
        assertEquals("CONVENTIONAL_HYBRID", mild.powertrain());
        assertTrue(mild.mildHybrid());
        assertTrue(mild.powertrainEvidence().endsWith("eng_dscr='SIDI; Mild Hybrid'"), mild.powertrainEvidence());
        assertFalse(one(hybrid("2", 2024)).mildHybrid());
        assertFalse(one(gasoline("3", 2024).with("eng_dscr", "Mild Hybrid")).mildHybrid(), "only a hybrid by atvType");
    }

    // --- Drivetrain and transmission ---

    @ParameterizedTest(name = "''{0}'' -> {1}")
    @CsvSource(nullValues = "null", value = {
            "Front-Wheel Drive, FWD", "Rear-Wheel Drive, RWD", "All-Wheel Drive, AWD", "4-Wheel Drive, FOUR_WD",
            "Part-time 4-Wheel Drive, FOUR_WD", "4-Wheel or All-Wheel Drive, null", "2-Wheel Drive, null",
            "'', null", "front-wheel drive, null"})
    void drivetrainIsNormalisedOnlyWhenUnambiguous(String drive, String expected) {
        assertEquals(expected, FuelEconomyGovVehicles.drivetrain(drive));
    }

    @ParameterizedTest(name = "''{0}'' -> {1}, {2} gears")
    @CsvSource(nullValues = "null", value = {
            "Manual 6-spd, MANUAL, 6", "Manual 5-spd Doubled, MANUAL, 5", "Automatic 4-spd, AUTOMATIC, 4",
            "Automatic (S8), AUTOMATIC, 8", "Automatic (S10), AUTOMATIC, 10", "Automatic (A2), AUTOMATIC, 2",
            "Automatic (AV-S7), CVT, null", "Automatic (variable gear ratios), CVT, null",
            "Automatic (A1), null, null", "Automatic (AM-S7), null, null", "Automatic (AM7), null, null",
            "Automatic (L4), null, null", "'', null, null",
            // shapes not in the 2026-11-20 file are never guessed
            "Automatic (A3), null, null", "Automatic (AV), null, null", "Automatic (DCT7), null, null"})
    void transmissionIsManualAutomaticOrCvtAndNeverDct(String trany, String expected, Integer gears) {
        assertEquals(expected, FuelEconomyGovVehicles.transmission(trany));
        assertEquals(gears, FuelEconomyGovVehicles.gears(trany));
    }

    @Test
    void cylindersAreWholeOrNull() {
        assertEquals(4, one(gasoline("1", 2024)).cylinders());
        assertNull(one(gasoline("1", 2024).with("cylinders", "")).cylinders());
        assertNull(one(gasoline("1", 2024).with("cylinders", "NA")).cylinders());
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> one(gasoline("1", 2024).with("cylinders", "4.5")));
        assertTrue(e.getMessage().contains("cylinders is not a whole number"), e.getMessage());
    }

    // --- Values: exact text, per class, approved fields only ---

    @Test
    void gasolineAndHybridsStoreCityHighwayAndCombinedMpg() {
        assertEquals("GASOLINE_MPG/CITY=31 MPG (city08); GASOLINE_MPG/HIGHWAY=40 MPG (highway08); "
                + "GASOLINE_MPG/COMBINED=35 MPG (comb08)", values(one(gasoline("1", 2024))));
        assertEquals("GASOLINE_MPG/CITY=50 MPG (city08); GASOLINE_MPG/HIGHWAY=48 MPG (highway08); "
                + "GASOLINE_MPG/COMBINED=49 MPG (comb08)", values(one(hybrid("1", 2024))));
    }

    @Test
    void bevsStoreMpgeKwhAndRangeButNeverGasolineMpgOrTheUndefinedRanges() {
        Vehicle v = one(bev("1", 2024));
        assertEquals("ELECTRIC_MPGE/CITY=120 MPGe (city08); ELECTRIC_MPGE/HIGHWAY=100 MPGe (highway08); "
                + "ELECTRIC_MPGE/COMBINED=110 MPGe (comb08); ELECTRIC_KWH_PER_100MI/CITY=28.5000 kWh/100 mi (cityE); "
                + "ELECTRIC_KWH_PER_100MI/HIGHWAY=33.7 kWh/100 mi (highwayE); "
                + "ELECTRIC_KWH_PER_100MI/COMBINED=30.9 kWh/100 mi (combE); "
                + "ELECTRIC_RANGE_MI/COMBINED=300 miles (range)", values(v));
        assertEquals(new BigDecimal("28.5000").scale(), v.values().get(3).value().scale(), "the exact text, unrounded");
        assertTrue(v.values().stream().noneMatch(x -> x.sourceField().startsWith("rangeCity")
                || x.sourceField().startsWith("rangeHwy")));
    }

    @Test
    void phevsStoreTheirModesSeparatelyAndNotTheUndefinedFields() {
        assertEquals("GASOLINE_MPG/CITY=40 MPG (city08); GASOLINE_MPG/HIGHWAY=38 MPG (highway08); "
                + "GASOLINE_MPG/COMBINED=39 MPG (comb08); ELECTRIC_MPGE/CITY=100 MPGe (cityA08); "
                + "ELECTRIC_MPGE/HIGHWAY=90 MPGe (highwayA08); ELECTRIC_MPGE/COMBINED=95 MPGe (combA08); "
                + "COMPOSITE_MPGE/CITY=70 MPGe (phevCity); COMPOSITE_MPGE/HIGHWAY=65 MPGe (phevHwy); "
                + "COMPOSITE_MPGE/COMBINED=68 MPGe (phevComb); ELECTRIC_RANGE_MI/COMBINED=35 miles (rangeA)",
                values(one(phev("1", 2024))));
    }

    @Test
    void unclassifiedRowsGetNoValues() {
        Vehicle v = one(gasoline("1", 2024).with("atvType", "Diesel").with("fuelType1", "Diesel"));
        assertNull(v.powertrain());
        assertTrue(v.values().isEmpty());
        assertTrue(v.notGiven().isEmpty());
    }

    @Test
    void zeroOrBlankMeansNotGivenAndBecomesNoRow() {
        Vehicle v = one(bev("1", 2024).with("range", "0").with("cityE", "").with("highwayE", "0.0"));
        assertEquals(List.of("cityE", "highwayE", "range"), v.notGiven());
        assertTrue(v.values().stream().noneMatch(x -> x.value().signum() == 0));
        assertEquals(4, v.values().size());
    }

    @ParameterizedTest(name = "{0} = ''{1}''")
    @CsvSource({"city08, 30.5, is not a whole number", "comb08, 35.0001, is not a whole number",
            "highway08, n/a, is not a number", "city08, -31, is negative"})
    void labelFiguresThatAreNotWholeNonNegativeNumbersRefuseTheFile(String field, String value, String message) {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> one(gasoline("7", 2024).with(field, value)));
        assertTrue(e.getMessage().contains(message) && e.getMessage().contains("line 2 (id 7)"), e.getMessage());
    }

    @Test
    void aWholeLabelFigureWrittenWithDecimalsIsKeptAsWritten() {
        Value city = one(gasoline("1", 2024).with("city08", "31.0")).values().get(0);
        assertEquals("31.0", city.value().toPlainString());
    }

    // --- Identity, dates and the raw row ---

    @Test
    void identityDateAndTheWholeRawRowAreKept() {
        Vehicle v = one(gasoline("41234", 2024).with("mfrCode", "").with("model", "Sedan, Long Wheelbase"));
        assertEquals("41234", v.externalId());
        assertEquals(2024, v.modelYear());
        assertNull(v.mfrCode(), "blank mfrCode, as on most older rows");
        assertEquals("41234", v.modelTypeIndex());
        assertEquals("Sedan, Long Wheelbase", v.model(), "a quoted value with a comma");
        assertEquals(LocalDate.of(2025, 9, 15), v.sourceModifiedOn());
        assertEquals(84, v.raw().size());
        assertEquals("Mon Sep 15 10:20:30 EDT 2025", v.raw().get("modifiedOn"));
    }

    @Test
    void modifiedOnKeepsTheCalendarDateAsStated() {
        assertEquals(LocalDate.of(2013, 1, 1), FuelEconomyGovVehicles.date("Tue Jan 01 00:00:00 EST 2013", "x"));
        assertEquals(LocalDate.of(2026, 3, 18), FuelEconomyGovVehicles.date("Wed Mar 18 23:59:59 EDT 2026", "x"));
        assertThrows(IllegalStateException.class, () -> FuelEconomyGovVehicles.date("2026-03-18", "x"));
        assertThrows(IllegalStateException.class, () -> FuelEconomyGovVehicles.date("Wed Mar 18 23:59:59 UTC 2026",
                "x"));
        assertThrows(IllegalStateException.class, () -> FuelEconomyGovVehicles.date("Wed Mzr 18 23:59:59 EST 2026",
                "x"));
    }

    // --- Surprises refuse the whole file ---

    @Test
    void aHeaderThatIsNotExactlyTheKnownColumnsRefusesTheFile() {
        List<String> missing = new ArrayList<>(lines(gasoline("1", 2024)));
        missing.set(0, missing.get(0).replace("rangeA,", "rangeZ,"));
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> FuelEconomyGovVehicles.parse(missing));
        assertTrue(e.getMessage().contains("missing [rangeA], unknown [rangeZ]"), e.getMessage());

        List<String> repeated = new ArrayList<>(lines(gasoline("1", 2024)));
        repeated.set(0, repeated.get(0) + ",year");
        assertThrows(IllegalStateException.class, () -> FuelEconomyGovVehicles.parse(repeated));
    }

    @Test
    void aRowOfTheWrongWidthOrARepeatedIdRefusesTheFile() {
        List<String> wide = new ArrayList<>(lines(gasoline("1", 2024)));
        wide.set(1, wide.get(1) + ",extra");
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> FuelEconomyGovVehicles.parse(wide));
        assertTrue(e.getMessage().contains("line 2 has 85 values"), e.getMessage());

        e = assertThrows(IllegalStateException.class,
                () -> FuelEconomyGovVehicles.parse(lines(gasoline("1", 2024), gasoline("1", 2025))));
        assertTrue(e.getMessage().contains("id 1 appears twice"), e.getMessage());
    }

    @Test
    void aBlankIdentityFieldOrAnImpossibleYearRefusesTheFile() {
        assertThrows(IllegalStateException.class, () -> one(gasoline("1", 2024).with("make", "")));
        assertThrows(IllegalStateException.class, () -> one(gasoline("1", 1983)));
        assertThrows(IllegalStateException.class, () -> one(gasoline("1", 2024).with("modifiedOn", "")));
    }
}
