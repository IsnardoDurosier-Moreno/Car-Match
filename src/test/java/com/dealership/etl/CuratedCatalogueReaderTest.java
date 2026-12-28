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
    static final String VALID = "t-civic-sport-2024,Honda,,Civic,2024,Sport,SEDAN,24500,22000,158,31,40,FWD,,,4,CVT,,"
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

    private static final String DUPLICATE =
            "duplicate configuration: same make, model, year, trim and powertrain as an earlier row";

    @Test
    void duplicateIdsAndDuplicateConfigurationsAreRejected() {
        CuratedCatalogueReader.Result result = parse(VALID, VALID,
                VALID.replace("t-civic-sport-2024", "t-civic-sport-copy"));

        assertEquals(1, result.cars().size());
        assertEquals(List.of("duplicate id t-civic-sport-2024", DUPLICATE), result.rejected().get(0).problems());
        assertEquals(List.of(DUPLICATE), result.rejected().get(1).problems());
    }

    @Test
    void oneTrimMayHaveSeveralPowertrains() {
        String manual = with("transmission", "MANUAL").replace("t-civic-sport-2024", "t-civic-sport-mt");
        String knownEngine = with("engine_builder", "Honda").replace(",FWD,Honda,,4,", ",FWD,Honda,L15B7,4,")
                .replace("t-civic-sport-2024", "t-civic-sport-l15");

        CuratedCatalogueReader.Result result = parse(VALID, manual, knownEngine);

        assertEquals(List.of(), result.rejected());
        assertEquals(3, result.cars().size());
        assertEquals("L15B7", result.cars().get(2).engineCode());
        assertTrue(result.cars().get(2).hasKnownEngine());
        assertNull(result.cars().get(0).engineBuilder(), "empty = engine not known, never guessed");
    }

    @Test
    void anUnknownTransmissionCodeMatchesAnotherUnknownOne() {
        // Same powertrain except the code: a known code is a different configuration, two unknown codes are not.
        String coded = with("transmission_code", "BXWA").replace("t-civic-sport-2024", "t-civic-sport-bxwa");
        String uncoded = VALID.replace("t-civic-sport-2024", "t-civic-sport-again");

        CuratedCatalogueReader.Result result = parse(VALID, coded, uncoded);

        assertEquals(2, result.cars().size());
        assertEquals("BXWA", result.cars().get(1).transmissionCode());
        assertEquals(List.of(DUPLICATE), result.rejected().get(0).problems());
    }

    @Test
    void engineBuilderAndCodeGoTogether() {
        String expected = "engine_builder and engine_code go together: give both, or leave both empty "
                + "(engine not known)";
        assertEquals(List.of(expected), problems(with("engine_builder", "Honda")));
        assertEquals(List.of(expected), problems(with("engine_code", "L15B7")));
    }

    @Test
    void rowsOfOneTrimMustAgreeOnItsBodyStyle() {
        String other = with("body_style", "HATCHBACK").replace(",CVT,", ",MANUAL,")
                .replace("t-civic-sport-2024", "t-civic-sport-mt");

        CuratedCatalogueReader.Result result = parse(VALID, other);

        assertEquals(List.of("body_style HATCHBACK differs from SEDAN in an earlier row of the same trim"),
                result.rejected().get(0).problems());
    }

    @Test
    void wrongNumberOfValuesAndUnclosedQuotesAreRejected() {
        CuratedCatalogueReader.Result result = parse("a,b,c", "x,\"unclosed");

        assertEquals(List.of("expected 25 values, found 3"), result.rejected().get(0).problems());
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
