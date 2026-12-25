package com.dealership.scoring;

import com.dealership.model.BodyStyle;
import com.dealership.model.Car;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;
import com.dealership.model.VehicleCondition;
import com.dealership.preference.UserPreferences;
import com.dealership.preference.VehicleUseCase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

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
                .budgetMin(BigDecimal.valueOf(20000))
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
                .budgetMin(BigDecimal.valueOf(20000))
                .budgetMax(BigDecimal.valueOf(50000))
                .primaryUseCase(VehicleUseCase.TRACK)
                .build();

        double miataScore = scorer.score(miata, prefs);
        double odysseyScore = scorer.score(odyssey, prefs);

        assertTrue(miataScore > odysseyScore);
    }
}
