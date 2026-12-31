package com.dealership.scoring;

import com.dealership.model.BodyStyle;
import com.dealership.model.Car;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;
import com.dealership.preference.Criterion;
import com.dealership.preference.UserPreferences;
import com.dealership.preference.VehicleUseCase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScoreBreakdownTest {

    private static final double DELTA = 1e-9;

    private RecommendationScorer scorer;

    @BeforeEach
    void setUp() {
        scorer = new RecommendationScorer(2026); // 2024 cars are used -> priced at used value
    }

    // 2024 Civic, used price $22,000, 37 mpg (city/highway average), 158 hp, reliability 88, FWD/CVT.
    private Car civic() {
        return new Car("c-breakdown", "Honda", "Civic", "Base", 2024, BodyStyle.SEDAN,
                BigDecimal.valueOf(24500), BigDecimal.valueOf(22000),
                158, 37, 37, BigDecimal.valueOf(88), Drivetrain.FWD, 4, Transmission.CVT,
                BigDecimal.valueOf(72), false, 500, 5);
    }

    private UserPreferences.Builder dailyDriver() {
        return UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(20000))
                .budgetMax(BigDecimal.valueOf(30000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING);
    }

    @Test
    void exactBreakdownForAKnownCar() {
        // Ratings: budget 5, fuel 5, reliability 10, everything else 0.
        // Performance rated 0 with no hp range -> not applicable. No drivetrain preference -> not applicable.
        // Applicable rating total = 5 + 5 + 0 (use case) + 10 + 0 (aftermarket) = 20.
        //   Budget:      $22,000 is inside [20,000, 30,000] -> 100   x 5/20  = 25.0
        //   Fuel:        no MPG preference -> (37 - 15) / (60 - 15) x 100 = 48.89 x 5/20 = 12.22
        //   Use case:    weight 0 -> contributes 0
        //   Reliability: 88 x 10/20 = 44.0
        //   Aftermarket: weight 0 -> contributes 0
        // Total = 25 + 12.22 + 44 = 81.22 -> 81.2
        UserPreferences prefs = dailyDriver()
                .importance(Criterion.BUDGET, 5)
                .importance(Criterion.FUEL_ECONOMY, 5)
                .importance(Criterion.PERFORMANCE, 0)
                .importance(Criterion.DRIVETRAIN_TRANSMISSION, 0)
                .importance(Criterion.USE_CASE, 0)
                .importance(Criterion.RELIABILITY, 10)
                .importance(Criterion.AFTERMARKET, 0)
                .build();

        ScoreBreakdown breakdown = scorer.scoreWithBreakdown(civic(), prefs);

        CriterionScore budget = breakdown.get(Criterion.BUDGET).orElseThrow();
        assertEquals(100.0, budget.subScore(), DELTA);
        assertEquals(0.25, budget.weight(), DELTA);
        assertEquals(25.0, budget.contribution(), DELTA);

        CriterionScore fuel = breakdown.get(Criterion.FUEL_ECONOMY).orElseThrow();
        assertEquals(22 * 100 / 45.0, fuel.subScore(), DELTA);
        assertEquals(0.25, fuel.weight(), DELTA);

        CriterionScore reliability = breakdown.get(Criterion.RELIABILITY).orElseThrow();
        assertEquals(88.0, reliability.subScore(), DELTA);
        assertEquals(0.5, reliability.weight(), DELTA);
        assertEquals(44.0, reliability.contribution(), DELTA);

        // Rated 0 but applicable: present, with weight 0.
        assertEquals(0.0, breakdown.get(Criterion.USE_CASE).orElseThrow().contribution(), DELTA);
        assertEquals(0.0, breakdown.get(Criterion.AFTERMARKET).orElseThrow().contribution(), DELTA);

        assertEquals(81.2, breakdown.total(), DELTA);
    }

    @Test
    void contributionsAddUpToTheTotal() {
        UserPreferences prefs = dailyDriver().preferredDrivetrains(Set.of(Drivetrain.AWD)).build();

        ScoreBreakdown breakdown = scorer.scoreWithBreakdown(civic(), prefs);

        double sum = 0;
        for (CriterionScore score : breakdown.criteria()) {
            sum += score.contribution();
        }
        assertEquals(breakdown.unroundedTotal(), sum, DELTA);
        assertEquals(breakdown.total(), sum, 0.05); // total is rounded to 1 decimal
    }

    @Test
    void weightsAddUpToOne() {
        ScoreBreakdown breakdown = scorer.scoreWithBreakdown(civic(), dailyDriver().build());

        double sum = 0;
        for (CriterionScore score : breakdown.criteria()) {
            sum += score.weight();
        }
        assertEquals(1.0, sum, DELTA);
    }

    @Test
    void notApplicableCriteriaAreAbsent() {
        // Default user: no drivetrain preference, performance not rated, no hp range.
        ScoreBreakdown breakdown = scorer.scoreWithBreakdown(civic(), dailyDriver().build());

        assertTrue(breakdown.get(Criterion.DRIVETRAIN_TRANSMISSION).isEmpty());
        assertTrue(breakdown.get(Criterion.PERFORMANCE).isEmpty());
        assertEquals(5, breakdown.criteria().size());
    }

    @Test
    void criteriaAreListedInCriterionOrder() {
        UserPreferences prefs = dailyDriver()
                .preferredDrivetrains(Set.of(Drivetrain.FWD))
                .preferredMinHorsepower(150)
                .build();

        List<Criterion> order = scorer.scoreWithBreakdown(civic(), prefs).criteria().stream()
                .map(CriterionScore::criterion)
                .toList();

        assertEquals(List.of(Criterion.values()), order);
    }

    @Test
    void scoreEqualsBreakdownTotal() {
        UserPreferences prefs = dailyDriver().build();

        assertEquals(scorer.scoreWithBreakdown(civic(), prefs).total(), scorer.score(civic(), prefs), DELTA);
        assertFalse(scorer.scoreWithBreakdown(civic(), prefs).criteria().isEmpty());
    }
}
