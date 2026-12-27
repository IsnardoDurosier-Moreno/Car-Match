package com.dealership.repository;

import com.dealership.filter.CarFilter;
import com.dealership.model.BodyStyle;
import com.dealership.model.CarRecommendation;
import com.dealership.model.Drivetrain;
import com.dealership.model.VehicleCondition;
import com.dealership.preference.Criterion;
import com.dealership.preference.UserPreferences;
import com.dealership.preference.VehicleUseCase;
import com.dealership.scoring.RecommendationScorer;
import com.dealership.service.RecommendationEngine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The engine must give identical recommendations whichever repository it reads: same cars, same match
 * percentages, same ranks, same tie order. Runs the full pipeline on the in-memory repository and on
 * PostgreSQL ({@link TestDatabase}) for several users and compares the results line by line.
 */
class RepositoryParityTest {

    private static final int YEAR = 2026; // fixed, so new-vs-used pricing can't drift between runs

    private RecommendationEngine inMemory;
    private RecommendationEngine database;

    @BeforeEach
    void setUp() throws Exception {
        String skipReason = TestDatabase.skipReason();
        assumeTrue(skipReason == null, () -> skipReason);
        inMemory = engineFor(new InMemoryCarRepository());
        database = engineFor(new JdbcCarRepository(TestDatabase.dataSource()));
    }

    private static RecommendationEngine engineFor(CarRepository repository) {
        return new RecommendationEngine(repository, new CarFilter(YEAR), new RecommendationScorer(YEAR));
    }

    static Stream<Arguments> users() {
        return Stream.of(
                Arguments.of("daily driver", UserPreferences.builder()
                        .preferredBudgetMin(BigDecimal.valueOf(20000))
                        .budgetMax(BigDecimal.valueOf(40000))
                        .preferredDrivetrains(Set.of(Drivetrain.FWD, Drivetrain.AWD))
                        .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                        .build()),
                Arguments.of("towing truck buyer", UserPreferences.builder()
                        .budgetMax(BigDecimal.valueOf(55000))
                        .vehicleTypes(Set.of(BodyStyle.TRUCK, BodyStyle.SUV))
                        .primaryUseCase(VehicleUseCase.TOWING)
                        .condition(VehicleCondition.EITHER)
                        .build()),
                Arguments.of("used track car, performance rated", UserPreferences.builder()
                        .budgetMax(BigDecimal.valueOf(80000))
                        .condition(VehicleCondition.USED)
                        .primaryUseCase(VehicleUseCase.TRACK)
                        .importance(Criterion.PERFORMANCE, 10)
                        .build()),
                Arguments.of("everything (many ties possible)", UserPreferences.builder()
                        .budgetMax(BigDecimal.valueOf(1_000_000))
                        .primaryUseCase(VehicleUseCase.STORAGE)
                        .build()));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("users")
    void sameRecommendationsFromBothRepositories(String user, UserPreferences prefs) {
        List<String> expected = describe(inMemory.recommend(prefs));
        List<String> actual = describe(database.recommend(prefs));

        assertFalse(expected.isEmpty(), "test user should match some cars");
        assertEquals(expected, actual);
    }

    /** One line per recommendation: rank, id, car, percentage. */
    private static List<String> describe(List<CarRecommendation> recommendations) {
        return recommendations.stream()
                .map(r -> "#" + r.getRank() + " " + r.getCar().getId() + " " + r.getCar()
                        + " " + r.getMatchPercentage() + "%")
                .toList();
    }
}
