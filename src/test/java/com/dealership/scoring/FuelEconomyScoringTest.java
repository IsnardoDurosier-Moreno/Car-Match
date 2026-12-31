package com.dealership.scoring;

import com.dealership.model.BodyStyle;
import com.dealership.model.Car;
import com.dealership.model.Drivetrain;
import com.dealership.model.FuelEconomyProvenance;
import com.dealership.model.Powertrain;
import com.dealership.model.Transmission;
import com.dealership.preference.Criterion;
import com.dealership.preference.UserPreferences;
import com.dealership.preference.VehicleUseCase;
import com.dealership.usecase.UseCaseScorer;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Option A (owner, 2026-12-28): a car without verified gasoline MPG gets no fuel-economy points, never a 0, and the
 * same weights as every other car; its coverage drops. The Tesla fixture (c039), whose 132 was MPGe, is the one car
 * whose scores change: this test pins exactly how, against the golden baseline. Every other car is pinned by
 * GoldenScoresTest.
 */
class FuelEconomyScoringTest {

    private static final int YEAR = 2026;

    private static Car car(Integer mpg, Powertrain powertrain, Integer official, FuelEconomyProvenance provenance) {
        return new Car("t1", "Make", "Model", "Base", 2022, BodyStyle.SEDAN, BigDecimal.valueOf(30000),
                BigDecimal.valueOf(25000), 200, mpg, mpg, BigDecimal.valueOf(80),
                Drivetrain.FWD, 4, Transmission.CVT, BigDecimal.valueOf(50), false, 400, 5,
                powertrain, official, provenance);
    }

    private static final UserPreferences FUEL_FIRST = UserPreferences.builder().budgetMax(BigDecimal.valueOf(80000))
            .importance(Criterion.FUEL_ECONOMY, 10).importance(Criterion.BUDGET, 5)
            .primaryUseCase(VehicleUseCase.DAILY_DRIVING).build();

    @Test
    void theTeslaChangesOnlyWhereItsMpgWasUsed() throws Exception {
        List<String> baseline = teslaScores(Files.readAllLines(GoldenScoresTest.GOLDEN, StandardCharsets.UTF_8));
        List<String> now = teslaScores(GoldenScoresTest.render());
        assertEquals(baseline.size(), now.size());
        assertTrue(baseline.size() >= 9, "one line per profile");

        for (int i = 0; i < baseline.size(); i++) {
            String[] before = baseline.get(i).split("\\|");
            String[] after = now.get(i).split("\\|");
            assertEquals(before.length, after.length, now.get(i));
            for (int part = 0; part < before.length; part++) {
                String was = before[part];
                String is = after[part];
                if (was.startsWith("FUEL_ECONOMY ")) {
                    // same weight; no demonstrated points; could be up to 100
                    assertEquals("FUEL_ECONOMY NOT_ASSESSED " + weight(was) + " d=0.0 p=100.0", is, now.get(i));
                } else if (was.startsWith("USE_CASE ") && !was.equals(is)) {
                    // only where daily driving (which uses MPG) is a use case of the profile
                    assertTrue(is.startsWith("USE_CASE PARTLY_ASSESSED " + weight(was) + " "), is);
                } else if (!was.startsWith("total=") && !was.startsWith("potential=") && !was.startsWith("coverage=")) {
                    assertEquals(was, is, "unchanged: " + now.get(i));
                }
            }
            double coverage = Double.parseDouble(after[after.length - 1].substring("coverage=".length()));
            assertTrue(coverage < 100.0, now.get(i));
        }
    }

    private static List<String> teslaScores(List<String> lines) {
        return lines.stream().filter(line -> line.startsWith("score|")
                && line.split("\\|")[2].equals(GoldenScoresTest.TESLA)).toList();
    }

    private static String weight(String part) {
        return Arrays.stream(part.split(" ")).filter(token -> token.startsWith("w=")).findFirst().orElseThrow();
    }

    @Test
    void missingMpgAddsNoDemonstratedPointsAndLowersCoverage() {
        RecommendationScorer scorer = new RecommendationScorer(YEAR);
        ScoreBreakdown known = scorer.scoreWithBreakdown(car(30, null, null, null), FUEL_FIRST);
        ScoreBreakdown missing = scorer.scoreWithBreakdown(car(null, null, null, null), FUEL_FIRST);

        CriterionScore fuel = missing.get(Criterion.FUEL_ECONOMY).orElseThrow();
        assertEquals(CriterionScore.Assessment.NOT_ASSESSED, fuel.assessment());
        assertEquals(known.get(Criterion.FUEL_ECONOMY).orElseThrow().weight(), fuel.weight(), "the same weight");
        assertEquals(0.0, fuel.contribution());
        assertTrue(missing.coverage() < 100.0);
        assertTrue(missing.potential() >= missing.total());
    }

    @Test
    void dailyDrivingCountsTheBodyStyleAndLeavesMpgOpen() {
        UseCaseScorer.Bounds bounds = new UseCaseScorer().bounds(car(null, null, null, null),
                VehicleUseCase.DAILY_DRIVING);
        assertEquals(35.0, bounds.demonstrated());   // a sedan scores 70 on body style; MPG adds nothing
        assertEquals(85.0, bounds.potential());      // and MPG could be up to 100
    }

    /** Scoring uses the average of city and highway, as before; EPA's official combined figure is shown only. */
    @Test
    void aSourcedCarScoresLikeTheSameMpgFromAFixture() {
        RecommendationScorer scorer = new RecommendationScorer(YEAR);
        FuelEconomyProvenance provenance = new FuelEconomyProvenance("FUELECONOMY_GOV_LIVE", "AS_PUBLISHED",
                "PRELIMINARY", null, OffsetDateTime.parse("2026-12-28T12:00:00Z"), null);
        assertEquals(scorer.scoreWithBreakdown(car(30, null, null, null), FUEL_FIRST).criteria(),
                scorer.scoreWithBreakdown(car(30, Powertrain.GASOLINE, 41, provenance), FUEL_FIRST).criteria());
    }
}
