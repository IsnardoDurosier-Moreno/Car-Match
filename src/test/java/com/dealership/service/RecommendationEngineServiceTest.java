package com.dealership.service;

import com.dealership.filter.CarFilter;
import com.dealership.model.BodyStyle;
import com.dealership.model.Car;
import com.dealership.model.CarRecommendation;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;
import com.dealership.preference.UserPreferences;
import com.dealership.preference.VehicleUseCase;
import com.dealership.repository.CarRepository;
import com.dealership.repository.InMemoryCarRepository;
import com.dealership.repository.RepositoryException;
import com.dealership.scoring.RecommendationScorer;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Service-layer tests: the engine's own job (asking the repository, scoring, ranking, explaining) with
 * small fake repositories, so each test controls exactly what the "database" does.
 */
class RecommendationEngineServiceTest {

    private static final int YEAR = 2026;

    private static Car car(String id, long usedPrice) {
        return new Car(id, "Make", "Model " + id, "Base", 2020, BodyStyle.SEDAN,
                BigDecimal.valueOf(usedPrice + 5000), BigDecimal.valueOf(usedPrice),
                180, 30, 38, BigDecimal.valueOf(85), Drivetrain.FWD, 4, Transmission.AUTOMATIC,
                BigDecimal.valueOf(60), false, 900, 5);
    }

    private static UserPreferences budget(long max) {
        return UserPreferences.builder()
                .budgetMax(BigDecimal.valueOf(max))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();
    }

    private static RecommendationEngine engine(CarRepository repository) {
        return new RecommendationEngine(repository, new CarFilter(YEAR), new RecommendationScorer(YEAR));
    }

    private static List<String> ids(List<CarRecommendation> results) {
        return results.stream().map(r -> r.getCar().getId()).toList();
    }

    /** A repository whose findMatching returns a fixed list, ignoring the preferences, and records the year. */
    private static class FixedRepository implements CarRepository {
        private final List<Car> cars;
        final List<Integer> yearsAsked = new ArrayList<>();

        FixedRepository(List<Car> cars) {
            this.cars = cars;
        }

        @Override
        public List<Car> findAll() {
            return cars;
        }

        @Override
        public Optional<Car> findById(String id) {
            return cars.stream().filter(c -> c.getId().equals(id)).findFirst();
        }

        @Override
        public List<Car> findMatching(UserPreferences prefs, int currentYear) {
            yearsAsked.add(currentYear);
            return cars;
        }
    }

    @Test
    void databaseFailurePassesThroughUnchanged() {
        RepositoryException failure = new RepositoryException("Failed to find matching cars",
                new SQLException("connection refused"));
        CarRepository broken = new FixedRepository(List.of()) {
            @Override
            public List<Car> findMatching(UserPreferences prefs, int currentYear) {
                throw failure;
            }
        };

        // The engine must not swallow it or turn it into "no results": the API decides how to report it.
        RepositoryException thrown = assertThrows(RepositoryException.class,
                () -> engine(broken).recommend(budget(30000)));
        assertSame(failure, thrown);
    }

    @Test
    void safetyNetDropsCarsAFaultyRepositoryShouldHaveFilteredOut() {
        FixedRepository faulty = new FixedRepository(List.of(car("cheap", 20000), car("too-expensive", 45000)));

        assertEquals(List.of("cheap"), ids(engine(faulty).recommend(budget(30000))));
    }

    @Test
    void asksTheRepositoryWithTheFiltersYear() {
        FixedRepository repository = new FixedRepository(List.of(car("a", 20000)));

        engine(repository).recommend(budget(30000));

        assertEquals(List.of(YEAR), repository.yearsAsked);
    }

    @Test
    void tiedCarsKeepTheRepositoryOrder() {
        // Identical except for the id, so their scores are equal.
        List<String> forward = ids(engine(new FixedRepository(List.of(car("x", 20000), car("y", 20000))))
                .recommend(budget(30000)));
        List<String> reversed = ids(engine(new FixedRepository(List.of(car("y", 20000), car("x", 20000))))
                .recommend(budget(30000)));

        assertEquals(List.of("x", "y"), forward);
        assertEquals(List.of("y", "x"), reversed);
    }

    @Test
    void emptyCatalogueGivesNoRecommendations() {
        assertTrue(engine(new InMemoryCarRepository(List.of())).recommend(budget(30000)).isEmpty());
    }

    @Test
    void ranksStartAtOneAndFollowTheOrder() {
        List<CarRecommendation> results = engine(new FixedRepository(List.of(
                car("a", 29000), car("b", 15000), car("c", 22000)))).recommend(budget(30000));

        for (int i = 0; i < results.size(); i++) {
            assertEquals(i + 1, results.get(i).getRank());
        }
        for (int i = 1; i < results.size(); i++) {
            assertTrue(results.get(i - 1).getMatchPercentage() >= results.get(i).getMatchPercentage());
        }
    }
}
