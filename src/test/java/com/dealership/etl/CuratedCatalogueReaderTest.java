package com.dealership.etl;

import com.dealership.model.BodyStyle;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CuratedCatalogueReaderTest {

    static final String HEADER = String.join(",", CuratedCatalogueReader.COLUMNS);

    /** A valid row; the values are made up for the test, not real catalogue data. */
    static final String VALID = "t-civic-sport-2024,Honda,,Civic,2024,Sport,SEDAN,24500,22000,158,31,40,FWD,4,CVT,"
            + "400,,5,CIVIC,CIVIC SEDAN,\"msrp, hp: test fixture\",2026-12-01";

    private final CuratedCatalogueReader reader = new CuratedCatalogueReader(LocalDate.of(2026, 12, 27));

    private CuratedCatalogueReader.Result parse(String... rows) {
        List<String> lines = new ArrayList<>(List.of(HEADER));
        lines.addAll(List.of(rows));
        return reader.parse(lines);
    }

    /** VALID with one column replaced. */
    private static String with(String column, String value) {
        List<String> values = new ArrayList<>(CsvLine.split(VALID));
        values.set(CuratedCatalogueReader.COLUMNS.indexOf(column), value);
        return String.join(",", values.stream().map(v -> v.contains(",") ? "\"" + v + "\"" : v).toList());
    }

    private List<String> problems(String row) {
        CuratedCatalogueReader.Result result = parse(row);
        assertTrue(result.cars().isEmpty(), "row should be rejected");
        return result.rejected().get(0).problems();
    }

    @Test
    void readsAValidRow() {
        CuratedCar car = parse(VALID).cars().get(0);

        assertEquals("t-civic-sport-2024", car.id());
        assertEquals(BodyStyle.SEDAN, car.bodyStyle());
        assertEquals(new BigDecimal("24500"), car.msrp());
        assertEquals(Drivetrain.FWD, car.drivetrain());
        assertEquals(Transmission.CVT, car.transmission());
        assertNull(car.makeDiscontinuedYear());
        assertNull(car.towingCapacityLbs());
        assertEquals("CIVIC", car.nhtsaRecallsModel());
        assertEquals("CIVIC SEDAN", car.nhtsaComplaintsModel());
        assertEquals("msrp, hp: test fixture", car.sources());   // the quoted comma survives
        assertEquals(LocalDate.of(2026, 12, 1), car.asOf());
    }

    @Test
    void quotedValuesMayContainCommasAndQuotes() {
        assertEquals(List.of("a", "b, c", "say \"hi\"", ""), CsvLine.split("a,\"b, c\",\"say \"\"hi\"\"\","));
    }

    @Test
    void wrongHeaderRejectsTheWholeFile() {
        assertThrows(IllegalArgumentException.class, () -> reader.parse(List.of("id,make,model", VALID)));
    }

    @Test
    void aBadRowIsRejectedWithEveryProblemAndTheOthersStillLoad() {
        String bad = with("body_style", "SEDNA").replace(",24500,", ",-1,").replace(",2026-12-01", ",2027-01-15");

        CuratedCatalogueReader.Result result = parse(bad, VALID.replace("t-civic-sport-2024", "t-other"));

        assertEquals(List.of("t-other"), result.cars().stream().map(CuratedCar::id).toList());
        CuratedCatalogueReader.RejectedRow rejected = result.rejected().get(0);
        assertEquals(2, rejected.line());
        assertEquals("t-civic-sport-2024", rejected.id());
        assertEquals(3, rejected.problems().size(), rejected.problems().toString());
        assertTrue(rejected.problems().get(0).startsWith("body_style is not one of"));
        assertEquals("msrp must be greater than 0, was -1", rejected.problems().get(1));
        assertEquals("as_of is in the future: 2027-01-15", rejected.problems().get(2));
    }

    @Test
    void sourcesAndDateAreRequired() {
        assertEquals(List.of("sources is required", "as_of is required"),
                problems(with("sources", "").replace(",2026-12-01", ",")));
    }

    @Test
    void numbersMustBeInRange() {
        assertEquals(List.of("seating_capacity must be 1-20, was 0"), problems(with("seating_capacity", "0")));
        assertEquals(List.of("horsepower is not a whole number: lots"), problems(with("horsepower", "lots")));
        assertEquals(List.of("year must be 1990-2027, was 2031"), problems(with("year", "2031")));
    }

    @Test
    void idMustBeUrlSafe() {
        assertEquals(List.of("id must be lower-case letters, digits and dashes (max 50): Civic Sport"),
                problems(with("id", "Civic Sport")));
    }

    @Test
    void duplicateIdsAndDuplicateCarsAreRejected() {
        CuratedCatalogueReader.Result result = parse(VALID, VALID,
                VALID.replace("t-civic-sport-2024", "t-civic-sport-copy"));

        assertEquals(1, result.cars().size());
        assertEquals(List.of("duplicate id t-civic-sport-2024",
                        "duplicate car: same make, model, year and trim as an earlier row"),
                result.rejected().get(0).problems());
        assertEquals(List.of("duplicate car: same make, model, year and trim as an earlier row"),
                result.rejected().get(1).problems());
    }

    @Test
    void wrongNumberOfValuesAndUnclosedQuotesAreRejected() {
        CuratedCatalogueReader.Result result = parse("a,b,c", "x,\"unclosed");

        assertEquals(List.of("expected 22 values, found 3"), result.rejected().get(0).problems());
        assertEquals(List.of("unclosed quote"), result.rejected().get(1).problems());
    }

    @Test
    void nhtsaNamesAndTowingAreOptional() {
        CuratedCar car = parse(with("nhtsa_recalls_model", "").replace(",400,,5,", ",400,3500,5,")).cars().get(0);

        assertNull(car.nhtsaRecallsModel());
        assertEquals(3500, car.towingCapacityLbs());
    }

    @Test
    void theShippedCuratedFileHasTheRightHeaderAndNoInventedRows() throws Exception {
        CuratedCatalogueReader.Result result = reader.read(java.nio.file.Path.of("data/curated/cars.csv"));

        assertTrue(result.cars().isEmpty() && result.rejected().isEmpty());
    }
}
