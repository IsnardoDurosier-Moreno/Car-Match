package com.dealership.model;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The band wording shoppers see (rubric version 1) and what a shopper assessment may hold. */
class ShopperAssessmentTest {

    /** The "| 90-100 | description |" rows of the band table under the given CURATION.md heading, in order. */
    private static List<String> bandTable(String heading) throws Exception {
        List<String> lines = Files.readAllLines(Path.of("CURATION.md"));
        int start = lines.indexOf(heading);
        assertTrue(start >= 0, () -> "CURATION.md has no heading " + heading);
        List<String> rows = new ArrayList<>();
        for (String line : lines.subList(start + 1, lines.size())) {
            if (line.startsWith("### ") || line.startsWith("## ")) {
                break;
            }
            if (line.matches("\\| \\d+-\\d+ \\| .* \\|")) {
                rows.add(line);
            }
        }
        return rows;
    }

    private static String row(int lowest, int highest, String description) {
        return "| " + lowest + "-" + highest + " | " + description + " |";
    }

    @Test
    void reliabilityWordingIsCurationMdWordForWord() throws Exception {
        assertEquals(bandTable("### Reliability"), List.of(
                row(90, 100, ReliabilityBand.BAND_90.description()),
                row(75, 89, ReliabilityBand.BAND_75.description()),
                row(60, 74, ReliabilityBand.BAND_60.description()),
                row(40, 59, ReliabilityBand.BAND_40.description()),
                row(20, 39, ReliabilityBand.BAND_20.description()),
                row(1, 19, ReliabilityBand.BAND_1.description())));
    }

    @Test
    void aftermarketWordingIsCurationMdWordForWord() throws Exception {
        assertEquals(bandTable("### Aftermarket support"), List.of(
                row(90, 100, AftermarketBand.BAND_90.description()),
                row(75, 89, AftermarketBand.BAND_75.description()),
                row(60, 74, AftermarketBand.BAND_60.description()),
                row(40, 59, AftermarketBand.BAND_40.description()),
                row(20, 39, AftermarketBand.BAND_20.description()),
                row(1, 19, AftermarketBand.BAND_1.description())));
    }

    @Test
    void theBandsAreTheOnesTheDatabaseAllows() {
        // V6: assessments.band IN (90, 75, 60, 40, 20, 1).
        List<Integer> allowed = List.of(90, 75, 60, 40, 20, 1);
        assertEquals(allowed, Arrays.stream(ReliabilityBand.values()).map(ReliabilityBand::lowestScore).toList());
        assertEquals(allowed, Arrays.stream(AftermarketBand.values()).map(AftermarketBand::lowestScore).toList());
        assertThrows(IllegalArgumentException.class, () -> ReliabilityBand.of(50));
        assertThrows(IllegalArgumentException.class, () -> AftermarketBand.of(0));
    }

    @Test
    void eachDimensionUsesItsOwnWording() {
        assertEquals(ReliabilityBand.BAND_60.description(), ShopperAssessment.reliability(60, List.of()).description());
        assertEquals(AftermarketBand.BAND_60.description(), ShopperAssessment.aftermarket(60, List.of()).description());
    }

    @Test
    void notesAreKeptInOrderAndCantBeChanged() {
        List<String> notes = new ArrayList<>(List.of("b", "a"));
        ShopperAssessment a = ShopperAssessment.reliability(75, notes);
        notes.add("c");
        assertEquals(List.of("b", "a"), a.notes());
        assertThrows(UnsupportedOperationException.class, () -> a.notes().add("d"));
    }

    @Test
    void missingWordsAreRefused() {
        assertThrows(NullPointerException.class, () -> new ShopperAssessment("x", null));
        assertThrows(NullPointerException.class, () -> new ShopperAssessment("x", Arrays.asList("a", null)));
        assertThrows(IllegalArgumentException.class, () -> new ShopperAssessment(" ", List.of()));
    }

    private static Car car(BigDecimal reliability, BigDecimal aftermarket, ShopperAssessment r, ShopperAssessment a) {
        return new Car("x1", "Honda", "Civic", "Base", 2022, BodyStyle.SEDAN, BigDecimal.valueOf(25000),
                BigDecimal.valueOf(20000), 150, 30, 38, reliability, Drivetrain.FWD, 4, Transmission.CVT, aftermarket,
                false, 400, 5, null, null, null, r, a);
    }

    @Test
    void aCarCantHaveShopperWordsWithoutThePublishedScore() {
        ShopperAssessment words = ShopperAssessment.reliability(75, List.of());
        IllegalArgumentException r = assertThrows(IllegalArgumentException.class,
                () -> car(null, BigDecimal.TEN, words, null));
        assertTrue(r.getMessage().contains("reliability"), r.getMessage());
        IllegalArgumentException a = assertThrows(IllegalArgumentException.class,
                () -> car(BigDecimal.TEN, null, null, ShopperAssessment.aftermarket(75, List.of())));
        assertTrue(a.getMessage().contains("aftermarket"), a.getMessage());
    }

    @Test
    void aFixtureScoreHasNoShopperWords() {
        Car fixture = new Car("x1", "Honda", "Civic", "Base", 2022, BodyStyle.SEDAN, BigDecimal.valueOf(25000),
                BigDecimal.valueOf(20000), 150, 30, 38, BigDecimal.TEN, Drivetrain.FWD, 4, Transmission.CVT,
                BigDecimal.TEN, false, 400, 5);
        assertNull(fixture.getReliabilityForShoppers());
        assertNull(fixture.getAftermarketForShoppers());
    }
}
