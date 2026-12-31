package com.dealership.repository;

import com.dealership.model.BodyStyle;
import com.dealership.model.Car;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CarSeedDataTest {

    private static final String HEADER = String.join(",", CarSeedData.COLUMNS);
    private static final String CIVIC_ROW =
            "c001,Honda,,Civic,2024,Sport,SEDAN,24500,22000,158,32,42,88,FWD,4,CVT,72,500,5";

    private final List<Car> cars = CarSeedData.createSeedCars();

    @Test
    void loadsAll44CatalogueEntries() {
        assertEquals(44, cars.size());
    }

    @Test
    void idsAreUnique() {
        Set<String> ids = new HashSet<>();
        cars.forEach(car -> assertTrue(ids.add(car.getId()), "duplicate id " + car.getId()));
    }

    @Test
    void makeModelYearTrimIsUnique() {
        // The database's natural key for a catalogue entry; a duplicate would be silently merged on load.
        Set<String> keys = new HashSet<>();
        for (Car car : cars) {
            String key = car.getMake() + "|" + car.getModel() + "|" + car.getYear() + "|" + car.getTrim();
            assertTrue(keys.add(key), "duplicate catalogue entry " + key);
        }
    }

    @Test
    void firstRowHasExactValues() {
        Car civic = cars.get(0); // file order is kept
        assertEquals("c001", civic.getId());
        assertEquals("Honda", civic.getMake());
        assertEquals("Civic", civic.getModel());
        assertEquals("Sport", civic.getTrim());
        assertEquals(2024, civic.getYear());
        assertEquals(BodyStyle.SEDAN, civic.getBodyStyle());
        assertEquals(0, new BigDecimal("24500").compareTo(civic.getMsrp()));
        assertEquals(0, new BigDecimal("22000").compareTo(civic.getUsedMarketValue()));
        assertEquals(158, civic.getHorsepower());
        assertEquals(37, civic.getMpgAverage());
        assertEquals(new BigDecimal("88"), civic.getReliabilityScore());
        assertEquals(Drivetrain.FWD, civic.getDrivetrain());
        assertEquals(Transmission.CVT, civic.getTransmission());
        assertEquals(new BigDecimal("72"), civic.getAftermarketSupport());
        assertFalse(civic.isDiscontinuedMake());
        assertEquals(500, civic.getCargoCapacityLbs());
        assertEquals(5, civic.getSeatingCapacity());
    }

    @Test
    void aDiscontinuedYearMarksTheMakeDiscontinued() {
        Car pontiac = cars.stream().filter(c -> c.getMake().equals("Pontiac")).findFirst().orElseThrow();
        assertTrue(pontiac.isDiscontinuedMake());
    }

    // ---- The reader fails loudly on bad data ----

    @Test
    void wrongHeaderIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> CarSeedData.parse(List.of("id,make,model", CIVIC_ROW)));
    }

    @Test
    void wrongColumnCountNamesTheLine() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> CarSeedData.parse(List.of(HEADER, CIVIC_ROW, "c002,Toyota,,Corolla")));
        assertTrue(e.getMessage().contains("line 3"), e.getMessage());
    }

    @Test
    void unknownEnumValueIsRejected() {
        String typo = CIVIC_ROW.replace("SEDAN", "SEDNA");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> CarSeedData.parse(List.of(HEADER, typo)));
        assertTrue(e.getMessage().contains("SEDNA"), e.getMessage());
    }

    @Test
    void blankLinesAreIgnored() {
        assertEquals(1, CarSeedData.parse(List.of(HEADER, "", CIVIC_ROW, "")).size());
    }
}
