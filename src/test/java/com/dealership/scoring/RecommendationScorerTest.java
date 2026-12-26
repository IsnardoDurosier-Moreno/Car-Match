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
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecommendationScorerTest {

    private RecommendationScorer scorer;

    @BeforeEach
    void setUp() {
        scorer = new RecommendationScorer(2026); // fixed "today" so prices don't drift with the real date
    }

    @Test
    void dailyDriverScoresReliableEconomicalCarHigher() {
        Car civic = new Car("c1", "Honda", "Civic", 2024, BodyStyle.SEDAN,
                BigDecimal.valueOf(24500), BigDecimal.valueOf(22000),
                158, 32, 42, 88, Drivetrain.FWD, 4, Transmission.CVT,
                72, false, 500, 5);

        Car mustang = new Car("c2", "Ford", "Mustang GT", 2024, BodyStyle.COUPE,
                BigDecimal.valueOf(45000), BigDecimal.valueOf(40000),
                480, 15, 24, 72, Drivetrain.RWD, 8, Transmission.MANUAL,
                95, false, 300, 4);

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
        Car miata = new Car("m1", "Mazda", "MX-5 Miata", 2024, BodyStyle.CONVERTIBLE,
                BigDecimal.valueOf(29000), BigDecimal.valueOf(26000),
                181, 26, 34, 78, Drivetrain.RWD, 4, Transmission.MANUAL,
                80, false, 150, 2);

        Car odyssey = new Car("o1", "Honda", "Odyssey", 2024, BodyStyle.MINIVAN,
                BigDecimal.valueOf(38000), BigDecimal.valueOf(34000),
                280, 19, 28, 86, Drivetrain.FWD, 6, Transmission.AUTOMATIC,
                50, false, 3500, 8);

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
        return new Car("c-" + drivetrain + "-" + usedPrice, "Honda", "Civic", 2024, BodyStyle.SEDAN,
                BigDecimal.valueOf(24500), BigDecimal.valueOf(usedPrice),
                158, 32, 42, 88, drivetrain, 4, Transmission.CVT,
                72, false, 500, 5);
    }

    @Test
    void preferredDrivetrainMatchAddsExactlySevenPoints() {
        // Drivetrain sub-score: 100 if preferred, 30 if not. Weight 0.10.
        // Everything else is identical, so the totals differ by (100 - 30) * 0.10 = 7.0.
        UserPreferences prefs = UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(20000))
                .budgetMax(BigDecimal.valueOf(30000))
                .preferredDrivetrains(Set.of(Drivetrain.AWD))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        double awd = scorer.score(civic(Drivetrain.AWD, 22000), prefs);
        double fwd = scorer.score(civic(Drivetrain.FWD, 22000), prefs);

        assertEquals(7.0, awd - fwd, 0.11); // 0.11 allows for rounding each score to 1 decimal
    }

    @Test
    void priceBelowBudgetMinLosesProportionalBudgetPoints() {
        // Budget min 20,000. Price 22,000 is in range -> budget score 100.
        // Price 15,000 is below min -> 100 * 15,000 / 20,000 = 75.
        // Budget weight 0.20, so the totals differ by (100 - 75) * 0.20 = 5.0.
        UserPreferences prefs = UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(20000))
                .budgetMax(BigDecimal.valueOf(30000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        double inRange = scorer.score(civic(Drivetrain.FWD, 22000), prefs);
        double belowMin = scorer.score(civic(Drivetrain.FWD, 15000), prefs);

        assertEquals(5.0, inRange - belowMin, 0.11);
    }

    // Helper: a 2024 Civic where only combined MPG and horsepower vary.
    private Car civicWith(int mpg, int horsepower) {
        return new Car("c-" + mpg + "-" + horsepower, "Honda", "Civic", 2024, BodyStyle.SEDAN,
                BigDecimal.valueOf(24500), BigDecimal.valueOf(22000),
                horsepower, mpg, mpg, 88, Drivetrain.FWD, 4, Transmission.CVT,
                72, false, 500, 5);
    }

    @Test
    void carMeetingPreferredMpgOutscoresCarJustBelowIt() {
        // Regression test: the old formula gave 70 at the minimum but ~97 just below it.
        // Now: at 30 mpg -> 70; at 29 mpg -> 70 * 29 / 30 = 67.67. Weight 0.15 -> diff 0.35.
        // TRACK use case ignores MPG, so fuel economy is the only sub-score that differs.
        UserPreferences prefs = UserPreferences.builder()
                .budgetMax(BigDecimal.valueOf(30000))
                .preferredMinMpg(30)
                .primaryUseCase(VehicleUseCase.TRACK)
                .build();

        double atMin = scorer.score(civicWith(30, 158), prefs);
        double justBelow = scorer.score(civicWith(29, 158), prefs);

        assertTrue(atMin > justBelow);
        assertEquals(0.35, atMin - justBelow, 0.11);
    }

    @Test
    void horsepowerBelowPreferredMinLosesProportionalPoints() {
        // Preferred min 200 hp: 300 hp -> 100; 150 hp -> 100 * 150 / 200 = 75.
        // Performance weight 0.15 -> diff (100 - 75) * 0.15 = 3.75.
        // DAILY_DRIVING ignores horsepower, so performance is the only sub-score that differs.
        UserPreferences prefs = UserPreferences.builder()
                .budgetMax(BigDecimal.valueOf(30000))
                .preferredMinHorsepower(200)
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        double strong = scorer.score(civicWith(37, 300), prefs);
        double weak = scorer.score(civicWith(37, 150), prefs);

        assertEquals(3.75, strong - weak, 0.11);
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
}
