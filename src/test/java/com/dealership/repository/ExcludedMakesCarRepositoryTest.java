package com.dealership.repository;

import com.dealership.model.BodyStyle;
import com.dealership.model.Car;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;
import com.dealership.policy.DealershipPolicy;
import com.dealership.preference.UserPreferences;
import com.dealership.preference.VehicleUseCase;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExcludedMakesCarRepositoryTest {

    private static Car car(String id, String make) {
        return new Car(id, make, "Test", "Base", 2024, BodyStyle.SEDAN,
                BigDecimal.valueOf(30000), BigDecimal.valueOf(25000),
                200, 30, 35, BigDecimal.valueOf(80), Drivetrain.FWD, 4, Transmission.AUTOMATIC,
                BigDecimal.valueOf(50), false, 500, 5);
    }

    private final CarRepository source = new InMemoryCarRepository(List.of(
            car("honda-1", "Honda"),
            car("tesla-1", "Tesla"),
            car("tesla-2", "TESLA"))); // different capitalization on purpose

    private final CarRepository repository =
            new ExcludedMakesCarRepository(source, Set.of("Tesla"));

    @Test
    void findAllHidesExcludedMakes() {
        List<Car> cars = repository.findAll();

        assertEquals(1, cars.size());
        assertEquals("Honda", cars.get(0).getMake());
    }

    @Test
    void findByIdHidesExcludedMake() {
        // The car exists in the source, but must not be reachable by id either
        assertTrue(source.findById("tesla-1").isPresent());
        assertFalse(repository.findById("tesla-1").isPresent());
    }

    @Test
    void findByIdReturnsAllowedCar() {
        assertTrue(repository.findById("honda-1").isPresent());
    }

    @Test
    void findMatchingHidesExcludedMakes() {
        UserPreferences prefs = UserPreferences.builder()
                .budgetMax(BigDecimal.valueOf(50000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        List<String> ids = repository.findMatching(prefs, 2024).stream().map(Car::getId).toList();

        assertEquals(List.of("honda-1"), ids);
    }

    @Test
    void findMatchingStillAppliesRequirements() {
        UserPreferences tooCheap = UserPreferences.builder()
                .budgetMax(BigDecimal.valueOf(1000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        assertTrue(repository.findMatching(tooCheap, 2024).isEmpty());
    }

    @Test
    void matchingIgnoresCapitalization() {
        assertFalse(repository.findById("tesla-2").isPresent());
    }

    @Test
    void seedDataContainsATeslaButNoneIsReturned() {
        CarRepository seed = new InMemoryCarRepository();
        CarRepository policed = new ExcludedMakesCarRepository(seed, DealershipPolicy.EXCLUDED_MAKES);

        long teslasInSeed = seed.findAll().stream()
                .filter(c -> c.getMake().equalsIgnoreCase("Tesla"))
                .count();

        // Precondition: the test is meaningless if the seed data has no Tesla
        assertTrue(teslasInSeed > 0);

        assertTrue(policed.findAll().stream().noneMatch(c -> c.getMake().equalsIgnoreCase("Tesla")));
        // Exactly the Teslas are removed, however many the seed data contains; nothing else is lost
        assertEquals(seed.findAll().size() - teslasInSeed, policed.findAll().size());
    }
}
