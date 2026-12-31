package com.dealership.scoring;

import com.dealership.explanation.Explanation;
import com.dealership.explanation.RecommendationExplainer;
import com.dealership.filter.CarFilter;
import com.dealership.model.BodyStyle;
import com.dealership.model.Car;
import com.dealership.model.CarRecommendation;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;
import com.dealership.preference.Criterion;
import com.dealership.preference.UserPreferences;
import com.dealership.preference.VehicleUseCase;
import com.dealership.repository.InMemoryCarRepository;
import com.dealership.service.RecommendationEngine;
import com.dealership.usecase.UseCaseScorer;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A car whose reliability or aftermarket support has not been assessed (null) keeps the same weights as every other
 * car. The missing criterion adds no demonstrated points and is never given a stand-in value (CURATION.md), so it can
 * never help a car's ranking. The best case is reported separately as the potential match.
 */
class UnassessedScoresTest {

    private static final int YEAR = 2026;
    private static final double DELTA = 1e-9;

    private final RecommendationScorer scorer = new RecommendationScorer(YEAR);
    private final RecommendationExplainer explainer = new RecommendationExplainer(YEAR);

    /** A used 2022 coupe; the price, MPG, and the two human-reviewed scores vary. */
    private static Car car(String id, int usedValue, int mpg, Integer reliability, Integer aftermarket) {
        return new Car(id, "Make", "Model " + id, "Base", 2022, BodyStyle.COUPE,
                BigDecimal.valueOf(60000), BigDecimal.valueOf(usedValue),
                250, mpg, mpg, score(reliability), Drivetrain.RWD, 4, Transmission.MANUAL,
                score(aftermarket), false, 400, 4);
    }

    private static BigDecimal score(Integer value) {
        return value == null ? null : BigDecimal.valueOf(value);
    }

    /**
     * The owner's example: reliability matters most (10), budget and fuel economy 5 each, everything else 0.
     * Weights: reliability 0.50, budget 0.25, fuel economy 0.25.
     * Budget: preferred minimum $50,000, so a $40,000 car scores 80 and a $45,000 car 90.
     * Fuel economy: preferred minimum 30 mpg, so 35 mpg scores 70 + 2 x 5 = 80 and 40 mpg scores 90.
     */
    private static final UserPreferences RELIABILITY_FIRST = UserPreferences.builder()
            .budgetMax(BigDecimal.valueOf(60000))
            .preferredBudgetMin(BigDecimal.valueOf(50000))
            .preferredMinMpg(30)
            .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
            .importance(Criterion.RELIABILITY, 10)
            .importance(Criterion.BUDGET, 5)
            .importance(Criterion.FUEL_ECONOMY, 5)
            .importance(Criterion.PERFORMANCE, 0)
            .importance(Criterion.DRIVETRAIN_TRANSMISSION, 0)
            .importance(Criterion.USE_CASE, 0)
            .importance(Criterion.AFTERMARKET, 0)
            .build();

    private static final Car VEHICLE_A = car("a", 40000, 35, 95, 60);     // reliability 95, budget 80, fuel 80
    private static final Car VEHICLE_B = car("b", 45000, 40, null, 60);   // reliability unknown, budget 90, fuel 90

    @Test
    void anAssessedCarOutranksAnUnassessedOneOnTheOwnersExample() {
        ScoreBreakdown a = scorer.scoreWithBreakdown(VEHICLE_A, RELIABILITY_FIRST);
        ScoreBreakdown b = scorer.scoreWithBreakdown(VEHICLE_B, RELIABILITY_FIRST);

        // A: 0.5 x 95 + 0.25 x 80 + 0.25 x 80 = 87.5, everything assessed.
        assertEquals(87.5, a.total(), DELTA);
        assertEquals(87.5, a.potential(), DELTA);
        assertEquals(100.0, a.coverage(), DELTA);
        // B: 0.25 x 90 + 0.25 x 90 = 45 demonstrated; best case adds 0.5 x 100 = 50; half the priorities assessed.
        // (Re-weighting B around the gap, as before, gave 0.5 x 90 + 0.5 x 90 = 90 and ranked B first.)
        assertEquals(45.0, b.total(), DELTA);
        assertEquals(95.0, b.potential(), DELTA);
        assertEquals(50.0, b.coverage(), DELTA);
        assertTrue(a.total() > b.total());
    }

    @Test
    void theEngineRanksByDemonstratedMatch() {
        RecommendationEngine engine = new RecommendationEngine(
                new InMemoryCarRepository(List.of(VEHICLE_B, VEHICLE_A)), new CarFilter(YEAR), scorer);

        List<CarRecommendation> ranked = engine.recommend(RELIABILITY_FIRST);

        assertEquals(List.of("a", "b"), ranked.stream().map(r -> r.getCar().getId()).toList());
        assertEquals(45.0, ranked.get(1).getMatchPercentage(), DELTA);
    }

    @Test
    void unassessedCriteriaKeepTheirWeightAndHaveNoSubScore() {
        ScoreBreakdown b = scorer.scoreWithBreakdown(VEHICLE_B, RELIABILITY_FIRST);
        CriterionScore reliability = b.get(Criterion.RELIABILITY).orElseThrow();

        assertEquals(0.5, reliability.weight(), DELTA, "same weight as for an assessed car");
        assertEquals(CriterionScore.Assessment.NOT_ASSESSED, reliability.assessment());
        assertEquals(0.0, reliability.contribution(), DELTA, "no demonstrated points");
        assertEquals(50.0, reliability.potentialContribution(), DELTA);
        assertThrows(IllegalStateException.class, reliability::subScore,
                "missing information must not be readable as a sub-score of 0");
        double weights = b.criteria().stream().mapToDouble(CriterionScore::weight).sum();
        assertEquals(1.0, weights, DELTA);
    }

    @Test
    void anUnassessedCarNeverOutranksTheSameCarWithAnyKnownScore() {
        for (int reliability = 1; reliability <= 100; reliability++) {
            double known = scorer.score(car("k", 45000, 40, reliability, 60), RELIABILITY_FIRST);
            double unknown = scorer.score(VEHICLE_B, RELIABILITY_FIRST);
            assertTrue(known > unknown, "known reliability " + reliability + " must rank above unknown");
        }
    }

    @Test
    void weightsAreTheSameForEveryCar() {
        ScoreBreakdown a = scorer.scoreWithBreakdown(VEHICLE_A, RELIABILITY_FIRST);
        ScoreBreakdown b = scorer.scoreWithBreakdown(VEHICLE_B, RELIABILITY_FIRST);

        for (CriterionScore score : a.criteria()) {
            assertEquals(score.weight(), b.get(score.criterion()).orElseThrow().weight(), DELTA, score.criterion() + "");
        }
    }

    @Test
    void whenEveryCarIsUnassessedTheRankingMatchesTheKnownCriteria() {
        // Each car loses the same weight, so only the displayed numbers change, not the order.
        Car cheap = car("c", 40000, 35, null, null);
        Car efficient = car("e", 45000, 40, null, null);
        assertTrue(scorer.score(efficient, RELIABILITY_FIRST) > scorer.score(cheap, RELIABILITY_FIRST));
    }

    @Test
    void aUseCaseWithAnUnassessedPartHasDemonstratedAndPotentialBounds() {
        UseCaseScorer useCases = new UseCaseScorer();
        // PROJECT = average(aftermarket, RWD 85, coupe 75).
        UseCaseScorer.Bounds missing = useCases.bounds(car("p", 30000, 30, 80, null), VehicleUseCase.PROJECT);
        assertEquals((85 + 75) / 3.0, missing.demonstrated(), DELTA, "the missing part adds no demonstrated points");
        assertEquals((100 + 85 + 75) / 3.0, missing.potential(), DELTA);
        assertEquals((60 + 85 + 75) / 3.0, useCases.score(car("p", 30000, 30, 80, 60), VehicleUseCase.PROJECT), DELTA);
        // SHOW_CAR = average(aftermarket, coupe 85, not discontinued 55).
        UseCaseScorer.Bounds show = useCases.bounds(car("s", 30000, 30, 80, null), VehicleUseCase.SHOW_CAR);
        assertEquals((85 + 55) / 3.0, show.demonstrated(), DELTA);
        assertEquals((100 + 85 + 55) / 3.0, show.potential(), DELTA);
        assertThrows(IllegalStateException.class,
                () -> useCases.score(car("p", 30000, 30, 80, null), VehicleUseCase.PROJECT),
                "a partly assessed use case has no single score");
    }

    @Test
    void aPartlyAssessedUseCaseIsReportedInTheBreakdown() {
        UserPreferences project = UserPreferences.builder()
                .budgetMax(BigDecimal.valueOf(60000))
                .primaryUseCase(VehicleUseCase.PROJECT)
                .build();
        ScoreBreakdown breakdown = scorer.scoreWithBreakdown(car("p", 30000, 30, 80, null), project);

        CriterionScore useCase = breakdown.get(Criterion.USE_CASE).orElseThrow();
        assertEquals(CriterionScore.Assessment.PARTLY_ASSESSED, useCase.assessment());
        assertEquals((85 + 75) / 3.0, useCase.demonstratedSubScore(), DELTA);
        assertEquals((100 + 85 + 75) / 3.0, useCase.potentialSubScore(), DELTA);
        assertFalse(breakdown.isComplete());
    }

    @Test
    void coverageIsHundredMinusTheGapBetweenPotentialAndDemonstrated() {
        ScoreBreakdown b = scorer.scoreWithBreakdown(VEHICLE_B, RELIABILITY_FIRST);
        assertEquals(100 - (b.unroundedPotential() - b.unroundedTotal()), b.coverage(), 0.05);
    }

    @Test
    void theExplanationSeparatesMissingInformationFromAPoorScore() {
        ScoreBreakdown b = scorer.scoreWithBreakdown(VEHICLE_B, RELIABILITY_FIRST);
        Explanation explanation = explainer.explain(VEHICLE_B, RELIABILITY_FIRST, b);

        assertEquals(List.of(
                "45.0% demonstrated match. Best case 95.0% if every missing assessment turned out as favourably as "
                        + "possible; that is a possibility, not a prediction. 50.0% of your weighted priorities "
                        + "are assessed",
                "Reliability not yet assessed. This is missing information, not a low score: it adds no points to "
                        + "the demonstrated match (you rated it 10/10)"), explanation.notes());
        assertTrue(explanation.drawbacks().stream().noneMatch(d -> d.contains("Reliability")),
                "not assessed is not a drawback");
        assertTrue(explanation.strengths().stream().noneMatch(s -> s.contains("Reliability")));
    }

    @Test
    void unassessedCriteriaWithDefaultImportanceSayItIsTheDefault() {
        UserPreferences defaults = UserPreferences.builder()
                .budgetMax(BigDecimal.valueOf(60000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();
        Car car = car("d", 30000, 30, null, 60);

        List<String> notes = explainer.explain(car, defaults, scorer.scoreWithBreakdown(car, defaults)).notes();

        assertTrue(notes.get(1).endsWith("(default importance 4/10)"), notes.toString());
    }

    @Test
    void anUnassessedCriterionTheUserRatedZeroChangesNothingAndIsNotMentioned() {
        UserPreferences noAftermarket = UserPreferences.builder()
                .budgetMax(BigDecimal.valueOf(60000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .importance(Criterion.AFTERMARKET, 0)
                .build();
        Car car = car("z", 30000, 30, 80, null);
        ScoreBreakdown breakdown = scorer.scoreWithBreakdown(car, noAftermarket);

        assertTrue(breakdown.isComplete(), "weight 0, so nothing the user cares about is missing");
        assertEquals(breakdown.total(), breakdown.potential(), DELTA);
        assertTrue(explainer.explain(car, noAftermarket, breakdown).notes().isEmpty(),
                "no potential match or coverage line at 100% coverage");
    }

    @Test
    void assessedCarsHaveNoNotes() {
        ScoreBreakdown a = scorer.scoreWithBreakdown(VEHICLE_A, RELIABILITY_FIRST);
        assertTrue(a.isComplete());
        assertTrue(explainer.explain(VEHICLE_A, RELIABILITY_FIRST, a).notes().isEmpty());
    }
}
