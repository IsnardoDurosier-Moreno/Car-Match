package com.dealership.scoring;

import com.dealership.model.BodyStyle;
import com.dealership.model.Car;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;
import com.dealership.model.VehicleCondition;
import com.dealership.preference.Criterion;
import com.dealership.preference.UserPreferences;
import com.dealership.preference.VehicleUseCase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecommendationScorerTest {

    private RecommendationScorer scorer;

    @BeforeEach
    void setUp() {
        scorer = new RecommendationScorer(2026); // fixed "today" so prices don't drift with the real date
    }

    @Test
    void dailyDriverScoresReliableEconomicalCarHigher() {
        Car civic = new Car("c1", "Honda", "Civic", "Base", 2024, BodyStyle.SEDAN,
                BigDecimal.valueOf(24500), BigDecimal.valueOf(22000),
                158, 32, 42, BigDecimal.valueOf(88), Drivetrain.FWD, 4, Transmission.CVT,
                BigDecimal.valueOf(72), false, 500, 5);

        Car mustang = new Car("c2", "Ford", "Mustang GT", "Base", 2024, BodyStyle.COUPE,
                BigDecimal.valueOf(45000), BigDecimal.valueOf(40000),
                480, 15, 24, BigDecimal.valueOf(72), Drivetrain.RWD, 8, Transmission.MANUAL,
                BigDecimal.valueOf(95), false, 300, 4);

        UserPreferences prefs = UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(20000))
                .budgetMax(BigDecimal.valueOf(30000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .condition(VehicleCondition.NEW)
                .build();

        double civicScore = scorer.score(civic, prefs);
        double mustangScore = scorer.score(mustang, prefs);

        assertTrue(civicScore > mustangScore);
    }

    @Test
    void trackUseCaseScoresPerformanceCarHigher() {
        Car miata = new Car("m1", "Mazda", "MX-5 Miata", "Base", 2024, BodyStyle.CONVERTIBLE,
                BigDecimal.valueOf(29000), BigDecimal.valueOf(26000),
                181, 26, 34, BigDecimal.valueOf(78), Drivetrain.RWD, 4, Transmission.MANUAL,
                BigDecimal.valueOf(80), false, 150, 2);

        Car odyssey = new Car("o1", "Honda", "Odyssey", "Base", 2024, BodyStyle.MINIVAN,
                BigDecimal.valueOf(38000), BigDecimal.valueOf(34000),
                280, 19, 28, BigDecimal.valueOf(86), Drivetrain.FWD, 6, Transmission.AUTOMATIC,
                BigDecimal.valueOf(50), false, 3500, 8);

        UserPreferences prefs = UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(20000))
                .budgetMax(BigDecimal.valueOf(50000))
                .primaryUseCase(VehicleUseCase.TRACK)
                .build();

        double miataScore = scorer.score(miata, prefs);
        double odysseyScore = scorer.score(odyssey, prefs);

        assertTrue(miataScore > odysseyScore);
    }

    // Helper: a 2024 Civic (used in 2026) where only drivetrain and used price vary.
    private Car civic(Drivetrain drivetrain, int usedPrice) {
        return new Car("c-" + drivetrain + "-" + usedPrice, "Honda", "Civic", "Base", 2024, BodyStyle.SEDAN,
                BigDecimal.valueOf(24500), BigDecimal.valueOf(usedPrice),
                158, 32, 42, BigDecimal.valueOf(88), drivetrain, 4, Transmission.CVT,
                BigDecimal.valueOf(72), false, 500, 5);
    }

    @Test
    void preferredDrivetrainMatchAddsSeventyTimesItsWeight() {
        // Drivetrain sub-score: 100 if preferred, 30 if not.
        // Applicable criteria (default ratings): budget 8, fuel 6, drivetrain 4, use case 10,
        // reliability 4, aftermarket 2 = 34. Performance is excluded (not rated, no hp range).
        // Drivetrain weight = 4 / 34, so the totals differ by (100 - 30) * 4 / 34 = 8.24.
        UserPreferences prefs = UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(20000))
                .budgetMax(BigDecimal.valueOf(30000))
                .preferredDrivetrains(Set.of(Drivetrain.AWD))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        double awd = scorer.score(civic(Drivetrain.AWD, 22000), prefs);
        double fwd = scorer.score(civic(Drivetrain.FWD, 22000), prefs);

        assertEquals(70 * 4 / 34.0, awd - fwd, 0.11); // 0.11 allows for rounding each score to 1 decimal
    }

    @Test
    void priceBelowBudgetMinLosesProportionalBudgetPoints() {
        // Budget min 20,000. Price 22,000 is in range -> budget score 100.
        // Price 15,000 is below min -> 100 * 15,000 / 20,000 = 75.
        // Applicable: budget 8, fuel 6, use case 10, reliability 4, aftermarket 2 = 30
        // (no drivetrain preference, performance not rated). Budget weight = 8 / 30,
        // so the totals differ by (100 - 75) * 8 / 30 = 6.67.
        UserPreferences prefs = UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(20000))
                .budgetMax(BigDecimal.valueOf(30000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        double inRange = scorer.score(civic(Drivetrain.FWD, 22000), prefs);
        double belowMin = scorer.score(civic(Drivetrain.FWD, 15000), prefs);

        assertEquals(25 * 8 / 30.0, inRange - belowMin, 0.11);
    }

    // Helper: a 2024 Civic where only combined MPG and horsepower vary.
    private Car civicWith(int mpg, int horsepower) {
        return new Car("c-" + mpg + "-" + horsepower, "Honda", "Civic", "Base", 2024, BodyStyle.SEDAN,
                BigDecimal.valueOf(24500), BigDecimal.valueOf(22000),
                horsepower, mpg, mpg, BigDecimal.valueOf(88), Drivetrain.FWD, 4, Transmission.CVT,
                BigDecimal.valueOf(72), false, 500, 5);
    }

    @Test
    void carMeetingPreferredMpgOutscoresCarJustBelowIt() {
        // Regression test: the old formula gave 70 at the minimum but ~97 just below it.
        // Now: at 30 mpg -> 70; at 29 mpg -> 70 * 29 / 30 = 67.67.
        // Applicable total 30 (as above), fuel weight 6 / 30 = 0.2 -> diff 2.33 * 0.2 = 0.47.
        // TRACK use case ignores MPG, so fuel economy is the only sub-score that differs.
        UserPreferences prefs = UserPreferences.builder()
                .budgetMax(BigDecimal.valueOf(30000))
                .preferredMinMpg(30)
                .primaryUseCase(VehicleUseCase.TRACK)
                .build();

        double atMin = scorer.score(civicWith(30, 158), prefs);
        double justBelow = scorer.score(civicWith(29, 158), prefs);

        assertTrue(atMin > justBelow);
        assertEquals((70 - 70 * 29 / 30.0) * 6 / 30.0, atMin - justBelow, 0.11);
    }

    @Test
    void horsepowerBelowPreferredMinLosesProportionalPoints() {
        // Preferred min 200 hp: 300 hp -> 100; 150 hp -> 100 * 150 / 200 = 75.
        // The preferred range makes performance applicable: budget 8, fuel 6, performance 6,
        // use case 10, reliability 4, aftermarket 2 = 36. Weight 6 / 36 -> diff 25 * 6 / 36 = 4.17.
        // DAILY_DRIVING ignores horsepower, so performance is the only sub-score that differs.
        UserPreferences prefs = UserPreferences.builder()
                .budgetMax(BigDecimal.valueOf(30000))
                .preferredMinHorsepower(200)
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        double strong = scorer.score(civicWith(37, 300), prefs);
        double weak = scorer.score(civicWith(37, 150), prefs);

        assertEquals(25 * 6 / 36.0, strong - weak, 0.11);
    }

    @Test
    void performanceOnlyRatingScoresByHorsepower() {
        // Performance rated 10, everything else 0, no preferred horsepower range.
        // The total is then just the performance sub-score on the 100-500 hp scale:
        //   158 hp -> (158 - 100) / 400 * 100 = 14.5
        //   480 hp -> (480 - 100) / 400 * 100 = 95.0
        UserPreferences.Builder builder = UserPreferences.builder()
                .budgetMax(BigDecimal.valueOf(30000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING);
        for (Criterion c : Criterion.values()) {
            builder.importance(c, 0);
        }
        UserPreferences prefs = builder.importance(Criterion.PERFORMANCE, 10).build();

        assertEquals(14.5, scorer.score(civicWith(37, 158), prefs), 0.05);
        assertEquals(95.0, scorer.score(civicWith(37, 480), prefs), 0.05);
    }

    @Test
    void raisingPerformanceImportanceFavorsThePowerfulCar() {
        // Same two cars, default ratings vs performance raised to 10.
        // The 480 hp car's lead should grow when performance matters more.
        UserPreferences defaults = UserPreferences.builder()
                .budgetMax(BigDecimal.valueOf(30000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();
        UserPreferences performanceFan = UserPreferences.builder()
                .budgetMax(BigDecimal.valueOf(30000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .importance(Criterion.PERFORMANCE, 10)
                .build();

        double leadWithDefaults = scorer.score(civicWith(37, 480), defaults)
                - scorer.score(civicWith(37, 158), defaults);
        double leadForFan = scorer.score(civicWith(37, 480), performanceFan)
                - scorer.score(civicWith(37, 158), performanceFan);

        assertTrue(leadForFan > leadWithDefaults);
    }

    // ---- Issue #4: criteria that can't tell cars apart don't count ----

    private UserPreferences.Builder allRatedZero() {
        UserPreferences.Builder builder = UserPreferences.builder()
                .budgetMax(BigDecimal.valueOf(30000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING);
        for (Criterion c : Criterion.values()) {
            builder.importance(c, 0);
        }
        return builder;
    }

    @Test
    void drivetrainWithoutPreferenceDoesNotDiluteTheScore() {
        // Reliability and drivetrain both rated 10, but no drivetrain preference.
        // Drivetrain can't tell cars apart, so the score is reliability alone: 88.
        // (Before issue #4 it was (88 + 75) / 2 = 81.5, pulled toward the constant 75.)
        UserPreferences prefs = allRatedZero()
                .importance(Criterion.RELIABILITY, 10)
                .importance(Criterion.DRIVETRAIN_TRANSMISSION, 10)
                .build();

        assertEquals(88.0, scorer.score(civicWith(37, 158), prefs), 0.05);
    }

    @Test
    void drivetrainIsApplicableOnlyWithAPreference() {
        // BUDGET rated so something counts (every criterion rated 0 is rejected by UserPreferences).
        UserPreferences none = allRatedZero().importance(Criterion.BUDGET, 5).build();
        UserPreferences preferred = allRatedZero().importance(Criterion.BUDGET, 5)
                .preferredDrivetrains(Set.of(Drivetrain.AWD)).build();

        assertFalse(scorer.applicableCriteria(none).contains(Criterion.DRIVETRAIN_TRANSMISSION));
        assertTrue(scorer.applicableCriteria(preferred).contains(Criterion.DRIVETRAIN_TRANSMISSION));
    }

    @Test
    void performanceIsApplicableWhenRatedOrWhenARangeIsSet() {
        UserPreferences.Builder base = UserPreferences.builder()
                .budgetMax(BigDecimal.valueOf(30000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING);

        UserPreferences unrated = base.build();
        UserPreferences ratedZero = allRatedZero().importance(Criterion.BUDGET, 5).build();
        UserPreferences rated = allRatedZero().importance(Criterion.PERFORMANCE, 3).build();
        UserPreferences withRange = UserPreferences.builder()
                .budgetMax(BigDecimal.valueOf(30000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .preferredMinHorsepower(200)
                .build();

        assertFalse(scorer.applicableCriteria(unrated).contains(Criterion.PERFORMANCE));
        assertFalse(scorer.applicableCriteria(ratedZero).contains(Criterion.PERFORMANCE));
        assertTrue(scorer.applicableCriteria(rated).contains(Criterion.PERFORMANCE));
        assertTrue(scorer.applicableCriteria(withRange).contains(Criterion.PERFORMANCE));
    }

    // ---- Issue #5: reliability counted once ----

    private Car civicWithReliability(int reliability) {
        return new Car("c-rel-" + reliability, "Honda", "Civic", "Base", 2024, BodyStyle.SEDAN,
                BigDecimal.valueOf(24500), BigDecimal.valueOf(22000),
                158, 32, 42, BigDecimal.valueOf(reliability), Drivetrain.FWD, 4, Transmission.CVT,
                BigDecimal.valueOf(72), false, 500, 5);
    }

    @Test
    void aCalculatedReliabilityScoreCountsWithItsDecimals() {
        // Rubric version 1 publishes unrounded scores (65.625 for the owner's example): ranking uses them as they are.
        Car calculated = new Car("c-rel-calc", "Honda", "Civic", "Base", 2024, BodyStyle.SEDAN,
                BigDecimal.valueOf(24500), BigDecimal.valueOf(22000),
                158, 32, 42, new BigDecimal("65.625"), Drivetrain.FWD, 4, Transmission.CVT,
                BigDecimal.valueOf(72), false, 500, 5);
        UserPreferences prefs = UserPreferences.builder().budgetMax(BigDecimal.valueOf(30000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING).build();

        double reliability = scorer.scoreWithBreakdown(calculated, prefs).criteria().stream()
                .filter(c -> c.criterion() == Criterion.RELIABILITY).findFirst().orElseThrow().subScore();

        assertEquals(65.625, reliability, 1e-12);
    }

    @Test
    void reliabilityRatedZeroIsIgnoredEvenForDailyDriving() {
        // Before issue #5, DAILY_DRIVING's use-case score included reliability, so these two
        // cars still differed even with reliability rated 0. Now they score the same.
        UserPreferences prefs = UserPreferences.builder()
                .budgetMax(BigDecimal.valueOf(30000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .importance(Criterion.RELIABILITY, 0)
                .build();

        assertEquals(scorer.score(civicWithReliability(95), prefs),
                scorer.score(civicWithReliability(40), prefs), 1e-9);
    }
}
