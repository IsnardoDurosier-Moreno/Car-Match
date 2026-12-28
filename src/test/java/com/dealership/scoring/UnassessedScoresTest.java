package com.dealership.scoring;

import com.dealership.explanation.Explanation;
import com.dealership.explanation.RecommendationExplainer;
import com.dealership.model.BodyStyle;
import com.dealership.model.Car;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;
import com.dealership.preference.Criterion;
import com.dealership.preference.UserPreferences;
import com.dealership.preference.VehicleUseCase;
import com.dealership.usecase.UseCaseScorer;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A car whose reliability or aftermarket support has not been assessed (null) is scored without that criterion,
 * never with a stand-in value (CURATION.md).
 */
class UnassessedScoresTest {

    private static final int YEAR = 2026;

    private static Car car(Integer reliability, Integer aftermarket) {
        return new Car("u1", "Make", "Model", "Base", 2022, BodyStyle.COUPE,
                BigDecimal.valueOf(30000), BigDecimal.valueOf(25000),
                250, 25, 33, reliability, Drivetrain.RWD, 4, Transmission.MANUAL,
                aftermarket, false, 400, 4);
    }

    private static final UserPreferences PREFS = UserPreferences.builder()
            .budgetMax(BigDecimal.valueOf(40000))
            .primaryUseCase(VehicleUseCase.PROJECT)
            .build();

    private final RecommendationScorer scorer = new RecommendationScorer(YEAR);

    private static Set<Criterion> criteria(ScoreBreakdown breakdown) {
        return breakdown.criteria().stream().map(CriterionScore::criterion)
                .collect(java.util.stream.Collectors.toSet());
    }

    @Test
    void unassessedCriteriaAreLeftOutAndTheRestRescaled() {
        ScoreBreakdown breakdown = scorer.scoreWithBreakdown(car(null, null), PREFS);

        assertFalse(criteria(breakdown).contains(Criterion.RELIABILITY));
        assertFalse(criteria(breakdown).contains(Criterion.AFTERMARKET));
        double weights = breakdown.criteria().stream().mapToDouble(CriterionScore::weight).sum();
        assertEquals(1.0, weights, 1e-9, "the remaining weights still add up to 1");
    }

    @Test
    void assessedCarsKeepBothCriteria() {
        Set<Criterion> counted = criteria(scorer.scoreWithBreakdown(car(80, 70), PREFS));

        assertTrue(counted.contains(Criterion.RELIABILITY));
        assertTrue(counted.contains(Criterion.AFTERMARKET));
    }

    @Test
    void onlyTheMissingOneIsLeftOut() {
        Set<Criterion> counted = criteria(scorer.scoreWithBreakdown(car(80, null), PREFS));

        assertTrue(counted.contains(Criterion.RELIABILITY));
        assertFalse(counted.contains(Criterion.AFTERMARKET));
    }

    @Test
    void useCaseAveragesOnlyThePartsItHas() {
        UseCaseScorer useCases = new UseCaseScorer();
        // PROJECT = average(aftermarket, RWD 85, coupe 75); without aftermarket: average(85, 75)
        assertEquals((85 + 75) / 2.0, useCases.score(car(80, null), VehicleUseCase.PROJECT), 1e-9);
        assertEquals((60 + 85 + 75) / 3.0, useCases.score(car(80, 60), VehicleUseCase.PROJECT), 1e-9);
        // SHOW_CAR = average(aftermarket, coupe 85, not discontinued 55)
        assertEquals((85 + 55) / 2.0, useCases.score(car(80, null), VehicleUseCase.SHOW_CAR), 1e-9);
    }

    @Test
    void explanationSaysWhatWasNotAssessed() {
        Car car = car(null, null);
        Explanation explanation = new RecommendationExplainer(YEAR)
                .explain(car, PREFS, scorer.scoreWithBreakdown(car, PREFS));

        assertEquals(List.of("Reliability not yet assessed; this match does not include it",
                "Aftermarket support not yet assessed; this match does not include it"), explanation.notes());
        assertTrue(explanation.drawbacks().stream().noneMatch(d -> d.contains("Reliability")),
                "not assessed is not a drawback");
    }

    @Test
    void assessedCarsHaveNoNotes() {
        Car car = car(80, 70);
        assertTrue(new RecommendationExplainer(YEAR).explain(car, PREFS, scorer.scoreWithBreakdown(car, PREFS))
                .notes().isEmpty());
    }
}
