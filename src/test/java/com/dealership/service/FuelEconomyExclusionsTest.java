package com.dealership.service;

import com.dealership.filter.CarFilter;
import com.dealership.model.BodyStyle;
import com.dealership.model.Car;
import com.dealership.model.CarRecommendation;
import com.dealership.model.Drivetrain;
import com.dealership.model.Exclusion;
import com.dealership.model.Transmission;
import com.dealership.preference.UserPreferences;
import com.dealership.preference.VehicleUseCase;
import com.dealership.repository.ExcludedMakesCarRepository;
import com.dealership.repository.InMemoryCarRepository;
import com.dealership.scoring.RecommendationScorer;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The minimum-MPG requirement (owner, 2026-12-28): unknown MPG fails it, with a stated reason, and is never treated as
 * 0; without the requirement, a car with unknown MPG is still recommended, with no fuel-economy points.
 */
class FuelEconomyExclusionsTest {

    private static final int YEAR = 2026;

    private static Car car(String id, String make, Integer mpg, int price) {
        return new Car(id, make, "Model " + id, "Base", 2022, BodyStyle.SEDAN, BigDecimal.valueOf(price + 5000),
                BigDecimal.valueOf(price), 200, mpg, mpg, BigDecimal.valueOf(80),
                Drivetrain.FWD, 4, Transmission.CVT, BigDecimal.valueOf(50), false, 400, 5);
    }

    private static final List<Car> CARS = List.of(
            car("k30", "Honda", 30, 20000),          // known MPG, high enough
            car("k20", "Honda", 20, 20000),          // known MPG, too low: not an exclusion with a reason
            car("u1", "Honda", null, 20000),         // unknown MPG, meets everything else
            car("u2", "Honda", null, 90000),         // unknown MPG, over budget: excluded by budget, not reported
            car("t1", "Tesla", null, 20000));        // unknown MPG, a make the dealership never shows

    private final RecommendationEngine engine = new RecommendationEngine(
            new ExcludedMakesCarRepository(new InMemoryCarRepository(CARS), Set.of("Tesla")),
            new CarFilter(YEAR), new RecommendationScorer(YEAR));

    private static UserPreferences.Builder prefs() {
        return UserPreferences.builder().budgetMax(BigDecimal.valueOf(50000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING);
    }

    private static List<String> ids(List<CarRecommendation> recommendations) {
        return recommendations.stream().map(r -> r.getCar().getId()).sorted().toList();
    }

    @Test
    void aRequiredMinimumExcludesUnknownMpgWithAReason() {
        RecommendationResult result = engine.recommendWithExclusions(prefs().requiredMinMpg(25).build());

        assertEquals(List.of("k30"), ids(result.recommendations()));
        assertEquals(List.of(new Exclusion("u1", "Honda", "Model u1", 2022, "Base", "requiredMinMpg",
                Exclusion.FUEL_ECONOMY_NOT_VERIFIED,
                "Excluded: You require at least 25 MPG, but this vehicle's verified gasoline MPG is unavailable.")),
                result.exclusions());
    }

    @Test
    void withoutTheRequirementUnknownMpgIsStillRecommended() {
        RecommendationResult result = engine.recommendWithExclusions(prefs().preferredMinMpg(25).build());

        assertEquals(List.of("k20", "k30", "u1"), ids(result.recommendations()));
        assertEquals(List.of(), result.exclusions());
        CarRecommendation unknown = result.recommendations().stream()
                .filter(r -> r.getCar().getId().equals("u1")).findFirst().orElseThrow();
        assertTrue(unknown.getBreakdown().coverage() < 100.0);
    }

    @Test
    void theFilterFailsUnknownMpgOnlyWhenAMinimumIsRequired() {
        CarFilter filter = new CarFilter(YEAR);
        Car unknown = CARS.get(2);
        assertFalse(filter.passes(unknown, prefs().requiredMinMpg(1).build()), "unknown never meets a minimum");
        assertTrue(filter.passes(unknown, prefs().build()));
        assertTrue(filter.excludedForUnverifiedMpg(unknown, prefs().requiredMinMpg(1).build()));
        assertFalse(filter.excludedForUnverifiedMpg(CARS.get(1), prefs().requiredMinMpg(25).build()),
                "known but too low is an ordinary miss");
        assertFalse(filter.excludedForUnverifiedMpg(CARS.get(3), prefs().requiredMinMpg(25).build()),
                "over budget is an ordinary miss");
    }

    @Test
    void recommendIsUnchangedAndReportsNoExclusions() {
        UserPreferences required = prefs().requiredMinMpg(25).build();
        assertEquals(ids(engine.recommendWithExclusions(required).recommendations()), ids(engine.recommend(required)));
    }
}
